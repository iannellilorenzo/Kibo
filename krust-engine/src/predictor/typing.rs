//! Typed-word prediction: corrections, completions, run-together words and next words.

use super::history::count_in;
use super::italian::ELIDED;
use super::*;

/// Typed-word beam width and how many letters a completion may add.
const PREDICT_BEAM_WIDTH: usize = 56;
const PREDICT_COMPLETION_CHARS: usize = 3;
/// What French shortens before a vowel ("j'aime", "qu'il").
const FRENCH_ELIDED: [&str; 15] =
    ["c", "d", "j", "l", "m", "n", "s", "t", "qu", "jusqu", "lorsqu", "puisqu", "quoiqu", "presqu", "quelqu"];
/// What follows the apostrophe of an English contraction, and never one that shortens a word.
const ENGLISH_ENDINGS: [&str; 7] = ["t", "s", "d", "m", "ll", "re", "ve"];
/// Misspellings so common that they are known by heart, where another word is nearer to the letters.
const EVERYDAY_SLIPS: [(u8, &str, &str); 10] = [
    (LANG_IT, "pò", "po'"),
    (LANG_IT, "qual'è", "qual è"),
    (LANG_IT, "qual'e", "qual è"),
    (LANG_IT, "qual'era", "qual era"),
    (LANG_IT, "nonè", "non è"),
    (LANG_IT, "aereoporto", "aeroporto"),
    (LANG_IT, "sopratutto", "soprattutto"),
    (LANG_EN, "alot", "a lot"),
    (LANG_EN, "infact", "in fact"),
    (LANG_EN, "definately", "definitely"),
];
/// `PredictScratch::paths` index of the empty prefix.
const ROOT_PATH: u32 = u32::MAX;

#[derive(Clone, Copy, Debug)]
struct BeamState {
    node_idx: usize,
    /// The prefix spelled so far, as an index into `PredictScratch::paths`.
    path: u32,
    cost: f32,
    /// Beam order: cost against how frequent the words below this node are.
    rank: f32,
    edits: u8,
}

#[derive(Clone, Copy, Debug)]
struct Candidate {
    node_idx: usize,
    path: u32,
    score: f32,
    /// What the candidate earns by spelling the typed letters (`SPELLED_WORD_MARGIN`...).
    margin: f32,
    vouched: bool,
    /// Letters the candidate adds past the ones typed.
    added: u8,
}

struct Prediction {
    words: Vec<String>,
    /// Some candidate is what the letters spell up to accents and apostrophes.
    spells_a_word: bool,
    /// Score of the best candidate as a whole word, or -inf when there is none.
    top_score: f32,
}

/// `predict` runs on every key press, so its buffers live per thread and keep their capacity.
#[derive(Default)]
struct PredictScratch {
    input: Vec<char>,
    typed_lower: String,
    /// Prefix spellings as (parent path, last character) links, shared by all states.
    paths: Vec<(u32, char)>,
    beam: Vec<BeamState>,
    next: Vec<BeamState>,
    /// Prefixes that also take the next typed letter, swapped with this one: they join `next` with it.
    swapped: Vec<BeamState>,
    candidates: Vec<Candidate>,
    chars: Vec<char>,
    word: String,
}

impl PredictScratch {
    fn clear(&mut self) {
        self.input.clear();
        self.typed_lower.clear();
        self.paths.clear();
        self.beam.clear();
        self.next.clear();
        self.swapped.clear();
        self.candidates.clear();
    }

    fn extend_path(&mut self, parent: u32, ch: char) -> u32 {
        self.paths.push((parent, ch));
        (self.paths.len() - 1) as u32
    }

    /// Writes the prefix `path` spells into `self.word`.
    fn spell(&mut self, mut path: u32) {
        self.chars.clear();
        while path != ROOT_PATH {
            let (parent, ch) = self.paths[path as usize];
            self.chars.push(ch);
            path = parent;
        }
        self.word.clear();
        self.word.extend(self.chars.iter().rev());
    }
}

thread_local! {
    static PREDICT_SCRATCH: RefCell<PredictScratch> = RefCell::new(PredictScratch::default());
}

/// One letter replaced, left out, added or swapped with its neighbour.
pub(super) fn one_slip_apart(a: &str, b: &str) -> bool {
    let a: Vec<char> = a.chars().collect();
    let b: Vec<char> = b.chars().collect();
    let same = a.iter().zip(&b).take_while(|(x, y)| x == y).count();
    let (a, b) = (&a[same..], &b[same..]);
    match (a.len(), b.len()) {
        (0, 0) => false,
        (x, y) if x == y => a[1..] == b[1..] || (x >= 2 && a[0] == b[1] && a[1] == b[0] && a[2..] == b[2..]),
        (x, y) if x == y + 1 => a[1..] == *b,
        (x, y) if y == x + 1 => *a == b[1..],
        _ => false,
    }
}

/// The English pronoun with what is shortened after it ("i'm"), which takes a capital wherever it is.
fn is_english_i(word: &str) -> bool {
    word.strip_prefix("i'").is_some_and(|end| ENGLISH_ENDINGS.contains(&end))
}

