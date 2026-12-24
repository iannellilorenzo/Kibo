//! A swipe as the decoder reads it: cleaned, resampled at equal steps and measured against the keys.

use super::*;

const SAMPLE_STEP: f32 = 0.26;
/// Keeps every per-key visit set in one `u64`.
const MAX_SAMPLES: usize = 52;
/// Raw samples nearer than this to the one before add no shape, only time.
const MIN_RAW_STEP: f32 = 0.065;
/// A path shorter than this draws no word.
const MIN_PATH_LEN: f32 = 0.22;
/// Half-width (keys of arc length) of the window used to measure local sample density.
const PAUSE_WINDOW: f32 = 0.3;
/// A stretch drawn this many times slower than the gesture's median counts as a full pause.
const PAUSE_FULL_RATIO: f32 = 4.0;
/// How far a pause goes on counting, in full ones on a log scale: past it no longer stop is told apart.
const STOP_MAX: f32 = 3.0;

/// Per-gesture data shared by every candidate.
pub(super) struct GlideTrace {
    pub(super) pts: Vec<Point>,
    /// `steps[t]` = arc length between samples t-1 and t (`steps[0]` = 0).
    pub(super) steps: Vec<f32>,
    /// Unit direction of the step ending at sample t.
    pub(super) dirs: Vec<Point>,
    /// How much the finger slowed down around sample t: 1 is a full pause, more a stop.
    pub(super) pause: Vec<f32>,
    pub(super) len: f32,
    /// Bit t set when sample t lies within `near_radius` of the key.
    pub(super) near: [u64; KEY_SLOTS],
    /// Squared distance from each key to the closest point of the trace polyline.
    pub(super) min_hit: [f32; KEY_SLOTS],
    /// `seg_hit[t * KEY_SLOTS + k]`: squared distance from key k to the step ending at sample t,
    /// `pt_dist[t * KEY_SLOTS + k]`: to sample t itself. Every candidate word reads them, so the
    /// gesture computes them once.
    pub(super) seg_hit: Vec<f32>,
    pub(super) pt_dist: Vec<f32>,
}

impl GlideTrace {
    /// The trace of the raw 0..1 path, moved by `offset` keys; None when it is too short to be a word.
    pub(super) fn read(
        raw_xs: &[f32],
        raw_ys: &[f32],
        s: &PredictorState,
        offset: Point,
        key_pos: &[Point; KEY_SLOTS],
        near_radius: f32,
    ) -> Option<Self> {
        let (inv_sx, inv_sy) = (1.0 / s.scale_x, 1.0 / s.scale_y);
        let raw = raw_xs
            .iter()
            .zip(raw_ys)
            .map(|(x, y)| (x.clamp(0.0, 1.0) * inv_sx - offset.0, y.clamp(0.0, 1.0) * inv_sy - offset.1));
        let (points, absorbed) = without_crowding(raw)?;
        let path = smoothed(&points);
        let mut walked = vec![0.0f32; path.len()];
        for i in 1..path.len() {
            walked[i] = walked[i - 1] + dist_sq(path[i - 1], path[i]).sqrt();
        }
        let len = walked[walked.len() - 1];
        if len < MIN_PATH_LEN {
            return None;
        }
        let samples = ((len / SAMPLE_STEP).round() as usize).clamp(8, MAX_SAMPLES);
        let pause = pause_profile(&walked, &absorbed, len, samples);
        Some(Self::new(resampled(&path, &walked, samples), pause, key_pos, near_radius))
    }

    fn new(pts: Vec<Point>, pause: Vec<f32>, key_pos: &[Point; KEY_SLOTS], near_radius: f32) -> Self {
        let mut steps = vec![0.0f32; pts.len()];
        let mut dirs = vec![(0.0f32, 0.0f32); pts.len()];
        for t in 1..pts.len() {
            let (dx, dy) = (pts[t].0 - pts[t - 1].0, pts[t].1 - pts[t - 1].1);
            steps[t] = (dx * dx + dy * dy).sqrt();
            let inv = 1.0 / steps[t].max(1e-6);
            dirs[t] = (dx * inv, dy * inv);
        }
        let near_sq = near_radius * near_radius;
        let mut near = [0u64; KEY_SLOTS];
        let mut min_hit = [f32::INFINITY; KEY_SLOTS];
        let mut seg_hit = vec![f32::INFINITY; pts.len() * KEY_SLOTS];
        let mut pt_dist = vec![0.0f32; pts.len() * KEY_SLOTS];
        for (k, &kp) in key_pos.iter().enumerate() {
            for (t, &pt) in pts.iter().enumerate() {
                let d = dist_sq(pt, kp);
                pt_dist[t * KEY_SLOTS + k] = d;
                if t < 64 && d <= near_sq {
                    near[k] |= 1 << t;
                }
                if t > 0 {
                    let hit = seg_dist_sq(kp, pts[t - 1], pt);
                    seg_hit[t * KEY_SLOTS + k] = hit;
                    min_hit[k] = min_hit[k].min(hit);
                }
            }
        }
        Self {
            len: steps.iter().sum(),
            pts,
            steps,
            dirs,
            pause,
            near,
            min_hit,
            seg_hit,
            pt_dist,
        }
    }

