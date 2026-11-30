use std::cmp::Ordering;
use std::collections::{HashMap, HashSet};
use std::sync::{OnceLock, RwLock};

#[derive(Clone, Copy, Debug)]
pub struct KeyPoint {
    pub ch: char,
    pub x: f32,
    pub y: f32,
}

#[derive(Clone, Debug)]
struct TrieNode {
    children: Vec<(char, usize)>,
    freq: u32,
    max_subtree_freq: u32,
}

impl TrieNode {
    fn new() -> Self {
        Self {
            children: Vec::new(),
            freq: 0,
            max_subtree_freq: 0,
        }
    }

    fn find_child(&self, ch: char) -> Option<usize> {
        self.children
            .binary_search_by_key(&ch, |&(c, _)| c)
            .ok()
            .map(|idx| self.children[idx].1)
    }

    fn get_or_insert_child(&mut self, ch: char, next_idx: usize) -> usize {
        match self.children.binary_search_by_key(&ch, |&(c, _)| c) {
            Ok(idx) => self.children[idx].1,
            Err(insert_pos) => {
                self.children.insert(insert_pos, (ch, next_idx));
                next_idx
            }
        }
    }
}

#[derive(Clone, Debug)]
struct BeamState {
    node_idx: usize,
    word: String,
    cost: f32,
    edits: u8,
}

pub struct PredictorEngine {
    nodes: Vec<TrieNode>,
    key_coords: HashMap<char, (f32, f32)>,
    personal_words: Vec<String>,
}

impl PredictorEngine {
    pub fn new() -> Self {
        let mut engine = Self {
            nodes: vec![TrieNode::new()],
            key_coords: HashMap::new(),
            personal_words: Vec::new(),
        };
        engine.install_default_qwerty_geometry();
        engine
    }

    pub fn clear_personal_words(&mut self) {
        self.personal_words.clear();
    }

    pub fn add_personal_word(&mut self, raw_word: &str) {
        let clean = raw_word.trim();
        if clean.is_empty() {
            return;
        }
        self.personal_words.retain(|w| !w.eq_ignore_ascii_case(clean));
        self.personal_words.push(clean.to_string());
        self.insert_word(clean, 50_000_000);
    }

    fn apply_personal_override(&self, candidates: Vec<String>, max_results: usize) -> Vec<String> {
        if self.personal_words.is_empty() {
            return candidates;
        }
        let mut out: Vec<String> = Vec::with_capacity(max_results);
        for cand in candidates {
            let exact_personal = self
                .personal_words
                .iter()
                .find(|pw| pw.eq_ignore_ascii_case(&cand))
                .cloned()
                .unwrap_or(cand);
            if !out.contains(&exact_personal) {
                out.push(exact_personal);
            }
        }
        out.truncate(max_results);
        out
    }

    /// Installs normalized [0.0, 1.0] QWERTY coordinates as baseline fallback
    /// until KeyboardView pushes exact measured key centers.
    fn install_default_qwerty_geometry(&mut self) {
        let rows = [
            ("qwertyuiop", 0.16f32, 0.05f32),
            ("asdfghjkl", 0.50f32, 0.10f32),
            ("zxcvbnm", 0.84f32, 0.20f32),
        ];
        for (chars, y, x_offset) in rows {
            for (i, ch) in chars.chars().enumerate() {
                let x = x_offset + (i as f32) * 0.10;
                self.key_coords.insert(ch, (x, y));
            }
        }
    }

    pub fn update_key_geometry(&mut self, chars: &str, xs: &[f32], ys: &[f32]) {
        let count = chars.chars().count().min(xs.len()).min(ys.len());
        if count == 0 {
            return;
        }
        self.key_coords.clear();
        for (idx, ch) in chars.chars().take(count).enumerate() {
            let lower = ch.to_lowercase().next().unwrap_or(ch);
            self.key_coords.insert(lower, (xs[idx], ys[idx]));
        }
    }

    /// Loads TSV/space-separated dictionary lines: `word\tfrequency`
    pub fn load_dictionary(&mut self, raw_text: &str) {
        self.clear_dictionary();
        self.merge_dictionary(raw_text);
    }

    pub fn clear_dictionary(&mut self) {
        self.nodes.clear();
        self.nodes.push(TrieNode::new());
    }

