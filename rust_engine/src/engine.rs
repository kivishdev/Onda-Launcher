/// Top-level Onda native engine state combining indexing, gesture physics, and wave layout math.

use std::time::Instant;

use crate::index::AppIndex;
use crate::layout::LayoutEngine;
use crate::physics::{sanitize, GestureMode, GestureTracker, PhysicsEngine};

pub const ENGINE_VERSION: &str = "Onda Core 1.1.0 (Rust)";

pub struct OndaEngine {
    pub index: AppIndex,
    pub physics: PhysicsEngine,
    pub gestures: GestureTracker,
    pub layout: LayoutEngine,
    pub active_bucket: usize,
    pub last_step_micros: f32,
    pub frame_count: u64,
    pub app_layout_buf: Vec<f32>,
    pub rail_layout_buf: Vec<f32>,
}

impl OndaEngine {
    pub fn new() -> Self {
        Self {
            index: AppIndex::new(),
            physics: PhysicsEngine::new(),
            gestures: GestureTracker::new(),
            layout: LayoutEngine::new(),
            active_bucket: 0,
            last_step_micros: 0.0,
            frame_count: 0,
            app_layout_buf: Vec::with_capacity(256),
            rail_layout_buf: Vec::with_capacity(27 * 4),
        }
    }

    pub fn configure_viewport(
        &mut self,
        width_px: f32,
        height_px: f32,
        density: f32,
        row_height_px: f32,
        top_inset_px: f32,
        bottom_inset_px: f32,
        rail_top_px: f32,
        rail_bottom_px: f32,
    ) {
        let safe_w = sanitize(width_px, 1080.0).max(200.0);
        let safe_h = sanitize(height_px, 2400.0).max(300.0);
        let safe_d = sanitize(density, 2.75).clamp(1.0, 6.0);
        let safe_row = sanitize(row_height_px, 56.0 * safe_d).max(48.0);
        let safe_top = sanitize(top_inset_px, 0.0).max(0.0);
        let safe_bot = sanitize(bottom_inset_px, 0.0).max(0.0);
        let safe_rail_top = sanitize(rail_top_px, safe_top).max(0.0);
        let safe_rail_bot = sanitize(rail_bottom_px, safe_h - safe_bot).max(safe_rail_top + 120.0);

        self.layout.viewport.width_px = safe_w;
        self.layout.viewport.height_px = safe_h;
        self.layout.viewport.density = safe_d;
        self.layout.viewport.row_height_px = safe_row;
        self.layout.viewport.top_inset_px = safe_top;
        self.layout.viewport.bottom_inset_px = safe_bot;
        self.layout.viewport.rail_top_px = safe_rail_top;
        self.layout.viewport.rail_bottom_px = safe_rail_bot;

        self.physics.viewport_height = safe_h;
        self.gestures.touch_slop_px = 10.0 * safe_d;
        self.recompute_max_scroll();
    }

    pub fn recompute_max_scroll(&mut self) {
        let row_h = sanitize(self.layout.viewport.row_height_px, 154.0).max(48.0);
        let content_height = self.index.visible_order.len() as f32 * row_h;
        let visible_height = (self.layout.viewport.height_px
            - self.layout.viewport.top_inset_px
            - self.layout.viewport.bottom_inset_px)
            .max(100.0);
        self.physics.max_scroll = (content_height - visible_height + row_h * 0.5).max(0.0);
        self.physics.clamp_scroll_bounds();
    }

    pub fn scroll_to_bucket(&mut self, bucket: usize) -> i32 {
        let clamped = bucket.min(26);
        self.active_bucket = clamped;
        let first_idx = self.index.resolve_bucket_start(clamped);
        let row_h = sanitize(self.layout.viewport.row_height_px, 154.0).max(48.0);
        let max_s = sanitize(self.physics.max_scroll, 0.0).max(0.0);
        let target_y = (first_idx as f32 * row_h).clamp(0.0, max_s);
        self.physics.scroll.set_target(target_y);
        first_idx
    }

    pub fn on_touch_down(&mut self, x: f32, y: f32, zone: i32, t_ms: i64) {
        // Cleanly cancel any overlapping previous gesture (multi-touch safety).
        if self.gestures.is_down {
            self.gestures.on_cancel();
            self.physics.wave_progress.set_target(0.0);
        }
        self.gestures.on_down(x, y, zone, t_ms);
        if zone == 1 {
            let sy = sanitize(y, self.layout.viewport.rail_top_px);
            self.physics.wave_progress.set_target(1.0);
            self.physics.wave_focus_y.set_target(sy);
            if self.physics.wave_progress.value < 0.05 {
                self.physics.wave_focus_y.snap(sy);
            }
            let bucket = self.layout.viewport.bucket_from_y(sy);
            self.scroll_to_bucket(bucket);
        } else {
            self.physics.wave_progress.set_target(0.0);
        }
    }

