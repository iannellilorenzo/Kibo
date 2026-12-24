//! The search behind a typed word's suggestions: a beam over the trie, one typed letter per step,
//! then short completions of the prefixes left. States carry an index into `PredictScratch::paths`
//! instead of their spelling, so it allocates nothing once the buffers have grown.

use super::taps::{Taps, NEIGHBOUR_TAP_COST, NEIGHBOUR_TAP_W};
use super::*;

/// Typed-word beam width and how many letters a completion may add.
const BEAM_WIDTH: usize = 56;
const COMPLETION_LETTERS: u8 = 3;
/// How many of the ways a prefix goes on are followed to complete it.
const COMPLETION_BRANCHES: usize = 3;
/// Converts the cost of slips into the scale of `TYPING_FREQ_W`.
const SLIP_W: f32 = 1.6;
/// The first letter is the one people miss the least: slips there cost this much more.
const FIRST_LETTER_W: f32 = 1.35;
/// An apostrophe the user did not type ("lho" for "l'ho") costs a little, so a word without it
/// still wins a tie.
const APOSTROPHE_SKIP_COST: f32 = 0.15;
/// A typed letter that belongs to no letter of the word: at least this, more when it is no slip.
const EXTRA_LETTER_COST: f32 = 1.25;
/// A letter left out of the word costs about what one typed too many does.
const MISSING_LETTER_COST: f32 = 1.3;
/// Two letters typed in each other's place ("qunado").
const SWAPPED_LETTERS_COST: f32 = 1.3;
/// Up to this cost a tap is imprecise rather than wrong, and does not count among the edits a word
/// may need: it landed a fifth of a key or more off the middle of the key hit, towards the one meant.
const NEAR_TAP_MAX_COST: f32 = NEIGHBOUR_TAP_COST + 0.6 * NEIGHBOUR_TAP_W;
/// What each letter completing a word costs.
const COMPLETED_LETTER_COST: f32 = 0.38;
/// `PredictScratch::paths` index of the empty prefix.
const ROOT_PATH: u32 = u32::MAX;

/// A prefix the typed letters may stand for.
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

impl BeamState {
    const START: BeamState = BeamState { node_idx: 0, path: ROOT_PATH, cost: 0.0, rank: 0.0, edits: 0 };

    /// This state with `cost` more paid for one more edit.
    fn edited(self, cost: f32) -> Self {
        Self { cost: self.cost + cost, edits: self.edits + 1, ..self }
    }
}

/// A word the typed letters may stand for.
#[derive(Clone, Copy, Debug)]
pub(super) struct Candidate {
    pub(super) node_idx: usize,
    pub(super) path: u32,
    pub(super) score: f32,
    /// What the candidate earns by spelling the typed letters (`SPELLED_WORD_MARGIN`...).
    pub(super) margin: f32,
    pub(super) vouched: bool,
    /// Letters the candidate adds past the ones typed.
    pub(super) added: u8,
}

/// `predict` runs on every key press, so its buffers live per thread and keep their capacity.
#[derive(Default)]
pub(super) struct PredictScratch {
    /// The typed letters, and the same in lowercase.
    pub(super) input: Vec<char>,
    pub(super) typed_lower: String,
    /// Prefix spellings as (parent path, last character) links, shared by all states.
    paths: Vec<(u32, char)>,
    beam: Vec<BeamState>,
    next: Vec<BeamState>,
    /// Prefixes that also take the next typed letter, swapped with this one: they join `next` with it.
    swapped: Vec<BeamState>,
    pub(super) candidates: Vec<Candidate>,
    chars: Vec<char>,
    /// The word last spelled out.
    pub(super) word: String,
}