    /// Merges lines formatted as `word freq`, `word\tfreq`, `word,freq`, or plain `word`.
    pub fn merge_dictionary(&mut self, raw_text: &str) {
        if self.nodes.is_empty() {
            self.nodes.push(TrieNode::new());
        }
        let mut rank_fallback: u32 = 50_000;

        for line in raw_text.lines() {
            let trimmed = line.trim();
            if trimmed.is_empty() || trimmed.starts_with('#') {
                continue;
            }
            let mut parts = trimmed.split(|c: char| c.is_whitespace() || c == ',' || c == ';');
            let word = match parts.next() {
                Some(w) if !w.is_empty() => w,
                _ => continue,
            };

            let parsed_freq: u32 = match parts.next().and_then(|f| f.parse::<u64>().ok()) {
                Some(raw_val) => {
                    if raw_val > 10_000_000 {
                        (10_000_000 + (raw_val / 1_000).min(u32::MAX as u64 - 10_000_000)) as u32
                    } else {
                        raw_val.max(1) as u32
                    }
                }
                None => {
                    let f = rank_fallback;
                    rank_fallback = rank_fallback.saturating_sub(1).max(10);
                    f
                }
            };

            self.insert_word(word, parsed_freq);
        }
    }

    pub fn insert_word(&mut self, raw_word: &str, freq: u32) {
        let word: String = raw_word
            .trim()
            .chars()
            .flat_map(|c| c.to_lowercase())
            .collect();
        if word.is_empty() {
            return;
        }

        let mut curr = 0usize;
        if freq > self.nodes[curr].max_subtree_freq {
            self.nodes[curr].max_subtree_freq = freq;
        }

        for ch in word.chars() {
            let next_candidate = self.nodes.len();
            let child_idx = self.nodes[curr].get_or_insert_child(ch, next_candidate);
            if child_idx == next_candidate {
                self.nodes.push(TrieNode::new());
            }
            curr = child_idx;
            if freq > self.nodes[curr].max_subtree_freq {
                self.nodes[curr].max_subtree_freq = freq;
            }
        }

        self.nodes[curr].freq = self.nodes[curr].freq.saturating_add(freq);
        if self.nodes[curr].freq > self.nodes[curr].max_subtree_freq {
            self.nodes[curr].max_subtree_freq = self.nodes[curr].freq;
        }
    }

    /// Elliptical distance measured in "key units" (1.0 ≈ distance between adjacent keys).
    /// Accounts for QWERTY keys being wider/shorter in normalized [0, 1] x [0, 1] coordinates.
    #[inline]
    fn key_dist(ax: f32, ay: f32, bx: f32, by: f32) -> f32 {
        let kx = (ax - bx) / 0.105;
        let ky = (ay - by) / 0.215;
        (kx * kx + ky * ky).sqrt()
    }

    #[inline]
    fn raw_dist(ax: f32, ay: f32, bx: f32, by: f32) -> f32 {
        let dx = ax - bx;
        let dy = ay - by;
        (dx * dx + dy * dy).sqrt()
    }

