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
mod sentence;
mod spelling;
pub mod shared;
#[cfg(test)]
mod tests;
mod typing;
#[cfg(test)]
mod typing_eval;

use history::UserHistory;

const GLIDE_SAMPLE_STEP: f32 = 0.26;
/// Keeps every per-key visit set in one `u64`.
const GLIDE_MAX_SAMPLES: usize = 52;
const GLIDE_MAX_LETTERS_PER_STEP: usize = 3;
const GLIDE_ENDPOINT_RADIUS_SQ: f32 = 1.9 * 1.9;
const GLIDE_PERSONAL_BONUS: f32 = 5.5;
const GLIDE_MISSING_KEY: (f32, f32) = (1.0e3, 1.0e3);
/// Letters that may have a key of their own after a-z (Spanish ñ, German umlauts, ...). A word's
/// letter only uses that slot when the layout has the key; otherwise it falls back to its base
/// letter's key (ñ -> n), as accented letters always do. Each needs an a-z base letter, since glide
/// buckets are keyed by base letters.
const EXTRA_KEYS: [char; 5] = ['ñ', 'ä', 'ö', 'ü', 'ç'];
const KEY_SLOTS: usize = 26 + EXTRA_KEYS.len();
/// Half-width (keys of arc length) of the window used to measure local sample density.
const GLIDE_PAUSE_WINDOW: f32 = 0.3;
/// A stretch drawn this many times slower than the gesture's median counts as a full pause.
const GLIDE_PAUSE_FULL_RATIO: f32 = 4.0;
/// Caps the pause penalty: past ~1 key the pause clearly belongs to another letter.
const GLIDE_PAUSE_MAX_DIST_SQ: f32 = 1.5 * 1.5;
/// How far a pause goes on counting, in full ones on a log scale: past it no longer stop is told apart.
const GLIDE_STOP_MAX: f32 = 3.0;
/// A finger that stopped this near a letter's center (squared, in keys) meant that letter.
const GLIDE_STOP_AIM_SQ: f32 = 0.5 * 0.5;
/// Suggestions the bar has room for.
const BAR_SLOTS: usize = 3;
/// A rarer word on the keys of the one swiped does not deserve one of the `BAR_SLOTS`.
const TWIN_MIN_FREQ: u32 = 300;

/// Weight of ln(1 + times the user committed the word).
const HISTORY_UNIGRAM_W: f32 = 0.7;
/// Weight of ln(1 + times the user committed the word right after the current previous word).
const HISTORY_BIGRAM_W: f32 = 1.1;
/// Habit can tip close calls but never outweigh a clearly better-matching gesture.
const HISTORY_MAX_BONUS: f32 = 4.0;

/// AOSP probability classes span 0..=255 on a log scale; mapping the full range onto 1..10^7
/// lines them up with the counts of the text frequency lists.
const AOSP_NATS_PER_CLASS: f32 = 16.118 / 255.0;
const CORPUS_BIGRAM_MAX_BONUS: f32 = 3.5;

