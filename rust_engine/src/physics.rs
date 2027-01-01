/// Critically-damped & underdamped harmonic spring solver + multi-sample touch gesture tracker.
/// Hardened against NaN/Infinity digitizer inputs, timestamp rollbacks, and stationary-lift false flings.

#[inline]
pub fn sanitize(val: f32, fallback: f32) -> f32 {
    if val.is_finite() {
        val
    } else {
        fallback
    }
}

#[derive(Clone, Copy, Debug)]
pub struct Spring {
    pub value: f32,
    pub target: f32,
    pub velocity: f32,
    pub stiffness: f32,
    pub damping: f32,
    pub mass: f32,
}

impl Spring {
    pub fn new(initial: f32, stiffness: f32, damping: f32) -> Self {
        let init = sanitize(initial, 0.0);
        Self {
            value: init,
            target: init,
            velocity: 0.0,
            stiffness: sanitize(stiffness, 260.0).clamp(10.0, 4000.0),
            damping: sanitize(damping, 30.0).clamp(1.0, 500.0),
            mass: 1.0,
        }
    }

    /// Set spring parameters directly from damping ratio (zeta) and natural stiffness.
    pub fn configure(&mut self, stiffness: f32, damping_ratio: f32) {
        self.mass = sanitize(self.mass, 1.0).max(0.01);
        self.stiffness = sanitize(stiffness, 260.0).clamp(10.0, 4000.0);
        let ratio = sanitize(damping_ratio, 1.0).clamp(0.25, 2.5);
        let critical = 2.0 * (self.stiffness * self.mass).sqrt();
        self.damping = ratio * critical;
    }

    pub fn set_target(&mut self, val: f32) {
        self.target = sanitize(val, self.target);
    }

    pub fn snap(&mut self, val: f32) {
        let clean = sanitize(val, 0.0);
        self.value = clean;
        self.target = clean;
        self.velocity = 0.0;
    }

    /// Advance spring using semi-implicit Euler substepping for unconditional stability at 60-120Hz.
    /// Returns `true` if the spring is still in motion above `epsilon`.
    pub fn step(&mut self, dt_seconds: f32, epsilon: f32) -> bool {
        // Guard against NaN poisoning (note: f32::NAN.clamp returns NAN in Rust!).
        if !self.value.is_finite() || !self.target.is_finite() || !self.velocity.is_finite() {
            let safe_target = sanitize(self.target, 0.0);
            self.snap(safe_target);
            return false;
        }
        let eps = sanitize(epsilon, 0.01).max(0.0005);
        let clamped_dt = sanitize(dt_seconds, 0.0).clamp(0.0, 0.05);
        if clamped_dt <= 0.0 {
            return !self.is_settled(eps);
        }

        let mass = sanitize(self.mass, 1.0).max(0.01);
        let max_sub = 1.0 / 240.0;
        let steps = ((clamped_dt / max_sub).ceil().max(1.0) as usize).min(16);
        let sub_dt = clamped_dt / steps as f32;

        for _ in 0..steps {
            let displacement = self.value - self.target;
            let spring_force = -self.stiffness * displacement;
            let damping_force = -self.damping * self.velocity;
            let accel = (spring_force + damping_force) / mass;
            self.velocity = (self.velocity + accel * sub_dt).clamp(-20_000.0, 20_000.0);
            self.value += self.velocity * sub_dt;
        }

        if !self.value.is_finite() || !self.velocity.is_finite() || self.is_settled(eps) {
            self.value = self.target;
            self.velocity = 0.0;
            false
        } else {
            true
        }
    }

    pub fn is_settled(&self, epsilon: f32) -> bool {
        (self.value - self.target).abs() < epsilon && self.velocity.abs() < epsilon * 12.0
    }
}

#[derive(Clone, Copy, Debug)]
struct TouchSample {
    x: f32,
    y: f32,
    t_ms: i64,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(i32)]
pub enum GestureMode {
    Idle = 0,
    Pending = 1,
    Scrolling = 2,
    ScrubbingRail = 3,
    PullSearch = 4,
    Tap = 5,
    Fling = 6,
}