    /// Smooths jitter, deduplicates micro-steps, and resamples the swipe polyline
    /// into uniform spatial steps (~0.28 key units per step).
    fn preprocess_glide_path(raw_xs: &[f32], raw_ys: &[f32]) -> Vec<(f32, f32)> {
        let count = raw_xs.len().min(raw_ys.len());
        if count < 2 {
            return Vec::new();
        }

        let mut filtered: Vec<(f32, f32)> = Vec::with_capacity(count);
        filtered.push((raw_xs[0].clamp(0.0, 1.0), raw_ys[0].clamp(0.0, 1.0)));

        for i in 1..count {
            let pt = (raw_xs[i].clamp(0.0, 1.0), raw_ys[i].clamp(0.0, 1.0));
            let prev = *filtered.last().unwrap();
            if Self::key_dist(prev.0, prev.1, pt.0, pt.1) >= 0.08 {
                filtered.push(pt);
            }
        }

        if filtered.len() < 2 {
            return filtered;
        }

        // Light 3-point weighted smoothing on interior vertices to suppress touch jitter
        // while preserving sharp corners and exact endpoints.
        let mut smoothed = filtered.clone();
        if filtered.len() >= 4 {
            for i in 1..filtered.len() - 1 {
                smoothed[i] = (
                    0.2 * filtered[i - 1].0 + 0.6 * filtered[i].0 + 0.2 * filtered[i + 1].0,
                    0.2 * filtered[i - 1].1 + 0.6 * filtered[i].1 + 0.2 * filtered[i + 1].1,
                );
            }
        }

        let mut cum_len = vec![0.0f32; smoothed.len()];
        for i in 1..smoothed.len() {
            let d = Self::key_dist(
                smoothed[i - 1].0,
                smoothed[i - 1].1,
                smoothed[i].0,
                smoothed[i].1,
            );
            cum_len[i] = cum_len[i - 1] + d;
        }

        let total_len = *cum_len.last().unwrap_or(&0.0);
        if total_len < 0.25 {
            return vec![smoothed[0]];
        }

        let target_samples = ((total_len / 0.30).round() as usize).clamp(6, 44);
        let mut resampled = Vec::with_capacity(target_samples);
        resampled.push(smoothed[0]);

        let mut seg_idx = 1usize;
        for s in 1..target_samples - 1 {
            let target_d = total_len * (s as f32) / ((target_samples - 1) as f32);
            while seg_idx + 1 < cum_len.len() && cum_len[seg_idx] < target_d {
                seg_idx += 1;
            }
            let d0 = cum_len[seg_idx - 1];
            let d1 = cum_len[seg_idx];
            let span = (d1 - d0).max(1e-5);
            let t = ((target_d - d0) / span).clamp(0.0, 1.0);
            let p0 = smoothed[seg_idx - 1];
            let p1 = smoothed[seg_idx];
            resampled.push((p0.0 + (p1.0 - p0.0) * t, p0.1 + (p1.1 - p0.1) * t));
        }

        resampled.push(*smoothed.last().unwrap());
        resampled
    }

    /// Computes multi-scale corner salience [0.0, 1.0] for each resampled vertex.
    /// High salience marks intentional turns/inflections where the user pivoted on a target letter.
    fn compute_corner_weights(pts: &[(f32, f32)]) -> Vec<f32> {
        let n = pts.len();
        let mut weights = vec![0.0f32; n];
        if n < 2 {
            return weights;
        }
        weights[0] = 1.0;
        weights[n - 1] = 1.0;
        if n < 3 {
            return weights;
        }

        for i in 1..n - 1 {
            // Evaluate turn angle at 1-step and 2-step windows in key-unit space
            let mut max_turn = 0.0f32;
            for span in [1usize, 2usize] {
                if i >= span && i + span < n {
                    let v1x = (pts[i].0 - pts[i - span].0) / 0.105;
                    let v1y = (pts[i].1 - pts[i - span].1) / 0.215;
                    let v2x = (pts[i + span].0 - pts[i].0) / 0.105;
                    let v2y = (pts[i + span].1 - pts[i].1) / 0.215;
                    let l1 = (v1x * v1x + v1y * v1y).sqrt();
                    let l2 = (v2x * v2x + v2y * v2y).sqrt();
                    if l1 > 1e-4 && l2 > 1e-4 {
                        let cos_theta = ((v1x * v2x + v1y * v2y) / (l1 * l2)).clamp(-1.0, 1.0);
                        // Maps 0 deg -> 0.0, 35 deg -> ~0.25, 90 deg -> 0.65, 180 deg -> 1.0
                        let turn = ((1.0 - cos_theta) * 0.55).clamp(0.0, 1.0);
                        if turn > max_turn {
                            max_turn = turn;
                        }
                    }
                }
            }
            if max_turn >= 0.16 {
                weights[i] = max_turn;
            }
        }
        weights
    }

    fn lookup_freq(&self, word: &str) -> u32 {
        let mut curr = 0usize;
        for ch in word.chars().flat_map(|c| c.to_lowercase()) {
            match self.nodes[curr].find_child(ch) {
                Some(next) => curr = next,
                None => return 0,
            }
        }
        self.nodes[curr].freq
    }

