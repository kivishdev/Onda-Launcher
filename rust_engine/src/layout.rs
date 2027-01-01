/// Performance-critical Niagara-style wave layout and rail displacement calculator.
/// Fast-paths off-screen rows with zero exp() calls and sanitizes all outputs against NaN/Inf for HWUI safety.

use crate::index::{BucketMeta, BUCKET_COUNT};
use crate::physics::sanitize;

#[derive(Clone, Copy, Debug)]
pub struct Viewport {
    pub width_px: f32,
    pub height_px: f32,
    pub density: f32,
    pub row_height_px: f32,
    pub top_inset_px: f32,
    pub bottom_inset_px: f32,
    pub rail_top_px: f32,
    pub rail_bottom_px: f32,
}

impl Viewport {
    pub fn new() -> Self {
        Self {
            width_px: 1080.0,
            height_px: 2400.0,
            density: 2.75,
            row_height_px: 154.0,
            top_inset_px: 110.0,
            bottom_inset_px: 72.0,
            rail_top_px: 380.0,
            rail_bottom_px: 2150.0,
        }
    }

    pub fn rail_height(&self) -> f32 {
        (sanitize(self.rail_bottom_px, 2150.0) - sanitize(self.rail_top_px, 380.0)).max(120.0)
    }

    pub fn bucket_from_y(&self, y: f32) -> usize {
        let sy = sanitize(y, self.rail_top_px);
        let frac = ((sy - self.rail_top_px) / self.rail_height()).clamp(0.0, 0.9999);
        ((frac * BUCKET_COUNT as f32).floor() as usize).min(BUCKET_COUNT - 1)
    }

    pub fn y_for_bucket(&self, bucket: usize) -> f32 {
        let frac = (bucket as f32 + 0.5) / BUCKET_COUNT as f32;
        self.rail_top_px + frac * self.rail_height()
    }
}

pub struct LayoutEngine {
    pub viewport: Viewport,
}

impl LayoutEngine {
    pub fn new() -> Self {
        Self {
            viewport: Viewport::new(),
        }
    }

    /// Writes 5 finite floats per row into `out`:
    /// `[x_wave_offset_px, y_offset_px, scale, alpha, focus_factor]`
    /// Uses Gaussian cutoff (`3.5 * sigma`) so off-screen rows skip expensive `exp()` math.
    pub fn compute_app_layouts(
        &self,
        count: usize,
        mode: i32,
        scroll_y: f32,
        wave_progress: f32,
        wave_focus_y: f32,
        app_open_progress: f32,
        search_progress: f32,
        active_anchor_y: f32,
        out: &mut Vec<f32>,
    ) -> usize {
        out.clear();
        if count == 0 {
            return 0;
        }
        out.reserve(count.saturating_mul(5));

        let d = sanitize(self.viewport.density, 2.75).clamp(1.0, 6.0);
        let row_h = sanitize(self.viewport.row_height_px, 154.0).max(48.0);
        let s_y = sanitize(scroll_y, 0.0);
        let w_prog = sanitize(wave_progress, 0.0).clamp(0.0, 1.0);
        let w_focus = sanitize(wave_focus_y, self.viewport.height_px * 0.5);
        let open_prog = sanitize(app_open_progress, 0.0).clamp(0.0, 1.0);
        let search_prog = sanitize(search_progress, 0.0).clamp(0.0, 1.0);
        let anchor_y = sanitize(active_anchor_y, self.viewport.height_px * 0.5);

        let max_row_wave_px = 42.0 * d;
        let sigma_px = (148.0 * d).max(60.0);
        let inv_2sigma2 = 1.0 / (2.0 * sigma_px * sigma_px);
        let wave_cutoff_sq = (sigma_px * 3.5) * (sigma_px * 3.5);
        let wave_active = w_prog > 0.001;
        let open_active = open_prog > 0.001;

        let open_fade = (1.0 - open_prog * 1.15).clamp(0.0, 1.0);
        let search_fade = (1.0 - search_prog * 0.92).clamp(0.0, 1.0);
        let base_alpha = (open_fade * search_fade).clamp(0.0, 1.0);

        for i in 0..count {
            let row_top = i as f32 * row_h - s_y;
            let row_center = row_top + row_h * 0.5;

            let (mut x_off, mut y_off, mut scale, mut alpha, mut focus) = if mode == 0 {
                if !wave_active {
                    (0.0, 0.0, 1.0, base_alpha, 0.0)
                } else {
                    let dy = (row_center + self.viewport.top_inset_px) - w_focus;
                    let dy_sq = dy * dy;
                    let gauss = if dy_sq < wave_cutoff_sq {
                        (-dy_sq * inv_2sigma2).exp()
                    } else {
                        0.0
                    };
                    let f = gauss * w_prog;
                    let push_y = if gauss > 0.001 {
                        let sgn = if dy < 0.0 { -1.0 } else { 1.0 };
                        sgn * (1.0 - gauss) * gauss * w_prog * 14.0 * d
                    } else {
                        0.0
                    };
                    let x = -f * max_row_wave_px;
                    let s = 1.0 + f * 0.09;
                    let a = (1.0 - w_prog * 0.42 * (1.0 - gauss)) * base_alpha;
                    (x, push_y, s, a, f)
                }
            } else {
                let wave_shift = -w_prog * 16.0 * d;
                let s = 1.0 - search_prog * 0.04;
                let y = -search_prog * (10.0 * d + i as f32 * 2.2 * d);
                (wave_shift, y, s, base_alpha, 0.0)
            };

            if open_active {
                let rel = row_center - anchor_y;
                let dir = if rel < -2.0 {
                    -1.0
                } else if rel > 2.0 {
                    1.0
                } else {
                    0.0
                };
                y_off += dir * open_prog * (18.0 * d);
                scale *= 1.0 - open_prog * 0.06;
                if mode == 0 {
                    x_off *= 1.0 - open_prog * 0.5;
                }
                alpha *= (1.0 - open_prog * 0.85).clamp(0.0, 1.0);
                focus *= 1.0 - open_prog;
            }

            out.push(sanitize(x_off, 0.0));
            out.push(sanitize(y_off, 0.0));
            out.push(sanitize(scale, 1.0).clamp(0.5, 1.5));
            out.push(sanitize(alpha, 1.0).clamp(0.0, 1.0));
            out.push(sanitize(focus, 0.0).clamp(0.0, 1.0));
        }
        count
    }