pub struct GestureTracker {
    samples: [TouchSample; 8],
    count: usize,
    head: usize,
    pub down_x: f32,
    pub down_y: f32,
    pub last_x: f32,
    pub last_y: f32,
    pub down_time_ms: i64,
    pub last_move_time_ms: i64,
    pub mode: GestureMode,
    pub active_zone: i32, // 0 = list/home, 1 = alphabet rail, 2 = search sheet
    pub is_down: bool,
    pub touch_slop_px: f32,
}

impl GestureTracker {
    pub fn new() -> Self {
        Self {
            samples: [TouchSample {
                x: 0.0,
                y: 0.0,
                t_ms: 0,
            }; 8],
            count: 0,
            head: 0,
            down_x: 0.0,
            down_y: 0.0,
            last_x: 0.0,
            last_y: 0.0,
            down_time_ms: 0,
            last_move_time_ms: 0,
            mode: GestureMode::Idle,
            active_zone: 0,
            is_down: false,
            touch_slop_px: 18.0,
        }
    }

    pub fn on_down(&mut self, x: f32, y: f32, zone: i32, t_ms: i64) {
        let sx = sanitize(x, 0.0);
        let sy = sanitize(y, 0.0);
        let st = t_ms.max(0);
        self.count = 0;
        self.head = 0;
        self.down_x = sx;
        self.down_y = sy;
        self.last_x = sx;
        self.last_y = sy;
        self.down_time_ms = st;
        self.last_move_time_ms = st;
        self.active_zone = zone;
        self.is_down = true;
        self.mode = if zone == 1 {
            GestureMode::ScrubbingRail
        } else {
            GestureMode::Pending
        };
        self.push_sample(sx, sy, st);
    }

    pub fn on_move(&mut self, x: f32, y: f32, t_ms: i64, at_top: bool) -> (f32, f32, GestureMode) {
        // Ignore stray MOVE events received without an active DOWN (multi-touch/cancel edge case).
        if !self.is_down {
            return (0.0, 0.0, GestureMode::Idle);
        }
        let sx = sanitize(x, self.last_x);
        let sy = sanitize(y, self.last_y);
        let st = t_ms.max(self.last_move_time_ms);

        let dx = (sx - self.last_x).clamp(-600.0, 600.0);
        let dy = (sy - self.last_y).clamp(-600.0, 600.0);
        if dx.abs() > 0.5 || dy.abs() > 0.5 {
            self.last_move_time_ms = st;
        }
        self.last_x = sx;
        self.last_y = sy;
        self.push_sample(sx, sy, st);

        if self.active_zone == 1 {
            self.mode = GestureMode::ScrubbingRail;
        } else if self.mode == GestureMode::Pending {
            let total_dx = sx - self.down_x;
            let total_dy = sy - self.down_y;
            let dist = (total_dx * total_dx + total_dy * total_dy).sqrt();
            if dist > self.touch_slop_px.max(4.0) {
                if at_top && total_dy > self.touch_slop_px && total_dy.abs() > total_dx.abs() * 1.15
                {
                    self.mode = GestureMode::PullSearch;
                } else {
                    self.mode = GestureMode::Scrolling;
                }
            }
        }
        (dx, dy, self.mode)
    }

    pub fn on_up(&mut self, x: f32, y: f32, t_ms: i64) -> (f32, f32, GestureMode) {
        if !self.is_down {
            return (0.0, 0.0, GestureMode::Idle);
        }
        let sx = sanitize(x, self.last_x);
        let sy = sanitize(y, self.last_y);
        let st = t_ms.max(self.last_move_time_ms);
        self.push_sample(sx, sy, st);
        self.is_down = false;

        let (mut vx, mut vy) = self.estimate_velocity();
        // Prevent false flings when user pauses their finger before lifting (Google VelocityTracker rule).
        let idle_before_lift_ms = (st - self.last_move_time_ms).max(0);
        if idle_before_lift_ms > 65 {
            let decay = (1.0 - (idle_before_lift_ms - 65) as f32 / 120.0).clamp(0.0, 1.0);
            vx *= decay;
            vy *= decay;
        }

        let prev_mode = self.mode;
        let elapsed = (st - self.down_time_ms).max(0);
        let result_mode = match prev_mode {
            GestureMode::Pending if elapsed < 320 => GestureMode::Tap,
            GestureMode::Scrolling if vy.abs() > 140.0 => GestureMode::Fling,
            GestureMode::PullSearch => GestureMode::PullSearch,
            GestureMode::ScrubbingRail => GestureMode::Idle,
            _ => GestureMode::Idle,
        };
        self.mode = GestureMode::Idle;
        (vx, vy, result_mode)
    }