    /// Shark2-style Spatial-Temporal + Shape/Corner DTW scorer for a candidate word.
    fn score_glide_candidate(
        &self,
        word: &str,
        pts: &[(f32, f32)],
        corner_weights: &[f32],
        total_path_key_len: f32,
        is_personal: bool,
    ) -> Option<f32> {
        let mut key_seq: Vec<(f32, f32)> = Vec::with_capacity(word.len());
        for ch in word.chars() {
            let base = Self::base_char(ch);
            if let Some(&pos) = self.key_coords.get(&base) {
                key_seq.push(pos);
            }
        }

        let m = key_seq.len();
        let t_len = pts.len();
        if m < 2 || t_len < 2 {
            return None;
        }

        // 1. Strict Start & End Anchor checks (in key units)
        let start_err = Self::key_dist(pts[0].0, pts[0].1, key_seq[0].0, key_seq[0].1);
        let end_err = Self::key_dist(
            pts[t_len - 1].0,
            pts[t_len - 1].1,
            key_seq[m - 1].0,
            key_seq[m - 1].1,
        );

        let max_anchor_err = if is_personal { 2.15 } else { 1.75 };
        if start_err > max_anchor_err || end_err > max_anchor_err {
            return None;
        }

        // 2. Monotonic DTW alignment of trajectory samples (0..t_len) onto word keys (0..m)
        // dp[t][j] = minimum accumulated weighted spatial + directional cost
        let inf = 1e9f32;
        let mut dp = vec![vec![inf; m]; t_len];
        dp[0][0] = start_err * start_err * 2.2;

        for t in 1..t_len {
            let pt = pts[t];
            let prev_pt = pts[t - 1];
            let svx = (pt.0 - prev_pt.0) / 0.105;
            let svy = (pt.1 - prev_pt.1) / 0.215;
            let slen = (svx * svx + svy * svy).sqrt().max(1e-5);
            let c_weight = corner_weights[t];

            for j in 0..m {
                let kpos = key_seq[j];
                let d = Self::key_dist(pt.0, pt.1, kpos.0, kpos.1);

                // Stay on same key j (dwelling / passing through)
                let stay_prev = dp[t - 1][j];
                if stay_prev < inf {
                    // Dwelling far from key j incurs quadratic penalty
                    let dwell_cost = d * d * 0.42;
                    let cand = stay_prev + dwell_cost;
                    if cand < dp[t][j] {
                        dp[t][j] = cand;
                    }
                }

                // Advance from previous key j - 1 to key j
                if j > 0 && dp[t - 1][j - 1] < inf {
                    let prev_k = key_seq[j - 1];
                    let is_double = (kpos.0 - prev_k.0).abs() < 1e-4 && (kpos.1 - prev_k.1).abs() < 1e-4;

                    let dir_penalty = if !is_double {
                        let kvx = (kpos.0 - prev_k.0) / 0.105;
                        let kvy = (kpos.1 - prev_k.1) / 0.215;
                        let klen = (kvx * kvx + kvy * kvy).sqrt().max(1e-5);
                        let cos_sim = ((svx * kvx + svy * kvy) / (slen * klen)).clamp(-1.0, 1.0);
                        (1.0 - cos_sim) * 0.45
                    } else {
                        // Double letter (e.g. "ll", "tt"): slightly cheaper on turns/dwells
                        if c_weight > 0.18 { 0.12 } else { 0.32 }
                    };

                    // Landing on a corner reduces transition cost; missing key center increases it
                    let corner_discount = if c_weight > 0.20 && d < 1.15 {
                        -0.25 * c_weight
                    } else {
                        0.0
                    };

                    let step_cost = (d * d * 1.15 + dir_penalty + corner_discount).max(0.02);
                    let cand = dp[t - 1][j - 1] + step_cost;
                    if cand < dp[t][j] {
                        dp[t][j] = cand;
                    }
                }

                // Allow skipping 1 internal key in rapid slurred glides (for words >= 5 chars)
                if j >= 2 && m >= 5 && dp[t - 1][j - 2] < inf {
                    let skip_cost = d * d * 1.35 + 1.45;
                    let cand = dp[t - 1][j - 2] + skip_cost;
                    if cand < dp[t][j] {
                        dp[t][j] = cand;
                    }
                }
            }
        }

        let align_cost = dp[t_len - 1][m - 1];
        if align_cost >= inf * 0.5 {
            return None;
        }

        // 3. Corner Coverage Check (Shark2 inflection principle):
        // Every sharp turn in the user's trajectory should pass near at least one key of the word.
        let mut missed_corner_penalty = 0.0f32;
        for t in 1..t_len - 1 {
            let cw = corner_weights[t];
            if cw >= 0.24 {
                let pt = pts[t];
                let min_k_dist = key_seq
                    .iter()
                    .map(|&(kx, ky)| Self::key_dist(pt.0, pt.1, kx, ky))
                    .fold(f32::INFINITY, f32::min);
                if min_k_dist > 1.05 {
                    missed_corner_penalty += (min_k_dist - 1.05) * cw * 3.4;
                }
            }
        }

        // 4. Ideal Word Polyline Length vs. Actual Swipe Length consistency
        let mut ideal_len = 0.0f32;
        for j in 1..m {
            ideal_len += Self::key_dist(
                key_seq[j - 1].0,
                key_seq[j - 1].1,
                key_seq[j].0,
                key_seq[j].1,
            );
        }
        let len_diff = (total_path_key_len - ideal_len).abs();
        let len_penalty = (len_diff - 1.2).max(0.0) * 0.35;

        // 5. Normalize alignment cost by trajectory length + combine with language prior
        let norm_align = align_cost / (t_len as f32).max(4.0);
        let end_anchor_cost = (start_err * start_err + end_err * end_err) * 1.45;

        let freq = self.lookup_freq(word).max(1);
        let freq_prior = (freq as f32 + 1.0).ln() * 0.42;
        let personal_bonus = if is_personal { 4.2 } else { 0.0 };

        let total_score =
            freq_prior + personal_bonus - (norm_align * 2.1 + end_anchor_cost + missed_corner_penalty + len_penalty);

        Some(total_score)
    }