impl PredictorEngine {
    /// Words likely to follow `prev_word` (lowercase; "" at the start of a sentence): the ones
    /// the user wrote after it, then the dictionaries' pairs.
    pub fn predict_next(&self, prev_word: &str, max_results: usize) -> Vec<String> {
        let s = &self.inner;
        let mask = s.active_lang_mask;
        let mut ranked: Vec<(&str, f32)> = Vec::new();
        if let Some(after) = self.history.successors(prev_word) {
            let total = after.values().map(|c| count_in(c, mask) as f32).sum::<f32>().max(1.0);
            for (word, counts) in after {
                let count = count_in(counts, mask);
                if count > 0 {
                    ranked.push((word, (count as f32 / total).ln() + USER_SUCCESSOR_BONUS));
                }
            }
        }
        for &(id, ln_p, langs) in s.corpus_successors.get(prev_word).into_iter().flatten() {
            if langs & mask == 0 {
                continue;
            }
            let ln_p = ln_p + self.lang_weight(langs & mask).ln();
            let word = &*s.successor_words[id as usize];
            match ranked.iter_mut().find(|(w, _)| *w == word) {
                Some(entry) => entry.1 = entry.1.max(ln_p) + AGREED_SUCCESSOR_BONUS,
                None => ranked.push((word, ln_p)),
            }
        }
        ranked.retain(|(w, _)| !s.blocked_words.contains(*w));
        ranked.sort_unstable_by(|a, b| b.1.total_cmp(&a.1).then(a.0.cmp(b.0)));
        ranked.into_iter().take(max_results).map(|(w, _)| w.to_string()).collect()
    }

    /// Reads `typed` as two words run together, or joined by a key above the space bar typed in
    /// place of Space: the most frequent such pair and its score, comparable to a prediction's.
    fn split_run_together(&self, typed: &str) -> Option<(String, f32)> {
        let s = &self.inner;
        if !s.split_words {
            return None;
        }
        let mut buf = ['\0'; 48];
        let mut len = 0;
        for c in typed.chars().flat_map(char::to_lowercase) {
            *buf.get_mut(len)? = c;
            len += 1;
        }
        let lower = &buf[..len];
        // Lowercasing that changes the length ("İ") would misalign the split with `typed`.
        if len < 5 || typed.chars().count() != len || !lower.iter().all(|c| c.is_alphabetic()) {
            return None;
        }
        let space_row_y = s.key_coords.iter().flatten().map(|&(_, y)| y).fold(f32::NEG_INFINITY, f32::max);
        let above_space = |c: char| {
            Self::letter_index(&s.key_coords, c)
                .and_then(|i| s.key_coords[i])
                .is_some_and(|(x, y)| (y - space_row_y).abs() < 0.05 && (0.2..=0.8).contains(&x))
        };
        let freq_of = |part: &[char]| -> Option<f32> {
            let mut node = 0usize;
            for &ch in part {
                node = s.nodes[node].find_child(ch)?;
            }
            let min_freq = if part.len() <= SPLIT_SCRAP_MAX_LETTERS { SPLIT_SCRAP_FREQ } else { 1.0 };
            s.word_freqs_of(&s.nodes[node])
                .map(|f| f.likeliest_in(s.active_lang_mask, &self.lang_weights))
                .filter(|&f| f >= min_freq)
        };
        // "left right", on the stack since this runs on every keystroke.
        let mut bytes = [0u8; 48 * 4 + 1];
        // How far the typed letters run along known words, wherever they split.
        let mut depth = 0usize;
        let mut node = 0usize;
        for &ch in lower {
            let Some(next) = s.nodes[node].find_child(ch) else { break };
            node = next;
            depth += 1;
        }
        let mut best: Option<(usize, usize, f32)> = None;
        for at in 2..=lower.len() - 2 {
            let slips: &[usize] = if at + 3 <= lower.len() && above_space(lower[at]) { &[0, 1] } else { &[0] };
            for &skip in slips {
                let (Some(left), Some(right)) = (freq_of(&lower[..at]), freq_of(&lower[at + skip..])) else {
                    continue;
                };
                let mut n = 0;
                for &c in lower[..at].iter().chain(&[' ']).chain(&lower[at + skip..]) {
                    n += c.encode_utf8(&mut bytes[n..]).len();
                }
                let pair = std::str::from_utf8(&bytes[..n]).unwrap_or_default();
                // A split removed from the bar is blocked as a whole.
                if s.blocked_words.contains(pair) {
                    continue;
                }
                let lift = pair
                    .split_once(' ')
                    .and_then(|(prev, next)| self.lift_of(next, s.corpus_bigrams.get(prev)?))
                    .unwrap_or(0.0);
                let score = TYPING_FREQ_W * (left.min(right) + 1.0).ln()
                    + SPLIT_PAIR_W * lift
                    + Self::language_score_offset(s.active_lang_mask, s.active_lang_mask)
                    - SPLIT_COST
                    - SPLIT_PAST_COST * depth.saturating_sub(at) as f32
                    - SPLIT_NEAR_WORD_COST * 3usize.saturating_sub(lower.len() - depth) as f32
                    - skip as f32 * SPLIT_SLIP_COST;
                if best.is_none_or(|(_, _, b)| score > b) {
                    best = Some((at, skip, score));
                }
            }
        }
        let (at, skip, score) = best?;
        let left_end = typed.char_indices().nth(at).map_or(typed.len(), |(i, _)| i);
        let all_caps = typed.chars().all(char::is_uppercase);
        let mut split = String::with_capacity(typed.len() + 1);
        split.push_str(&typed[..left_end]);
        split.push(' ');
        for &c in &lower[at + skip..] {
            if all_caps {
                split.extend(c.to_uppercase());
            } else {
                split.push(c);
            }
        }
        Some((split, score))
    }