    /// Cheap necessary condition: the trace passes near every letter in the word's order.
    #[inline]
    pub(super) fn visits_in_order(&self, keys: &[u8]) -> bool {
        let mut allowed = u64::MAX;
        for &k in keys {
            let hits = self.near[k as usize] & allowed;
            if hits == 0 {
                return false;
            }
            allowed = u64::MAX << hits.trailing_zeros();
        }
        true
    }
}

/// Drops the points that hardly move from the one before. Touch samples arrive at a fixed rate, so
/// the number each kept point stands for, given beside it, measures how long the finger lingered there.
fn without_crowding(raw: impl Iterator<Item = Point>) -> Option<(Vec<Point>, Vec<f32>)> {
    let mut points: Vec<Point> = Vec::with_capacity(raw.size_hint().0);
    let mut absorbed: Vec<f32> = Vec::with_capacity(raw.size_hint().0);
    let mut lift = None;
    for pt in raw {
        lift = Some(pt);
        match (points.last(), absorbed.last_mut()) {
            (Some(&last), Some(count)) if dist_sq(last, pt) < MIN_RAW_STEP * MIN_RAW_STEP => *count += 1.0,
            _ => {
                points.push(pt);
                absorbed.push(1.0);
            }
        }
    }
    if points.last() != lift.as_ref() {
        points.extend(lift);
        absorbed.push(1.0);
    }
    (points.len() >= 2).then_some((points, absorbed))
}

/// Light smoothing that keeps sharp vertices.
fn smoothed(points: &[Point]) -> Vec<Point> {
    let mut path = points.to_vec();
    if points.len() >= 5 {
        for (i, w) in points.windows(3).enumerate() {
            path[i + 1] = (
                0.12 * w[0].0 + 0.76 * w[1].0 + 0.12 * w[2].0,
                0.12 * w[0].1 + 0.76 * w[1].1 + 0.12 * w[2].1,
            );
        }
    }
    path
}

/// `samples` points at equal steps along `path`, whose points lie `walked` from its start.
fn resampled(path: &[Point], walked: &[f32], samples: usize) -> Vec<Point> {
    let len = walked[walked.len() - 1];
    let mut points = Vec::with_capacity(samples);
    points.push(path[0]);
    let mut at = 1;
    for i in 1..samples - 1 {
        let target = len * i as f32 / (samples - 1) as f32;
        while at + 1 < walked.len() && walked[at] < target {
            at += 1;
        }
        let span = (walked[at] - walked[at - 1]).max(1e-5);
        let t = ((target - walked[at - 1]) / span).clamp(0.0, 1.0);
        let (a, b) = (path[at - 1], path[at]);
        points.push((a.0 + (b.0 - a.0) * t, a.1 + (b.1 - a.1) * t));
    }
    points.push(path[path.len() - 1]);
    points
}

/// Raw samples per key of arc length around each resampled point, mapped to 0..`STOP_MAX`
/// relative to the gesture's median speed (so it does not depend on the touch sampling rate).
fn pause_profile(walked: &[f32], absorbed: &[f32], len: f32, n: usize) -> Vec<f32> {
    let mut density = vec![0.0f32; n];
    let (mut lo, mut hi, mut sum) = (0usize, 0usize, 0.0f32);
    for (t, d) in density.iter_mut().enumerate() {
        let at = len * t as f32 / (n - 1) as f32;
        while hi < walked.len() && walked[hi] <= at + PAUSE_WINDOW {
            sum += absorbed[hi];
            hi += 1;
        }
        while lo < hi && walked[lo] < at - PAUSE_WINDOW {
            sum -= absorbed[lo];
            lo += 1;
        }
        *d = sum;
    }
    let mut sorted = density.clone();
    sorted.sort_unstable_by(|a, b| a.partial_cmp(b).unwrap_or(Ordering::Equal));
    let median = sorted[n / 2].max(1.0);
    let inv_full = 1.0 / PAUSE_FULL_RATIO.ln();
    density
        .iter()
        .map(|&d| ((d / median).ln() * inv_full).clamp(0.0, STOP_MAX))
        .collect()
}

/// Squared distance from `p` to the segment `a`-`b`.
#[inline]
pub(super) fn seg_dist_sq(p: Point, a: Point, b: Point) -> f32 {
    let (abx, aby) = (b.0 - a.0, b.1 - a.1);
    let (apx, apy) = (p.0 - a.0, p.1 - a.1);
    let len_sq = abx * abx + aby * aby;
    let t = if len_sq > 1e-8 {
        ((apx * abx + apy * aby) / len_sq).clamp(0.0, 1.0)
    } else {
        0.0
    };
    let (dx, dy) = (apx - abx * t, apy - aby * t);
    dx * dx + dy * dy
}
