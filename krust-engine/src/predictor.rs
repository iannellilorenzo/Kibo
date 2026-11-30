use std::cmp::Ordering;
use std::collections::HashMap;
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
                    // Normalize large corpus counts (e.g. 10^10) safely into u32 range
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

    #[inline]
        fn dist(ax: f32, ay: f32, bx: f32, by: f32) -> f32 {
            let dx = ax - bx;
            let dy = ay - by;
            (dx * dx + dy * dy).sqrt()
        }

        /// Deduplicates dense samples and resamples the swipe polyline into uniform spatial steps.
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
                if Self::dist(prev.0, prev.1, pt.0, pt.1) >= 0.008 {
                    filtered.push(pt);
                }
            }

            if filtered.len() < 2 {
                return filtered;
            }

            let mut cum_len = vec![0.0f32; filtered.len()];
            for i in 1..filtered.len() {
                let d = Self::dist(
                    filtered[i - 1].0,
                    filtered[i - 1].1,
                    filtered[i].0,
                    filtered[i].1,
                );
                cum_len[i] = cum_len[i - 1] + d;
            }

            let total_len = *cum_len.last().unwrap_or(&0.0);
            if total_len < 0.02 {
                return vec![filtered[0]];
            }

            let target_samples = ((total_len / 0.032).round() as usize).clamp(6, 36);
            let mut resampled = Vec::with_capacity(target_samples);
            resampled.push(filtered[0]);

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
                let p0 = filtered[seg_idx - 1];
                let p1 = filtered[seg_idx];
                resampled.push((p0.0 + (p1.0 - p0.0) * t, p0.1 + (p1.1 - p0.1) * t));
            }

            resampled.push(*filtered.last().unwrap());
            resampled
        }

        /// Marks trajectory vertices where the finger changes direction sharply (> ~35 deg).
        fn detect_corners(pts: &[(f32, f32)]) -> Vec<bool> {
            let n = pts.len();
            let mut corners = vec![false; n];
            if n < 3 {
                return corners;
            }
            corners[0] = true;
            corners[n - 1] = true;

            for i in 1..n - 1 {
                let v1x = pts[i].0 - pts[i - 1].0;
                let v1y = pts[i].1 - pts[i - 1].1;
                let v2x = pts[i + 1].0 - pts[i].0;
                let v2y = pts[i + 1].1 - pts[i].1;
                let len1 = (v1x * v1x + v1y * v1y).sqrt();
                let len2 = (v2x * v2x + v2y * v2y).sqrt();
                if len1 > 1e-4 && len2 > 1e-4 {
                    let cos_theta = ((v1x * v2x + v1y * v2y) / (len1 * len2)).clamp(-1.0, 1.0);
                    if cos_theta < 0.82 {
                        corners[i] = true;
                    }
                }
            }
            corners
        }

        /// Decodes a continuous finger swipe trajectory against the Trie using spatial-temporal beam search.
        pub fn decode_glide(
            &self,
            raw_xs: &[f32],
            raw_ys: &[f32],
            max_results: usize,
        ) -> Vec<String> {
            if max_results == 0 || self.nodes.len() <= 1 || self.key_coords.is_empty() {
                return Vec::new();
            }

            let pts = Self::preprocess_glide_path(raw_xs, raw_ys);
            if pts.len() < 2 {
                return Vec::new();
            }

            let corners = Self::detect_corners(&pts);
            let start_pt = pts[0];
            let end_pt = *pts.last().unwrap();

            #[derive(Clone)]
            struct GlideBeam {
                node_idx: usize,
                word: String,
                last_key_pos: (f32, f32),
                cost: f32,
            }

            // Seed beam only from Trie root letters physically near the touch-down point
            let mut beam: Vec<GlideBeam> = Vec::new();
            for &(edge_ch, child_idx) in &self.nodes[0].children {
                let base = Self::base_char(edge_ch);
                if let Some(&kpos) = self.key_coords.get(&base) {
                    let d0 = Self::dist(start_pt.0, start_pt.1, kpos.0, kpos.1);
                    if d0 <= 0.22 {
                        let mut w = String::new();
                        w.push(edge_ch);
                        beam.push(GlideBeam {
                            node_idx: child_idx,
                            word: w,
                            last_key_pos: kpos,
                            cost: d0 * 6.5,
                        });
                    }
                }
            }

            if beam.is_empty() {
                return Vec::new();
            }

            let beam_width = 72usize;

            for step in 1..pts.len() {
                let pt = pts[step];
                let prev_pt = pts[step - 1];
                let move_vx = pt.0 - prev_pt.0;
                let move_vy = pt.1 - prev_pt.1;
                let move_len = (move_vx * move_vx + move_vy * move_vy).sqrt().max(1e-5);
                let is_corner = corners[step];

                let mut next_beam: Vec<GlideBeam> = Vec::with_capacity(beam.len() * 4);

                for state in &beam {
                    // 1. Stay on current key while finger passes through or dwells
                    let dwell_d = Self::dist(pt.0, pt.1, state.last_key_pos.0, state.last_key_pos.1);
                    if dwell_d <= 0.25 {
                        next_beam.push(GlideBeam {
                            node_idx: state.node_idx,
                            word: state.word.clone(),
                            last_key_pos: state.last_key_pos,
                            cost: state.cost + dwell_d * 0.42,
                        });
                    }

                    // 2. Advance to a child letter in the Trie near the current trajectory sample
                    let node = &self.nodes[state.node_idx];
                    for &(edge_ch, child_idx) in &node.children {
                        let base = Self::base_char(edge_ch);
                        let kpos = match self.key_coords.get(&base) {
                            Some(&p) => p,
                            None => continue,
                        };

                        let d = Self::dist(pt.0, pt.1, kpos.0, kpos.1);
                        if d > 0.25 {
                            continue;
                        }

                        // Double-letter transition (e.g. "ll", "tt", "ss") is favored on corners/dwells
                        let is_repeat = (kpos.0 - state.last_key_pos.0).abs() < 1e-4
                            && (kpos.1 - state.last_key_pos.1).abs() < 1e-4;
                        if is_repeat && !is_corner && step + 1 < pts.len() {
                            continue;
                        }

                        let dir_bonus = if !is_repeat {
                            let kvx = kpos.0 - state.last_key_pos.0;
                            let kvy = kpos.1 - state.last_key_pos.1;
                            let klen = (kvx * kvx + kvy * kvy).sqrt().max(1e-5);
                            let cos_sim = (move_vx * kvx + move_vy * kvy) / (move_len * klen);
                            (1.0 - cos_sim) * 0.18
                        } else {
                            0.28
                        };

                        let corner_bonus = if is_corner { -0.10 } else { 0.0 };
                        let step_cost = (d * 4.8 + dir_bonus + corner_bonus).max(0.02);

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
                    let sa = a.cost - (self.nodes[a.node_idx].max_subtree_freq as f32 + 1.0).ln() * 0.25;
                    let sb = b.cost - (self.nodes[b.node_idx].max_subtree_freq as f32 + 1.0).ln() * 0.25;
                    sa.partial_cmp(&sb).unwrap_or(Ordering::Equal)
                });

                if next_beam.len() > beam_width {
                    next_beam.truncate(beam_width);
                }
                beam = next_beam;
            }

            let mut scored: HashMap<String, f32> = HashMap::new();
            for state in beam {
                let node = &self.nodes[state.node_idx];
                if node.freq == 0 {
                    continue;
                }
                let char_count = state.word.chars().count();
                if char_count < 2 {
                    continue;
                }

                let end_dist = Self::dist(end_pt.0, end_pt.1, state.last_key_pos.0, state.last_key_pos.1);
                if end_dist > 0.24 {
                    continue;
                }

                let freq_bonus = (node.freq as f32 + 1.0).ln() * 0.72;
                let total_cost = state.cost + end_dist * 6.5;
                let final_score = freq_bonus - total_cost * 1.35;

                scored
                    .entry(state.word)
                    .and_modify(|prev| {
                        if final_score > *prev {
                            *prev = final_score;
                        }
                    })
                    .or_insert(final_score);
            }

            let mut ranked: Vec<(String, f32)> = scored.into_iter().collect();
            ranked.sort_by(|a, b| b.1.partial_cmp(&a.1).unwrap_or(Ordering::Equal));
            let raw_ranked: Vec<String> = ranked.into_iter().take(max_results).map(|(w, _)| w).collect();
            self.apply_personal_override(raw_ranked, max_results)
        }

    fn base_char(ch: char) -> char {
        match ch.to_lowercase().next().unwrap_or(ch) {
            'à' | 'á' | 'â' | 'ä' => 'a',
            'è' | 'é' | 'ê' | 'ë' => 'e',
            'ì' | 'í' | 'î' | 'ï' => 'i',
            'ò' | 'ó' | 'ô' | 'ö' => 'o',
            'ù' | 'ú' | 'û' | 'ü' => 'u',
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
            let dx = tx - kx;
            let dy = ty - ky;
            let dist = (dx * dx + dy * dy).sqrt();
            // Adjacent QWERTY keys are ~0.10-0.16 apart in normalized coordinates
            if dist <= 0.19 {
                return dist * 5.2;
            }
            return 1.35 + dist * 4.0;
        }

        if let (Some(&(ax, ay)), Some(&(bx, by))) = (
            self.key_coords.get(&base_typed),
            self.key_coords.get(&base_target),
        ) {
            let dx = ax - bx;
            let dy = ay - by;
            let dist = (dx * dx + dy * dy).sqrt();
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

                // 1. Substitution / exact match along Trie edges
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
                    // Penalize first-letter mismatch slightly more than mid-word typos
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

                // 2. Deletion (user hit an extra accidental key)
                if state.edits < max_edits && step > 0 {
                    next_beam.push(BeamState {
                        node_idx: state.node_idx,
                        word: state.word.clone(),
                        cost: state.cost + 1.25,
                        edits: state.edits + 1,
                    });
                }

                // 3. Insertion (user skipped a character in a fast tap sequence)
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

            // Keep best candidate per Trie node to avoid exponential beam blowup
            next_beam.sort_by(|a, b| {
                a.node_idx
                    .cmp(&b.node_idx)
                    .then_with(|| a.cost.partial_cmp(&b.cost).unwrap_or(Ordering::Equal))
            });
            next_beam.dedup_by_key(|s| s.node_idx);

            // Rank beam states by geometric cost minus subtree frequency prior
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

        // Collect terminal matches and top prefix completions from surviving beam nodes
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

        // Follow only the top 3 highest-frequency branches for sub-millisecond latency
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

    pub fn add_personal_word(&mut self, raw_word: &str) {
        let clean = raw_word.trim();
        if clean.is_empty() {
            return;
        }
        self.personal_words.retain(|w| !w.eq_ignore_ascii_case(clean));
        self.personal_words.push(clean.to_string());
        // Also insert into Trie with maximum priority so beam search always surfaces it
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
}

static PREDICTOR: OnceLock<RwLock<PredictorEngine>> = OnceLock::new();

pub fn global_predictor() -> &'static RwLock<PredictorEngine> {
    PREDICTOR.get_or_init(|| RwLock::new(PredictorEngine::new()))
}