    /// Learned words that look like slips: listed in no dictionary, one key or letter away from
    /// a dictionary word autocorrect would confidently have written instead, as `word\tfix`.
    /// Off the typing path, for the learned-words screen.
    pub fn likely_typos(&self, words: &str) -> Vec<String> {
        let s = &self.inner;
        let threshold = self.unknown_word_score();
        let mut sc = PredictScratch::default();
        let mut found = Vec::new();
        for word in words.lines().map(str::trim).filter(|w| w.chars().count() >= 2) {
            let word = word.to_lowercase();
            if self.lexicon_freqs(&word).is_some_and(|f| f.listed) || self.is_rare_word(&word, LANG_ALL) {
                continue;
            }
            self.predict_with(&mut sc, &word, &[], &[], "", 3);
            for i in 0..sc.candidates.len() {
                let candidate = sc.candidates[i];
                if candidate.score < threshold {
                    break;
                }
                if !s.word_freqs_of(&s.nodes[candidate.node_idx]).is_some_and(|f| f.listed) {
                    continue;
                }
                sc.spell(candidate.path);
                if sc.word != word && one_slip_apart(&word, &sc.word) {
                    found.push(format!("{word}\t{}", sc.word));
                    break;
                }
            }
        }
        found
    }

    pub(super) fn spatial_cost(&self, tap: Option<(f32, f32)>, typed_ch: char, target_ch: char) -> f32 {
        let s = &self.inner;
        let base_target = Self::base_char(target_ch);
        let base_typed = Self::base_char(typed_ch);

        if base_typed == base_target {
            return 0.0;
        }

        let target_pos = Self::letter_index(&s.key_coords, target_ch).and_then(|i| s.key_coords[i]);
        // Distances in key units: in the 0..1 coordinates a row is far taller than a key is
        // wide, which priced "j" for "i" (diagonal neighbours) like a key three columns away.
        let key_dist = |ax: f32, ay: f32, bx: f32, by: f32| Self::raw_dist(ax / s.scale_x, ay / s.scale_y, bx / s.scale_x, by / s.scale_y);
        if let (Some((tx, ty)), Some((kx, ky))) = (tap, target_pos) {
            let dist = key_dist(tx, ty, kx, ky);
            if dist <= NEIGHBOUR_KEY_DIST {
                let hit = Self::letter_index(&s.key_coords, typed_ch).and_then(|i| s.key_coords[i]);
                let own = hit.map_or(0.0, |(hx, hy)| key_dist(tx, ty, hx, hy));
                return NEIGHBOUR_TAP_COST + NEIGHBOUR_TAP_W * (dist * dist - own * own).max(0.0);
            }
            return 1.35 + dist * 0.4;
        }

        let typed_pos = Self::letter_index(&s.key_coords, typed_ch).and_then(|i| s.key_coords[i]);
        if let (Some((ax, ay)), Some((bx, by))) = (typed_pos, target_pos) {
            let dist = key_dist(ax, ay, bx, by);
            if dist <= NEIGHBOUR_KEY_DIST {
                return dist * 0.55;
            }
            return 1.40 + dist * 0.4;
        }

        1.85
    }

    /// How little the taps tell which keys were meant: 0 when each is clearly on its own, 1 when one is on
    /// the border with another.
    fn tap_doubt(&self, letters: &[char], tap_xs: &[f32], tap_ys: &[f32]) -> f32 {
        let s = &self.inner;
        let mut smallest_gap = CLEAR_TAP_GAP;
        for ((&letter, &x), &y) in letters.iter().zip(tap_xs).zip(tap_ys) {
            let Some(hit) = Self::letter_index(&s.key_coords, letter).filter(|_| x >= 0.0) else { continue };
            let dist_sq = |key: usize| {
                s.key_coords[key].map(|(kx, ky)| ((kx - x) / s.scale_x).powi(2) + ((ky - y) / s.scale_y).powi(2))
            };
            let Some(own) = dist_sq(hit) else { continue };
            let nearest_other = (0..s.key_coords.len()).filter(|&key| key != hit).filter_map(dist_sq).fold(f32::INFINITY, f32::min);
            smallest_gap = smallest_gap.min(nearest_other - own);
        }
        1.0 - smallest_gap.max(0.0) / CLEAR_TAP_GAP
    }