/// Weight of ln(frequency) in a typed word's score.
const TYPING_FREQ_W: f32 = 0.65;
/// Words the typed letters spell exactly, up to accents and apostrophes ("lho" -> "l'ho"), are
/// what was typed: a correction that needs edits must be about a hundred times as likely.
const SPELLED_WORD_MARGIN: f32 = TYPING_FREQ_W * 2.0 * std::f32::consts::LN_10;
/// The literal typed word also beats those variants unless one is about ten times as likely:
/// Italian "pero" becomes "però", Spanish "esta" stays next to "está".
const TYPED_WORD_MARGIN: f32 = TYPING_FREQ_W * std::f32::consts::LN_10;
/// What a name typed where a capital proves nothing keeps: a word a neighbouring key away must
/// be some fifteen times as common to win ("xiao" -> "ciao", while "Gino" stays beside "fino").
const NAME_MARGIN: f32 = TYPED_WORD_MARGIN * 0.5;
/// The same for a name typed with its capital at the start of a sentence, where it may still be
/// the keyboard's.
const CAPITAL_NAME_MARGIN: f32 = 2.5;
/// An apostrophe the user did not type ("lho" for "l'ho") costs a little, so a word without it
/// still wins a tie.
const APOSTROPHE_SKIP_COST: f32 = 0.15;
/// A typed letter that belongs to no letter of the word: at least this, more when it is no slip.
const EXTRA_LETTER_COST: f32 = 1.25;
/// A letter left out of the word costs about what one typed too many does.
const MISSING_LETTER_COST: f32 = 1.3;
/// Times more frequent an accented word may be than its unaccented twin for that to be a word as well,
/// rather than the same one written carelessly ("perche").
const FOLDED_WORD_RATIO: u32 = 8;
/// Words of the vocabulary Kibo comes with that are suggested, per language; the rest are `rare_words`.
const SUGGESTED_WORDS: usize = 60_000;
/// Shorter letters are more often a slip than a rare word.
const RARE_WORD_MIN_LETTERS: usize = 3;
/// How far a correction must score above one of an unknown word to replace a rare word:
/// "cpn" is listed too, and still "con".
const RARE_WORD_MARGIN: f32 = 4.0;
/// The same for a regular form of an Italian verb: "domai" is one of "domare", and still "domani".
const VERB_FORM_MARGIN: f32 = 5.0;
/// Capitals throughout, in words this short, are an acronym: never corrected.
const ACRONYM_MAX_LETTERS: usize = 4;
/// Two letters typed in each other's place ("qunado").
const SWAPPED_LETTERS_COST: f32 = 1.3;
/// A letter completing a word costs this much; `WHOLE_WORD_COST` more where Space would write it,
/// since who ends a word has typed all of it ("ul" is "il", not "ulivi").
const COMPLETED_LETTER_COST: f32 = 0.38;
const WHOLE_WORD_COST: f32 = 1.0;
/// Converts the cost of slips into the scale of `TYPING_FREQ_W`.
const SLIP_W: f32 = 1.6;
/// A tap read as a neighbouring key: a fixed price, plus how much farther (squared, in key units)
/// the tap landed from that key than from the one it hit. A tap on the border between two keys
/// is then almost free to read either way, one in the middle of a key is not. Measured with
/// `typing_eval`, like the constants around it.
const NEIGHBOUR_TAP_COST: f32 = 0.1;
const NEIGHBOUR_TAP_W: f32 = 1.0;
/// Up to this cost a tap is imprecise rather than wrong, and does not count among the edits a word
/// may need: it landed a fifth of a key or more off the middle of the key hit, towards the one meant.
const NEAR_TAP_MAX_COST: f32 = NEIGHBOUR_TAP_COST + 0.6 * NEIGHBOUR_TAP_W;
/// How much nearer (squared, in key units) a tap must be to the key it hit than to any other to leave
/// no doubt about it. With less, a word typed exactly loses up to all of `TYPED_WORD_MARGIN`.
const CLEAR_TAP_GAP: f32 = 0.4;
/// Farthest a slip may be, as a cost, to turn the start of an elision into a known one: a tap in the
/// middle of the next key, or a little past it.
const ELISION_SLIP_MAX_COST: f32 = NEIGHBOUR_TAP_COST + 1.125 * NEIGHBOUR_TAP_W;
/// Share of the glide's sentence context a typed word gets. Capped below `SPELLED_WORD_MARGIN`,
/// so context ranks the corrections of a typo but never overrides a word typed correctly.
const TYPING_CONTEXT_W: f32 = TYPING_FREQ_W / 0.85;
const TYPING_CONTEXT_MAX: f32 = TYPED_WORD_MARGIN;
/// Reading a typo as two words run together ("ciaocome") costs this much, plus
/// `SPLIT_SLIP_COST` when a key above the space bar stood in for it ("ciaobcome").
const SPLIT_COST: f32 = 0.8;
const SPLIT_SLIP_COST: f32 = 0.6;
/// Weight of the lift of two words that go together ("nonho" is "non ho", not "nonno").
const SPLIT_PAIR_W: f32 = 0.5;
/// A real word missing from the dictionaries ("accendeva", "lombardia") still runs along known
/// words past the split ("accendevano", "lombardi") and ends a letter or two short of one; two
/// words typed together rarely do. Charged per such letter, these cut splits of unlisted Italian
/// words from 42% to 20% while keeping 95% of run-together pairs (`split_eval`).
const SPLIT_PAST_COST: f32 = 1.0;
const SPLIT_NEAR_WORD_COST: f32 = 1.0;
/// A split replaces the typed letters only this far above keeping them; below it is offered in
/// the bar, so a wrong split costs a glance rather than an autocorrection. With the costs above it
/// brings autocorrections of unlisted words into two from 42% to 10%.
const SPLIT_AUTOCORRECT_MARGIN: f32 = 1.5;
/// How far above the best single word a split must score to come before it: a typo is far more common
/// than a forgotten space.
const SPLIT_OVER_WORD_MARGIN: f32 = 1.0;
/// Letters this few and a word rarer than this are an abbreviation or a scrap ("gg", "rs"), no half of a split.
const SPLIT_SCRAP_MAX_LETTERS: usize = 3;
const SPLIT_SCRAP_FREQ: f32 = 800.0;
/// Likeliest next words kept per previous word of a binary dictionary.
const CORPUS_SUCCESSORS_KEPT: usize = 4;
/// A word the user wrote after the previous word before outranks the dictionary's guesses.
const USER_SUCCESSOR_BONUS: f32 = 2.0;
/// A next word both the user and the dictionary pairs back is likelier than either says alone.
const AGREED_SUCCESSOR_BONUS: f32 = 0.5;
/// How likely a word no dictionary knows is taken to be (a name, slang): typed letters spelling
/// nothing are kept unless a correction beats such a word. A frequent word then wins over a slip
/// or two, a rare one only over a near miss, as on Gboard.
const UNKNOWN_WORD_P: f32 = 3e-8;
/// A capital the user typed mid-sentence says name: a correction must be that much better. German
/// capitalizes every noun, so there it says nothing.
const CAPITAL_MARGIN: f32 = 2.0;
/// Farthest a key can be, in key units, from the tap and still read as the one meant: the ring
/// of neighbours around a key, diagonals included.
const NEIGHBOUR_KEY_DIST: f32 = 1.6;
/// Trie nodes that end no word.
const NO_WORD: u32 = u32::MAX;

