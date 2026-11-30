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
}

impl PredictorEngine {
    pub fn new() -> Self {
        let mut engine = Self {
            nodes: vec![TrieNode::new()],
            key_coords: HashMap::new(),
        };
        engine.install_default_qwerty_geometry();
        engine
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
        ranked.into_iter().take(max_results).map(|(w, _)| w).collect()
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
}

static PREDICTOR: OnceLock<RwLock<PredictorEngine>> = OnceLock::new();

pub fn global_predictor() -> &'static RwLock<PredictorEngine> {
    PREDICTOR.get_or_init(|| RwLock::new(PredictorEngine::new()))
}