    pub fn on_cancel(&mut self) {
        self.is_down = false;
        self.mode = GestureMode::Idle;
        self.count = 0;
    }

    fn push_sample(&mut self, x: f32, y: f32, t_ms: i64) {
        self.samples[self.head] = TouchSample { x, y, t_ms };
        self.head = (self.head + 1) % self.samples.len();
        if self.count < self.samples.len() {
            self.count += 1;
        }
    }

    /// Weighted recent velocity in pixels per second with monotonic & finite safeguards.
    pub fn estimate_velocity(&self) -> (f32, f32) {
        if self.count < 2 {
            return (0.0, 0.0);
        }
        let newest_idx = (self.head + self.samples.len() - 1) % self.samples.len();
        let newest = self.samples[newest_idx];
        let mut weighted_vx = 0.0f32;
        let mut weighted_vy = 0.0f32;
        let mut total_w = 0.0f32;

        for i in 1..self.count {
            let idx = (self.head + self.samples.len() - 1 - i) % self.samples.len();
            let older = self.samples[idx];
            let dt_ms = newest.t_ms - older.t_ms;
            if dt_ms <= 0 || dt_ms > 150 {
                continue;
            }
            let dt_s = (dt_ms as f32 / 1000.0).max(0.001);
            let w = 1.0 / (i as f32);
            weighted_vx += ((newest.x - older.x) / dt_s) * w;
            weighted_vy += ((newest.y - older.y) / dt_s) * w;
            total_w += w;
        }

        if total_w <= 0.0 {
            return (0.0, 0.0);
        }
        (
            sanitize(weighted_vx / total_w, 0.0).clamp(-9000.0, 9000.0),
            sanitize(weighted_vy / total_w, 0.0).clamp(-9000.0, 9000.0),
        )
    }

    /// Rubber-band overscroll resistance curve modeled after Niagara/iOS scroll physics.
    pub fn rubber_band(overscroll: f32, dimension: f32) -> f32 {
        let d = sanitize(dimension, 800.0).max(200.0);
        let over = sanitize(overscroll, 0.0);
        let c = 0.55f32;
        let abs = over.abs();
        let result = (1.0 - (1.0 / ((abs * c / d) + 1.0))) * d;
        if over < 0.0 {
            -result
        } else {
            result
        }
    }

    /// Projected fling destination from initial velocity using exponential friction decay.
    pub fn project_fling(velocity_px_per_sec: f32, deceleration_rate: f32) -> f32 {
        let vel = sanitize(velocity_px_per_sec, 0.0).clamp(-9000.0, 9000.0);
        let decel = sanitize(deceleration_rate, 0.995).clamp(0.95, 0.999);
        let coeff = -1000.0 * decel.ln();
        if coeff <= 0.0001 || !coeff.is_finite() {
            return 0.0;
        }
        sanitize(vel / coeff, 0.0).clamp(-16000.0, 16000.0)
    }
}

pub struct PhysicsEngine {
    pub scroll: Spring,
    pub wave_progress: Spring,
    pub wave_focus_y: Spring,
    pub app_open: Spring,
    pub search_progress: Spring,
    pub pull_hint: Spring,
    pub preset_index: i32,
    pub max_scroll: f32,
    pub viewport_height: f32,
    pub app_open_anchor_y: f32,
    pub fling_deceleration: f32,
    pub active_springs_mask: i32,
}

impl PhysicsEngine {
    pub fn new() -> Self {
        let mut s = Self {
            scroll: Spring::new(0.0, 260.0, 32.0),
            wave_progress: Spring::new(0.0, 360.0, 30.0),
            wave_focus_y: Spring::new(0.0, 620.0, 42.0),
            app_open: Spring::new(0.0, 340.0, 29.0),
            search_progress: Spring::new(0.0, 380.0, 32.0),
            pull_hint: Spring::new(0.0, 240.0, 24.0),
            preset_index: 0,
            max_scroll: 0.0,
            viewport_height: 2000.0,
            app_open_anchor_y: 800.0,
            fling_deceleration: 0.995,
            active_springs_mask: 0,
        };
        s.apply_preset(0);
        s
    }