/// Weights of the glide likelihood, in key units. `*_w` terms are 1/(2σ²) of a Gaussian.
#[derive(Clone, Copy, Debug, PartialEq)]
struct GlideParams {
    /// Aim error of a letter the trace passes by.
    hit_w: f32,
    /// Deviation of the trace from the straight stroke between two letters, per key travelled.
    path_w: f32,
    /// Trace moving against the direction of the stroke it is aligned to, per key travelled.
    dir_w: f32,
    start_w: f32,
    end_w: f32,
    /// Finger slowing down away from the letters of the stroke it is aligned to.
    pause_w: f32,
    /// Finger stopped, far longer than a slow corner takes, away from those letters: it was put
    /// there on purpose, to say which of the letters along a stroke is in the word.
    stop_w: f32,
    /// Weight of ln(frequency), the unigram language model.
    lm_w: f32,
    /// Weight of a word pair's log-lift, ln P(word | prev) - ln P(word). The lists leave out the
    /// pairs that say little, so one they hold counts for more than `lm_w`; the bonus is capped, as
    /// rare words lift too much.
    bigram_w: f32,
    /// A word is decoded only if every letter is this close to the trace, in order.
    near_radius: f32,
}

impl Default for GlideParams {
    fn default() -> Self {
        Self {
            hit_w: 1.5,
            path_w: 5.0,
            dir_w: 8.0,
            start_w: 2.5,
            end_w: 2.5,
            pause_w: 0.75,
            stop_w: 2.0,
            lm_w: 0.85,
            bigram_w: 1.1,
            near_radius: 1.5,
        }
    }
}

