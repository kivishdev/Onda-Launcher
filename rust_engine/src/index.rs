/// Memory-lean app indexing, O(1) alphabet bucketing, and zero-alloc fuzzy search engine.

use std::collections::{HashMap, HashSet};

pub const BUCKET_COUNT: usize = 27; // 0..=25 => A..Z, 26 => '#'
const MAX_FUZZY_QUERY_CHARS: usize = 64;

#[derive(Clone, Debug)]
pub struct AppEntry {
    pub id: i32,
    pub package_name: String,
    pub normalized_label: String,
    pub compact_label: String,
    pub acronym: String,
    pub bucket: usize,
    pub is_favorite: bool,
    pub favorite_order: usize,
    pub is_hidden: bool,
    pub launch_count: i32,
    pub last_launched_ms: i64,
}

#[derive(Clone, Copy, Debug)]
pub struct BucketMeta {
    pub start_index: i32,
    pub count: i32,
}

pub struct AppIndex {
    pub entries: Vec<AppEntry>,
    pub visible_order: Vec<usize>,
    pub favorite_order: Vec<usize>,
    pub hidden_order: Vec<usize>,
    pub buckets: [BucketMeta; BUCKET_COUNT],
}

impl AppIndex {
    pub fn new() -> Self {
        Self {
            entries: Vec::new(),
            visible_order: Vec::new(),
            favorite_order: Vec::new(),
            hidden_order: Vec::new(),
            buckets: [BucketMeta {
                start_index: -1,
                count: 0,
            }; BUCKET_COUNT],
        }
    }

    /// Parses packed TSV rows: `id\tlabel\tpackageName\tactivityName\tlaunchCount\tlastLaunchedMs\n`
    /// Strictly O(N log N) sort with O(N) favorite/hidden flag resolution.
    pub fn index_packed(&mut self, packed: &str, favorites_csv: &str, hidden_csv: &str) -> usize {
        self.entries.clear();

        let fav_map: HashMap<&str, usize> = build_favorites_map(favorites_csv);
        let hidden_set: HashSet<&str> = build_hidden_set(hidden_csv);

        for line in packed.lines() {
            if line.trim().is_empty() {
                continue;
            }
            let mut parts = line.split('\t');
            let id = parts.next().and_then(|s| s.parse::<i32>().ok()).unwrap_or(-1);
            let label_raw = parts.next().unwrap_or("").trim();
            let package_name = parts.next().unwrap_or("").trim();
            let _activity_name = parts.next(); // Not retained in native RAM to save bytes on 2 GB devices.
            let launch_count = parts
                .next()
                .and_then(|s| s.parse::<i32>().ok())
                .unwrap_or(0)
                .max(0);
            let last_launched_ms = parts
                .next()
                .and_then(|s| s.parse::<i64>().ok())
                .unwrap_or(0)
                .max(0);

            if id < 0 || label_raw.is_empty() || package_name.is_empty() {
                continue;
            }

            let normalized_label = label_raw.to_lowercase();
            let compact_label: String = normalized_label
                .chars()
                .filter(|c| c.is_alphanumeric())
                .collect();
            let acronym = build_acronym(&normalized_label);
            let bucket = compute_bucket(&normalized_label);
            let fav_pos = fav_map.get(package_name).copied();
            let is_favorite = fav_pos.is_some();
            let favorite_order = fav_pos.unwrap_or(usize::MAX);
            let is_hidden = hidden_set.contains(package_name);

            self.entries.push(AppEntry {
                id,
                package_name: package_name.to_owned(),
                normalized_label,
                compact_label,
                acronym,
                bucket,
                is_favorite,
                favorite_order,
                is_hidden,
                launch_count,
                last_launched_ms,
            });
        }

        // Unstable sort is faster and allocates zero scratch memory.
        self.entries.sort_unstable_by(|a, b| {
            a.bucket
                .cmp(&b.bucket)
                .then_with(|| a.normalized_label.cmp(&b.normalized_label))
                .then_with(|| a.package_name.cmp(&b.package_name))
                .then_with(|| a.id.cmp(&b.id))
        });

        // Reclaim excessive spare capacity after big uninstalls on 2 GB RAM phones.
        if self.entries.capacity() > self.entries.len().saturating_mul(2) + 64 {
            self.entries.shrink_to_fit();
        }

        self.rebuild_views();
        self.entries.len()
    }

    pub fn update_flags(&mut self, favorites_csv: &str, hidden_csv: &str) -> usize {
        let fav_map: HashMap<&str, usize> = build_favorites_map(favorites_csv);
        let hidden_set: HashSet<&str> = build_hidden_set(hidden_csv);

        for entry in &mut self.entries {
            let fav_pos = fav_map.get(entry.package_name.as_str()).copied();
            entry.is_favorite = fav_pos.is_some();
            entry.favorite_order = fav_pos.unwrap_or(usize::MAX);
            entry.is_hidden = hidden_set.contains(entry.package_name.as_str());
        }
        self.rebuild_views();
        self.visible_order.len()
    }

