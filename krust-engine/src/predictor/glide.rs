//! Glide decoding: the swipe path resampled and matched against the words its keys allow.

use super::*;

#[derive(Default)]
struct GlideScratch {
    dp: Vec<f32>,
    keys: Vec<(f32, f32)>,
    seg_dirs: Vec<(f32, f32)>,
    /// Lower bound of the cost still to pay after reaching each letter.
    cost_to_go: Vec<f32>,
    /// Per trace step: hit cost of each letter and squared distance of the step's end to it.
    /// Several DP cells read them, so they are computed once per row.
    row_hit: Vec<f32>,
    row_dist: Vec<f32>,
}

/// Per-gesture data shared by every candidate.
struct GlideTrace {
    pts: Vec<(f32, f32)>,
    /// `steps[t]` = arc length between samples t-1 and t (`steps[0]` = 0).
    steps: Vec<f32>,
    /// Unit direction of the step ending at sample t.
    dirs: Vec<(f32, f32)>,
    /// How much the finger slowed down around sample t: 1 is a full pause, more a stop.
    pause: Vec<f32>,
    len: f32,
    /// Bit t set when sample t lies within `near_radius` of the key.
    near: [u64; KEY_SLOTS],
    /// Squared distance from each key to the closest point of the trace polyline.
    min_hit: [f32; KEY_SLOTS],
    /// `seg_hit[t * KEY_SLOTS + k]`: squared distance from key k to the step ending at sample t,
    /// `pt_dist[t * KEY_SLOTS + k]`: to sample t itself. Every candidate word reads them, so the
    /// gesture computes them once.
    seg_hit: Vec<f32>,
    pt_dist: Vec<f32>,
}