#[derive(Clone, Debug)]
struct TrieNode {
    /// Sorted by letter. Narrow indices: with several languages there are hundreds of thousands of edges.
    children: Vec<(char, u32)>,
    max_subtree_freq: u32,
    /// Index into `PredictorState::word_freqs`, or `NO_WORD`.
    word: u32,
}

impl TrieNode {
    fn new() -> Self {
        Self {
            children: Vec::new(),
            max_subtree_freq: 0,
            word: NO_WORD,
        }
    }

    fn children(&self) -> impl Iterator<Item = (char, usize)> + '_ {
        self.children.iter().map(|&(ch, idx)| (ch, idx as usize))
    }

    fn find_child(&self, ch: char) -> Option<usize> {
        self.children
            .binary_search_by_key(&ch, |&(c, _)| c)
            .ok()
            .map(|idx| self.children[idx].1 as usize)
    }

    fn get_or_insert_child(&mut self, ch: char, next_idx: usize) -> usize {
        match self.children.binary_search_by_key(&ch, |&(c, _)| c) {
            Ok(idx) => self.children[idx].1 as usize,
            Err(insert_pos) => {
                // Most nodes have a single child, where growing as usual would make room for four.
                if self.children.is_empty() {
                    self.children.reserve_exact(1);
                }
                self.children.insert(insert_pos, (ch, next_idx as u32));
                next_idx
            }
        }
    }
}

/// A word's frequency in each language, so that it only counts in the languages whose
/// dictionaries hold it: Spanish "pero" must not outrank Italian "però".
#[derive(Clone, Copy, Debug, Default)]
struct LangFreqs {
    by_lang: [u32; LANG_COUNT],
    mask: u8,
    /// Languages in which the spelling is vouched for: by an AOSP dictionary, whose spellings are
    /// curated, or by the user writing the word. Frequency lists cut from text by a tokenizer also
    /// hold its debris ("lho" for "l'ho"), which must not stand against a vouched spelling.
    vouched: u8,
    /// Some dictionary lists the word: it is not only something the user wrote.
    listed: bool,
    /// Languages in which some source writes the word in lowercase. AOSP dictionaries keep the
    /// case of names ("Xiao"), so one never written in lowercase there is a name.
    lowercase: u8,
}

impl LangFreqs {
    fn add(&mut self, freq: u32, mask: u8) {
        self.mask |= mask;
        for (bit, f) in self.by_lang.iter_mut().enumerate() {
            if mask & (1 << bit) != 0 {
                *f = f.saturating_add(freq);
            }
        }
    }

    fn take(&mut self, freq: u32, mask: u8) {
        for (bit, f) in self.by_lang.iter_mut().enumerate() {
            if mask & (1 << bit) != 0 {
                *f = f.saturating_sub(freq);
            }
        }
    }

    fn merge(&mut self, other: &LangFreqs) {
        self.mask |= other.mask;
        self.vouched |= other.vouched;
        self.listed |= other.listed;
        self.lowercase |= other.lowercase;
        for (f, o) in self.by_lang.iter_mut().zip(other.by_lang) {
            *f = f.saturating_add(o);
        }
    }

    /// The highest frequency among the languages in `mask`, 0 when the word is in none of them.
    fn max_in(&self, mask: u8) -> u32 {
        (0..LANG_COUNT)
            .filter(|&bit| mask & (1 << bit) != 0)
            .map(|bit| self.by_lang[bit])
            .max()
            .unwrap_or(0)
    }

    /// [`Self::max_in`] with each language's frequencies scaled by its weight, 1 at most.
    fn likeliest_in(&self, mask: u8, weights: &[f32; LANG_COUNT]) -> f32 {
        (0..LANG_COUNT)
            .filter(|&bit| mask & (1 << bit) != 0)
            .map(|bit| self.by_lang[bit] as f32 * weights[bit])
            .fold(0.0, f32::max)
    }