    /// Suggestions for the typed letters; `prev_word` (lowercase, "" for none) is the word before
    /// them, whose usual successors win close calls.
    pub fn predict(
        &self,
        typed_word: &str,
        tap_xs: &[f32],
        tap_ys: &[f32],
        prev_word: &str,
        max_results: usize,
    ) -> Vec<String> {
        // Never panics across JNI: a call that finds the buffers in use gets fresh ones.
        let mut prediction = PREDICT_SCRATCH.with(|cell| match cell.try_borrow_mut() {
            Ok(mut scratch) => self.predict_with(&mut scratch, typed_word, tap_xs, tap_ys, prev_word, max_results),
            Err(_) => self.predict_with(
                &mut PredictScratch::default(),
                typed_word,
                tap_xs,
                tap_ys,
                prev_word,
                max_results,
            ),
        });
        let letters = typed_word.chars().count();
        // What a correction must score to be written over letters no dictionary knows.
        let unknown = if letters <= ACRONYM_MAX_LETTERS && Self::is_all_caps(typed_word) {
            f32::INFINITY
        } else if Self::starts_a_name(typed_word, prev_word) && self.inner.active_lang_mask & LANG_DE == 0 {
            self.unknown_word_score() + CAPITAL_MARGIN
        } else {
            self.unknown_word_score()
        };
        let rare = prediction.top_score < unknown + RARE_WORD_MARGIN
            && letters >= RARE_WORD_MIN_LETTERS
            && self.is_rare_word(typed_word, self.inner.active_lang_mask);
        let written = self
            .everyday_slip(typed_word)
            .or_else(|| self.accented_after(typed_word, prev_word))
            .or_else(|| rare.then(|| typed_word.to_string()))
            .or_else(|| {
                let form = self.unlisted_italian(typed_word)?;
                (form != typed_word || prediction.top_score < unknown + VERB_FORM_MARGIN).then_some(form)
            });
        if let Some(written) = written {
            prediction.words.retain(|w| *w != written);
            prediction.words.insert(0, written);
            prediction.words.truncate(max_results.max(1));
        } else if !prediction.spells_a_word {
            if let Some(mut elided) = self.predict_after_elision(typed_word, tap_xs, tap_ys, max_results) {
                if elided.first().is_some_and(|w| w != typed_word) {
                    // The rest alone does not know what the article goes with: "un'altr" begins
                    // "un'altra", which is listed whole, and not the commoner "altri". More letters
                    // away, a slip is likelier ("dell'aqua" is no "dell'aquario").
                    let begun = typed_word.to_lowercase().replace('\u{2019}', "'");
                    let lacks_a_letter = |w: &String| {
                        w.to_lowercase().strip_prefix(&begun).is_some_and(|left| left.chars().count() == 1)
                    };
                    if let Some(listed) = prediction.words.into_iter().find(lacks_a_letter) {
                        elided.retain(|w| w.replace('\u{2019}', "'") != listed);
                        elided.insert(0, listed);
                        elided.truncate(max_results.max(1));
                    }
                }
                return elided;
            }
            let mut best = prediction.top_score;
            if best < self.unknown_word_score() {
                if let Some(owned) = self.predict_possessive(typed_word, tap_xs, tap_ys, prev_word, max_results) {
                    return owned;
                }
            }
            if let Some((split, score)) = self.split_run_together(typed_word) {
                let confident = score >= unknown + SPLIT_AUTOCORRECT_MARGIN;
                let beats_word = score > best + SPLIT_OVER_WORD_MARGIN;
                let at = if beats_word && (confident || best < unknown) { 0 } else { 1.min(prediction.words.len()) };
                prediction.words.insert(at, split);
                if confident {
                    best = best.max(score);
                }
            }
            if !prediction.words.is_empty() && best < unknown {
                prediction.words.insert(0, typed_word.to_string());
            }
            prediction.words.truncate(max_results.max(1));
        }
        self.apply_personal_override(prediction.words, max_results)
    }

    /// How the typed letters are read, for the diagnostics in Settings: the best candidates with
    /// their scores and dictionary counts, and the score an unknown word is kept at. Not on the
    /// typing path, so it allocates freely.
    pub fn explain(&self, typed_word: &str, prev_word: &str) -> String {
        use std::fmt::Write;
        let s = &self.inner;
        let mut sc = PredictScratch::default();
        let prediction = self.predict_with(&mut sc, typed_word, &[], &[], prev_word, 3);
        let mut out = String::new();
        let _ = writeln!(out, "spells a known word: {}", if prediction.spells_a_word { "yes" } else { "no" });
        let _ = writeln!(out, "unknown word kept below: {:.2}", self.unknown_word_score());
        let _ = writeln!(out, "candidate          score    count");
        for i in 0..sc.candidates.len().min(8) {
            let candidate = sc.candidates[i];
            if candidate.score == f32::NEG_INFINITY {
                break;
            }
            sc.spell(candidate.path);
            let freqs = s.word_freqs_of(&s.nodes[candidate.node_idx]);
            let count = freqs.map_or(0, |f| f.max_in(LANG_ALL));
            let name = if freqs.is_some_and(|f| f.is_name_in(s.active_lang_mask)) { " name" } else { "" };
            let _ = writeln!(out, "{:<16} {:>7.2} {:>8}{name}", sc.word, candidate.score, count);
        }
        let _ = write!(out, "bar: {}", self.predict(typed_word, &[], &[], prev_word, 3).join(" | "));
        out
    }

    /// A capital mid-sentence says the user means a name, as capitals throughout do; one at a
    /// sentence start is the keyboard's, and lowercase letters spell a name only by chance.
    fn starts_a_name(typed_word: &str, prev_word: &str) -> bool {
        typed_word.starts_with(char::is_uppercase) && (!prev_word.is_empty() || Self::is_all_caps(typed_word))
    }