    /// Two-stage Shark2-inspired glide decoder:
    /// Stage 1: Spatial-temporal Trie beam search in key-unit coordinates.
    /// Stage 2: Elastic DTW + Corner-Coverage + Shape rescoring (including all Personal Dictionary words).
    pub fn decode_glide(
        &self,
        raw_xs: &[f32],
        raw_ys: &[f32],
        max_results: usize,
    ) -> Vec<String> {
        if max_results == 0 || self.key_coords.is_empty() {
            return Vec::new();
        }

        let pts = Self::preprocess_glide_path(raw_xs, raw_ys);
        if pts.len() < 2 {
            return Vec::new();
        }

        let corner_weights = Self::compute_corner_weights(&pts);
        let mut total_path_key_len = 0.0f32;
        for i in 1..pts.len() {
            total_path_key_len += Self::key_dist(pts[i - 1].0, pts[i - 1].1, pts[i].0, pts[i].1);
        }

        let start_pt = pts[0];
        let end_pt = *pts.last().unwrap();

        let mut candidate_set: HashSet<String> = HashSet::new();

        // Always include Personal Dictionary words in Stage 2 DTW evaluation
        for pw in &self.personal_words {
            let lower: String = pw.chars().flat_map(|c| c.to_lowercase()).collect();
            if lower.chars().count() >= 2 {
                candidate_set.insert(lower);
            }
        }

        // Stage 1: Trie Beam Search to harvest top ~90 dictionary candidates
        if self.nodes.len() > 1 {
            #[derive(Clone)]
            struct GlideBeam {
                node_idx: usize,
                word: String,
                last_key_pos: (f32, f32),
                cost: f32,
            }

            let mut beam: Vec<GlideBeam> = Vec::new();
            for &(edge_ch, child_idx) in &self.nodes[0].children {
                let base = Self::base_char(edge_ch);
                if let Some(&kpos) = self.key_coords.get(&base) {
                    let d0 = Self::key_dist(start_pt.0, start_pt.1, kpos.0, kpos.1);
                    if d0 <= 1.85 {
                        let mut w = String::new();
                        w.push(edge_ch);
                        beam.push(GlideBeam {
                            node_idx: child_idx,
                            word: w,
                            last_key_pos: kpos,
                            cost: d0 * d0 * 1.4,
                        });
                    }
                }
            }

            let beam_width = 96usize;

            for step in 1..pts.len() {
                if beam.is_empty() {
                    break;
                }
                let pt = pts[step];
                let prev_pt = pts[step - 1];
                let move_vx = (pt.0 - prev_pt.0) / 0.105;
                let move_vy = (pt.1 - prev_pt.1) / 0.215;
                let move_len = (move_vx * move_vx + move_vy * move_vy).sqrt().max(1e-5);
                let cw = corner_weights[step];

                let mut next_beam: Vec<GlideBeam> = Vec::with_capacity(beam.len() * 4);

                for state in &beam {
                    let dwell_d = Self::key_dist(pt.0, pt.1, state.last_key_pos.0, state.last_key_pos.1);
                    if dwell_d <= 2.2 {
                        next_beam.push(GlideBeam {
                            node_idx: state.node_idx,
                            word: state.word.clone(),
                            last_key_pos: state.last_key_pos,
                            cost: state.cost + dwell_d * 0.28,
                        });
                    }

                    let node = &self.nodes[state.node_idx];
                    for &(edge_ch, child_idx) in &node.children {
                        let base = Self::base_char(edge_ch);
                        let kpos = match self.key_coords.get(&base) {
                            Some(&p) => p,
                            None => continue,
                        };

                        let d = Self::key_dist(pt.0, pt.1, kpos.0, kpos.1);
                        if d > 2.15 {
                            continue;
                        }

                        let is_repeat = (kpos.0 - state.last_key_pos.0).abs() < 1e-4
                            && (kpos.1 - state.last_key_pos.1).abs() < 1e-4;

                        let dir_cost = if !is_repeat {
                            let kvx = (kpos.0 - state.last_key_pos.0) / 0.105;
                            let kvy = (kpos.1 - state.last_key_pos.1) / 0.215;
                            let klen = (kvx * kvx + kvy * kvy).sqrt().max(1e-5);
                            let cos_sim = ((move_vx * kvx + move_vy * kvy) / (move_len * klen)).clamp(-1.0, 1.0);
                            (1.0 - cos_sim) * 0.35
                        } else {
                            if cw >= 0.20 { 0.22 } else { 0.42 }
                        };

                        let corner_bonus = if cw >= 0.22 && d < 1.1 { -0.22 * cw } else { 0.0 };
                        let step_cost = (d * 1.15 + dir_cost + corner_bonus).max(0.02);

                        let mut next_word = state.word.clone();
                        next_word.push(edge_ch);

                        next_beam.push(GlideBeam {
                            node_idx: child_idx,
                            word: next_word,
                            last_key_pos: kpos,
                            cost: state.cost + step_cost,
                        });
                    }
                }

                if next_beam.is_empty() {
                    break;
                }

                next_beam.sort_by(|a, b| {
                    a.node_idx
                        .cmp(&b.node_idx)
                        .then_with(|| a.cost.partial_cmp(&b.cost).unwrap_or(Ordering::Equal))
                });
                next_beam.dedup_by_key(|s| s.node_idx);

                next_beam.sort_by(|a, b| {
                    let sa = a.cost - (self.nodes[a.node_idx].max_subtree_freq as f32 + 1.0).ln() * 0.24;
                    let sb = b.cost - (self.nodes[b.node_idx].max_subtree_freq as f32 + 1.0).ln() * 0.24;
                    sa.partial_cmp(&sb).unwrap_or(Ordering::Equal)
                });

                if next_beam.len() > beam_width {
                    next_beam.truncate(beam_width);
                }
                beam = next_beam;
            }

            for state in beam {
                let node = &self.nodes[state.node_idx];
                if node.freq == 0 || state.word.chars().count() < 2 {
                    continue;
                }
                let end_d = Self::key_dist(end_pt.0, end_pt.1, state.last_key_pos.0, state.last_key_pos.1);
                if end_d <= 2.0 {
                    candidate_set.insert(state.word);
                }
            }
        }

        // Stage 2: Exact DTW Shape + Location + Corner Rescoring
        let mut rescored: Vec<(String, f32)> = Vec::with_capacity(candidate_set.len());
        for cand in candidate_set {
            let is_personal = self
                .personal_words
                .iter()
                .any(|pw| pw.eq_ignore_ascii_case(&cand));
            if let Some(score) =
                self.score_glide_candidate(&cand, &pts, &corner_weights, total_path_key_len, is_personal)
            {
                rescored.push((cand, score));
            }
        }

        rescored.sort_by(|a, b| b.1.partial_cmp(&a.1).unwrap_or(Ordering::Equal));
        let raw_ranked: Vec<String> = rescored
            .into_iter()
            .take(max_results)
            .map(|(w, _)| w)
            .collect();

        self.apply_personal_override(raw_ranked, max_results)
    }