    /// Only ever written capitalized in the languages of `mask`. German capitalizes every
    /// noun, so a capital there tells nothing.
    fn is_name_in(&self, mask: u8) -> bool {
        let mask = mask & !LANG_DE;
        self.mask & mask != 0 && self.lowercase & mask == 0
    }
}

/// Where merged words come from, which decides how far their spellings are trusted.
#[derive(Clone, Copy)]
struct Source {
    vouched: bool,
    listed: bool,
}

impl Source {
    const WORD_LIST: Source = Source { vouched: false, listed: true };
    const AOSP: Source = Source { vouched: true, listed: true };
    const USER: Source = Source { vouched: true, listed: false };
}

#[derive(Clone, Debug)]
struct DictEntry {
    word: String,
    /// Sum over every language; buckets are sorted by it.
    freq: u32,
    freqs: LangFreqs,
    is_personal: bool,
    /// Letter indices with consecutive repeats collapsed (a double letter is one key).
    keys: GlideKeys,
    ideal_len: f32,
}

/// Longer words (after collapsing double letters) are left out of glide decoding.
const GLIDE_MAX_KEYS: usize = 30;

/// A word's key sequence stored inline: the decode loop checks it for tens of thousands of
/// candidates per gesture, and a separate heap allocation per word made each check a cache miss.
#[derive(Clone, Copy, Debug, Default)]
struct GlideKeys {
    len: u8,
    buf: [u8; GLIDE_MAX_KEYS],
}

impl std::ops::Deref for GlideKeys {
    type Target = [u8];

    fn deref(&self) -> &[u8] {
        &self.buf[..self.len as usize]
    }
}

impl DictEntry {
    fn new(
        word: String,
        keys: GlideKeys,
        ideal_len: f32,
        is_personal: bool,
        freq: u32,
        lang_mask: u8,
    ) -> Self {
        let mut entry = Self {
            word,
            freq: 0,
            freqs: LangFreqs::default(),
            is_personal,
            keys,
            ideal_len,
        };
        entry.add_freq(freq, lang_mask);
        entry
    }

    fn add_freq(&mut self, freq: u32, lang_mask: u8) {
        self.freq = self.freq.saturating_add(freq);
        self.freqs.add(freq, lang_mask);
    }

    /// Frequency under the active languages only, so a word common in an inactive language
    /// ("mesa" in Spanish) does not outrank its look-alikes in the active one ("messa").
    /// Never above `freq`, which keeps the bucket order a valid pruning bound.
    fn active_freq(&self, active_mask: u8) -> u32 {
        if self.is_personal {
            return self.freq;
        }
        self.freqs.max_in(active_mask)
    }
}

#[derive(Clone, Debug)]
struct PredictorState {
    nodes: Vec<TrieNode>,
    /// Frequencies of the words the trie ends, indexed by `TrieNode::word`.
    word_freqs: Vec<LangFreqs>,
    key_coords: [Option<(f32, f32)>; KEY_SLOTS],
    scale_x: f32,
    scale_y: f32,
    glide_buckets: HashMap<(char, char), Vec<DictEntry>>,
    personal_words: Vec<(String, u8)>,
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

/// Typographic and backtick apostrophes ("don’t", or "don`t" in some word lists) mean the
/// plain one, which is what the keyboard types.
fn normalize_apostrophe(c: char) -> char {
    match c {
        '\u{2019}' | '\u{2018}' | '\u{02BC}' | '`' | '\u{00B4}' => '\'',
        other => other,
    }
}

/// A word as taps spell it: lowercase base letters, without accents or apostrophes.
fn skeleton(word: &str) -> impl Iterator<Item = char> + '_ {
    word.chars().filter(|&c| c != '\'').map(PredictorEngine::base_char)
}

/// Word-list tokens worth indexing: letters with inner apostrophes or hyphens. Drops the
/// tokenizer fragments of subtitle-derived lists ("'s", "don.t", "'perche").
fn is_lexicon_word(word: &str) -> bool {
    word.chars().any(char::is_alphabetic)
        && !word.starts_with('\'')
        && word.chars().all(|c| c.is_alphabetic() || c == '\'' || c == '-')
}