impl GlideTrace {
    fn new(
        pts: Vec<(f32, f32)>,
        pause: Vec<f32>,
        key_pos: &[(f32, f32); KEY_SLOTS],
        near_radius: f32,
    ) -> Self {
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
    fn visits_in_order(&self, keys: &[u8]) -> bool {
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

#[inline]
fn dist_sq(a: (f32, f32), b: (f32, f32)) -> f32 {
    let (dx, dy) = (a.0 - b.0, a.1 - b.1);
    dx * dx + dy * dy
}

/// Squared distance from `p` to the segment `a`-`b`.
#[inline]
fn seg_dist_sq(p: (f32, f32), a: (f32, f32), b: (f32, f32)) -> f32 {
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

impl PredictorEngine {
    /// Cleans the raw normalized trace and resamples it at equal arc-length steps, in key units.
    /// Also returns, per resampled point, how much the finger slowed down there: 1 is a
    /// full pause, up to `GLIDE_STOP_MAX` a stop.
    fn preprocess_glide_path(
        raw_xs: &[f32],
        raw_ys: &[f32],
        inv_sx: f32,
        inv_sy: f32,
        offset: (f32, f32),
    ) -> (Vec<(f32, f32)>, Vec<f32>) {
        let count = raw_xs.len().min(raw_ys.len());
        if count < 2 {
            return (Vec::new(), Vec::new());
        }
        let to_keys = |i: usize| {
            (
                raw_xs[i].clamp(0.0, 1.0) * inv_sx - offset.0,
                raw_ys[i].clamp(0.0, 1.0) * inv_sy - offset.1,
            )
        };

        // Touch samples arrive at a fixed rate, so the number of raw samples absorbed by a
        // filtered point measures how long the finger lingered there.
        let min_step_sq = 0.065f32 * 0.065f32;
        let mut filtered: Vec<(f32, f32)> = Vec::with_capacity(count);
        let mut absorbed: Vec<f32> = Vec::with_capacity(count);
        filtered.push(to_keys(0));
        absorbed.push(1.0);
        for i in 1..count {
            let pt = to_keys(i);
            let n = filtered.len();
            if dist_sq(filtered[n - 1], pt) >= min_step_sq {
                filtered.push(pt);
                absorbed.push(1.0);
            } else {
                absorbed[n - 1] += 1.0;
            }
        }
        let lift = to_keys(count - 1);
        if filtered.last() != Some(&lift) {
            filtered.push(lift);
            absorbed.push(1.0);
        }
        if filtered.len() < 2 {
            return (Vec::new(), Vec::new());
        }

        // Light smoothing that keeps sharp vertices
        let mut smoothed = filtered.clone();
        if filtered.len() >= 5 {
            for i in 1..filtered.len() - 1 {
                smoothed[i] = (
                    0.12 * filtered[i - 1].0 + 0.76 * filtered[i].0 + 0.12 * filtered[i + 1].0,
                    0.12 * filtered[i - 1].1 + 0.76 * filtered[i].1 + 0.12 * filtered[i + 1].1,
                );
            }
        }

        let mut cum_len = vec![0.0f32; smoothed.len()];
        for i in 1..smoothed.len() {
            cum_len[i] = cum_len[i - 1] + dist_sq(smoothed[i - 1], smoothed[i]).sqrt();
        }
        let total_len = cum_len[cum_len.len() - 1];
        if total_len < 0.22 {
            return (Vec::new(), Vec::new());
        }

        let target_samples = ((total_len / GLIDE_SAMPLE_STEP).round() as usize).clamp(8, GLIDE_MAX_SAMPLES);
        let mut resampled = Vec::with_capacity(target_samples);
        resampled.push(smoothed[0]);
        let mut seg_idx = 1usize;
        for s in 1..target_samples - 1 {
            let target_d = total_len * (s as f32) / ((target_samples - 1) as f32);
            while seg_idx + 1 < cum_len.len() && cum_len[seg_idx] < target_d {
                seg_idx += 1;
            }
            let d0 = cum_len[seg_idx - 1];
            let span = (cum_len[seg_idx] - d0).max(1e-5);
            let t = ((target_d - d0) / span).clamp(0.0, 1.0);
            let p0 = smoothed[seg_idx - 1];
            let p1 = smoothed[seg_idx];
            resampled.push((p0.0 + (p1.0 - p0.0) * t, p0.1 + (p1.1 - p0.1) * t));
        }
        resampled.push(smoothed[smoothed.len() - 1]);
        let pause = Self::pause_profile(&cum_len, &absorbed, total_len, resampled.len());
        (resampled, pause)
    }

    /// Raw samples per key of arc length around each resampled point, mapped to 0..`GLIDE_STOP_MAX`
    /// relative to the gesture's median speed (so it does not depend on the touch sampling rate).
    fn pause_profile(cum_len: &[f32], absorbed: &[f32], total_len: f32, n: usize) -> Vec<f32> {
        let mut density = vec![0.0f32; n];
        let (mut lo, mut hi, mut sum) = (0usize, 0usize, 0.0f32);
        for (t, d) in density.iter_mut().enumerate() {
            let at = total_len * t as f32 / (n - 1) as f32;
            while hi < cum_len.len() && cum_len[hi] <= at + GLIDE_PAUSE_WINDOW {
                sum += absorbed[hi];
                hi += 1;
            }
            while lo < hi && cum_len[lo] < at - GLIDE_PAUSE_WINDOW {
                sum -= absorbed[lo];
                lo += 1;
            }
            *d = sum;
        }
        let mut sorted = density.clone();
        sorted.sort_unstable_by(|a, b| a.partial_cmp(b).unwrap_or(Ordering::Equal));
        let median = sorted[n / 2].max(1.0);
        let inv_full = 1.0 / GLIDE_PAUSE_FULL_RATIO.ln();
        density
            .iter()
            .map(|&d| ((d / median).ln() * inv_full).clamp(0.0, GLIDE_STOP_MAX))
            .collect()
    }

    /// Negative log-likelihood of the trace given the word's key path (lower is better).
    ///
    /// Each trace point is aligned monotonically to the segment between two consecutive
    /// letters and pays its squared distance from that segment, weighted by the arc length it
    /// covers. Moving on to the next letter(s) between two samples pays the squared distance of
    /// those keys from the trace step. Unlike key-center DTW this does not punish long straight
    /// strokes, and corners the word needs but the trace lacks (or vice versa) cost naturally.
    /// Returns early with `f32::INFINITY` once every alignment exceeds `budget`.
    fn glide_geo_cost(
        p: &GlideParams,
        trace: &GlideTrace,
        key_pos: &[(f32, f32); KEY_SLOTS],
        keys: &[u8],
        budget: f32,
        scratch: &mut GlideScratch,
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
                for back in 1..=GLIDE_MAX_LETTERS_PER_STEP.min(j) {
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
                let pause_cost = pause_w * d_letter.min(GLIDE_PAUSE_MAX_DIST_SQ)
                    + stop_w * (d_letter - GLIDE_STOP_AIM_SQ).clamp(0.0, 1.0);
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

    /// `prev_word` is the word before the cursor ("" at the start of the text).
    pub fn decode_glide(
        &self,
        raw_xs: &[f32],
        raw_ys: &[f32],
        prev_word: &str,
        max_results: usize,
    ) -> Vec<String> {
        let s = &self.inner;
        self.decode_glide_with(raw_xs, raw_ys, prev_word, max_results, &s.glide_params, s.glide_offset)
    }

    /// The commonest other word on the same keys ("sete" for "sette"): no swipe can tell the two
    /// apart, so the bar must always offer it.
    fn twin_of(&self, word: &DictEntry) -> Option<&DictEntry> {
        let s = &self.inner;
        s.glide_buckets.get(&Self::glide_bucket_key(&word.word)?)?.iter().find(|e| {
            *e.keys == *word.keys
                && e.word != word.word
                && e.active_freq(s.active_lang_mask) >= TWIN_MIN_FREQ
                && !s.blocked_words.contains(e.word.as_str())
        })
    }

    /// [`Self::decode_glide`] with other weights and aim offset, as calibration tries them.
    pub(super) fn decode_glide_with(
        &self,
        raw_xs: &[f32],
        raw_ys: &[f32],
        prev_word: &str,
        max_results: usize,
        p: &GlideParams,
        offset: (f32, f32),
    ) -> Vec<String> {
        let s = &self.inner;
        if max_results == 0 || s.key_coords.iter().all(|k| k.is_none()) {
            return Vec::new();
        }
        let inv_sx = 1.0 / s.scale_x;
        let inv_sy = 1.0 / s.scale_y;
        let (pts, pause) = Self::preprocess_glide_path(raw_xs, raw_ys, inv_sx, inv_sy, offset);
        if pts.len() < 2 {
            return Vec::new();
        }
        let key_pos = s
            .key_coords
            .map(|c| c.map_or(GLIDE_MISSING_KEY, |(x, y)| (x * inv_sx, y * inv_sy)));
        let trace = GlideTrace::new(pts, pause, &key_pos, p.near_radius);
        let start_pt = trace.pts[0];
        let end_pt = trace.pts[trace.pts.len() - 1];

        let mut start_keys: Vec<(u8, f32)> = Vec::with_capacity(8);
        let mut end_keys: Vec<(u8, f32)> = Vec::with_capacity(8);
        for (idx, &kp) in key_pos.iter().enumerate() {
            let ds = dist_sq(start_pt, kp);
            if ds <= GLIDE_ENDPOINT_RADIUS_SQ {
                start_keys.push((idx as u8, ds));
            }
            let de = dist_sq(end_pt, kp);
            if de <= GLIDE_ENDPOINT_RADIUS_SQ {
                end_keys.push((idx as u8, de));
            }
        }
        Self::keep_nearest_buckets(&mut start_keys, 4);
        Self::keep_nearest_buckets(&mut end_keys, 5);

        let prev_word = prev_word.trim().to_lowercase();
        let history = self.history.context(&prev_word, s.active_lang_mask);
        let corpus_next = self.pairs_after(&prev_word);
        // Upper bound of everything the sentence context can add, used by the pruning below.
        let context_cap = history.max_bonus + corpus_next.map_or(0.0, |_| CORPUS_BIGRAM_MAX_BONUS);
        let inv_corpus_total = 1.0 / s.active_total();

        let mut scratch = GlideScratch::default();
        let mut top: Vec<(f32, &DictEntry)> = Vec::with_capacity(max_results + 1);
        let worst_of = |top: &Vec<(f32, &DictEntry)>| {
            if top.len() >= max_results {
                top[top.len() - 1].0
            } else {
                f32::NEG_INFINITY
            }
        };

        for &(sc, start_d) in &start_keys {
            for &(ec, end_d) in &end_keys {
                let bucket_key = (Self::slot_bucket_char(sc), Self::slot_bucket_char(ec));
                let Some(entries) = s.glide_buckets.get(&bucket_key) else {
                    continue;
                };
                let anchor_cost = p.start_w * start_d + p.end_w * end_d;
                // Buckets are sorted by total frequency, an upper bound of the active one: once
                // lm_w * ln(freq) cannot lift an active word above the current top, no later entry
                // can. Kept as a frequency cut so the loop needs no ln() per entry; it only moves
                // when the top does.
                let active_offset = Self::language_score_offset(s.active_lang_mask, s.active_lang_mask);
                let freq_cut_for = |worst: f32| ((worst - active_offset - context_cap + anchor_cost) / p.lm_w).exp();
                let mut cut_worst = worst_of(&top);
                let mut freq_cut = freq_cut_for(cut_worst);
                for entry in entries {
                    if !entry.is_personal && (entry.freqs.mask & s.active_lang_mask) == 0 {
                        continue;
                    }
                    let worst = worst_of(&top);
                    if worst != cut_worst {
                        cut_worst = worst;
                        freq_cut = freq_cut_for(worst);
                    }
                    if !entry.is_personal && entry.freq.max(1) as f32 <= freq_cut {
                        break;
                    }
                    let len_diff = (trace.len - entry.ideal_len).abs();
                    let max_len_diff = if entry.is_personal { 5.0 } else { 3.8 + entry.ideal_len * 0.38 };
                    if entry.keys.len() < 2
                        || len_diff > max_len_diff
                        || !trace.visits_in_order(&entry.keys)
                    {
                        continue;
                    }
                    let active_freq = entry.active_freq(s.active_lang_mask).max(1) as f32;
                    let likely_freq = if entry.is_personal {
                        active_freq
                    } else {
                        entry.freqs.likeliest_in(s.active_lang_mask, &self.lang_weights).max(1.0)
                    };
                    let mut prior = p.lm_w * likely_freq.ln()
                        + Self::language_score_offset(s.active_lang_mask, entry.freqs.mask)
                        + if entry.is_personal { GLIDE_PERSONAL_BONUS } else { 0.0 };
                    if prior + context_cap - anchor_cost <= worst {
                        continue;
                    }
                    if history.max_bonus > 0.0 {
                        prior += self.history.bonus(&history, &entry.word, active_freq * inv_corpus_total);
                    }
                    if let Some(lift) = corpus_next.and_then(|pairs| self.lift_of(&entry.word, pairs)) {
                        prior += (p.bigram_w * lift).min(CORPUS_BIGRAM_MAX_BONUS);
                    }
                    let lower_bound = anchor_cost
                        + p.hit_w
                            * entry.keys[1..]
                                .iter()
                                .map(|&k| trace.min_hit[k as usize])
                                .sum::<f32>();
                    if prior - lower_bound <= worst {
                        continue;
                    }
                    let cost = Self::glide_geo_cost(p, &trace, &key_pos, &entry.keys, prior - worst, &mut scratch);
                    let score = prior - cost;
                    if score <= worst || s.blocked_words.contains(entry.word.as_str()) {
                        continue;
                    }
                    let pos = top.partition_point(|&(sc, _)| sc >= score);
                    top.insert(pos, (score, entry));
                    top.truncate(max_results);
                }
            }
        }

        let mut ranked: Vec<String> = top.iter().map(|(_, e)| e.word.clone()).collect();
        if let Some(twin) = top.first().and_then(|&(_, best)| self.twin_of(best)) {
            if ranked.len() >= BAR_SLOTS && !ranked[..BAR_SLOTS].contains(&twin.word) {
                ranked.retain(|w| *w != twin.word);
                ranked.insert(BAR_SLOTS - 1, twin.word.clone());
                ranked.truncate(max_results);
            }
        }
        self.apply_personal_override(ranked, max_results)
    }

    /// Keeps the `limit` closest endpoint keys, in place. A ñ key and the n key share a bucket,
    /// so only the closer of the two stays and no bucket is scored twice.
    fn keep_nearest_buckets(keys: &mut Vec<(u8, f32)>, limit: usize) {
        keys.sort_unstable_by(|a, b| a.1.partial_cmp(&b.1).unwrap_or(Ordering::Equal));
        let mut kept = 0;
        for i in 0..keys.len() {
            let c = Self::slot_bucket_char(keys[i].0);
            if keys[..kept].iter().all(|k| Self::slot_bucket_char(k.0) != c) {
                keys[kept] = keys[i];
                kept += 1;
                if kept == limit {
                    break;
                }
            }
        }
        keys.truncate(kept);
    }
}