    fn base_char(ch: char) -> char {
        match ch.to_lowercase().next().unwrap_or(ch) {
            'à' | 'á' | 'â' | 'ä' => 'a',
            'è' | 'é' | 'ê' | 'ë' => 'e',
            'ì' | 'í' | 'î' | 'ï' => 'i',
            'ò' | 'ó' | 'ô' | 'ö' => 'o',
            'ù' | 'ú' | 'û' | 'ü' => 'u',
            'ç' => 'c',
            'ñ' => 'n',
            'ß' => 's',
            other => other,
        }
    }

    /// Computes normalized Euclidean spatial cost between a tap point and a target key.
    fn spatial_cost(&self, tap: Option<(f32, f32)>, typed_ch: char, target_ch: char) -> f32 {
        let base_target = Self::base_char(target_ch);
        let base_typed = Self::base_char(typed_ch);

        if base_typed == base_target {
            return 0.0;
        }

        if let (Some((tx, ty)), Some(&(kx, ky))) = (tap, self.key_coords.get(&base_target)) {
            let dist = Self::raw_dist(tx, ty, kx, ky);
            if dist <= 0.19 {
                return dist * 5.2;
            }
            return 1.35 + dist * 4.0;
        }

        if let (Some(&(ax, ay)), Some(&(bx, by))) = (
            self.key_coords.get(&base_typed),
            self.key_coords.get(&base_target),
        ) {
            let dist = Self::raw_dist(ax, ay, bx, by);
            if dist <= 0.19 {
                return dist * 5.5;
            }
            return 1.40 + dist * 4.0;
        }

        1.85
    }