/// FNV-1a: stable, allocation-free and good enough to key a few hundred thousand words.
fn word_hash(word: &str) -> u64 {
    word.bytes()
        .fold(0xcbf2_9ce4_8422_2325, |h, b| (h ^ b as u64).wrapping_mul(0x0100_0000_01b3))
}

/// `word` in lowercase but for its first letter.
fn capitalized(word: &str) -> String {
    let mut chars = word.chars();
    chars.next().map_or_else(String::new, |first| first.to_uppercase().chain(chars.flat_map(char::to_lowercase)).collect())
}

/// The frequency-list count equivalent to an AOSP probability class.
fn aosp_class_count(class: u8) -> u32 {
    (class as f32 * AOSP_NATS_PER_CLASS).exp().round().max(1.0) as u32
}

impl PredictorState {
    /// The frequencies of the word `node` ends, if it ends one.
    fn word_freqs_of(&self, node: &TrieNode) -> Option<&LangFreqs> {
        match node.word {
            NO_WORD => None,
            id => self.word_freqs.get(id as usize),
        }
    }

    fn add_lang_total(&mut self, freq: u32, lang_mask: u8) {
        for (bit, total) in self.lang_totals.iter_mut().enumerate() {
            if lang_mask & (1 << bit) != 0 {
                *total += freq as u64;
            }
        }
    }

    /// Denominator matching `DictEntry::active_freq`, which also takes the max over languages.
    fn active_total(&self) -> f32 {
        (0..LANG_COUNT)
            .filter(|&bit| self.active_lang_mask & (1 << bit) != 0)
            .map(|bit| self.lang_totals[bit])
            .max()
            .unwrap_or(0)
            .max(1) as f32
    }
}

#[derive(Clone)]
pub struct PredictorEngine {
    inner: Arc<PredictorState>,
    history: UserHistory,
    /// How far the last words written speak for each language: 1 for the likeliest, less for others.
    lang_weights: [f32; LANG_COUNT],
}

