//! The word engine: one trie of every dictionary word, read by [typing] for typed words and by
//! [glide] for swipes, built by [dictionary], and adapted to the user by [history].

use std::cell::RefCell;
use std::cmp::Ordering;
use std::collections::{HashMap, HashSet};
use std::sync::Arc;

pub const LANG_IT: u8 = 1 << 0;
pub const LANG_EN: u8 = 1 << 1;
pub const LANG_ES: u8 = 1 << 2;
pub const LANG_DE: u8 = 1 << 3;
pub const LANG_FR: u8 = 1 << 4;
pub const LANG_ALL: u8 = LANG_IT | LANG_EN | LANG_ES | LANG_DE | LANG_FR;
/// One frequency slot per language bit above.
const LANG_COUNT: usize = 5;

mod aosp_dict;
mod dictionary;
mod glide;
mod glide_calibration;
#[cfg(test)]
mod glide_eval;
mod history;
mod italian;
mod keys;
mod sentence;
pub mod shared;
mod spelling;
mod tap_habits;
#[cfg(test)]
mod tests;
mod text;
mod typing;
#[cfg(test)]
mod typing_eval;
mod word_list;
mod words;

use glide::GlideParams;
use history::UserHistory;
use keys::*;
use tap_habits::TapHabits;
use text::*;
use words::*;

/// Above any dictionary's: a word the user added wins wherever the letters allow it.
const PERSONAL_WORD_FREQ: u32 = 50_000_000;

/// The frequency slots of the languages in `mask`.
fn langs_in(mask: u8) -> impl Iterator<Item = usize> {
    (0..LANG_COUNT).filter(move |bit| mask & (1 << bit) != 0)
}

/// A mask of no language stands for all of them.
fn or_all(lang_mask: u8) -> u8 {
    if lang_mask == 0 { LANG_ALL } else { lang_mask }
}

#[derive(Clone, Debug)]
struct PredictorState {
    nodes: Trie,
    words: Words,
    key_coords: KeyCoords,
    scale_x: f32,
    scale_y: f32,
    glide_buckets: HashMap<(char, char), Vec<DictEntry>>,
    personal_words: Vec<(String, u8)>,
    /// Names the user has contacts by, by their lowercase: how they are written, and the languages with
    /// no everyday word spelled the same.
    contact_names: HashMap<String, (String, u8)>,
    active_lang_mask: u8,
    /// Sum of glide frequencies per language bit, to turn a frequency into a probability.
    lang_totals: [u64; LANG_COUNT],
    /// Likely next words from binary dictionaries and the built-in pairs, keyed by previous word and
    /// sorted by hash.
    corpus_bigrams: HashMap<String, Vec<CorpusBigram>>,
    /// The likeliest words after a previous word, best first: (index in `successor_words`,
    /// ln P(next | prev), languages). Only these few are spelled out, for next-word suggestions.
    corpus_successors: HashMap<String, Vec<(u32, f32, u8)>>,
    successor_words: Vec<Box<str>>,
    /// Lowercase words the user removed from suggestions; they survive dictionary reloads.
    blocked_words: HashSet<String>,
    /// Lowercase words that only the prediction folds into their accented twin: not misspelled.
    folded_but_right: HashSet<String>,
    /// `word_hash` of the words too rare to suggest, sorted, by language bit: enough to leave them as
    /// written, at a small part of the memory of a word that can be suggested and swiped.
    rare_words: [Vec<u64>; LANG_COUNT],
    /// Hashes, sorted, of the words (lowercase) a German dictionary has only with a capital.
    german_nouns: Vec<u64>,
    /// Whether letters typed without a space may be read as two words ("ciaocome").
    split_words: bool,
    glide_params: GlideParams,
    /// Where this user's finger lands relative to the keys, in key units: subtracted from swipes.
    glide_offset: (f32, f32),
}

#[derive(Clone, Copy, Debug)]
struct CorpusBigram {
    /// `word_hash` of the next word: a pair list then costs a few bytes per entry, not a String.
    next_hash: u64,
    /// ln P(next | prev) - ln P(next), in nats.
    lift: f32,
    lang_mask: u8,
}

/// The locale an AOSP binary dictionary declares, such as "it" or "en_US".
pub fn aosp_dictionary_locale(bytes: &[u8]) -> Option<String> {
    aosp_dict::locale(bytes)
}