    /// Returns ranked predictions combining geometric key proximity and dictionary frequency.
    pub fn predict(
        &self,
        typed_word: &str,
        tap_xs: &[f32],
        tap_ys: &[f32],
        max_results: usize,
    ) -> Vec<String> {
        if max_results == 0 || self.nodes.len() <= 1 {
            return Vec::new();
        }

        let input_chars: Vec<char> = typed_word.chars().collect();
        if input_chars.is_empty() {
            return Vec::new();
        }

        let max_edits: u8 = match input_chars.len() {
            1..=2 => 0,
            3..=5 => 1,
            _ => 2,
        };
        let beam_width = 48usize;

        let mut beam = vec![BeamState {
            node_idx: 0,
            word: String::new(),
            cost: 0.0,
            edits: 0,
        }];

        for (step, &typed_ch) in input_chars.iter().enumerate() {
            let tap = if step < tap_xs.len() && step < tap_ys.len() && tap_xs[step] >= 0.0 {
                Some((tap_xs[step], tap_ys[step]))
            } else {
                None
            };

            let mut next_beam: Vec<BeamState> = Vec::with_capacity(beam.len() * 4);

            for state in &beam {
                let node = &self.nodes[state.node_idx];

                for &(edge_ch, child_idx) in &node.children {
                    let is_same = Self::base_char(typed_ch) == Self::base_char(edge_ch);
                    let next_edits = if is_same {
                        state.edits
                    } else {
                        state.edits.saturating_add(1)
                    };
                    if next_edits > max_edits {
                        continue;
                    }

                    let sub_cost = self.spatial_cost(tap, typed_ch, edge_ch);
                    let pos_weight = if step == 0 && !is_same { 1.35 } else { 1.0 };
                    let mut next_word = state.word.clone();
                    next_word.push(edge_ch);

                    next_beam.push(BeamState {
                        node_idx: child_idx,
                        word: next_word,
                        cost: state.cost + sub_cost * pos_weight,
                        edits: next_edits,
                    });
                }

                if state.edits < max_edits && step > 0 {
                    next_beam.push(BeamState {
                        node_idx: state.node_idx,
                        word: state.word.clone(),
                        cost: state.cost + 1.25,
                        edits: state.edits + 1,
                    });
                }

                if state.edits < max_edits && step > 0 {
                    for &(edge_ch, child_idx) in &node.children {
                        if let Some(grandchild_idx) = self.nodes[child_idx].find_child(typed_ch) {
                            let mut next_word = state.word.clone();
                            next_word.push(edge_ch);
                            next_word.push(typed_ch);
                            next_beam.push(BeamState {
                                node_idx: grandchild_idx,
                                word: next_word,
                                cost: state.cost + 1.30,
                                edits: state.edits + 1,
                            });
                        }
                    }
                }
            }

            if next_beam.is_empty() {
                break;
            }

            next_beam.sort_by(|a, b| {
                a.node_idx
                    .cmp(&b.node_idx)
                    .then_with(|| a.cost.partial_cmp(&b.cost).unwrap_or(Ordering::Equal))
            });
            next_beam.dedup_by_key(|s| s.node_idx);

            next_beam.sort_by(|a, b| {
                let score_a = a.cost - (self.nodes[a.node_idx].max_subtree_freq as f32 + 1.0).ln() * 0.22;
                let score_b = b.cost - (self.nodes[b.node_idx].max_subtree_freq as f32 + 1.0).ln() * 0.22;
                score_a.partial_cmp(&score_b).unwrap_or(Ordering::Equal)
            });
            if next_beam.len() > beam_width {
                next_beam.truncate(beam_width);
            }
            beam = next_beam;
        }

        let mut scored_candidates: HashMap<String, f32> = HashMap::new();
        for state in &beam {
            self.collect_completions(
                state.node_idx,
                &state.word,
                state.cost,
                0,
                3,
                &mut scored_candidates,
            );
        }

        let preserve_title_case = input_chars
            .first()
            .map(|c| c.is_uppercase())
            .unwrap_or(false);
        let preserve_all_caps = input_chars.len() > 1
            && input_chars.iter().all(|c| !c.is_alphabetic() || c.is_uppercase());

        let mut ranked: Vec<(String, f32)> = scored_candidates
            .into_iter()
            .map(|(w, score)| {
                let cased = if preserve_all_caps {
                    w.to_uppercase()
                } else if preserve_title_case {
                    let mut chars = w.chars();
                    match chars.next() {
                        Some(first) => first.to_uppercase().collect::<String>() + chars.as_str(),
                        None => w,
                    }
                } else {
                    w
                };
                (cased, score)
            })
            .collect();

        ranked.sort_by(|a, b| b.1.partial_cmp(&a.1).unwrap_or(Ordering::Equal));
        let raw_ranked: Vec<String> = ranked.into_iter().take(max_results).map(|(w, _)| w).collect();
        self.apply_personal_override(raw_ranked, max_results)
    }