    fn is_all_caps(word: &str) -> bool {
        word.chars().nth(1).is_some() && word.chars().all(|c| !c.is_alphabetic() || c.is_uppercase())
    }

    /// What a slip of `EVERYDAY_SLIPS` stands for, with the case it was typed in. One the user made
    /// a word of their own stays.
    fn everyday_slip(&self, typed: &str) -> Option<String> {
        let letters = || typed.chars().map(normalize_apostrophe).flat_map(char::to_lowercase);
        let &(_, _, meant) = EVERYDAY_SLIPS
            .iter()
            .find(|(lang, slip, _)| self.inner.active_lang_mask & lang != 0 && slip.chars().eq(letters()))
            .filter(|(_, slip, _)| self.lexicon_freqs(slip).is_none_or(|freqs| freqs.listed))?;
        Some(Self::with_case_of(typed, meant.to_string()))
    }

    /// The score typed letters spelling no word would have as a word of `UNKNOWN_WORD_P`.
    fn unknown_word_score(&self) -> f32 {
        let s = &self.inner;
        TYPING_FREQ_W * (UNKNOWN_WORD_P * s.active_total() + 1.0).ln()
            + Self::language_score_offset(s.active_lang_mask, s.active_lang_mask)
    }

    /// Beam search over the trie, one typed character per step, then short completions of the
    /// surviving prefixes. States carry an index into `sc.paths` instead of their spelling, so
    /// the search allocates nothing once the buffers have grown; only the results are spelled.
    fn predict_with(
        &self,
        sc: &mut PredictScratch,
        typed_word: &str,
        tap_xs: &[f32],
        tap_ys: &[f32],
        prev_word: &str,
        max_results: usize,
    ) -> Prediction {
        let s = &self.inner;
        sc.clear();
        sc.input.extend(typed_word.chars().map(normalize_apostrophe));
        if max_results == 0 || s.nodes.len() <= 1 || sc.input.is_empty() {
            return Prediction { words: Vec::new(), spells_a_word: true, top_score: f32::NEG_INFINITY };
        }

        let max_edits: u8 = match sc.input.len() {
            1 => 0,
            2..=5 => 1,
            _ => 2,
        };
        // Two letters hold too little to tell which one is missing or extra.
        let may_drop_letters = sc.input.len() > 2;
        sc.beam.push(BeamState { node_idx: 0, path: ROOT_PATH, cost: 0.0, rank: 0.0, edits: 0 });

        for step in 0..sc.input.len() {
            let typed_ch = sc.input[step];
            let tap = if step < tap_xs.len() && step < tap_ys.len() && tap_xs[step] >= 0.0 {
                Some((tap_xs[step], tap_ys[step]))
            } else {
                None
            };

            // Apostrophes are as optional as accents: "lho" also walks the trie as "l'ho".
            if step > 0 && typed_ch != '\'' {
                for i in 0..sc.beam.len() {
                    let state = sc.beam[i];
                    if let Some(apostrophe) = s.nodes[state.node_idx].find_child('\'') {
                        let path = sc.extend_path(state.path, '\'');
                        sc.beam.push(BeamState {
                            node_idx: apostrophe,
                            path,
                            cost: state.cost + APOSTROPHE_SKIP_COST,
                            ..state
                        });
                    }
                }
            }

            // An extra letter is a slip onto a key next to one meant, or a repeat ("ciaso", "cciao").
            // One far from both its neighbours ("lho" read as "lo") is no slip: it costs what
            // pressing a far key does.
            let neighbours = [step.checked_sub(1), Some(step + 1)];
            let extra_cost = neighbours
                .into_iter()
                .flatten()
                .filter_map(|i| sc.input.get(i))
                .map(|&neighbour| self.spatial_cost(tap, typed_ch, neighbour))
                .fold(f32::INFINITY, f32::min)
                .max(EXTRA_LETTER_COST);

            let typed_base = Self::base_char(typed_ch);
            let swapped_with = sc.input.get(step + 1).map(|&after| Self::base_char(after));
            let swaps_due = sc.swapped.len();
            sc.next.clear();
            for i in 0..sc.beam.len() {
                let state = sc.beam[i];
                let node = &s.nodes[state.node_idx];
                for (edge_ch, child_idx) in node.children() {
                    let is_same = typed_base == Self::base_char(edge_ch);
                    let sub_cost = self.spatial_cost(tap, typed_ch, edge_ch);
                    // A tap that landed near the key meant is no edit: its cost says how unlikely it is,
                    // and in a hurry most letters of a word may be such taps.
                    let is_near = tap.is_some() && sub_cost <= NEAR_TAP_MAX_COST;
                    let edits = if is_same || is_near { state.edits } else { state.edits + 1 };
                    if edits > max_edits {
                        continue;
                    }
                    let pos_weight = if step == 0 && !is_same { 1.35 } else { 1.0 };
                    let path = sc.extend_path(state.path, edge_ch);
                    sc.next.push(BeamState {
                        node_idx: child_idx,
                        path,
                        cost: state.cost + sub_cost * pos_weight,
                        rank: 0.0,
                        edits,
                    });
                }

                if state.edits < max_edits && may_drop_letters {
                    // A letter left out ("qundo", "iao"): the trie takes a step the typing skipped.
                    let skip_cost = if step == 0 { MISSING_LETTER_COST * 1.35 } else { MISSING_LETTER_COST };
                    for (edge_ch, child_idx) in node.children() {
                        let grandchild = s.nodes[child_idx].children().find(|&(ch, _)| Self::base_char(ch) == typed_base);
                        if let Some((next_ch, grandchild_idx)) = grandchild {
                            let via = sc.extend_path(state.path, edge_ch);
                            let path = sc.extend_path(via, next_ch);
                            sc.next.push(BeamState {
                                node_idx: grandchild_idx,
                                path,
                                cost: state.cost + skip_cost,
                                rank: 0.0,
                                edits: state.edits + 1,
                            });
                        }
                    }
                }

                if state.edits < max_edits && step > 0 && may_drop_letters {
                    // The typed character is extra: stay on this node.
                    sc.next.push(BeamState { cost: state.cost + extra_cost, edits: state.edits + 1, ..state });
                }

                if state.edits < max_edits && swapped_with.is_some_and(|after| after != typed_base) {
                    let swap_cost = if step == 0 { SWAPPED_LETTERS_COST * 1.35 } else { SWAPPED_LETTERS_COST };
                    for (edge_ch, child_idx) in node.children().filter(|&(ch, _)| Some(Self::base_char(ch)) == swapped_with) {
                        for (next_ch, node_idx) in s.nodes[child_idx].children().filter(|&(ch, _)| Self::base_char(ch) == typed_base) {
                            let via = sc.extend_path(state.path, edge_ch);
                            let path = sc.extend_path(via, next_ch);
                            sc.swapped.push(BeamState {
                                node_idx,
                                path,
                                cost: state.cost + swap_cost,
                                rank: 0.0,
                                edits: state.edits + 1,
                            });
                        }
                    }
                }
            }
            // Those that read this letter together with the one before, in the other order.
            sc.next.extend(sc.swapped.drain(..swaps_due));

            if sc.next.is_empty() && sc.swapped.is_empty() {
                // No word goes on with these letters. Left unpaid, "ciaooooo" would be a cheap "ciao".
                let unread = (sc.input.len() - step) as f32 * EXTRA_LETTER_COST;
                sc.beam.iter_mut().for_each(|state| state.cost += unread);
                break;
            }

            // One state per node (the same node always spells the same prefix): the cheapest.
            sc.next.sort_unstable_by(|a, b| a.node_idx.cmp(&b.node_idx).then(a.cost.total_cmp(&b.cost)));
            sc.next.dedup_by_key(|st| st.node_idx);
            for state in sc.next.iter_mut() {
                state.rank = state.cost - (s.nodes[state.node_idx].max_subtree_freq as f32 + 1.0).ln() * 0.22;
            }
            if sc.next.len() > PREDICT_BEAM_WIDTH {
                sc.next.select_nth_unstable_by(PREDICT_BEAM_WIDTH - 1, |a, b| {
                    a.rank.total_cmp(&b.rank).then(a.node_idx.cmp(&b.node_idx))
                });
                sc.next.truncate(PREDICT_BEAM_WIDTH);
            }
            std::mem::swap(&mut sc.beam, &mut sc.next);
        }

        for i in 0..sc.beam.len() {
            let state = sc.beam[i];
            self.collect_completions(sc, state.node_idx, state.path, state.cost, 0);
        }
        // A word reached from several states keeps its best score.
        sc.candidates.sort_unstable_by(|a, b| a.node_idx.cmp(&b.node_idx).then(b.score.total_cmp(&a.score)));
        sc.candidates.dedup_by_key(|c| c.node_idx);

        sc.typed_lower.extend(sc.input.iter().flat_map(|c| c.to_lowercase()));
        let after_prev = self.history.after(prev_word, s.active_lang_mask).filter(|after| after.total > 0);
        let corpus_next = self.pairs_after(prev_word);
        let inv_corpus_total = 1.0 / s.active_total();
        let mut spells_a_word = false;
        let mut spells_a_vouched_word = false;
        // The name these letters spell as they are, by index, and its score.
        let mut name: Option<(usize, f32)> = None;
        let title_case = sc.input.first().is_some_and(|c| c.is_uppercase());
        // Nobody types one by accident: "dov'e" is "dov'è", never "dove".
        let has_apostrophe = sc.input[..sc.input.len() - 1].contains(&'\'');
        let is_elision = typed_word
            .rsplit_once(|c| normalize_apostrophe(c) == '\'')
            .is_some_and(|(head, tail)| !tail.is_empty() && self.elides(head));
        let means_a_name = Self::starts_a_name(typed_word, prev_word);
        let typed_margin = TYPED_WORD_MARGIN * (1.0 - self.tap_doubt(&sc.input, tap_xs, tap_ys));
        for i in 0..sc.candidates.len() {
            let candidate = sc.candidates[i];
            sc.spell(candidate.path);
            let freqs = s.word_freqs_of(&s.nodes[candidate.node_idx]);
            // A removed dictionary word typed out in full is still a word: offered for no other
            // letters, but never autocorrected away. One only the user wrote is a slip again.
            if s.blocked_words.contains(sc.word.as_str())
                && !(sc.word == sc.typed_lower && freqs.is_some_and(|f| f.listed))
            {
                sc.candidates[i].score = f32::NEG_INFINITY;
                continue;
            }
            let Some(freqs) = freqs.filter(|f| f.mask & s.active_lang_mask != 0) else {
                continue;
            };
            // Only the pair counts: the user's single-word habits are already in the frequencies.
            let mut context = 0.0;
            if let Some(after) = &after_prev {
                let count = after.count(&sc.word);
                let p_corpus = freqs.max_in(s.active_lang_mask) as f32 * inv_corpus_total;
                context += UserHistory::excess(HISTORY_BIGRAM_W, count, after.total, p_corpus);
            }
            if let Some(lift) = corpus_next.and_then(|pairs| self.lift_of(&sc.word, pairs)) {
                context += (s.glide_params.bigram_w * lift).min(CORPUS_BIGRAM_MAX_BONUS);
            }
            sc.candidates[i].score += (context * TYPING_CONTEXT_W).clamp(0.0, TYPING_CONTEXT_MAX);
            if !skeleton(&sc.word).eq(skeleton(&sc.typed_lower)) {
                continue;
            }
            let drops_apostrophe = has_apostrophe && !sc.word.contains('\'');
            // "l'etto" is an article and a word, whatever "letto" is.
            if drops_apostrophe && is_elision {
                continue;
            }
            spells_a_word = true;
            let vouched = freqs.vouched & s.active_lang_mask != 0;
            spells_a_vouched_word |= vouched;
            if drops_apostrophe {
                continue;
            }
            let typed = sc.word == sc.typed_lower;
            let is_name = freqs.is_name_in(s.active_lang_mask) && !is_english_i(&sc.word);
            sc.candidates[i].margin = match (is_name && !means_a_name, typed) {
                (true, true) if title_case => CAPITAL_NAME_MARGIN,
                (true, true) => NAME_MARGIN,
                (true, false) => 0.0,
                (false, true) => SPELLED_WORD_MARGIN + typed_margin,
                (false, false) => SPELLED_WORD_MARGIN,
            };
            if is_name && typed {
                name = Some((i, sc.candidates[i].score));
            }
            sc.candidates[i].vouched = vouched;
        }
        // Once a vouched word spells the letters, only vouched words count as spelling them, and
        // beside a name only the more frequent ones ("Marco" is no "marcò"), or none if it is meant.
        for (i, candidate) in sc.candidates.iter_mut().enumerate() {
            let gives_way = name.is_some_and(|(at, score)| i != at && (means_a_name || candidate.score < score));
            if (candidate.vouched || !spells_a_vouched_word) && !gives_way {
                candidate.score += candidate.margin;
            }
        }

        sc.candidates.sort_unstable_by(|a, b| b.score.total_cmp(&a.score).then(a.node_idx.cmp(&b.node_idx)));
        let all_caps = Self::is_all_caps(typed_word);
        // Space writes the first word: a correction goes there before a completion.
        let as_whole_word = |c: &Candidate| c.score - WHOLE_WORD_COST * c.added as f32;
        let first = (0..sc.candidates.len())
            .max_by(|&a, &b| as_whole_word(&sc.candidates[a]).total_cmp(&as_whole_word(&sc.candidates[b])).then(b.cmp(&a)));
        let top_score = first.map_or(f32::NEG_INFINITY, |i| as_whole_word(&sc.candidates[i]));
        if let Some(first) = first.filter(|_| top_score >= self.unknown_word_score()) {
            sc.candidates[..=first].rotate_right(1);
        }
        let mut words = Vec::with_capacity(max_results);
        for i in 0..sc.candidates.len() {
            let candidate = sc.candidates[i];
            if words.len() == max_results || candidate.score == f32::NEG_INFINITY {
                break;
            }
            sc.spell(candidate.path);
            words.push(if all_caps {
                sc.word.to_uppercase()
            } else if title_case || is_english_i(&sc.word) {
                let mut chars = sc.word.chars();
                chars.next().map_or_else(String::new, |first| first.to_uppercase().chain(chars).collect())
            } else {
                sc.word.clone()
            });
        }
        Prediction { words, spells_a_word, top_score }
    }