impl PredictScratch {
    /// Forgets the last word and takes in `typed`.
    pub(super) fn start(&mut self, typed: &str) {
        self.input.clear();
        self.input.extend(typed.chars().map(normalize_apostrophe));
        self.typed_lower.clear();
        self.typed_lower.extend(self.input.iter().flat_map(|c| c.to_lowercase()));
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
    pub(super) fn spell(&mut self, mut path: u32) {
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

/// The typed letter a step of the search reads.
struct Letter {
    ch: char,
    base: char,
    tap: Option<Point>,
    /// The base letter typed after this one.
    after: Option<char>,
    /// Weight of the slips made here.
    slip_w: f32,
    /// What it costs to take this letter for one typed by accident.
    extra_cost: f32,
}

impl PredictorEngine {
    /// Fills `sc.candidates` with the words the letters of `sc` may stand for, each once and scored
    /// by how frequent it is and how many slips it takes.
    pub(super) fn find_candidates(&self, sc: &mut PredictScratch, taps: Taps) {
        self.walk_letters(sc, taps);
        for i in 0..sc.beam.len() {
            let BeamState { node_idx, path, cost, .. } = sc.beam[i];
            self.collect_completions(sc, node_idx, path, cost, 0);
        }
        // A word reached from several states keeps its best score.
        sc.candidates.sort_unstable_by(|a, b| a.node_idx.cmp(&b.node_idx).then(b.score.total_cmp(&a.score)));
        sc.candidates.dedup_by_key(|c| c.node_idx);
    }

    /// Leaves in `sc.beam` the prefixes that all the typed letters may stand for.
    fn walk_letters(&self, sc: &mut PredictScratch, taps: Taps) {
        let max_edits: u8 = match sc.input.len() {
            1 => 0,
            2..=5 => 1,
            _ => 2,
        };
        // Two letters hold too little to tell which one is missing or extra.
        let may_drop_letters = sc.input.len() > 2;
        sc.beam.push(BeamState::START);

        for step in 0..sc.input.len() {
            let letter = self.letter_at(&sc.input, step, taps);
            if step > 0 && letter.ch != '\'' {
                self.skip_apostrophes(sc);
            }
            let swaps_due = sc.swapped.len();
            sc.next.clear();
            for i in 0..sc.beam.len() {
                let state = sc.beam[i];
                self.read_letter(sc, state, &letter, max_edits);
                if state.edits == max_edits {
                    continue;
                }
                if may_drop_letters {
                    self.read_past_missing_letter(sc, state, &letter);
                    if step > 0 {
                        sc.next.push(state.edited(letter.extra_cost));
                    }
                }
                self.read_swapped(sc, state, &letter);
            }
            // Those that read this letter together with the one before, in the other order.
            sc.next.extend(sc.swapped.drain(..swaps_due));

            if sc.next.is_empty() && sc.swapped.is_empty() {
                // No word goes on with these letters. Left unpaid, "ciaooooo" would be a cheap "ciao".
                let unread = (sc.input.len() - step) as f32 * EXTRA_LETTER_COST;
                sc.beam.iter_mut().for_each(|state| state.cost += unread);
                break;
            }
            self.keep_likeliest(&mut sc.next);
            std::mem::swap(&mut sc.beam, &mut sc.next);
        }
    }

    fn letter_at(&self, input: &[char], step: usize, taps: Taps) -> Letter {
        let ch = input[step];
        let tap = taps.at(step);
        // An extra letter is a slip onto a key next to one meant, or a repeat ("ciaso", "cciao").
        // One far from both its neighbours ("lho" read as "lo") is no slip: it costs what
        // pressing a far key does.
        let neighbours = [step.checked_sub(1), Some(step + 1)];
        let extra_cost = neighbours
            .into_iter()
            .flatten()
            .filter_map(|i| input.get(i))
            .map(|&neighbour| self.spatial_cost(tap, ch, neighbour))
            .fold(f32::INFINITY, f32::min)
            .max(EXTRA_LETTER_COST);
        Letter {
            ch,
            base: base_char(ch),
            tap,
            after: input.get(step + 1).map(|&after| base_char(after)),
            slip_w: if step == 0 { FIRST_LETTER_W } else { 1.0 },
            extra_cost,
        }
    }

    /// Apostrophes are as optional as accents: "lho" also walks the trie as "l'ho".
    fn skip_apostrophes(&self, sc: &mut PredictScratch) {
        for i in 0..sc.beam.len() {
            let state = sc.beam[i];
            if let Some(node_idx) = self.inner.nodes[state.node_idx].find_child('\'') {
                let path = sc.extend_path(state.path, '\'');
                sc.beam.push(BeamState { node_idx, path, cost: state.cost + APOSTROPHE_SKIP_COST, ..state });
            }
        }
    }

    /// Takes the typed letter for each one that may come next.
    fn read_letter(&self, sc: &mut PredictScratch, state: BeamState, letter: &Letter, max_edits: u8) {
        for (ch, node_idx) in self.inner.nodes[state.node_idx].children() {
            let cost = self.spatial_cost(letter.tap, letter.ch, ch);
            // A tap that landed near the key meant is no edit: its cost says how unlikely it is,
            // and in a hurry most letters of a word may be such taps.
            let is_near = letter.tap.is_some() && cost <= NEAR_TAP_MAX_COST;
            let edits = if is_near || base_char(ch) == letter.base { state.edits } else { state.edits + 1 };
            if edits <= max_edits {
                let path = sc.extend_path(state.path, ch);
                sc.next.push(BeamState { node_idx, path, cost: state.cost + cost * letter.slip_w, edits, ..state });
            }
        }
    }

    /// A letter left out ("qundo", "iao"): the trie takes a step the typing skipped.
    fn read_past_missing_letter(&self, sc: &mut PredictScratch, state: BeamState, letter: &Letter) {
        let nodes = &self.inner.nodes;
        let state = state.edited(MISSING_LETTER_COST * letter.slip_w);
        for (missing, child) in nodes[state.node_idx].children() {
            if let Some((ch, node_idx)) = nodes[child].children().find(|&(ch, _)| base_char(ch) == letter.base) {
                let via = sc.extend_path(state.path, missing);
                let path = sc.extend_path(via, ch);
                sc.next.push(BeamState { node_idx, path, ..state });
            }
        }
    }

    /// Reads this letter and the next in the other order, when they differ.
    fn read_swapped(&self, sc: &mut PredictScratch, state: BeamState, letter: &Letter) {
        let Some(after) = letter.after.filter(|&after| after != letter.base) else { return };
        let nodes = &self.inner.nodes;
        let state = state.edited(SWAPPED_LETTERS_COST * letter.slip_w);
        for (first, child) in nodes[state.node_idx].children().filter(|&(ch, _)| base_char(ch) == after) {
            for (second, node_idx) in nodes[child].children().filter(|&(ch, _)| base_char(ch) == letter.base) {
                let via = sc.extend_path(state.path, first);
                let path = sc.extend_path(via, second);
                sc.swapped.push(BeamState { node_idx, path, ..state });
            }
        }
    }

    /// Cuts the states to one per node (the same node always spells the same prefix), the cheapest,
    /// and to the best `BEAM_WIDTH` of them.
    fn keep_likeliest(&self, states: &mut Vec<BeamState>) {
        states.sort_unstable_by(|a, b| a.node_idx.cmp(&b.node_idx).then(a.cost.total_cmp(&b.cost)));
        states.dedup_by_key(|state| state.node_idx);
        for state in states.iter_mut() {
            state.rank = state.cost - (self.inner.nodes[state.node_idx].max_subtree_freq as f32 + 1.0).ln() * 0.22;
        }
        if states.len() > BEAM_WIDTH {
            states.select_nth_unstable_by(BEAM_WIDTH - 1, |a, b| {
                a.rank.total_cmp(&b.rank).then(a.node_idx.cmp(&b.node_idx))
            });
            states.truncate(BEAM_WIDTH);
        }
    }

    /// Scores the word at `node_idx` and the words up to `COMPLETION_LETTERS` letters
    /// further down its most frequent branches; `added` letters led here from the ones typed.
    fn collect_completions(&self, sc: &mut PredictScratch, node_idx: usize, path: u32, cost: f32, added: u8) {
        let s = &self.inner;
        let node = &s.nodes[node_idx];
        if let Some(freqs) = s.word_freqs_of(node) {
            // A word of an inactive language still shows, with its own frequency and a penalty.
            let freq = if freqs.max_in(s.active_lang_mask) == 0 {
                freqs.max_in(LANG_ALL) as f32
            } else {
                freqs.likeliest_in(s.active_lang_mask, &self.lang_weights)
            };
            let score = (freq + 1.0).ln() * TYPING_FREQ_W + Self::language_score_offset(s.active_lang_mask, freqs.mask)
                - cost * SLIP_W
                - added as f32 * COMPLETED_LETTER_COST;
            sc.candidates.push(Candidate { node_idx, path, score, margin: 0.0, vouched: false, added });
        }
        if added == COMPLETION_LETTERS {
            return;
        }

        // Most frequent subtrees first; on ties the earlier child, as a stable sort would.
        let mut best: [Option<(u32, usize, char)>; COMPLETION_BRANCHES] = [None; COMPLETION_BRANCHES];
        for (ch, child_idx) in node.children() {
            let freq = s.nodes[child_idx].max_subtree_freq;
            if let Some(at) = best.iter().position(|b| b.is_none_or(|(f, _, _)| freq > f)) {
                best.copy_within(at..COMPLETION_BRANCHES - 1, at + 1);
                best[at] = Some((freq, child_idx, ch));
            }
        }
        for (_, child_idx, ch) in best.into_iter().flatten() {
            let child_path = sc.extend_path(path, ch);
            self.collect_completions(sc, child_idx, child_path, cost, added + 1);
        }
    }
}