    pub fn on_touch_move(&mut self, x: f32, y: f32, t_ms: i64) -> i32 {
        let at_top = self.physics.scroll.value <= 2.0;
        let (_dx, dy, mode) = self.gestures.on_move(x, y, t_ms, at_top);

        match mode {
            GestureMode::ScrubbingRail => {
                let sy = sanitize(y, self.layout.viewport.rail_top_px);
                self.physics.wave_progress.set_target(1.0);
                self.physics.wave_focus_y.set_target(sy);
                let bucket = self.layout.viewport.bucket_from_y(sy);
                if bucket != self.active_bucket {
                    self.scroll_to_bucket(bucket);
                }
            }
            GestureMode::Scrolling => {
                self.physics.wave_progress.set_target(0.0);
                self.physics.drag_scroll_by(dy);
                let row_h = sanitize(self.layout.viewport.row_height_px, 154.0).max(48.0);
                let top_idx = (self.physics.scroll.value / row_h).floor().max(0.0) as usize;
                self.active_bucket = self.index.bucket_at_visible_index(top_idx);
            }
            GestureMode::PullSearch => {
                let sy = sanitize(y, self.gestures.down_y);
                let pull = (sy - self.gestures.down_y).max(0.0);
                let d = sanitize(self.layout.viewport.density, 2.75).max(1.0);
                let norm = (pull / (160.0 * d)).clamp(0.0, 1.0);
                self.physics.pull_hint.snap(norm);
            }
            _ => {}
        }
        mode as i32
    }

    pub fn on_touch_up(&mut self, x: f32, y: f32, t_ms: i64) -> i32 {
        let (_vx, vy, mode) = self.gestures.on_up(x, y, t_ms);
        match mode {
            GestureMode::Fling => {
                self.physics.apply_fling(vy);
            }
            GestureMode::PullSearch => {
                let sy = sanitize(y, self.gestures.down_y);
                let pull = sy - self.gestures.down_y;
                let d = sanitize(self.layout.viewport.density, 2.75).max(1.0);
                if pull > 86.0 * d || vy > 700.0 {
                    self.physics.search_progress.set_target(1.0);
                }
                self.physics.pull_hint.set_target(0.0);
            }
            _ => {
                self.physics.clamp_scroll_bounds();
                self.physics.pull_hint.set_target(0.0);
            }
        }
        self.physics.wave_progress.set_target(0.0);
        mode as i32
    }

    pub fn on_touch_cancel(&mut self) {
        self.gestures.on_cancel();
        self.physics.wave_progress.set_target(0.0);
        self.physics.pull_hint.set_target(0.0);
        self.physics.clamp_scroll_bounds();
    }

    pub fn step_frame(&mut self, dt_seconds: f32) -> (bool, [f32; 8]) {
        let start = Instant::now();
        let active = self.physics.step_all(dt_seconds);
        let elapsed_us = start.elapsed().as_nanos() as f32 / 1000.0;
        let safe_us = sanitize(elapsed_us, 0.0).min(100_000.0);
        self.last_step_micros = if self.frame_count == 0 {
            safe_us
        } else {
            self.last_step_micros * 0.8 + safe_us * 0.2
        };
        self.frame_count = self.frame_count.wrapping_add(1);

        let row_h = sanitize(self.layout.viewport.row_height_px, 154.0).max(48.0);
        let top_idx = (sanitize(self.physics.scroll.value, 0.0) / row_h)
            .floor()
            .max(0.0) as usize;
        if self.gestures.mode != GestureMode::ScrubbingRail {
            self.active_bucket = self.index.bucket_at_visible_index(top_idx);
        }

        let snapshot = [
            sanitize(self.physics.scroll.value, 0.0),
            sanitize(self.physics.scroll.velocity, 0.0),
            sanitize(self.physics.wave_progress.value, 0.0).clamp(0.0, 1.0),
            sanitize(self.physics.wave_focus_y.value, 0.0),
            sanitize(self.physics.app_open.value, 0.0).clamp(0.0, 1.0),
            sanitize(self.physics.search_progress.value, 0.0).clamp(0.0, 1.0),
            sanitize(self.physics.pull_hint.value, 0.0).clamp(0.0, 1.0),
            self.active_bucket.min(26) as f32,
        ];
        (active, snapshot)
    }

    pub fn telemetry_snapshot(&self) -> [f32; 10] {
        [
            sanitize(self.last_step_micros, 0.0),
            self.frame_count as f32,
            self.physics.active_springs_mask as f32,
            self.index.entries.len() as f32,
            self.index.visible_order.len() as f32,
            self.index.favorite_order.len() as f32,
            sanitize(self.physics.scroll.value, 0.0),
            sanitize(self.physics.scroll.velocity, 0.0),
            sanitize(self.physics.wave_progress.value, 0.0),
            self.physics.preset_index as f32,
        ]
    }
}