    /// An Italian or French apostrophe that spells no word is an elision ("dell'acqua", "j'aime"):
    /// the word after it is predicted on its own, so the article in front is never corrected away.
    /// In other languages it is a letter like any other ("didn'r" is "didn't"), so beside English
    /// only the words that do get shortened count: "Ken's" is no "ken'" before a "si".
    fn predict_after_elision(
        &self,
        typed_word: &str,
        tap_xs: &[f32],
        tap_ys: &[f32],
        max_results: usize,
    ) -> Option<Vec<String>> {
        if self.inner.active_lang_mask & (LANG_IT | LANG_FR) == 0 {
            return None;
        }
        let (head, tail) = typed_word.rsplit_once(|c| normalize_apostrophe(c) == '\'')?;
        let mark = &typed_word[head.len()..typed_word.len() - tail.len()];
        let beside_english = self.inner.active_lang_mask & LANG_EN != 0;
        if tail.is_empty() || (beside_english && ENGLISH_ENDINGS.iter().any(|end| end.eq_ignore_ascii_case(tail))) {
            return None;
        }
        let article = match self.elided_meant(head, tap_xs, tap_ys) {
            Some(meant) => meant,
            None if beside_english && !self.elides(head) => return None,
            None => head,
        };
        let tail_start = head.chars().count() + 1;
        let tail_xs = tap_xs.get(tail_start..).unwrap_or(&[]);
        let tail_ys = tap_ys.get(tail_start..).unwrap_or(&[]);
        let words = self.predict(tail, tail_xs, tail_ys, &format!("{}'", article.to_lowercase()), max_results);
        Some(words.into_iter().map(|w| format!("{article}{mark}{w}")).collect())
    }

