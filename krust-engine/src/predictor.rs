use std::cmp::Ordering;
use std::collections::HashMap;
use std::sync::{Arc, OnceLock, RwLock};

pub const LANG_IT: u8 = 1 << 0;
pub const LANG_EN: u8 = 1 << 1;
pub const LANG_ES: u8 = 1 << 2;
pub const LANG_ALL: u8 = LANG_IT | LANG_EN | LANG_ES;
pub const DEFAULT_GLIDE_BUCKET_TOP_K: usize = 450;

#[derive(Clone, Debug)]
struct TrieNode {
    children: Vec<(char, usize)>,
    freq: u32,
    max_subtree_freq: u32,
    lang_mask: u8,
}

impl TrieNode {
    fn new() -> Self {
        Self {
            children: Vec::new(),
            freq: 0,
            max_subtree_freq: 0,
            lang_mask: 0,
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
struct DictEntry {
    word: String,
    freq: u32,
    lang_mask: u8,
    is_personal: bool,
    key_seq: Box<[(f32, f32)]>,
    ideal_len: f32,
}

#[derive(Clone, Debug)]
struct BeamState {
    node_idx: usize,
    word: String,
    cost: f32,
    edits: u8,
}

#[derive(Clone, Debug)]
struct PredictorState {
    nodes: Vec<TrieNode>,
    key_coords: [Option<(f32, f32)>; 26],
    scale_x: f32,
    scale_y: f32,
    glide_buckets: HashMap<(char, char), Vec<DictEntry>>,
    personal_words: Vec<(String, u8)>,
    active_lang_mask: u8,
    total_words_indexed: usize,
    glide_bucket_top_k: usize,
}

#[derive(Clone)]
pub struct PredictorEngine {
    inner: Arc<PredictorState>,
}

impl PredictorEngine {
    pub fn new() -> Self {
        let mut state = PredictorState {
            nodes: vec![TrieNode::new()],
            key_coords: [None; 26],
            scale_x: 0.105,
            scale_y: 0.215,
            glide_buckets: HashMap::new(),
            personal_words: Vec::new(),
            active_lang_mask: LANG_IT,
            total_words_indexed: 0,
            glide_bucket_top_k: DEFAULT_GLIDE_BUCKET_TOP_K,
        };

        Self::install_default_qwerty_geometry(&mut state);
        Self::recompute_scales(&mut state);
        Self {
            inner: Arc::new(state),
        }
    }

    pub fn set_active_language_mask(&mut self, mask: u8) {
        let effective = if mask == 0 { LANG_IT } else { mask };
        if self.inner.active_lang_mask != effective {
            Arc::make_mut(&mut self.inner).active_lang_mask = effective;
        }
    }

    pub fn get_indexed_word_count(&self) -> usize {
        self.inner.total_words_indexed
    }

    pub fn clear_personal_words(&mut self) {
        let s = Arc::make_mut(&mut self.inner);
        s.personal_words.clear();
        for bucket in s.glide_buckets.values_mut() {
            for entry in bucket.iter_mut() {
                entry.is_personal = false;
            }
        }
    }

    pub fn add_personal_word(&mut self, raw_word: &str, lang_mask: u8) {
        let clean = raw_word.trim().trim_start_matches('\u{feff}');
        if clean.is_empty() {
            return;
        }
        let effective_mask = if lang_mask == 0 { LANG_ALL } else { lang_mask };
        let s = Arc::make_mut(&mut self.inner);
        s.personal_words
            .retain(|(w, _)| !w.eq_ignore_ascii_case(clean));
        s.personal_words
            .push((clean.to_string(), effective_mask));
        Self::insert_word_internal(s, clean, 50_000_000, effective_mask, true);
    }

    fn apply_personal_override(&self, candidates: Vec<String>, max_results: usize) -> Vec<String> {
        let s = &self.inner;
        if s.personal_words.is_empty() {
            return candidates;
        }
        let mut out: Vec<String> = Vec::with_capacity(max_results);
        for cand in candidates {
            let exact_personal = s
                .personal_words
                .iter()
                .filter(|(_, mask)| (mask & s.active_lang_mask) != 0)
                .find(|(pw, _)| pw.eq_ignore_ascii_case(&cand))
                .or_else(|| {
                    s.personal_words
                        .iter()
                        .find(|(pw, _)| pw.eq_ignore_ascii_case(&cand))
                })
                .map(|(pw, _)| pw.clone())
                .unwrap_or(cand);
            if !out.contains(&exact_personal) {
                out.push(exact_personal);
            }
        }
        out.truncate(max_results);
        out
    }

    #[inline]
    fn letter_index(ch: char) -> Option<usize> {
        let b = Self::base_char(ch);
        if b.is_ascii_lowercase() {
            Some((b as u8 - b'a') as usize)
        } else {
            None
        }
    }

    fn install_default_qwerty_geometry(state: &mut PredictorState) {
        let rows = [
            ("qwertyuiop", 0.16f32, 0.05f32),
            ("asdfghjkl", 0.50f32, 0.10f32),
            ("zxcvbnm", 0.84f32, 0.20f32),
        ];
        for (chars, y, x_offset) in rows {
            for (i, ch) in chars.chars().enumerate() {
                let x = x_offset + (i as f32) * 0.10;
                if let Some(idx) = Self::letter_index(ch) {
                    state.key_coords[idx] = Some((x, y));
                }
            }
        }
    }

    fn recompute_scales(state: &mut PredictorState) {
        let mut pts: Vec<(f32, f32)> = state.key_coords.iter().flatten().copied().collect();
        if pts.len() < 4 {
            state.scale_x = 0.105;
            state.scale_y = 0.215;
            return;
        }

        pts.sort_by(|a, b| a.1.partial_cmp(&b.1).unwrap_or(Ordering::Equal));
        let mut row_ys: Vec<f32> = Vec::with_capacity(4);
        let mut row_counts: Vec<usize> = Vec::with_capacity(4);
        for &(_, y) in &pts {
            if let Some(last_y) = row_ys.last_mut() {
                if (y - *last_y).abs() <= 0.035 {
                    let c = row_counts.last_mut().unwrap();
                    *last_y = (*last_y * (*c as f32) + y) / ((*c + 1) as f32);
                    *c += 1;
                    continue;
                }
            }
            row_ys.push(y);
            row_counts.push(1);
        }

        if row_ys.len() >= 2 {
            let mut dys: Vec<f32> = row_ys
                .windows(2)
                .map(|w| w[1] - w[0])
                .filter(|&d| d > 0.02)
                .collect();
            if !dys.is_empty() {
                dys.sort_by(|a, b| a.partial_cmp(b).unwrap_or(Ordering::Equal));
                let med_dy = dys[dys.len() / 2];
                state.scale_y = (med_dy * 1.02).clamp(0.08, 0.50);
            }
        }

        let mut dxs: Vec<f32> = Vec::with_capacity(24);
        for &ry in &row_ys {
            let mut row_xs: Vec<f32> = pts
                .iter()
                .filter(|&&(_, y)| (y - ry).abs() <= 0.035)
                .map(|&(x, _)| x)
                .collect();
            row_xs.sort_by(|a, b| a.partial_cmp(b).unwrap_or(Ordering::Equal));
            for w in row_xs.windows(2) {
                let dx = w[1] - w[0];
                if dx > 0.015 {
                    dxs.push(dx);
                }
            }
        }
        if !dxs.is_empty() {
            dxs.sort_by(|a, b| a.partial_cmp(b).unwrap_or(Ordering::Equal));
            let med_dx = dxs[dxs.len() / 2];
            state.scale_x = (med_dx * 1.05).clamp(0.04, 0.25);
        }
    }

    fn build_key_seq_and_len(
        key_coords: &[Option<(f32, f32)>; 26],
        inv_sx: f32,
        inv_sy: f32,
        word: &str,
    ) -> (Box<[(f32, f32)]>, f32) {
        let mut seq = Vec::with_capacity(word.len());
        for ch in word.chars() {
            if let Some(idx) = Self::letter_index(ch) {
                if let Some(pos) = key_coords[idx] {
                    seq.push(pos);
                }
            }
        }
        let mut ideal_len = 0.0f32;
        for j in 1..seq.len() {
            ideal_len +=
                Self::key_dist(seq[j - 1].0, seq[j - 1].1, seq[j].0, seq[j].1, inv_sx, inv_sy);
        }
        (seq.into_boxed_slice(), ideal_len)
    }

    pub fn update_key_geometry(&mut self, chars: &str, xs: &[f32], ys: &[f32]) {
        let count = chars.chars().count().min(xs.len()).min(ys.len());
        if count == 0 {
            return;
        }
        let mut next_coords = [None; 26];
        for (idx, ch) in chars.chars().take(count).enumerate() {
            if let Some(kidx) = Self::letter_index(ch) {
                next_coords[kidx] = Some((xs[idx], ys[idx]));
            }
        }
        let unchanged = self
            .inner
            .key_coords
            .iter()
            .zip(next_coords.iter())
            .all(|(a, b)| match (a, b) {
                (None, None) => true,
                (Some((ax, ay)), Some((bx, by))) => {
                    (ax - bx).abs() < 1e-5 && (ay - by).abs() < 1e-5
                }
                _ => false,
            });
        if unchanged {
            return;
        }

        let s = Arc::make_mut(&mut self.inner);
        s.key_coords = next_coords;
        Self::recompute_scales(s);
        let inv_sx = 1.0 / s.scale_x;
        let inv_sy = 1.0 / s.scale_y;
        for bucket in s.glide_buckets.values_mut() {
            for entry in bucket.iter_mut() {
                let (seq, ideal_len) =
                    Self::build_key_seq_and_len(&s.key_coords, inv_sx, inv_sy, &entry.word);
                entry.key_seq = seq;
                entry.ideal_len = ideal_len;
            }
        }
    }

    pub fn load_dictionary(&mut self, raw_text: &str) {
        self.clear_dictionary();
        self.merge_dictionary(raw_text, LANG_ALL);
    }

    pub fn clear_dictionary(&mut self) {
        let s = Arc::make_mut(&mut self.inner);
        s.nodes.clear();
        s.nodes.push(TrieNode::new());
        s.glide_buckets.clear();
        s.total_words_indexed = 0;
    }

    /// Merges lines formatted as `word freq`, `word\tfreq`, `rank\tword\tfreq`, or plain `word`.
    pub fn merge_dictionary(&mut self, raw_text: &str, lang_mask: u8) {
        let effective_mask = if lang_mask == 0 { LANG_ALL } else { lang_mask };
        let mut rank_fallback: u32 = 60_000;
        let mut parsed_entries: Vec<(String, u32)> = Vec::with_capacity(raw_text.len() / 12 + 16);

        for raw_line in raw_text.lines() {
            let trimmed = raw_line.trim().trim_start_matches('\u{feff}');
            if trimmed.is_empty() || trimmed.starts_with('#') {
                continue;
            }
            let mut cols_iter = trimmed
                .split(|c: char| c.is_whitespace() || c == ',' || c == ';')
                .filter(|s| !s.is_empty());
            let Some(c0) = cols_iter.next() else {
                continue;
            };
            let c1 = cols_iter.next();
            let c2 = cols_iter.next();

            // Support both `word freq` and `rank word freq` formats
            let (word_col, freq_col) = if let (Some(col1), Some(col2)) = (c1, c2) {
                if c0.chars().all(|c| c.is_ascii_digit()) && col1.chars().any(|c| c.is_alphabetic()) {
                    (col1, Some(col2))
                } else {
                    (c0, Some(col1))
                }
            } else {
                (c0, c1)
            };

            if !word_col.chars().any(|c| c.is_alphabetic()) {
                continue;
            }

            let lower_word: String = word_col.chars().flat_map(|c| c.to_lowercase()).collect();
            if lower_word.is_empty() {
                continue;
            }

            let parsed_freq: u32 = match freq_col.and_then(|f| f.parse::<u64>().ok()) {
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

            parsed_entries.push((lower_word, parsed_freq));
        }

        if parsed_entries.is_empty() {
            return;
        }

        // Bulk sort & deduplicate outside O(N^2) bucket scans
        parsed_entries.sort_unstable_by(|a, b| a.0.cmp(&b.0));
        let mut deduped: Vec<(String, u32)> = Vec::with_capacity(parsed_entries.len());
        for (w, f) in parsed_entries {
            if let Some(last) = deduped.last_mut() {
                if last.0 == w {
                    last.1 = last.1.saturating_add(f);
                    continue;
                }
            }
            deduped.push((w, f));
        }

        let s = Arc::make_mut(&mut self.inner);
        if s.nodes.is_empty() {
            s.nodes.push(TrieNode::new());
        }
        let inv_sx = 1.0 / s.scale_x;
        let inv_sy = 1.0 / s.scale_y;
        let mut staged_buckets: HashMap<(char, char), Vec<DictEntry>> = HashMap::new();

        for (word, freq) in deduped {
            Self::insert_trie_only(s, &word, freq, effective_mask);
            let mut first_ch = None;
            let mut last_ch = None;
            let mut alpha_count = 0usize;
            for ch in word.chars() {
                let b = Self::base_char(ch);
                if b.is_ascii_lowercase() {
                    if first_ch.is_none() {
                        first_ch = Some(b);
                    }
                    last_ch = Some(b);
                    alpha_count += 1;
                }
            }
            if alpha_count >= 2 {
                let bucket_key = (first_ch.unwrap(), last_ch.unwrap());
                let is_personal = s
                    .personal_words
                    .iter()
                    .any(|(pw, _)| pw.eq_ignore_ascii_case(&word));
                let (key_seq, ideal_len) =
                    Self::build_key_seq_and_len(&s.key_coords, inv_sx, inv_sy, &word);
                staged_buckets.entry(bucket_key).or_default().push(DictEntry {
                    word,
                    freq,
                    lang_mask: effective_mask,
                    is_personal,
                    key_seq,
                    ideal_len,
                });
            }
        }

        for (bucket_key, mut incoming) in staged_buckets {
            let bucket = s.glide_buckets.entry(bucket_key).or_default();
            if bucket.is_empty() {
                incoming.sort_unstable_by(|a, b| b.freq.cmp(&a.freq));
                *bucket = incoming;
            } else {
                bucket.sort_unstable_by(|a, b| a.word.cmp(&b.word));
                let mut merged = Vec::with_capacity(bucket.len() + incoming.len());
                let mut old_iter = std::mem::take(bucket).into_iter().peekable();
                let mut new_iter = incoming.into_iter().peekable();
                loop {
                    match (old_iter.peek(), new_iter.peek()) {
                        (Some(o), Some(n)) => match o.word.cmp(&n.word) {
                            Ordering::Less => merged.push(old_iter.next().unwrap()),
                            Ordering::Greater => merged.push(new_iter.next().unwrap()),
                            Ordering::Equal => {
                                let mut o_val = old_iter.next().unwrap();
                                let n_val = new_iter.next().unwrap();
                                o_val.freq = o_val.freq.saturating_add(n_val.freq);
                                o_val.lang_mask |= n_val.lang_mask;
                                o_val.is_personal |= n_val.is_personal;
                                merged.push(o_val);
                            }
                        },
                        (Some(_), None) => {
                            merged.extend(old_iter);
                            break;
                        }
                        (None, Some(_)) => {
                            merged.extend(new_iter);
                            break;
                        }
                        (None, None) => break,
                    }
                }
                merged.sort_unstable_by(|a, b| b.freq.cmp(&a.freq));
                *bucket = merged;
            }
        }
    }

    pub fn insert_word(&mut self, raw_word: &str, freq: u32) {
        let mask = self.inner.active_lang_mask;
        self.insert_word_with_lang(raw_word, freq, mask);
    }

    pub fn insert_word_with_lang(&mut self, raw_word: &str, freq: u32, lang_mask: u8) {
        let s = Arc::make_mut(&mut self.inner);
        Self::insert_word_internal(s, raw_word, freq, lang_mask, false);
    }

    fn insert_trie_only(s: &mut PredictorState, word: &str, freq: u32, effective_mask: u8) {
        let mut curr = 0usize;
        if freq > s.nodes[curr].max_subtree_freq {
            s.nodes[curr].max_subtree_freq = freq;
        }
        for ch in word.chars() {
            let next_candidate = s.nodes.len();
            let child_idx = s.nodes[curr].get_or_insert_child(ch, next_candidate);
            if child_idx == next_candidate {
                s.nodes.push(TrieNode::new());
            }
            curr = child_idx;
            if freq > s.nodes[curr].max_subtree_freq {
                s.nodes[curr].max_subtree_freq = freq;
            }
        }
        let was_new = s.nodes[curr].freq == 0;
        s.nodes[curr].freq = s.nodes[curr].freq.saturating_add(freq);
        s.nodes[curr].lang_mask |= effective_mask;
        if s.nodes[curr].freq > s.nodes[curr].max_subtree_freq {
            s.nodes[curr].max_subtree_freq = s.nodes[curr].freq;
        }
        if was_new {
            s.total_words_indexed += 1;
        }
    }

    fn insert_word_internal(
        s: &mut PredictorState,
        raw_word: &str,
        freq: u32,
        lang_mask: u8,
        force_personal: bool,
    ) {
        let word: String = raw_word
            .trim()
            .trim_start_matches('\u{feff}')
            .chars()
            .flat_map(|c| c.to_lowercase())
            .collect();
        if word.is_empty() {
            return;
        }
        let effective_mask = if lang_mask == 0 { LANG_ALL } else { lang_mask };
        Self::insert_trie_only(s, &word, freq, effective_mask);

        let mut first_ch = None;
        let mut last_ch = None;
        let mut alpha_count = 0usize;
        for ch in word.chars() {
            let b = Self::base_char(ch);
            if b.is_ascii_lowercase() {
                if first_ch.is_none() {
                    first_ch = Some(b);
                }
                last_ch = Some(b);
                alpha_count += 1;
            }
        }
        if alpha_count >= 2 {
            let bucket_key = (first_ch.unwrap(), last_ch.unwrap());
            let is_personal = force_personal
                || s.personal_words
                    .iter()
                    .any(|(pw, _)| pw.eq_ignore_ascii_case(&word));
            let inv_sx = 1.0 / s.scale_x;
            let inv_sy = 1.0 / s.scale_y;
            let (key_seq, ideal_len) =
                Self::build_key_seq_and_len(&s.key_coords, inv_sx, inv_sy, &word);
            let bucket = s.glide_buckets.entry(bucket_key).or_default();
            if let Some(existing) = bucket.iter_mut().find(|e| e.word == word) {
                existing.freq = existing.freq.saturating_add(freq);
                existing.lang_mask |= effective_mask;
                existing.is_personal |= is_personal;
            } else {
                bucket.push(DictEntry {
                    word,
                    freq,
                    lang_mask: effective_mask,
                    is_personal,
                    key_seq,
                    ideal_len,
                });
            }
            bucket.sort_unstable_by(|a, b| b.freq.cmp(&a.freq));
        }
    }

    #[inline]
    fn key_dist_sq(ax: f32, ay: f32, bx: f32, by: f32, inv_sx: f32, inv_sy: f32) -> f32 {
        let kx = (ax - bx) * inv_sx;
        let ky = (ay - by) * inv_sy;
        kx * kx + ky * ky
    }

    #[inline]
    fn key_dist(ax: f32, ay: f32, bx: f32, by: f32, inv_sx: f32, inv_sy: f32) -> f32 {
        Self::key_dist_sq(ax, ay, bx, by, inv_sx, inv_sy).sqrt()
    }

    #[inline]
    fn raw_dist(ax: f32, ay: f32, bx: f32, by: f32) -> f32 {
        let dx = ax - bx;
        let dy = ay - by;
        (dx * dx + dy * dy).sqrt()
    }

    #[inline]
    fn language_score_offset(active_lang_mask: u8, lang_mask: u8) -> f32 {
        if (lang_mask & active_lang_mask) != 0 {
            1.65
        } else {
            -1.15
        }
    }

    fn preprocess_glide_path(
            raw_xs: &[f32],
            raw_ys: &[f32],
            inv_sx: f32,
            inv_sy: f32,
        ) -> (Vec<(f32, f32)>, Vec<f32>) {
            let count = raw_xs.len().min(raw_ys.len());
            if count < 2 {
                return (Vec::new(), Vec::new());
            }

            // Misura densità locale dei campioni grezzi (a 120Hz = inversa della velocità del dito -> dwell weight)
            let mut raw_dwell = vec![0.0f32; count];
            let dwell_radius_sq = 0.22f32 * 0.22f32;
            for i in 0..count {
                let x0 = raw_xs[i].clamp(0.0, 1.0);
                let y0 = raw_ys[i].clamp(0.0, 1.0);
                let mut neighbors = 0u32;
                let lo = i.saturating_sub(8);
                let hi = (i + 9).min(count);
                for j in lo..hi {
                    if i == j {
                        continue;
                    }
                    let x1 = raw_xs[j].clamp(0.0, 1.0);
                    let y1 = raw_ys[j].clamp(0.0, 1.0);
                    if Self::key_dist_sq(x0, y0, x1, y1, inv_sx, inv_sy) <= dwell_radius_sq {
                        neighbors += 1;
                    }
                }
                raw_dwell[i] = (neighbors as f32 / 7.0).clamp(0.0, 1.0);
            }

            let min_step_sq = 0.065f32 * 0.065f32;
            let mut filtered: Vec<(f32, f32)> = Vec::with_capacity(count);
            let mut filtered_dwell: Vec<f32> = Vec::with_capacity(count);
            filtered.push((raw_xs[0].clamp(0.0, 1.0), raw_ys[0].clamp(0.0, 1.0)));
            filtered_dwell.push(raw_dwell[0]);

            for i in 1..count {
                let pt = (raw_xs[i].clamp(0.0, 1.0), raw_ys[i].clamp(0.0, 1.0));
                let prev = *filtered.last().unwrap();
                if Self::key_dist_sq(prev.0, prev.1, pt.0, pt.1, inv_sx, inv_sy) >= min_step_sq {
                    filtered.push(pt);
                    filtered_dwell.push(raw_dwell[i]);
                } else if let Some(last_dw) = filtered_dwell.last_mut() {
                    if raw_dwell[i] > *last_dw {
                        *last_dw = raw_dwell[i];
                    }
                }
            }

            if filtered.len() < 2 {
                return (filtered, filtered_dwell);
            }

            // Smoothing leggero che preserva i vertici netti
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
                let d = Self::key_dist(
                    smoothed[i - 1].0,
                    smoothed[i - 1].1,
                    smoothed[i].0,
                    smoothed[i].1,
                    inv_sx,
                    inv_sy,
                );
                cum_len[i] = cum_len[i - 1] + d;
            }

            let total_len = *cum_len.last().unwrap_or(&0.0);
            if total_len < 0.22 {
                return (vec![smoothed[0]], vec![1.0]);
            }

            let target_samples = ((total_len / 0.26).round() as usize).clamp(8, 52);
            let mut resampled = Vec::with_capacity(target_samples);
            let mut resampled_dwell = Vec::with_capacity(target_samples);
            resampled.push(smoothed[0]);
            resampled_dwell.push(1.0);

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
                let dw = filtered_dwell[seg_idx - 1] * (1.0 - t) + filtered_dwell[seg_idx] * t;
                resampled_dwell.push(dw);
            }

            resampled.push(*smoothed.last().unwrap());
            resampled_dwell.push(1.0);
            (resampled, resampled_dwell)
        }

        fn compute_corner_weights(
            pts: &[(f32, f32)],
            dwell_weights: &[f32],
            inv_sx: f32,
            inv_sy: f32,
        ) -> Vec<f32> {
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
                let mut max_turn = 0.0f32;
                for span in [1usize, 2usize, 3usize] {
                    if i >= span && i + span < n {
                        let v1x = (pts[i].0 - pts[i - span].0) * inv_sx;
                        let v1y = (pts[i].1 - pts[i - span].1) * inv_sy;
                        let v2x = (pts[i + span].0 - pts[i].0) * inv_sx;
                        let v2y = (pts[i + span].1 - pts[i].1) * inv_sy;
                        let l1_sq = v1x * v1x + v1y * v1y;
                        let l2_sq = v2x * v2x + v2y * v2y;
                        if l1_sq > 1e-8 && l2_sq > 1e-8 {
                            let cos_theta =
                                ((v1x * v2x + v1y * v2y) / (l1_sq * l2_sq).sqrt()).clamp(-1.0, 1.0);
                            let turn = ((1.0 - cos_theta) * 0.62).clamp(0.0, 1.0);
                            if turn > max_turn {
                                max_turn = turn;
                            }
                        }
                    }
                }
                let dwell = dwell_weights.get(i).copied().unwrap_or(0.0);
                let combined = (max_turn * 0.82 + dwell * 0.38).clamp(0.0, 1.0);
                if combined >= 0.14 {
                    weights[i] = combined;
                }
            }
            weights
        }

        #[allow(clippy::too_many_arguments)]
        fn score_glide_entry(
            state: &PredictorState,
            entry: &DictEntry,
            pts: &[(f32, f32)],
            corner_weights: &[f32],
            seg_dirs: &[(f32, f32)],
            total_path_key_len: f32,
            dp_buf: &mut Vec<f32>,
        ) -> Option<f32> {
            let key_seq = &entry.key_seq;
            let m = key_seq.len();
            let t_len = pts.len();
            if m < 2 || t_len < 2 {
                return None;
            }

            let inv_sx = 1.0 / state.scale_x;
            let inv_sy = 1.0 / state.scale_y;

            let start_err_sq =
                Self::key_dist_sq(pts[0].0, pts[0].1, key_seq[0].0, key_seq[0].1, inv_sx, inv_sy);
            let end_err_sq = Self::key_dist_sq(
                pts[t_len - 1].0,
                pts[t_len - 1].1,
                key_seq[m - 1].0,
                key_seq[m - 1].1,
                inv_sx,
                inv_sy,
            );
            let max_start_err = if entry.is_personal { 2.25f32 } else { 1.95f32 };
            let max_end_err = if entry.is_personal { 2.40f32 } else { 2.15f32 };
            if start_err_sq > max_start_err * max_start_err || end_err_sq > max_end_err * max_end_err {
                return None;
            }

            // Soft waypoint reachability (tollera il taglio d'angolo sugli swipe rapidi senza eliminare parole lunghe)
            let max_waypoint_err = if entry.is_personal { 2.45f32 } else { 2.20f32 };
            let max_waypoint_err_sq = max_waypoint_err * max_waypoint_err;
            let warn_waypoint_sq = 0.68f32 * 0.68f32;
            let mut waypoint_penalty = 0.0f32;
            for &(kx, ky) in key_seq.iter() {
                let mut min_d_sq = f32::INFINITY;
                for &(px, py) in pts {
                    let d_sq = Self::key_dist_sq(px, py, kx, ky, inv_sx, inv_sy);
                    if d_sq < min_d_sq {
                        min_d_sq = d_sq;
                    }
                }
                if min_d_sq > max_waypoint_err_sq {
                    return None;
                }
                if min_d_sq > warn_waypoint_sq {
                    let excess = min_d_sq.sqrt() - 0.68;
                    waypoint_penalty += excess * excess * 1.15;
                }
            }

            let inf = 1e9f32;
            if dp_buf.len() < 2 * m {
                dp_buf.resize(2 * m, inf);
            }
            let (mut prev_row, mut curr_row) = dp_buf[..2 * m].split_at_mut(m);
            prev_row.fill(inf);
            prev_row[0] = start_err_sq * 2.0;

            for t in 1..t_len {
                curr_row.fill(inf);
                let pt = pts[t];
                let (svx, svy) = seg_dirs[t];
                let c_weight = corner_weights[t];

                for j in 0..m {
                    let kpos = key_seq[j];
                    let d_sq = Self::key_dist_sq(pt.0, pt.1, kpos.0, kpos.1, inv_sx, inv_sy);
                    let mut best = inf;

                    let stay_prev = prev_row[j];
                    if stay_prev < inf {
                        // Sui segmenti rettilinei ad alta velocità costa pochissimo restare sul tasto precedente
                        let stay_weight = if c_weight > 0.25 { 0.55 } else { 0.26 };
                        let cand = stay_prev + d_sq * stay_weight;
                        if cand < best {
                            best = cand;
                        }
                    }

                    if j > 0 && prev_row[j - 1] < inf {
                        let prev_k = key_seq[j - 1];
                        let is_double =
                            (kpos.0 - prev_k.0).abs() < 1e-4 && (kpos.1 - prev_k.1).abs() < 1e-4;

                        let dir_penalty = if !is_double {
                            let kvx = (kpos.0 - prev_k.0) * inv_sx;
                            let kvy = (kpos.1 - prev_k.1) * inv_sy;
                            let klen = (kvx * kvx + kvy * kvy).sqrt().max(1e-5);
                            let cos_sim = ((svx * kvx + svy * kvy) / klen).clamp(-1.0, 1.0);
                            (1.0 - cos_sim) * 0.42
                        } else if c_weight > 0.16 {
                            0.06
                        } else {
                            0.28
                        };

                        let corner_discount = if c_weight > 0.18 && d_sq < 1.35 {
                            -0.36 * c_weight
                        } else {
                            0.0
                        };

                        let step_cost = (d_sq * 1.02 + dir_penalty + corner_discount).max(0.015);
                        let cand = prev_row[j - 1] + step_cost;
                        if cand < best {
                            best = cand;
                        }
                    }

                    if j >= 2 && m >= 5 && prev_row[j - 2] < inf {
                        let skip_cost = d_sq * 1.35 + 1.45;
                        let cand = prev_row[j - 2] + skip_cost;
                        if cand < best {
                            best = cand;
                        }
                    }

                    curr_row[j] = best;
                }

                std::mem::swap(&mut prev_row, &mut curr_row);
            }

            let align_cost = prev_row[m - 1];
            if align_cost >= inf * 0.5 {
                return None;
            }

            // Penalità per svolte/soste intenzionali della traccia lontano dalle lettere della parola
            let mut missed_corner_penalty = 0.0f32;
            for t in 1..t_len - 1 {
                let cw = corner_weights[t];
                if cw >= 0.20 {
                    let pt = pts[t];
                    let mut min_k_dist_sq = f32::INFINITY;
                    for &(kx, ky) in key_seq.iter() {
                        let d_sq = Self::key_dist_sq(pt.0, pt.1, kx, ky, inv_sx, inv_sy);
                        if d_sq < min_k_dist_sq {
                            min_k_dist_sq = d_sq;
                        }
                    }
                    if min_k_dist_sq > 0.85 {
                        let miss = min_k_dist_sq.sqrt() - 0.92;
                        missed_corner_penalty += miss * cw * 4.4;
                    }
                }
            }

            let len_diff = (total_path_key_len - entry.ideal_len).abs();
            let len_penalty = (len_diff - 1.35).max(0.0) * 0.34;

            let norm_denom = (t_len as f32 + (m as f32) * 0.5).max(5.0);
            let norm_align = align_cost / norm_denom;
            let end_anchor_cost = start_err_sq * 1.45 + end_err_sq * 1.25;

            let freq_prior = (entry.freq.max(1) as f32 + 1.0).ln() * 0.40;
            let lang_offset = Self::language_score_offset(state.active_lang_mask, entry.lang_mask);
            let personal_bonus = if entry.is_personal { 5.5 } else { 0.0 };

            let total_score = freq_prior + lang_offset + personal_bonus
                - (norm_align * 2.25
                    + end_anchor_cost
                    + missed_corner_penalty
                    + len_penalty
                    + waypoint_penalty);

            Some(total_score)
        }

        pub fn decode_glide(
            &self,
            raw_xs: &[f32],
            raw_ys: &[f32],
            max_results: usize,
        ) -> Vec<String> {
            let s = &self.inner;
            if max_results == 0 || s.key_coords.iter().all(|k| k.is_none()) {
                return Vec::new();
            }

            let inv_sx = 1.0 / s.scale_x;
            let inv_sy = 1.0 / s.scale_y;

            let (pts, dwell_weights) = Self::preprocess_glide_path(raw_xs, raw_ys, inv_sx, inv_sy);
            if pts.len() < 2 {
                return Vec::new();
            }

            let corner_weights = Self::compute_corner_weights(&pts, &dwell_weights, inv_sx, inv_sy);
            let mut total_path_key_len = 0.0f32;
            let mut seg_dirs = vec![(0.0f32, 0.0f32); pts.len()];
            for i in 1..pts.len() {
                let svx = (pts[i].0 - pts[i - 1].0) * inv_sx;
                let svy = (pts[i].1 - pts[i - 1].1) * inv_sy;
                let slen = (svx * svx + svy * svy).sqrt().max(1e-5);
                total_path_key_len += slen;
                seg_dirs[i] = (svx / slen, svy / slen);
            }

            let start_pt = pts[0];
            let end_pt = *pts.last().unwrap();
            let max_start_dist_sq = 2.05f32 * 2.05f32;
            let max_end_dist_sq = 2.25f32 * 2.25f32;

            let mut start_keys: Vec<(char, f32)> = Vec::with_capacity(8);
            let mut end_keys: Vec<(char, f32)> = Vec::with_capacity(8);
            for (idx, pos_opt) in s.key_coords.iter().enumerate() {
                if let Some((kx, ky)) = *pos_opt {
                    let ch = (b'a' + idx as u8) as char;
                    let ds_sq = Self::key_dist_sq(start_pt.0, start_pt.1, kx, ky, inv_sx, inv_sy);
                    if ds_sq <= max_start_dist_sq {
                        start_keys.push((ch, ds_sq));
                    }
                    let de_sq = Self::key_dist_sq(end_pt.0, end_pt.1, kx, ky, inv_sx, inv_sy);
                    if de_sq <= max_end_dist_sq {
                        end_keys.push((ch, de_sq));
                    }
                }
            }
            start_keys.sort_unstable_by(|a, b| a.1.partial_cmp(&b.1).unwrap_or(Ordering::Equal));
            start_keys.truncate(5);
            end_keys.sort_unstable_by(|a, b| a.1.partial_cmp(&b.1).unwrap_or(Ordering::Equal));
            end_keys.truncate(6);

            let mut dp_buf: Vec<f32> = Vec::with_capacity(64);
            let mut scored: HashMap<&str, f32> = HashMap::with_capacity(48);
            let mut top_scores: Vec<f32> = Vec::with_capacity(max_results + 1);

            let push_top_score = |top_scores: &mut Vec<f32>, sc: f32| {
                if top_scores.len() < max_results {
                    top_scores.push(sc);
                    top_scores.sort_by(|a, b| b.partial_cmp(a).unwrap_or(Ordering::Equal));
                } else if let Some(last) = top_scores.last_mut() {
                    if sc > *last {
                        *last = sc;
                        top_scores.sort_by(|a, b| b.partial_cmp(a).unwrap_or(Ordering::Equal));
                    }
                }
            };

            let top_k = s.glide_bucket_top_k;
            for &(sc, _) in &start_keys {
                for &(ec, _) in &end_keys {
                    let Some(entries) = s.glide_buckets.get(&(sc, ec)) else {
                        continue;
                    };
                    let mut valid_evaluated = 0usize;
                    for (idx, entry) in entries.iter().enumerate() {
                        if idx >= top_k && !entry.is_personal {
                            continue;
                        }
                        if !entry.is_personal && (entry.lang_mask & s.active_lang_mask) == 0 {
                            continue;
                        }
                        let len_diff = (total_path_key_len - entry.ideal_len).abs();
                        let max_len_diff = if entry.is_personal {
                            5.0
                        } else {
                            3.8 + entry.ideal_len * 0.38
                        };
                        if len_diff > max_len_diff {
                            continue;
                        }

                        if !entry.is_personal
                            && valid_evaluated >= 32
                            && top_scores.len() >= max_results
                        {
                            let upper_bound = (entry.freq.max(1) as f32 + 1.0).ln() * 0.40 + 1.65;
                            if upper_bound < *top_scores.last().unwrap() {
                                break;
                            }
                        }

                        if let Some(score) = Self::score_glide_entry(
                            s,
                            entry,
                            &pts,
                            &corner_weights,
                            &seg_dirs,
                            total_path_key_len,
                            &mut dp_buf,
                        ) {
                            valid_evaluated += 1;
                            push_top_score(&mut top_scores, score);
                            scored
                                .entry(entry.word.as_str())
                                .and_modify(|prev| {
                                    if score > *prev {
                                        *prev = score;
                                    }
                                })
                                .or_insert(score);
                        }
                    }
                }
            }

            let mut ranked: Vec<(String, f32)> = scored
                .into_iter()
                .map(|(w, sc)| (w.to_string(), sc))
                .collect();
            ranked.sort_by(|a, b| b.1.partial_cmp(&a.1).unwrap_or(Ordering::Equal));
            let raw_ranked: Vec<String> = ranked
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

    fn spatial_cost(&self, tap: Option<(f32, f32)>, typed_ch: char, target_ch: char) -> f32 {
        let s = &self.inner;
        let base_target = Self::base_char(target_ch);
        let base_typed = Self::base_char(typed_ch);

        if base_typed == base_target {
            return 0.0;
        }

        let target_pos = Self::letter_index(base_target).and_then(|i| s.key_coords[i]);
        if let (Some((tx, ty)), Some((kx, ky))) = (tap, target_pos) {
            let dist = Self::raw_dist(tx, ty, kx, ky);
            if dist <= 0.19 {
                return dist * 5.2;
            }
            return 1.35 + dist * 4.0;
        }

        let typed_pos = Self::letter_index(base_typed).and_then(|i| s.key_coords[i]);
        if let (Some((ax, ay)), Some((bx, by))) = (typed_pos, target_pos) {
            let dist = Self::raw_dist(ax, ay, bx, by);
            if dist <= 0.19 {
                return dist * 5.5;
            }
            return 1.40 + dist * 4.0;
        }

        1.85
    }

    pub fn predict(
        &self,
        typed_word: &str,
        tap_xs: &[f32],
        tap_ys: &[f32],
        max_results: usize,
    ) -> Vec<String> {
        let s = &self.inner;
        if max_results == 0 || s.nodes.len() <= 1 {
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
        let beam_width = 56usize;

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
                let node = &s.nodes[state.node_idx];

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
                        if let Some(grandchild_idx) = s.nodes[child_idx].find_child(typed_ch) {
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
            next_beam.dedup_by_key(|st| st.node_idx);

            next_beam.sort_by(|a, b| {
                let score_a =
                    a.cost - (s.nodes[a.node_idx].max_subtree_freq as f32 + 1.0).ln() * 0.22;
                let score_b =
                    b.cost - (s.nodes[b.node_idx].max_subtree_freq as f32 + 1.0).ln() * 0.22;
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
            && input_chars
                .iter()
                .all(|c| !c.is_alphabetic() || c.is_uppercase());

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
        let raw_ranked: Vec<String> = ranked
            .into_iter()
            .take(max_results)
            .map(|(w, _)| w)
            .collect();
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
        let s = &self.inner;
        let node = &s.nodes[node_idx];
        if node.freq > 0 {
            let freq_bonus = (node.freq as f32 + 1.0).ln() * 0.65;
            let lang_bonus = Self::language_score_offset(s.active_lang_mask, node.lang_mask);
            let completion_penalty = (depth as f32) * 0.38;
            let total_score =
                freq_bonus + lang_bonus - accumulated_cost * 1.45 - completion_penalty;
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
            .map(|&(c, idx)| (c, idx, s.nodes[idx].max_subtree_freq))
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

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::Instant;

    fn build_synthetic_dict(words_per_lang: usize) -> (String, String, String) {
        let prefixes = [
            "ca", "co", "pa", "pe", "se", "so", "ta", "te", "ma", "me", "ri", "re", "in", "di",
            "la", "le",
        ];
        let middles = [
            "n", "r", "l", "t", "s", "m", "p", "c", "v", "g", "nt", "rt", "st", "ll", "ss", "tr",
        ];
        let suffixes = [
            "o", "a", "e", "i", "are", "ere", "ire", "ato", "ito", "one", "ente", "ing", "ed",
            "er", "es", "os",
        ];

        let mut make_lang = |salt: usize| -> String {
            let mut out = String::with_capacity(words_per_lang * 12);
            for i in 0..words_per_lang {
                let p = prefixes[(i + salt) % prefixes.len()];
                let m1 = middles[(i * 7 + salt) % middles.len()];
                let m2 = middles[(i * 13 + salt * 3) % middles.len()];
                let suf = suffixes[(i * 11 + salt * 5) % suffixes.len()];
                let freq = 50_000u32.saturating_sub((i as u32) * 7).max(20);
                out.push_str(p);
                out.push_str(m1);
                if i % 3 != 0 {
                    out.push_str(m2);
                }
                out.push_str(suf);
                out.push('\t');
                out.push_str(&freq.to_string());
                out.push('\n');
            }
            out
        };

        (make_lang(1), make_lang(5), make_lang(9))
    }

    #[test]
    #[ignore]
    fn bench_decode_glide_p50_p95() {
        let mut engine = PredictorEngine::new();
        let (it_tsv, en_tsv, es_tsv) = build_synthetic_dict(6_000);
        let t_load = Instant::now();
        engine.merge_dictionary(&it_tsv, LANG_IT);
        engine.merge_dictionary(&en_tsv, LANG_EN);
        engine.merge_dictionary(&es_tsv, LANG_ES);
        engine.set_active_language_mask(LANG_IT);
        let load_ms = t_load.elapsed().as_secs_f64() * 1000.0;

        let sample_words = [
            "canone",
            "percorso",
            "tastiera",
            "messaggio",
            "risolvere",
            "informatica",
            "collega",
            "parlare",
            "sentire",
            "tempo",
            "mano",
            "casa",
            "porta",
            "rete",
        ];
        let mut paths: Vec<(Vec<f32>, Vec<f32>)> = Vec::with_capacity(200);
        for i in 0..200 {
            let w = sample_words[i % sample_words.len()];
            let mut xs = Vec::with_capacity(w.len() * 6);
            let mut ys = Vec::with_capacity(w.len() * 6);
            let coords: Vec<(f32, f32)> = w
                .chars()
                .filter_map(|c| {
                    PredictorEngine::letter_index(c).and_then(|idx| engine.inner.key_coords[idx])
                })
                .collect();
            for seg in coords.windows(2) {
                for step in 0..6 {
                    let t = step as f32 / 6.0;
                    let jitter_x = (((i + step) % 5) as f32 - 2.0) * 0.004;
                    let jitter_y = (((i * 3 + step) % 5) as f32 - 2.0) * 0.006;
                    xs.push((seg[0].0 + (seg[1].0 - seg[0].0) * t + jitter_x).clamp(0.0, 1.0));
                    ys.push((seg[0].1 + (seg[1].1 - seg[0].1) * t + jitter_y).clamp(0.0, 1.0));
                }
            }
            paths.push((xs, ys));
        }

        for (xs, ys) in paths.iter().take(20) {
            let _ = engine.decode_glide(xs, ys, 3);
        }

        let mut latencies_us = Vec::with_capacity(paths.len());
        for (xs, ys) in &paths {
            let t0 = Instant::now();
            let res = engine.decode_glide(xs, ys, 3);
            std::hint::black_box(res);
            latencies_us.push(t0.elapsed().as_nanos() as f64 / 1_000.0);
        }
        latencies_us.sort_by(|a, b| a.partial_cmp(b).unwrap_or(Ordering::Equal));
        let p50 = latencies_us[latencies_us.len() / 2];
        let p95 = latencies_us[(latencies_us.len() * 95) / 100];
        let max = *latencies_us.last().unwrap();
        println!(
            "Indexed={} | Load={:.2} ms | decode_glide (N=200): p50={:.1} us, p95={:.1} us, max={:.1} us",
            engine.get_indexed_word_count(),
            load_ms,
            p50,
            p95,
            max
        );
    }
}