    /// Computes Niagara's signature magnetic arc for all 27 alphabet rail symbols (`A..Z`, `#`).
    pub fn compute_rail_layouts(
        &self,
        buckets: &[BucketMeta; BUCKET_COUNT],
        wave_progress: f32,
        wave_focus_y: f32,
        active_bucket: usize,
        out: &mut Vec<f32>,
    ) -> usize {
        out.clear();
        out.reserve(BUCKET_COUNT * 4);

        let d = sanitize(self.viewport.density, 2.75).clamp(1.0, 6.0);
        let w_prog = sanitize(wave_progress, 0.0).clamp(0.0, 1.0);
        let w_focus = sanitize(wave_focus_y, self.viewport.rail_top_px);
        let peak_arc_px = 46.0 * d;
        let sigma_px = (96.0 * d).max(40.0);
        let inv_2sigma2 = 1.0 / (2.0 * sigma_px * sigma_px);
        let cutoff_sq = (sigma_px * 3.5) * (sigma_px * 3.5);
        let wave_active = w_prog > 0.001;

        for i in 0..BUCKET_COUNT {
            let y_center = sanitize(self.viewport.y_for_bucket(i), 0.0);
            let gauss = if wave_active {
                let dy = y_center - w_focus;
                let dy_sq = dy * dy;
                if dy_sq < cutoff_sq {
                    (-dy_sq * inv_2sigma2).exp()
                } else {
                    0.0
                }
            } else {
                0.0
            };
            let has_apps = buckets[i].count > 0;
            let is_active = i == active_bucket && w_prog > 0.05;

            let x_offset = -gauss * peak_arc_px * w_prog;
            let scale = 1.0 + gauss * 0.62 * w_prog + if is_active { 0.12 } else { 0.0 };
            let base_alpha = if has_apps { 0.62 } else { 0.22 };
            let alpha = (base_alpha + gauss * 0.45 * w_prog).clamp(0.18, 1.0);

            out.push(sanitize(x_offset, 0.0));
            out.push(y_center);
            out.push(sanitize(scale, 1.0).clamp(0.7, 2.2));
            out.push(sanitize(alpha, 0.5).clamp(0.18, 1.0));
        }
        BUCKET_COUNT
    }
}