    /// An English possessive no dictionary lists ("Yumi's"): its owner is what may need correcting.
    fn predict_possessive(
        &self,
        typed_word: &str,
        tap_xs: &[f32],
        tap_ys: &[f32],
        prev_word: &str,
        max_results: usize,
    ) -> Option<Vec<String>> {
        if self.inner.active_lang_mask & LANG_EN == 0 {
            return None;
        }
        let owner = ["'s", "\u{2019}s"].iter().find_map(|end| typed_word.strip_suffix(end))?;
        let ending = &typed_word[owner.len()..];
        let owners = self.predict(owner, tap_xs, tap_ys, prev_word, max_results);
        (!owners.is_empty()).then(|| owners.into_iter().map(|w| format!("{w}{ending}")).collect())
    }

    /// Whether `head` is a word one of the active languages writes shortened before an apostrophe.
    fn elides(&self, head: &str) -> bool {
        let mask = self.inner.active_lang_mask;
        let is_head = |word: &&str| word.eq_ignore_ascii_case(head);
        (mask & LANG_IT != 0 && ELIDED.iter().any(is_head)) || (mask & LANG_FR != 0 && FRENCH_ELIDED.iter().any(is_head))
    }

    /// The shortened word (lowercase) a slip turned into `head` ("dwll'" for "dell'"), if it is one.
    fn elided_meant(&self, head: &str, tap_xs: &[f32], tap_ys: &[f32]) -> Option<&'static str> {
        if self.inner.active_lang_mask & LANG_IT == 0 || ELIDED.contains(&head) || !head.chars().all(char::is_lowercase) {
            return None;
        }
        let cost = |word: &str| -> Option<f32> {
            let mut slips = 0;
            let mut cost = 0.0;
            for (i, (typed, meant)) in head.chars().zip(word.chars()).enumerate() {
                let tap = tap_xs.get(i).zip(tap_ys.get(i)).filter(|(x, _)| **x >= 0.0).map(|(x, y)| (*x, *y));
                slips += (typed != meant) as usize;
                cost += self.spatial_cost(tap, typed, meant);
            }
            (slips == 1 && cost <= ELISION_SLIP_MAX_COST).then_some(cost)
        };
        let letters = head.chars().count();
        ELIDED
            .iter()
            .filter(|word| word.chars().count() == letters)
            .filter_map(|&word| Some((cost(word)?, word)))
            .min_by(|a, b| a.0.total_cmp(&b.0))
            .map(|(_, word)| word)
    }

    /// Scores the word at `node_idx` and the words up to `PREDICT_COMPLETION_CHARS` letters
    /// further down its three most frequent branches.
    fn collect_completions(&self, sc: &mut PredictScratch, node_idx: usize, path: u32, cost: f32, depth: usize) {
        let s = &self.inner;
        let node = &s.nodes[node_idx];
        if let Some(freqs) = s.word_freqs_of(node) {
            // A word of an inactive language still shows, with its own frequency and a penalty.
            let freq = if freqs.max_in(s.active_lang_mask) == 0 {
                freqs.max_in(LANG_ALL) as f32
            } else {
                freqs.likeliest_in(s.active_lang_mask, &self.lang_weights)
            };
            let freq_bonus = (freq + 1.0).ln() * TYPING_FREQ_W;
            let lang_bonus = Self::language_score_offset(s.active_lang_mask, freqs.mask);
            let completion_penalty = depth as f32 * COMPLETED_LETTER_COST;
            let score = freq_bonus + lang_bonus - cost * SLIP_W - completion_penalty;
            sc.candidates.push(Candidate { node_idx, path, score, margin: 0.0, vouched: false, added: depth as u8 });
        }
        if depth >= PREDICT_COMPLETION_CHARS {
            return;
        }

        // Most frequent subtrees first; on ties the earlier child, as a stable sort would.
        let mut best: [Option<(u32, usize, char)>; 3] = [None; 3];
        for (ch, child_idx) in node.children() {
            let freq = s.nodes[child_idx].max_subtree_freq;
            if let Some(at) = best.iter().position(|b| b.is_none_or(|(f, _, _)| freq > f)) {
                best.copy_within(at..2, at + 1);
                best[at] = Some((freq, child_idx, ch));
            }
        }
        for (_, child_idx, ch) in best.into_iter().flatten() {
            let child_path = sc.extend_path(path, ch);
            self.collect_completions(sc, child_idx, child_path, cost, depth + 1);
        }
    }
}