    pub fn record_launch(&mut self, package_name: &str, timestamp_ms: i64) {
        let ts = timestamp_ms.max(0);
        for entry in &mut self.entries {
            if entry.package_name == package_name {
                entry.launch_count = entry.launch_count.saturating_add(1);
                entry.last_launched_ms = ts;
            }
        }
    }

    fn rebuild_views(&mut self) {
        self.visible_order.clear();
        self.favorite_order.clear();
        self.hidden_order.clear();
        self.buckets = [BucketMeta {
            start_index: -1,
            count: 0,
        }; BUCKET_COUNT];

        for (idx, entry) in self.entries.iter().enumerate() {
            if entry.is_hidden {
                self.hidden_order.push(idx);
                continue;
            }
            let visible_pos = self.visible_order.len() as i32;
            self.visible_order.push(idx);

            let b = entry.bucket.min(BUCKET_COUNT - 1);
            if self.buckets[b].start_index < 0 {
                self.buckets[b].start_index = visible_pos;
            }
            self.buckets[b].count = self.buckets[b].count.saturating_add(1);

            if entry.is_favorite {
                self.favorite_order.push(idx);
            }
        }

        self.favorite_order.sort_unstable_by(|&a, &b| {
            self.entries[a]
                .favorite_order
                .cmp(&self.entries[b].favorite_order)
                .then_with(|| {
                    self.entries[a]
                        .normalized_label
                        .cmp(&self.entries[b].normalized_label)
                })
        });
    }

    /// Returns the first visible row index for the given bucket, or nearest populated bucket.
    pub fn resolve_bucket_start(&self, bucket: usize) -> i32 {
        if self.visible_order.is_empty() {
            return 0;
        }
        let b = bucket.min(BUCKET_COUNT - 1);
        if self.buckets[b].start_index >= 0 {
            return self.buckets[b].start_index;
        }
        for offset in 1..BUCKET_COUNT {
            if b >= offset && self.buckets[b - offset].start_index >= 0 {
                return self.buckets[b - offset].start_index;
            }
            if b + offset < BUCKET_COUNT && self.buckets[b + offset].start_index >= 0 {
                return self.buckets[b + offset].start_index;
            }
        }
        0
    }

    pub fn bucket_at_visible_index(&self, visible_idx: usize) -> usize {
        if self.visible_order.is_empty() {
            return 0;
        }
        let clamped = visible_idx.min(self.visible_order.len() - 1);
        self.entries[self.visible_order[clamped]]
            .bucket
            .min(BUCKET_COUNT - 1)
    }

    pub fn filtered_ids(&self, mode: i32) -> Vec<i32> {
        let src = match mode {
            1 => &self.favorite_order,
            2 => &self.hidden_order,
            _ => &self.visible_order,
        };
        src.iter().map(|&idx| self.entries[idx].id).collect()
    }

    pub fn bucket_meta_packed(&self) -> Vec<i32> {
        let mut out = Vec::with_capacity(BUCKET_COUNT * 2);
        for meta in &self.buckets {
            out.push(meta.start_index);
            out.push(meta.count);
        }
        out
    }

    /// Multi-signal fuzzy ranking search using a stack-allocated query buffer (zero extra heap churn).
    pub fn search(&self, raw_query: &str) -> Vec<i32> {
        let query = raw_query.trim().to_lowercase();
        if query.is_empty() {
            let mut ranked: Vec<(i32, i32, &str)> = self
                .visible_order
                .iter()
                .map(|&idx| {
                    let e = &self.entries[idx];
                    let score = e.launch_count.min(40) * 4 + if e.is_favorite { 50 } else { 0 };
                    (e.id, score, e.normalized_label.as_str())
                })
                .collect();
            ranked.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.2.cmp(b.2)));
            return ranked.into_iter().map(|(id, _, _)| id).collect();
        }

        // Stack buffer prevents per-keystroke heap allocation.
        let mut q_buf = ['\0'; MAX_FUZZY_QUERY_CHARS];
        let mut q_len = 0usize;
        for ch in query.chars() {
            if q_len >= MAX_FUZZY_QUERY_CHARS {
                break;
            }
            q_buf[q_len] = ch;
            q_len += 1;
        }
        let q_chars = &q_buf[..q_len];
        let q_compact: String = q_chars.iter().filter(|c| c.is_alphanumeric()).collect();

        let mut scored: Vec<(i32, i32, &str)> = Vec::new();
        for &idx in &self.visible_order {
            let e = &self.entries[idx];
            if let Some(base_score) = fuzzy_score(e, &query, &q_compact, q_chars) {
                let fav_boost = if e.is_favorite { 14 } else { 0 };
                let freq_boost = e.launch_count.min(30) * 2;
                scored.push((e.id, base_score + fav_boost + freq_boost, &e.normalized_label));
            }
        }

        scored.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.2.cmp(b.2)));
        scored.into_iter().map(|(id, _, _)| id).collect()
    }
}