    pub fn apply_preset(&mut self, preset: i32) {
        self.preset_index = preset.clamp(0, 2);
        match self.preset_index {
            0 => {
                // Fluid
                self.scroll.configure(250.0, 0.96);
                self.wave_progress.configure(340.0, 0.78);
                self.wave_focus_y.configure(680.0, 0.92);
                self.app_open.configure(320.0, 0.80);
                self.search_progress.configure(360.0, 0.88);
                self.fling_deceleration = 0.9955;
            }
            1 => {
                // Snappy
                self.scroll.configure(460.0, 1.05);
                self.wave_progress.configure(580.0, 0.96);
                self.wave_focus_y.configure(960.0, 1.0);
                self.app_open.configure(520.0, 0.94);
                self.search_progress.configure(560.0, 1.0);
                self.fling_deceleration = 0.992;
            }
            _ => {
                // Silk
                self.scroll.configure(155.0, 1.02);
                self.wave_progress.configure(210.0, 0.90);
                self.wave_focus_y.configure(390.0, 0.95);
                self.app_open.configure(210.0, 0.92);
                self.search_progress.configure(230.0, 0.96);
                self.fling_deceleration = 0.997;
            }
        }
    }

    pub fn drag_scroll_by(&mut self, dy: f32) {
        let delta = sanitize(dy, 0.0);
        let max_s = sanitize(self.max_scroll, 0.0).max(0.0);
        let next = sanitize(self.scroll.target, 0.0) - delta;
        if next < 0.0 {
            let over = -next;
            self.scroll.target = -GestureTracker::rubber_band(over, self.viewport_height * 0.45);
        } else if next > max_s {
            let over = next - max_s;
            self.scroll.target =
                max_s + GestureTracker::rubber_band(over, self.viewport_height * 0.45);
        } else {
            self.scroll.target = next;
        }
        self.scroll.value =
            sanitize(self.scroll.value, 0.0) + (self.scroll.target - self.scroll.value) * 0.68;
        self.scroll.velocity = 0.0;
    }

    pub fn apply_fling(&mut self, vy_px_per_sec: f32) {
        let max_s = sanitize(self.max_scroll, 0.0).max(0.0);
        if max_s <= 0.5 {
            self.scroll.target = 0.0;
            self.scroll.velocity = 0.0;
            return;
        }
        let vel = sanitize(vy_px_per_sec, 0.0);
        let delta = -GestureTracker::project_fling(vel, self.fling_deceleration);
        let projected = (sanitize(self.scroll.value, 0.0) + delta).clamp(0.0, max_s);
        self.scroll.target = projected;
        self.scroll.velocity = (-vel).clamp(-7500.0, 7500.0);
    }

    pub fn clamp_scroll_bounds(&mut self) {
        let max_s = sanitize(self.max_scroll, 0.0).max(0.0);
        self.scroll.target = sanitize(self.scroll.target, 0.0).clamp(0.0, max_s);
        if max_s <= 0.5 && self.scroll.value.abs() > self.viewport_height {
            self.scroll.snap(0.0);
        }
    }

    pub fn step_all(&mut self, dt_seconds: f32) -> bool {
        let dt = sanitize(dt_seconds, 0.0).clamp(0.0, 0.05);
        let mut mask = 0i32;
        if self.scroll.step(dt, 0.35) {
            mask |= 1 << 0;
        }
        if self.wave_progress.step(dt, 0.002) {
            mask |= 1 << 1;
        }
        if self.wave_focus_y.step(dt, 0.35) {
            mask |= 1 << 2;
        }
        if self.app_open.step(dt, 0.002) {
            mask |= 1 << 3;
        }
        if self.search_progress.step(dt, 0.002) {
            mask |= 1 << 4;
        }
        if self.pull_hint.step(dt, 0.002) {
            mask |= 1 << 5;
        }
        self.active_springs_mask = mask;
        mask != 0
    }
}