/// Words in an AOSP binary dictionary, or None if the engine cannot read it.
pub fn aosp_dictionary_word_count(bytes: &[u8]) -> Option<usize> {
    aosp_dict::parse(bytes).ok().map(|d| d.words.len())
}

impl PredictorState {
    /// The frequencies of the word `node` ends, if it ends one.
    fn word_freqs_of(&self, node: usize) -> Option<&LangFreqs> {
        self.words.freqs.get(self.nodes.word_at(node)? as usize)
    }

    /// How `word` (lowercase) is written if it is a contact's name, and nothing else in the languages in use.
    fn contact_name(&self, word: &str) -> Option<&str> {
        let (name, mask) = self.contact_names.get(word)?;
        (self.active_lang_mask & !mask == 0).then_some(name)
    }

    fn add_lang_total(&mut self, freq: u32, lang_mask: u8) {
        for bit in langs_in(lang_mask) {
            self.lang_totals[bit] += freq as u64;
        }
    }

    /// The frequency of `entry` under the active languages only, so a word common in an inactive language
    /// ("mesa" in Spanish) does not outrank its look-alikes in the active one ("messa").
    /// Never above `DictEntry::freq`, which keeps the bucket order a valid pruning bound.
    fn active_freq(&self, entry: &DictEntry) -> u32 {
        if entry.is_personal {
            return entry.freq;
        }
        self.words.freqs[entry.word as usize].max_in(self.active_lang_mask)
    }

    /// Denominator matching `active_freq`, which also takes the max over languages.
    fn active_total(&self) -> f32 {
        langs_in(self.active_lang_mask).map(|bit| self.lang_totals[bit]).max().unwrap_or(0).max(1) as f32
    }
}

#[derive(Clone)]
pub struct PredictorEngine {
    inner: Arc<PredictorState>,
    history: UserHistory,
    /// How far the last words written speak for each language: 1 for the likeliest, less for others.
    lang_weights: [f32; LANG_COUNT],
    /// Outside `inner`, like the history: learning at every word must not copy the dictionaries.
    tap_habits: TapHabits,
}

impl PredictorEngine {
    pub fn new() -> Self {
        let mut state = PredictorState {
            nodes: Trie::new(),
            words: Words::default(),
            key_coords: [None; KEY_SLOTS],
            scale_x: 0.105,
            scale_y: 0.215,
            glide_buckets: HashMap::new(),
            personal_words: Vec::new(),
            contact_names: HashMap::new(),
            active_lang_mask: LANG_IT,
            lang_totals: [0; LANG_COUNT],
            corpus_bigrams: HashMap::new(),
            corpus_successors: HashMap::new(),
            successor_words: Vec::new(),
            blocked_words: HashSet::new(),
            folded_but_right: HashSet::new(),
            rare_words: Default::default(),
            german_nouns: Vec::new(),
            split_words: true,
            glide_params: GlideParams::default(),
            glide_offset: (0.0, 0.0),
        };
        state.install_default_qwerty_geometry();
        Self {
            inner: Arc::new(state),
            history: UserHistory::default(),
            lang_weights: [1.0; LANG_COUNT],
            tap_habits: TapHabits::default(),
        }
    }

    /// Replaces the user history with `prev\tword\tcount\tlanguage mask` lines. Lines without
    /// a mask predate per-language history and count in every language.
    pub fn load_history(&mut self, tsv: &str) {
        self.history = UserHistory::default();
        for line in tsv.lines() {
            let mut cols = line.split('\t');
            let (Some(prev), Some(word), Some(count)) = (cols.next(), cols.next(), cols.next()) else {
                continue;
            };
            let mask = cols
                .next()
                .and_then(|m| m.trim().parse::<u8>().ok())
                .map(|m| m & LANG_ALL)
                .filter(|&m| m != 0)
                .unwrap_or(LANG_ALL);
            if let Ok(count) = count.trim().parse::<i32>() {
                self.record_history_in(prev, word, count, mask);
            }
        }
    }

    /// Counts `word` in the active languages; `delta` is negative when the user rejects a word
    /// the decoder committed.
    pub fn record_history(&mut self, prev: &str, word: &str, delta: i32) {
        self.record_history_in(prev, word, delta, self.inner.active_lang_mask);
    }

