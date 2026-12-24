//! How badly a swipe fits a word: the alignment of its trace with the word's path from key to key.

use super::*;

const MAX_LETTERS_PER_STEP: usize = 3;
/// Caps the pause penalty: past ~1 key the pause clearly belongs to another letter.
const PAUSE_MAX_DIST_SQ: f32 = 1.5 * 1.5;
/// A finger that stopped this near a letter's center (squared, in keys) meant that letter.
const STOP_AIM_SQ: f32 = 0.5 * 0.5;

#[derive(Default)]
pub(super) struct CostScratch {
    dp: Vec<f32>,
    keys: Vec<Point>,
    seg_dirs: Vec<Point>,
    /// Lower bound of the cost still to pay after reaching each letter.
    cost_to_go: Vec<f32>,
    /// Per trace step: hit cost of each letter and squared distance of the step's end to it.
    /// Several DP cells read them, so they are computed once per row.
    row_hit: Vec<f32>,
    row_dist: Vec<f32>,
}

/// Negative log-likelihood of the trace given the word's key path (lower is better).
///
/// Each trace point is aligned monotonically to the segment between two consecutive
/// letters and pays its squared distance from that segment, weighted by the arc length it
/// covers. Moving on to the next letter(s) between two samples pays the squared distance of
/// those keys from the trace step. Unlike key-center DTW this does not punish long straight
/// strokes, and corners the word needs but the trace lacks (or vice versa) cost naturally.
/// Returns early with `f32::INFINITY` once every alignment exceeds `budget`.
pub(super) fn path_cost(
    p: &GlideParams,
    trace: &GlideTrace,
    key_pos: &[Point; KEY_SLOTS],
    keys: &[u8],
    budget: f32,
    scratch: &mut CostScratch,
) -> f32 {
    let n = keys.len();
    let pts = &trace.pts;
    let t_len = pts.len();
    if n < 2 || t_len < 2 {
        return f32::INFINITY;
    }
    scratch.keys.clear();
    scratch.keys.extend(keys.iter().map(|&k| key_pos[k as usize]));
    let kp = &scratch.keys;
    scratch.seg_dirs.clear();
    scratch.seg_dirs.extend(kp.windows(2).map(|w| {
        let (dx, dy) = (w[1].0 - w[0].0, w[1].1 - w[0].1);
        let inv = 1.0 / (dx * dx + dy * dy).sqrt().max(1e-6);
        (dx * inv, dy * inv)
    }));
    let seg_dirs = &scratch.seg_dirs;
    // Every later letter is charged its hit once, at best its closest approach to the trace,
    // then the lift anchor: aborting on cost + cost-to-go is exact, and drops wrong words
    // samples earlier than the cost alone.
    scratch.cost_to_go.resize(n, 0.0);
    let to_go = &mut scratch.cost_to_go;
    to_go[n - 1] = p.end_w * dist_sq(pts[t_len - 1], kp[n - 1]);
    for j in (0..n - 1).rev() {
        to_go[j] = to_go[j + 1] + p.hit_w * trace.min_hit[keys[j + 1] as usize];
    }
    let to_go = &scratch.cost_to_go;
    if scratch.dp.len() < 2 * n {
        scratch.dp.resize(2 * n, f32::INFINITY);
    }
    scratch.row_hit.resize(n, 0.0);
    scratch.row_dist.resize(n, 0.0);
    let (row_hit, row_dist) = (&mut scratch.row_hit, &mut scratch.row_dist);
    let (mut prev, mut cur) = scratch.dp[..2 * n].split_at_mut(n);
    prev.fill(f32::INFINITY);
    prev[0] = p.start_w * dist_sq(pts[0], kp[0]);

    for t in 1..t_len {
        let b = pts[t];
        let path_w = p.path_w * trace.steps[t];
        let dir_w = p.dir_w * trace.steps[t];
        let pause = trace.pause[t];
        let pause_w = p.pause_w * pause.min(1.0);
        let stop_w = p.stop_w * (pause - 1.0).max(0.0);
        let (ux, uy) = trace.dirs[t];
        let mut row_min = f32::INFINITY;
        let row = t * KEY_SLOTS;
        for (i, &k) in keys.iter().enumerate() {
            row_hit[i] = p.hit_w * trace.seg_hit[row + k as usize];
            row_dist[i] = trace.pt_dist[row + k as usize];
        }
        for j in 0..n {
            let mut best = prev[j];
            let mut acc = 0.0f32;
            for back in 1..=MAX_LETTERS_PER_STEP.min(j) {
                acc += row_hit[j + 1 - back];
                best = best.min(prev[j - back] + acc);
            }
            let d_from = row_dist[j];
            let (dev, misalign, d_letter) = if j + 1 < n {
                let (sx, sy) = seg_dirs[j];
                (
                    seg_dist_sq(b, kp[j], kp[j + 1]),
                    1.0 - (ux * sx + uy * sy),
                    d_from.min(row_dist[j + 1]),
                )
            } else {
                (d_from, 1.0, d_from)
            };
            // A pause is expected on a letter (the one just passed or the next one), not
            // midway along a stroke: this separates "asd" from "ad" when the finger stops on s.
            let pause_cost = pause_w * d_letter.min(PAUSE_MAX_DIST_SQ)
                + stop_w * (d_letter - STOP_AIM_SQ).clamp(0.0, 1.0);
            cur[j] = best + path_w * dev + dir_w * misalign + pause_cost;
            row_min = row_min.min(cur[j] + to_go[j]);
        }
        if row_min > budget {
            return f32::INFINITY;
        }
        std::mem::swap(&mut prev, &mut cur);
    }
    prev[n - 1] + p.end_w * dist_sq(pts[t_len - 1], kp[n - 1])
}