fn build_favorites_map(favorites_csv: &str) -> HashMap<&str, usize> {
    let mut map = HashMap::new();
    let mut order = 0usize;
    for raw in favorites_csv.split(',') {
        let pkg = raw.trim();
        if !pkg.is_empty() && !map.contains_key(pkg) {
            map.insert(pkg, order);
            order += 1;
        }
    }
    map
}

fn build_hidden_set(hidden_csv: &str) -> HashSet<&str> {
    hidden_csv
        .split(',')
        .map(|s| s.trim())
        .filter(|s| !s.is_empty())
        .collect()
}

fn compute_bucket(normalized: &str) -> usize {
    match normalized.chars().next() {
        Some(c) if c.is_ascii_alphabetic() => (c.to_ascii_lowercase() as u8 - b'a') as usize,
        Some(c) => {
            let folded = match c {
                'á' | 'à' | 'â' | 'ä' | 'ã' | 'å' | 'ă' | 'ą' => 'a',
                'ç' | 'ć' | 'č' => 'c',
                'đ' | 'ď' => 'd',
                'é' | 'è' | 'ê' | 'ë' | 'ě' | 'ę' => 'e',
                'í' | 'ì' | 'î' | 'ï' => 'i',
                'ł' => 'l',
                'ñ' | 'ń' | 'ň' => 'n',
                'ó' | 'ò' | 'ô' | 'ö' | 'õ' | 'ø' => 'o',
                'ř' => 'r',
                'ś' | 'š' | 'ß' => 's',
                'ú' | 'ù' | 'û' | 'ü' | 'ů' => 'u',
                'ý' | 'ÿ' => 'y',
                'ź' | 'ż' | 'ž' => 'z',
                _ => return 26,
            };
            (folded as u8 - b'a') as usize
        }
        None => 26,
    }
}

fn build_acronym(normalized: &str) -> String {
    let mut out = String::new();
    let mut take_next = true;
    for c in normalized.chars() {
        if c.is_alphanumeric() {
            if take_next {
                out.push(c);
                take_next = false;
            }
        } else {
            take_next = true;
        }
    }
    out
}

fn fuzzy_score(entry: &AppEntry, query: &str, q_compact: &str, q_chars: &[char]) -> Option<i32> {
    let label = entry.normalized_label.as_str();
    if label == query {
        return Some(300);
    }
    if label.starts_with(query) {
        let len_penalty = label.len().saturating_sub(query.len()).min(40) as i32;
        return Some(240 - len_penalty);
    }
    if entry.acronym.starts_with(query) && q_chars.len() >= 2 {
        return Some(205 - (entry.acronym.len().saturating_sub(q_chars.len()) as i32 * 4));
    }
    if !q_compact.is_empty() && entry.compact_label.starts_with(q_compact) {
        return Some(192 - (entry.compact_label.len().saturating_sub(q_compact.len()).min(30) as i32));
    }
    for word in label.split(|c: char| !c.is_alphanumeric()) {
        if !word.is_empty() && word.starts_with(query) {
            return Some(185 - label.len().min(35) as i32);
        }
    }
    if let Some(pos) = label.find(query) {
        return Some(150 - pos.min(40) as i32);
    }

    // Ordered subsequence fuzzy match with consecutive-run & word-start bonuses.
    let mut q_idx = 0usize;
    let mut score = 40i32;
    let mut consecutive = 0i32;
    let mut prev_sep = true;
    let mut matched_prev = false;

    for c in label.chars() {
        if q_idx >= q_chars.len() {
            break;
        }
        if c == q_chars[q_idx] {
            q_idx += 1;
            score += 12;
            if prev_sep {
                score += 18;
            }
            if matched_prev {
                consecutive += 1;
                score += consecutive * 9;
            } else {
                consecutive = 0;
            }
            matched_prev = true;
        } else {
            consecutive = 0;
            matched_prev = false;
        }
        prev_sep = !c.is_alphanumeric();
    }

    if q_idx == q_chars.len() {
        return Some(score - (label.len().min(30) as i32 / 2));
    }

    // Subtle fallback: match against the package name tail if label didn't match (e.g. OEM-renamed apps).
    if q_chars.len() >= 3 && entry.package_name.to_lowercase().contains(query) {
        return Some(32);
    }
    None
}