impl PredictorEngine {
    pub fn new() -> Self {
        let mut state = PredictorState {
            nodes: vec![TrieNode::new()],
            word_freqs: Vec::new(),
            key_coords: [None; KEY_SLOTS],
            scale_x: 0.105,
            scale_y: 0.215,
            glide_buckets: HashMap::new(),
            personal_words: Vec::new(),
            active_lang_mask: LANG_IT,
            lang_totals: [0; LANG_COUNT],
            corpus_bigrams: HashMap::new(),
            corpus_successors: HashMap::new(),
            successor_words: Vec::new(),
            blocked_words: HashSet::new(),
            folded_but_right: HashSet::new(),
            rare_words: Default::default(),
            split_words: true,
            glide_params: GlideParams::default(),
            glide_offset: (0.0, 0.0),
        };

        Self::install_default_qwerty_geometry(&mut state);
        Self::recompute_scales(&mut state);
        Self {
            inner: Arc::new(state),
            history: UserHistory::default(),
            lang_weights: [1.0; LANG_COUNT],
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
        self.inner.word_freqs.len()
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
        s.word_freqs.shrink_to(s.word_freqs.len() + SPARE_NODES / 4);
        s.glide_buckets.values_mut().for_each(Vec::shrink_to_fit);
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

    /// The slot of a key labeled `ch` (lowercase), if it is one the engine tracks.
    #[inline]
    fn key_slot(ch: char) -> Option<usize> {
        if ch.is_ascii_lowercase() {
            return Some((ch as u8 - b'a') as usize);
        }
        EXTRA_KEYS.iter().position(|&e| e == ch).map(|i| 26 + i)
    }

    /// The key a word's letter is typed on: its own key when the layout has one, else its base letter's.
    #[inline]
    fn letter_index(key_coords: &[Option<(f32, f32)>; KEY_SLOTS], ch: char) -> Option<usize> {
        let lower = ch.to_lowercase().next().unwrap_or(ch);
        match Self::key_slot(lower) {
            Some(slot) if slot < 26 || key_coords[slot].is_some() => Some(slot),
            _ => Self::key_slot(Self::base_char(lower)),
        }
    }

    /// Glide buckets are keyed by base letters, so a ñ key opens the same bucket as n.
    #[inline]
    fn slot_bucket_char(slot: u8) -> char {
        match (slot as usize).checked_sub(26) {
            Some(extra) => Self::base_char(EXTRA_KEYS[extra]),
            None => (b'a' + slot) as char,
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
                if let Some(idx) = Self::key_slot(ch) {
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
        // Each row's average height, and how many keys it averages.
        let mut rows: Vec<(f32, f32)> = Vec::with_capacity(4);
        for &(_, y) in &pts {
            match rows.last_mut() {
                Some((row_y, keys)) if (y - *row_y).abs() <= 0.035 => {
                    *row_y = (*row_y * *keys + y) / (*keys + 1.0);
                    *keys += 1.0;
                }
                _ => rows.push((y, 1.0)),
            }
        }

        if rows.len() >= 2 {
            let mut dys: Vec<f32> = rows
                .windows(2)
                .map(|w| w[1].0 - w[0].0)
                .filter(|&d| d > 0.02)
                .collect();
            if !dys.is_empty() {
                dys.sort_by(|a, b| a.partial_cmp(b).unwrap_or(Ordering::Equal));
                let med_dy = dys[dys.len() / 2];
                state.scale_y = (med_dy * 1.02).clamp(0.08, 0.50);
            }
        }

        let mut dxs: Vec<f32> = Vec::with_capacity(24);
        for &(ry, _) in &rows {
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
        key_coords: &[Option<(f32, f32)>; KEY_SLOTS],
        inv_sx: f32,
        inv_sy: f32,
        word: &str,
    ) -> (GlideKeys, f32) {
        let mut keys = GlideKeys::default();
        let mut ideal_len = 0.0f32;
        let mut prev: Option<(f32, f32)> = None;
        for ch in word.chars() {
            let Some(idx) = Self::letter_index(key_coords, ch) else { continue };
            let Some(pos) = key_coords[idx] else { continue };
            if keys.last() == Some(&(idx as u8)) {
                continue;
            }
            if keys.len() == GLIDE_MAX_KEYS {
                return (GlideKeys::default(), 0.0);
            }
            if let Some(pp) = prev {
                ideal_len += Self::key_dist(pp.0, pp.1, pos.0, pos.1, inv_sx, inv_sy);
            }
            keys.buf[keys.len()] = idx as u8;
            keys.len += 1;
            prev = Some(pos);
        }
        (keys, ideal_len)
    }

    pub fn update_key_geometry(&mut self, chars: &str, xs: &[f32], ys: &[f32]) {
        let count = chars.chars().count().min(xs.len()).min(ys.len());
        if count == 0 {
            return;
        }
        let mut next_coords = [None; KEY_SLOTS];
        for (idx, ch) in chars.chars().take(count).enumerate() {
            let lower = ch.to_lowercase().next().unwrap_or(ch);
            // An untracked accented key (say "é") only stands in for its base letter if that is missing.
            let slot = Self::key_slot(lower)
                .or_else(|| Self::key_slot(Self::base_char(lower)).filter(|&b| next_coords[b].is_none()));
            if let Some(kidx) = slot {
                next_coords[kidx] = Some((xs[idx], ys[idx]));
            }
        }
        self.set_key_coords(next_coords);
    }

    fn set_key_coords(&mut self, next_coords: [Option<(f32, f32)>; KEY_SLOTS]) {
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
                entry.keys = seq;
                entry.ideal_len = ideal_len;
            }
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

    #[inline]
    fn base_char(ch: char) -> char {
        if ch.is_ascii() {
            return ch.to_ascii_lowercase();
        }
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
}