    fn record_history_in(&mut self, prev: &str, word: &str, delta: i32, lang_mask: u8) {
        let clean = |w: &str| w.trim().chars().map(normalize_apostrophe).flat_map(char::to_lowercase).collect::<String>();
        self.history.record(&clean(prev), &clean(word), delta, lang_mask);
    }

    pub fn set_active_language_mask(&mut self, mask: u8) {
        let effective = if mask == 0 { LANG_IT } else { mask };
        if self.inner.active_lang_mask != effective {
            Arc::make_mut(&mut self.inner).active_lang_mask = effective;
            self.lang_weights = [1.0; LANG_COUNT];
        }
    }

    #[cfg(test)]
    pub fn get_indexed_word_count(&self) -> usize {
        self.inner.words.len()
    }

    pub fn set_blocked_words<'a>(&mut self, words: impl Iterator<Item = &'a str>) {
        let words: HashSet<String> = words
            .map(str::trim)
            .filter(|w| !w.is_empty())
            .map(|w| w.chars().flat_map(char::to_lowercase).collect())
            .collect();
        if self.inner.blocked_words != words {
            Arc::make_mut(&mut self.inner).blocked_words = words;
        }
    }

    pub fn set_split_words(&mut self, enabled: bool) {
        if self.inner.split_words != enabled {
            Arc::make_mut(&mut self.inner).split_words = enabled;
        }
    }

    /// Takes from `current` what is set on an engine rather than loaded into it.
    fn adopt_settings(&mut self, current: &Self) {
        self.set_key_coords(current.inner.key_coords);
        self.lang_weights = current.lang_weights;
        self.tap_habits.clone_from(&current.tap_habits);
        let from = &current.inner;
        let s = Arc::make_mut(&mut self.inner);
        s.active_lang_mask = from.active_lang_mask;
        s.split_words = from.split_words;
        s.glide_params = from.glide_params;
        s.glide_offset = from.glide_offset;
        if s.blocked_words != from.blocked_words {
            s.blocked_words.clone_from(&from.blocked_words);
        }
    }

    /// Gives back the room the largest lists grew past a big dictionary. Some stays for the words the
    /// user adds: without it the first one learned would copy the whole list, during a key press.
    fn shrink(&mut self) {
        const SPARE_NODES: usize = 16_384;
        let s = Arc::make_mut(&mut self.inner);
        s.nodes.shrink_to(s.nodes.len() + SPARE_NODES);
        s.words.shrink(SPARE_NODES / 4);
        s.glide_buckets.values_mut().for_each(Vec::shrink_to_fit);
    }

    pub fn add_personal_word(&mut self, raw_word: &str, lang_mask: u8) {
        let clean = raw_word.trim().trim_start_matches('\u{feff}');
        if clean.is_empty() {
            return;
        }
        let mask = or_all(lang_mask);
        let s = Arc::make_mut(&mut self.inner);
        s.personal_words.retain(|(w, _)| !w.eq_ignore_ascii_case(clean));
        s.personal_words.push((clean.to_string(), mask));
        s.insert_word(clean, PERSONAL_WORD_FREQ, mask, true);
    }

    /// Writes the user's own words and contacts as they spelled them, best in the languages in use.
    fn with_personal_spellings(&self, words: Vec<String>, max_results: usize) -> Vec<String> {
        let s = &self.inner;
        if s.personal_words.is_empty() && s.contact_names.is_empty() && s.active_lang_mask & LANG_DE == 0 {
            return words;
        }
        let mut out: Vec<String> = Vec::with_capacity(max_results);
        for word in words {
            let mut spellings = s.personal_words.iter().filter(|(own, _)| own.eq_ignore_ascii_case(&word));
            let first = spellings.clone().next();
            let own = spellings.find(|(_, mask)| mask & s.active_lang_mask != 0).or(first);
            let word = match (own, s.contact_name(&word)) {
                (Some((own, _)), _) => own.clone(),
                (None, Some(name)) => name.to_string(),
                _ if s.is_german_noun(&word) => capitalized(&word),
                _ => word,
            };
            if !out.contains(&word) {
                out.push(word);
            }
        }
        out.truncate(max_results);
        out
    }

    /// What a word gains by belonging to a language in use, or loses by not.
    #[inline]
    fn language_score_offset(active_lang_mask: u8, lang_mask: u8) -> f32 {
        if lang_mask & active_lang_mask != 0 { 1.65 } else { -1.15 }
    }
}