    fn collect_completions(
        &self,
        node_idx: usize,
        prefix: &str,
        accumulated_cost: f32,
        depth: usize,
        max_extra_chars: usize,
        out: &mut HashMap<String, f32>,
    ) {
        let node = &self.nodes[node_idx];
        if node.freq > 0 {
            let freq_bonus = (node.freq as f32 + 1.0).ln() * 0.65;
            let completion_penalty = (depth as f32) * 0.38;
            let total_score = freq_bonus - accumulated_cost * 1.45 - completion_penalty;
            out.entry(prefix.to_string())
                .and_modify(|existing| {
                    if total_score > *existing {
                        *existing = total_score;
                    }
                })
                .or_insert(total_score);
        }

        if depth >= max_extra_chars {
            return;
        }

        let mut branches: Vec<(char, usize, u32)> = node
            .children
            .iter()
            .map(|&(c, idx)| (c, idx, self.nodes[idx].max_subtree_freq))
            .collect();
        branches.sort_by(|a, b| b.2.cmp(&a.2));

        for (ch, child_idx, _) in branches.into_iter().take(3) {
            let mut next_prefix = prefix.to_string();
            next_prefix.push(ch);
            self.collect_completions(
                child_idx,
                &next_prefix,
                accumulated_cost,
                depth + 1,
                max_extra_chars,
                out,
            );
        }
    }
}

static PREDICTOR: OnceLock<RwLock<PredictorEngine>> = OnceLock::new();

pub fn global_predictor() -> &'static RwLock<PredictorEngine> {
    PREDICTOR.get_or_init(|| RwLock::new(PredictorEngine::new()))
}