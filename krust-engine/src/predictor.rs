use std::cell::RefCell;
use std::cmp::Ordering;
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, OnceLock, RwLock};

pub const LANG_IT: u8 = 1 << 0;
pub const LANG_EN: u8 = 1 << 1;
pub const LANG_ES: u8 = 1 << 2;
pub const LANG_DE: u8 = 1 << 3;
pub const LANG_FR: u8 = 1 << 4;
pub const LANG_ALL: u8 = LANG_IT | LANG_EN | LANG_ES | LANG_DE | LANG_FR;
/// One frequency slot per language bit above.
const LANG_COUNT: usize = 5;

mod aosp_dict;
mod glide_calibration;
#[cfg(test)]
mod glide_eval;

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

/// Weight of ln(1 + times the user committed the word).
const HISTORY_UNIGRAM_W: f32 = 0.7;
/// Weight of ln(1 + times the user committed the word right after the current previous word).
const HISTORY_BIGRAM_W: f32 = 1.1;
/// Habit can tip close calls but never outweigh a clearly better-matching gesture.
const HISTORY_MAX_BONUS: f32 = 4.0;

/// AOSP probability classes span 0..=255 on a log scale; mapping the full range onto 1..10^7
/// lines them up with the counts of the text frequency lists.
const AOSP_NATS_PER_CLASS: f32 = 16.118 / 255.0;
const CORPUS_BIGRAM_MAX_BONUS: f32 = 2.5;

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
/// An apostrophe the user did not type ("lho" for "l'ho") costs a little, so a word without it
/// still wins a tie.
const APOSTROPHE_SKIP_COST: f32 = 0.15;
/// A typed letter that belongs to no letter of the word: at least this, more when it is no slip.
const EXTRA_LETTER_COST: f32 = 1.25;
/// A letter left out of the word costs about what one typed too many does.
const MISSING_LETTER_COST: f32 = 1.3;
/// Share of the glide's sentence context a typed word gets. Capped below `SPELLED_WORD_MARGIN`,
/// so context ranks the corrections of a typo but never overrides a word typed correctly.
const TYPING_CONTEXT_W: f32 = TYPING_FREQ_W / 0.85;
const TYPING_CONTEXT_MAX: f32 = TYPED_WORD_MARGIN;
/// Reading a typo as two words run together ("ciaocome") costs this much, plus
/// `SPLIT_SLIP_COST` when a key above the space bar stood in for it ("ciaobcome").
const SPLIT_COST: f32 = 0.8;
const SPLIT_SLIP_COST: f32 = 0.6;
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
    /// Weight of ln(frequency), the unigram language model.
    lm_w: f32,
    /// Share of a dictionary word pair's log-lift, ln P(word | prev) - ln P(word), added to the
    /// prior. A full bigram model would use `lm_w`; the pair lists only keep each word's top
    /// successors, so the bonus is also capped.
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
            lm_w: 0.85,
            bigram_w: 0.85,
            near_radius: 1.5,
        }
    }
}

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
    /// 0..1, how much the finger slowed down around sample t.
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

#[derive(Clone, Debug)]
struct TrieNode {
    children: Vec<(char, usize)>,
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

/// Typed-word beam width and how many letters a completion may add.
const PREDICT_BEAM_WIDTH: usize = 56;
const PREDICT_COMPLETION_CHARS: usize = 3;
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
}

struct Prediction {
    words: Vec<String>,
    /// Some candidate is what the letters spell up to accents and apostrophes.
    spells_a_word: bool,
    /// Score of `words[0]`, or -inf when there is none.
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
    /// Likely next words from binary dictionaries, keyed by previous word and sorted by hash.
    corpus_bigrams: HashMap<String, Vec<CorpusBigram>>,
    /// The likeliest words after a previous word, best first: (index in `successor_words`,
    /// ln P(next | prev), languages). Only these few are spelled out, for next-word suggestions.
    corpus_successors: HashMap<String, Vec<(u32, f32, u8)>>,
    successor_words: Vec<Box<str>>,
    /// Lowercase words the user removed from suggestions; they survive dictionary reloads.
    blocked_words: HashSet<String>,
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

/// The frequency-list count equivalent to an AOSP probability class.
fn aosp_class_count(class: u8) -> u32 {
    (class as f32 * AOSP_NATS_PER_CLASS).exp().round().max(1.0) as u32
}

/// Times a word was committed, per language it was written in.
type LangCounts = [u32; LANG_COUNT];

fn count_in(counts: &LangCounts, mask: u8) -> u32 {
    (0..LANG_COUNT)
        .filter(|&bit| mask & (1 << bit) != 0)
        .map(|bit| counts[bit])
        .sum()
}

/// What this user actually writes: committed words and the word preceding each one, per
/// language, so that a word written in Spanish ("pero") is no habit in Italian. Corpus
/// frequencies describe people in general; these counts adapt the glide prior to the user and
/// to the sentence context. Kept outside `PredictorState` so that recording a word never
/// triggers a copy-on-write of the whole dictionary.
#[derive(Clone, Debug, Default)]
struct UserHistory {
    unigrams: HashMap<String, LangCounts>,
    /// Previous word ("" = start of the text) -> next word -> counts.
    bigrams: HashMap<String, HashMap<String, LangCounts>>,
}

impl UserHistory {
    fn record(&mut self, prev: &str, word: &str, delta: i32, lang_mask: u8) {
        if word.is_empty() || delta == 0 || lang_mask == 0 {
            return;
        }
        Self::bump(&mut self.unigrams, word, delta, lang_mask);
        let next = self.bigrams.entry(prev.to_string()).or_default();
        Self::bump(next, word, delta, lang_mask);
        if next.is_empty() {
            self.bigrams.remove(prev);
        }
    }

    fn bump(map: &mut HashMap<String, LangCounts>, key: &str, delta: i32, lang_mask: u8) {
        let counts = match map.get_mut(key) {
            Some(counts) => counts,
            None if delta > 0 => map.entry(key.to_string()).or_default(),
            None => return,
        };
        for (bit, count) in counts.iter_mut().enumerate() {
            if lang_mask & (1 << bit) != 0 {
                *count = (*count as i64 + delta as i64).clamp(0, u32::MAX as i64) as u32;
            }
        }
        if counts.iter().all(|&c| c == 0) {
            map.remove(key);
        }
    }

    /// Per-gesture totals in the active languages, computed once so that scoring a candidate
    /// costs two hash lookups.
    fn context(&self, prev: &str, lang_mask: u8) -> HistoryContext<'_> {
        let after_prev = self.bigrams.get(prev);
        let (mut total, mut max_uni) = (0u64, 0u32);
        for c in self.unigrams.values() {
            let c = count_in(c, lang_mask);
            total += c as u64;
            max_uni = max_uni.max(c);
        }
        let (mut prev_total, mut max_bi) = (0u64, 0u32);
        for c in after_prev.into_iter().flat_map(|m| m.values()) {
            let c = count_in(c, lang_mask);
            prev_total += c as u64;
            max_bi = max_bi.max(c);
        }
        HistoryContext {
            after_prev,
            lang_mask,
            total,
            prev_total,
            // Upper bound of `bonus`, since the expected count in `excess` is never negative.
            max_bonus: (HISTORY_UNIGRAM_W * (max_uni as f32).ln_1p()
                + HISTORY_BIGRAM_W * (max_bi as f32).ln_1p())
            .min(HISTORY_MAX_BONUS),
        }
    }

    /// `weight * ln((1 + count) / (1 + expected))`, where `expected` is how often the corpus
    /// predicts the word among `total` words. Common words used at their usual rate get
    /// nothing: habit only lifts what the user writes more than people in general.
    fn excess(weight: f32, count: u32, total: u64, p_corpus: f32) -> f32 {
        weight * ((1.0 + count as f32) / (1.0 + total as f32 * p_corpus)).ln().max(0.0)
    }

    fn bonus(&self, ctx: &HistoryContext, word: &str, p_corpus: f32) -> f32 {
        let unigram = self.unigrams.get(word).map_or(0, |c| count_in(c, ctx.lang_mask));
        let bigram = ctx.after_prev.and_then(|m| m.get(word)).map_or(0, |c| count_in(c, ctx.lang_mask));
        (Self::excess(HISTORY_UNIGRAM_W, unigram, ctx.total, p_corpus)
            + Self::excess(HISTORY_BIGRAM_W, bigram, ctx.prev_total, p_corpus))
        .min(HISTORY_MAX_BONUS)
    }
}

struct HistoryContext<'a> {
    after_prev: Option<&'a HashMap<String, LangCounts>>,
    lang_mask: u8,
    total: u64,
    prev_total: u64,
    max_bonus: f32,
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
            split_words: true,
            glide_params: GlideParams::default(),
            glide_offset: (0.0, 0.0),
        };

        Self::install_default_qwerty_geometry(&mut state);
        Self::recompute_scales(&mut state);
        Self {
            inner: Arc::new(state),
            history: UserHistory::default(),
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
        }
    }

    pub fn get_indexed_word_count(&self) -> usize {
        self.inner.word_freqs.len()
    }

    pub fn set_blocked_words<'a>(&mut self, words: impl Iterator<Item = &'a str>) {
        let s = Arc::make_mut(&mut self.inner);
        s.blocked_words = words
            .map(str::trim)
            .filter(|w| !w.is_empty())
            .map(|w| w.chars().flat_map(char::to_lowercase).collect())
            .collect();
    }

    pub fn set_split_words(&mut self, enabled: bool) {
        Arc::make_mut(&mut self.inner).split_words = enabled;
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

    pub fn load_dictionary(&mut self, raw_text: &str) {
        self.clear_dictionary();
        self.merge_dictionary(raw_text, LANG_ALL);
    }

    pub fn clear_dictionary(&mut self) {
        let s = Arc::make_mut(&mut self.inner);
        s.nodes.clear();
        s.nodes.push(TrieNode::new());
        s.word_freqs.clear();
        s.glide_buckets.clear();
        s.lang_totals = [0; LANG_COUNT];
        s.corpus_bigrams.clear();
        s.corpus_successors.clear();
        s.successor_words.clear();
    }

    /// Merges an AOSP binary dictionary: its words like a frequency list, plus its word pairs as
    /// sentence context for glide. Returns the number of words read.
    pub fn merge_aosp_dictionary(&mut self, bytes: &[u8], lang_mask: u8) -> Result<usize, &'static str> {
        let dict = aosp_dict::parse(bytes)?;
        let effective_mask = if lang_mask == 0 { LANG_ALL } else { lang_mask };
        let mut tsv = String::with_capacity(dict.words.len() * 16);
        for (word, class) in &dict.words {
            // merge_dictionary splits columns on these characters.
            if word.contains(|c: char| c.is_whitespace() || c == ',' || c == ';') {
                continue;
            }
            tsv.push_str(word);
            tsv.push('\t');
            tsv.push_str(&aosp_class_count(*class).to_string());
            tsv.push('\n');
        }
        self.merge_words(&tsv, effective_mask, Source::AOSP);

        let lower: Vec<String> = dict.words.iter().map(|(w, _)| w.to_lowercase()).collect();
        let s = Arc::make_mut(&mut self.inner);
        for &(prev, next, lift) in &dict.bigrams {
            s.corpus_bigrams.entry(lower[prev as usize].clone()).or_default().push(CorpusBigram {
                next_hash: word_hash(&lower[next as usize]),
                lift: lift * AOSP_NATS_PER_CLASS,
                lang_mask: effective_mask,
            });
        }
        for list in s.corpus_bigrams.values_mut() {
            list.sort_unstable_by(|a, b| a.next_hash.cmp(&b.next_hash).then(b.lift.total_cmp(&a.lift)));
            list.dedup_by(|dup, kept| {
                let same = dup.next_hash == kept.next_hash;
                if same {
                    kept.lang_mask |= dup.lang_mask;
                }
                same
            });
        }
        Self::merge_corpus_successors(s, &dict, &lower, effective_mask);
        Ok(dict.words.len())
    }

    /// Keeps each previous word's `CORPUS_SUCCESSORS_KEPT` likeliest next words, by
    /// ln P(next | prev) = lift + ln P(next).
    fn merge_corpus_successors(s: &mut PredictorState, dict: &aosp_dict::AospDict, lower: &[String], mask: u8) {
        let ln_total = dict
            .words
            .iter()
            .map(|&(_, class)| aosp_class_count(class) as f64)
            .sum::<f64>()
            .max(1.0)
            .ln() as f32;
        let mut by_prev: HashMap<u32, Vec<(u32, f32)>> = HashMap::new();
        for &(prev, next, lift) in &dict.bigrams {
            let ln_next = (aosp_class_count(dict.words[next as usize].1) as f32).ln() - ln_total;
            by_prev.entry(prev).or_default().push((next, lift * AOSP_NATS_PER_CLASS + ln_next));
        }
        let mut ids: HashMap<Box<str>, u32> =
            s.successor_words.iter().enumerate().map(|(i, w)| (w.clone(), i as u32)).collect();
        for (prev, mut nexts) in by_prev {
            nexts.sort_unstable_by(|a, b| b.1.total_cmp(&a.1));
            let list = s.corpus_successors.entry(lower[prev as usize].clone()).or_default();
            for &(next, ln_p) in nexts.iter().take(CORPUS_SUCCESSORS_KEPT) {
                let word = lower[next as usize].as_str();
                let id = *ids.entry(word.into()).or_insert_with(|| {
                    s.successor_words.push(word.into());
                    (s.successor_words.len() - 1) as u32
                });
                match list.iter_mut().find(|e| e.0 == id) {
                    Some(entry) => {
                        entry.1 = entry.1.max(ln_p);
                        entry.2 |= mask;
                    }
                    None => list.push((id, ln_p, mask)),
                }
            }
            list.sort_unstable_by(|a, b| b.1.total_cmp(&a.1));
            list.truncate(CORPUS_SUCCESSORS_KEPT);
        }
    }

    /// Words likely to follow `prev_word` (lowercase; "" at the start of a sentence): the ones
    /// the user wrote after it, then the dictionaries' pairs.
    pub fn predict_next(&self, prev_word: &str, max_results: usize) -> Vec<String> {
        let s = &self.inner;
        let mask = s.active_lang_mask;
        let mut ranked: Vec<(&str, f32)> = Vec::new();
        if let Some(after) = self.history.bigrams.get(prev_word) {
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
        let freq_of = |part: &[char]| -> Option<u32> {
            let mut node = 0usize;
            for &ch in part {
                node = s.nodes[node].find_child(ch)?;
            }
            s.word_freqs_of(&s.nodes[node])
                .map(|f| f.max_in(s.active_lang_mask))
                .filter(|&f| f > 0)
        };
        // A split removed from the bar is blocked as "left right"; the key is built on the stack
        // since this runs on every keystroke.
        let is_blocked = |at: usize, skip: usize| -> bool {
            if s.blocked_words.is_empty() {
                return false;
            }
            let mut bytes = [0u8; 48 * 4 + 1];
            let mut n = 0;
            for &c in lower[..at].iter().chain(&[' ']).chain(&lower[at + skip..]) {
                n += c.encode_utf8(&mut bytes[n..]).len();
            }
            std::str::from_utf8(&bytes[..n]).is_ok_and(|w| s.blocked_words.contains(w))
        };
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
                if is_blocked(at, skip) {
                    continue;
                }
                let score = TYPING_FREQ_W * (left.min(right) as f32 + 1.0).ln()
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

    /// Merges a word list: lines formatted as `word freq`, `word\tfreq`, `rank\tword\tfreq`, or
    /// plain `word`.
    pub fn merge_dictionary(&mut self, raw_text: &str, lang_mask: u8) {
        self.merge_words(raw_text, lang_mask, Source::WORD_LIST);
    }

    /// Merges words the user wrote, in `merge_dictionary`'s format: their spellings are vouched for.
    pub fn merge_learned_words(&mut self, raw_text: &str, lang_mask: u8) {
        self.merge_words(raw_text, lang_mask, Source::USER);
    }

    fn merge_words(&mut self, raw_text: &str, lang_mask: u8, source: Source) {
        let effective_mask = if lang_mask == 0 { LANG_ALL } else { lang_mask };
        let mut rank_fallback: u32 = 60_000;
        let mut parsed_entries: Vec<(String, u32, bool)> = Vec::with_capacity(raw_text.len() / 12 + 16);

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

            let lower_word: String = word_col
                .chars()
                .map(normalize_apostrophe)
                .flat_map(|c| c.to_lowercase())
                .collect();
            if !is_lexicon_word(&lower_word) {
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

            let lowercase = !word_col.starts_with(char::is_uppercase);
            parsed_entries.push((lower_word, parsed_freq, lowercase));
        }

        if parsed_entries.is_empty() {
            return;
        }

        // Bulk sort & deduplicate outside O(N^2) bucket scans
        parsed_entries.sort_unstable_by(|a, b| a.0.cmp(&b.0));
        let mut deduped: Vec<(String, u32)> = Vec::with_capacity(parsed_entries.len());
        let mut written_lowercase: Vec<bool> = Vec::with_capacity(parsed_entries.len());
        for (w, f, lowercase) in parsed_entries {
            if let (Some(last), Some(last_lowercase)) = (deduped.last_mut(), written_lowercase.last_mut()) {
                if last.0 == w {
                    last.1 = last.1.saturating_add(f);
                    *last_lowercase |= lowercase;
                    continue;
                }
            }
            deduped.push((w, f));
            written_lowercase.push(lowercase);
        }

        let s = Arc::make_mut(&mut self.inner);
        if s.nodes.is_empty() {
            s.nodes.push(TrieNode::new());
        }
        let inv_sx = 1.0 / s.scale_x;
        let inv_sy = 1.0 / s.scale_y;
        let mut staged_buckets: HashMap<(char, char), Vec<DictEntry>> = HashMap::new();
        // French "ou"/"où" and "a"/"à" are distinct words that a fold would merge.
        let indexed_freqs = if effective_mask & LANG_IT != 0 {
            Self::fold_italian_accent_variants(&deduped)
        } else {
            deduped.iter().map(|w| w.1).collect()
        };

        for (((word, _), freq), lowercase) in deduped.into_iter().zip(indexed_freqs).zip(written_lowercase) {
            if freq == 0 {
                continue;
            }
            Self::insert_trie_only(s, &word, freq, effective_mask, source, lowercase);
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
                let (keys, ideal_len) =
                    Self::build_key_seq_and_len(&s.key_coords, inv_sx, inv_sy, &word);
                let entry = DictEntry::new(word, keys, ideal_len, is_personal, freq, effective_mask);
                s.add_lang_total(freq, effective_mask);
                staged_buckets.entry(bucket_key).or_default().push(entry);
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
                                o_val.freqs.merge(&n_val.freqs);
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

    /// Frequency each word is indexed with, 0 when it is folded into another spelling: the folded
    /// spelling then is no word for typing either, so autocorrect writes the dominant one.
    ///
    /// Subtitle-derived Italian lists spell many words both with and without the accent
    /// ("perche"/"perché", "piu'"/"più"). A gesture cannot tell them apart, so the less frequent
    /// spellings are folded into the dominant accented one, unless the plain word is clearly a
    /// different, more common word ("la"/"là", "si"/"sì"). Only Italian orthography (grave
    /// accents, "-ché") qualifies: Spanish acute pairs like "esta"/"está" are distinct words.
    fn fold_italian_accent_variants(words: &[(String, u32)]) -> Vec<u32> {
        let mut glide_freqs: Vec<u32> = words.iter().map(|w| w.1).collect();
        let mut groups: HashMap<String, Vec<usize>> = HashMap::new();
        for (i, (w, _)) in words.iter().enumerate() {
            // An inner apostrophe makes another word ("c'è" is not "ce"); only a trailing one
            // stands for an accent.
            if (w.is_ascii() && !w.ends_with('\'')) || w.trim_end_matches('\'').contains('\'') {
                continue;
            }
            let base: String = w.chars().filter(|&c| c != '\'').map(Self::base_char).collect();
            groups.entry(base).or_default().push(i);
        }
        for (base, mut idxs) in groups {
            if let Ok(plain) = words.binary_search_by(|(w, _)| w.as_str().cmp(&base)) {
                idxs.push(plain);
            }
            let Some(&acc) = idxs
                .iter()
                .filter(|&&i| words[i].0.chars().any(|c| "àèìòù".contains(c)) || words[i].0.ends_with("ché"))
                .max_by_key(|&&i| words[i].1)
            else {
                continue;
            };
            let limit = words[acc].1.saturating_add(words[acc].1 / 2);
            for i in idxs {
                if i != acc && words[i].1 <= limit {
                    glide_freqs[acc] = glide_freqs[acc].saturating_add(glide_freqs[i]);
                    glide_freqs[i] = 0;
                }
            }
        }
        glide_freqs
    }

    pub fn insert_word(&mut self, raw_word: &str, freq: u32) {
        let mask = self.inner.active_lang_mask;
        self.insert_word_with_lang(raw_word, freq, mask);
    }

    pub fn insert_word_with_lang(&mut self, raw_word: &str, freq: u32, lang_mask: u8) {
        let s = Arc::make_mut(&mut self.inner);
        Self::insert_word_internal(s, raw_word, freq, lang_mask, false);
    }

    fn insert_trie_only(s: &mut PredictorState, word: &str, freq: u32, effective_mask: u8, source: Source, lowercase: bool) {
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
        if s.nodes[curr].word == NO_WORD {
            s.nodes[curr].word = s.word_freqs.len() as u32;
            s.word_freqs.push(LangFreqs::default());
        }
        let freqs = &mut s.word_freqs[s.nodes[curr].word as usize];
        freqs.add(freq, effective_mask);
        if source.vouched {
            freqs.vouched |= effective_mask;
        }
        if lowercase {
            freqs.lowercase |= effective_mask;
        }
        freqs.listed |= source.listed;
        let best = freqs.max_in(LANG_ALL);
        if best > s.nodes[curr].max_subtree_freq {
            s.nodes[curr].max_subtree_freq = best;
        }
    }

    /// The frequencies of `word` (lowercase) if the trie holds it.
    fn lexicon_freqs(&self, word: &str) -> Option<&LangFreqs> {
        let s = &self.inner;
        let mut node = 0usize;
        for ch in word.chars() {
            node = s.nodes[node].find_child(ch)?;
        }
        s.word_freqs_of(&s.nodes[node])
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
            if self.lexicon_freqs(&word).is_some_and(|f| f.listed) {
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

    /// What learning a written word records. An elision no dictionary holds ("dell'acqua") is an
    /// article and a word, and only the word ("acqua") is learned; "l'ho" and "don't" stay whole.
    pub fn learnable_form(&self, word: &str) -> String {
        let word: String = word.chars().map(normalize_apostrophe).flat_map(char::to_lowercase).collect();
        let known = self
            .lexicon_freqs(&word)
            .is_some_and(|f| f.mask & self.inner.active_lang_mask != 0);
        match word.rsplit_once('\'') {
            Some((_, tail)) if !known && !tail.is_empty() => tail.to_string(),
            _ => word,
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
        Self::insert_trie_only(s, &word, freq, effective_mask, Source::USER, true);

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
            let (keys, ideal_len) =
                Self::build_key_seq_and_len(&s.key_coords, inv_sx, inv_sy, &word);
            if !force_personal {
                s.add_lang_total(freq, effective_mask);
            }
            let bucket = s.glide_buckets.entry(bucket_key).or_default();
            if let Some(existing) = bucket.iter_mut().find(|e| e.word == word) {
                existing.add_freq(freq, effective_mask);
                existing.is_personal |= is_personal;
            } else {
                bucket.push(DictEntry::new(word, keys, ideal_len, is_personal, freq, effective_mask));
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

    /// Cleans the raw normalized trace and resamples it at equal arc-length steps, in key units.
    /// Also returns, per resampled point, how much the finger slowed down there (0..1).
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

    /// Raw samples per key of arc length around each resampled point, mapped to 0..1 relative
    /// to the gesture's median speed (so it does not depend on the touch sampling rate).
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
            .map(|&d| ((d / median).ln() * inv_full).clamp(0.0, 1.0))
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
            let pause_w = p.pause_w * trace.pause[t];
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
                let pause_cost = pause_w * d_letter.min(GLIDE_PAUSE_MAX_DIST_SQ);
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

    /// [`Self::decode_glide`] with other weights and aim offset, as calibration tries them.
    fn decode_glide_with(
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
        let corpus_next = s.corpus_bigrams.get(&prev_word);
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
                    let mut prior = p.lm_w * active_freq.ln()
                        + Self::language_score_offset(s.active_lang_mask, entry.freqs.mask)
                        + if entry.is_personal { GLIDE_PERSONAL_BONUS } else { 0.0 };
                    if prior + context_cap - anchor_cost <= worst {
                        continue;
                    }
                    if history.max_bonus > 0.0 {
                        prior += self.history.bonus(&history, &entry.word, active_freq * inv_corpus_total);
                    }
                    if let Some(next) = corpus_next {
                        let hash = word_hash(&entry.word);
                        if let Ok(i) = next.binary_search_by(|b| b.next_hash.cmp(&hash)) {
                            if next[i].lang_mask & s.active_lang_mask != 0 {
                                prior += (p.bigram_w * next[i].lift).min(CORPUS_BIGRAM_MAX_BONUS);
                            }
                        }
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

        let ranked: Vec<String> = top.into_iter().map(|(_, e)| e.word.clone()).collect();
        self.apply_personal_override(ranked, max_results)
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

    fn spatial_cost(&self, tap: Option<(f32, f32)>, typed_ch: char, target_ch: char) -> f32 {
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
                return dist * 0.52;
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
        if !prediction.spells_a_word {
            if let Some(elided) = self.predict_after_elision(typed_word, tap_xs, tap_ys, max_results) {
                return elided;
            }
            let mut best = prediction.top_score;
            let unknown = self.unknown_word_score();
            if let Some((split, score)) = self.split_run_together(typed_word) {
                let confident = score >= unknown + SPLIT_AUTOCORRECT_MARGIN;
                let at = if score > best && (confident || best < unknown) { 0 } else { 1.min(prediction.words.len()) };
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
            1..=2 => 0,
            3..=5 => 1,
            _ => 2,
        };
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

            sc.next.clear();
            for i in 0..sc.beam.len() {
                let state = sc.beam[i];
                let node = &s.nodes[state.node_idx];
                for &(edge_ch, child_idx) in &node.children {
                    let is_same = Self::base_char(typed_ch) == Self::base_char(edge_ch);
                    let edits = if is_same { state.edits } else { state.edits.saturating_add(1) };
                    if edits > max_edits {
                        continue;
                    }
                    let sub_cost = self.spatial_cost(tap, typed_ch, edge_ch);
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

                if state.edits < max_edits {
                    // A letter left out ("qundo", "iao"): the trie takes a step the typing skipped.
                    let skip_cost = if step == 0 { MISSING_LETTER_COST * 1.35 } else { MISSING_LETTER_COST };
                    for &(edge_ch, child_idx) in &node.children {
                        let grandchild = s.nodes[child_idx]
                            .children
                            .iter()
                            .find(|&&(ch, _)| Self::base_char(ch) == Self::base_char(typed_ch));
                        if let Some(&(next_ch, grandchild_idx)) = grandchild {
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

                if state.edits < max_edits && step > 0 {
                    // The typed character is extra: stay on this node.
                    sc.next.push(BeamState { cost: state.cost + extra_cost, edits: state.edits + 1, ..state });
                    // Two characters typed in swapped order.
                    for &(edge_ch, child_idx) in &node.children {
                        if let Some(grandchild_idx) = s.nodes[child_idx].find_child(typed_ch) {
                            let via = sc.extend_path(state.path, edge_ch);
                            let path = sc.extend_path(via, typed_ch);
                            sc.next.push(BeamState {
                                node_idx: grandchild_idx,
                                path,
                                cost: state.cost + 1.30,
                                rank: 0.0,
                                edits: state.edits + 1,
                            });
                        }
                    }
                }
            }

            if sc.next.is_empty() {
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
        let history = self.history.context(prev_word, s.active_lang_mask);
        let after_prev = history.after_prev.filter(|_| history.prev_total > 0);
        let corpus_next = s.corpus_bigrams.get(prev_word);
        let inv_corpus_total = 1.0 / s.active_total();
        let mut spells_a_word = false;
        let mut spells_a_vouched_word = false;
        let title_case = sc.input.first().is_some_and(|c| c.is_uppercase());
        // A capital mid-sentence says the user means the name; one at a sentence start is the
        // keyboard's, and lowercase letters spell a name only by chance.
        let means_a_name = title_case && !prev_word.is_empty();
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
            if let Some(after) = after_prev {
                let count = after.get(sc.word.as_str()).map_or(0, |c| count_in(c, s.active_lang_mask));
                let p_corpus = freqs.max_in(s.active_lang_mask) as f32 * inv_corpus_total;
                context += UserHistory::excess(HISTORY_BIGRAM_W, count, history.prev_total, p_corpus);
            }
            if let Some(next) = corpus_next {
                let hash = word_hash(&sc.word);
                if let Ok(at) = next.binary_search_by(|b| b.next_hash.cmp(&hash)) {
                    if next[at].lang_mask & s.active_lang_mask != 0 {
                        context += (s.glide_params.bigram_w * next[at].lift).min(CORPUS_BIGRAM_MAX_BONUS);
                    }
                }
            }
            sc.candidates[i].score += (context * TYPING_CONTEXT_W).clamp(0.0, TYPING_CONTEXT_MAX);
            if !skeleton(&sc.word).eq(skeleton(&sc.typed_lower)) {
                continue;
            }
            spells_a_word = true;
            let vouched = freqs.vouched & s.active_lang_mask != 0;
            spells_a_vouched_word |= vouched;
            let typed = sc.word == sc.typed_lower;
            sc.candidates[i].margin = match (freqs.is_name_in(s.active_lang_mask) && !means_a_name, typed) {
                (true, true) => NAME_MARGIN,
                (true, false) => 0.0,
                (false, true) => SPELLED_WORD_MARGIN + TYPED_WORD_MARGIN,
                (false, false) => SPELLED_WORD_MARGIN,
            };
            sc.candidates[i].vouched = vouched;
        }
        // Once a vouched word spells the letters, only vouched words count as spelling them.
        for candidate in sc.candidates.iter_mut() {
            if candidate.vouched || !spells_a_vouched_word {
                candidate.score += candidate.margin;
            }
        }

        sc.candidates.sort_unstable_by(|a, b| b.score.total_cmp(&a.score).then(a.node_idx.cmp(&b.node_idx)));
        let all_caps = sc.input.len() > 1 && sc.input.iter().all(|c| !c.is_alphabetic() || c.is_uppercase());
        let top_score = sc.candidates.first().map_or(f32::NEG_INFINITY, |c| c.score);
        let mut words = Vec::with_capacity(max_results);
        for i in 0..sc.candidates.len() {
            let candidate = sc.candidates[i];
            if words.len() == max_results || candidate.score == f32::NEG_INFINITY {
                break;
            }
            sc.spell(candidate.path);
            words.push(if all_caps {
                sc.word.to_uppercase()
            } else if title_case {
                let mut chars = sc.word.chars();
                chars.next().map_or_else(String::new, |first| first.to_uppercase().chain(chars).collect())
            } else {
                sc.word.clone()
            });
        }
        Prediction { words, spells_a_word, top_score }
    }

    /// A typed apostrophe that spells no word is an elision ("dell'acqua", "j'aime"): only the
    /// word after it is predicted, so the article in front is never corrected away.
    fn predict_after_elision(
        &self,
        typed_word: &str,
        tap_xs: &[f32],
        tap_ys: &[f32],
        max_results: usize,
    ) -> Option<Vec<String>> {
        let (at, apostrophe) = typed_word
            .char_indices()
            .rfind(|&(_, c)| normalize_apostrophe(c) == '\'')?;
        let (head, tail) = typed_word.split_at(at + apostrophe.len_utf8());
        if tail.is_empty() {
            return None;
        }
        let head_taps = head.chars().count();
        let tail_xs = tap_xs.get(head_taps..).unwrap_or(&[]);
        let tail_ys = tap_ys.get(head_taps..).unwrap_or(&[]);
        let words = self.predict(tail, tail_xs, tail_ys, "", max_results);
        Some(words.into_iter().map(|w| format!("{head}{w}")).collect())
    }

    /// Scores the word at `node_idx` and the words up to `PREDICT_COMPLETION_CHARS` letters
    /// further down its three most frequent branches.
    fn collect_completions(&self, sc: &mut PredictScratch, node_idx: usize, path: u32, cost: f32, depth: usize) {
        let s = &self.inner;
        let node = &s.nodes[node_idx];
        if let Some(freqs) = s.word_freqs_of(node) {
            // A word of an inactive language still shows, with its own frequency and a penalty.
            let freq = match freqs.max_in(s.active_lang_mask) {
                0 => freqs.max_in(LANG_ALL),
                f => f,
            };
            let freq_bonus = (freq as f32 + 1.0).ln() * TYPING_FREQ_W;
            let lang_bonus = Self::language_score_offset(s.active_lang_mask, freqs.mask);
            let completion_penalty = depth as f32 * 0.38;
            let score = freq_bonus + lang_bonus - cost * 1.45 - completion_penalty;
            sc.candidates.push(Candidate { node_idx, path, score, margin: 0.0, vouched: false });
        }
        if depth >= PREDICT_COMPLETION_CHARS {
            return;
        }

        // Most frequent subtrees first; on ties the earlier child, as a stable sort would.
        let mut best: [Option<(u32, usize, char)>; 3] = [None; 3];
        for &(ch, child_idx) in &node.children {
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

static PREDICTOR: OnceLock<RwLock<PredictorEngine>> = OnceLock::new();

pub fn global_predictor() -> &'static RwLock<PredictorEngine> {
    PREDICTOR.get_or_init(|| RwLock::new(PredictorEngine::new()))
}

/// One letter replaced, left out, added or swapped with its neighbour.
fn one_slip_apart(a: &str, b: &str) -> bool {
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

        let make_lang = |salt: usize| -> String {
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
                    PredictorEngine::letter_index(&engine.inner.key_coords, c).and_then(|idx| engine.inner.key_coords[idx])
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
            let _ = engine.decode_glide(xs, ys, "", 3);
        }

        let mut latencies_us = Vec::with_capacity(paths.len());
        for (xs, ys) in &paths {
            let t0 = Instant::now();
            let res = engine.decode_glide(xs, ys, "", 3);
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

    const IT_DICT: &str = "che\t9800\nnon\t9500\nper\t9200\ncon\t8700\ncome\t8300\ncosa\t5200\ncose\t4100\n\
casa\t4000\nchi\t3900\ncerto\t2600\ncarne\t900\ncane\t1100\nchiede\t700\ncapire\t1300\ncomune\t1500\n\
comunque\t1400\nquello\t3200\nquella\t3100\nquelli\t1500\nquesto\t3500\nquesta\t3400\nquesti\t1800\n\
quanto\t2400\nquando\t4300\nqui\t3000\nmio\t3300\nmodo\t2900\nmondo\t2500\nmolto\t4200\nmeglio\t2100\n\
messaggio\t900\nmessaggi\t700\nmassaggio\t300\nmaggio\t800\nmese\t1200\ntra\t6100\ntanta\t1200\n\
testa\t1500\nterra\t1700\ntastiera\t250\ntastiere\t120\ntutta\t2300\nperché\t6000\npare\t1400\n\
parte\t3000\npesce\t800\npreme\t200\nprende\t1100\npersone\t1900\npotere\t1300\nanno\t3600\n\
altro\t3700\nattraverso\t700\nadesso\t2000\nanche\t7000\nora\t3800\n";

    const EN_DICT: &str = "the\t9900\nthat\t8800\nthis\t8600\nthey\t7000\nthen\t6500\nthrough\t1400\n\
though\t1300\nthought\t1200\ntough\t400\nthorough\t300\ntrough\t60\nthrow\t500\ntruth\t700\n\
teeth\t300\nmessage\t1100\nmessages\t600\nmassage\t300\nmanage\t600\nmenage\t20\nmore\t7200\n\
make\t6000\nme\t8000\nmine\t1200\n";

    fn decode_test_engine() -> PredictorEngine {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary(IT_DICT, LANG_IT);
        engine.merge_dictionary(EN_DICT, LANG_EN);
        engine.set_active_language_mask(LANG_IT | LANG_EN);
        engine
    }

    #[derive(Clone, Copy, Debug)]
    struct SwipeStyle {
        name: &'static str,
        samples_per_key: f32,
        offset: (f32, f32),
        scale: f32,
        smooth: usize,
        jitter: f32,
        seed: u32,
    }

    const STYLES: [SwipeStyle; 4] = [
        SwipeStyle { name: "precise", samples_per_key: 8.0, offset: (0.0, 0.0), scale: 1.0, smooth: 1, jitter: 0.004, seed: 11 },
        SwipeStyle { name: "fast-narrow", samples_per_key: 3.0, offset: (0.006, -0.02), scale: 0.86, smooth: 2, jitter: 0.006, seed: 23 },
        SwipeStyle { name: "shifted", samples_per_key: 6.0, offset: (0.028, 0.06), scale: 1.0, smooth: 2, jitter: 0.005, seed: 37 },
        SwipeStyle { name: "sloppy-wide", samples_per_key: 5.0, offset: (-0.02, 0.04), scale: 1.1, smooth: 3, jitter: 0.008, seed: 51 },
    ];

    fn synth_swipe(engine: &PredictorEngine, word: &str, style: SwipeStyle) -> (Vec<f32>, Vec<f32>) {
        let s = &engine.inner;
        let mut centers: Vec<(f32, f32)> = word
            .chars()
            .filter_map(|c| PredictorEngine::letter_index(&s.key_coords, c).and_then(|i| s.key_coords[i]))
            .collect();
        centers.dedup();
        let n = centers.len() as f32;
        let cx = centers.iter().map(|p| p.0).sum::<f32>() / n;
        let cy = centers.iter().map(|p| p.1).sum::<f32>() / n;
        for p in centers.iter_mut() {
            p.0 = cx + (p.0 - cx) * style.scale + style.offset.0;
            p.1 = cy + (p.1 - cy) * style.scale + style.offset.1;
        }

        let mut dense: Vec<(f32, f32)> = Vec::new();
        for seg in centers.windows(2) {
            let kx = (seg[1].0 - seg[0].0) / s.scale_x;
            let ky = (seg[1].1 - seg[0].1) / s.scale_y;
            let steps = (((kx * kx + ky * ky).sqrt() * style.samples_per_key).ceil() as usize).max(2);
            for k in 0..steps {
                let t = k as f32 / steps as f32;
                dense.push((seg[0].0 + (seg[1].0 - seg[0].0) * t, seg[0].1 + (seg[1].1 - seg[0].1) * t));
            }
        }
        dense.push(*centers.last().unwrap());

        // Moving average cuts corners like a hurried finger; endpoints stay put.
        let w = style.smooth;
        let smoothed: Vec<(f32, f32)> = (0..dense.len())
            .map(|i| {
                if i == 0 || i + 1 == dense.len() {
                    return dense[i];
                }
                let lo = i.saturating_sub(w);
                let hi = (i + w + 1).min(dense.len());
                let k = (hi - lo) as f32;
                let sx: f32 = dense[lo..hi].iter().map(|p| p.0).sum();
                let sy: f32 = dense[lo..hi].iter().map(|p| p.1).sum();
                (sx / k, sy / k)
            })
            .collect();

        let mut rng = style.seed.wrapping_mul(2_654_435_761).wrapping_add(word.len() as u32);
        let mut jitter = || {
            rng = rng.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
            ((rng >> 8) as f32 / (1u32 << 24) as f32 * 2.0 - 1.0) * style.jitter
        };
        let xs = smoothed.iter().map(|p| (p.0 + jitter()).clamp(0.0, 1.0)).collect();
        let ys = smoothed.iter().map(|p| (p.1 + jitter() * 1.5).clamp(0.0, 1.0)).collect();
        (xs, ys)
    }

    fn assert_glide_top1(words: &[&str]) {
        let engine = decode_test_engine();
        let mut failures = Vec::new();
        for &word in words {
            for style in STYLES {
                let (xs, ys) = synth_swipe(&engine, word, style);
                let res = engine.decode_glide(&xs, &ys, "", 5);
                if res.first().map(String::as_str) != Some(word) {
                    failures.push(format!("{word} [{}] -> {:?}", style.name, res));
                }
            }
        }
        assert!(failures.is_empty(), "glide top-1 misses:\n{}", failures.join("\n"));
    }

    /// Recorder lines for a user whose finger lands [shift] (normalized) off the keys.
    fn recorded_lines(engine: &PredictorEngine, shift: (f32, f32)) -> String {
        let s = &engine.inner;
        let letters: Vec<(char, f32, f32)> = ('a'..='z')
            .filter_map(|c| PredictorEngine::letter_index(&s.key_coords, c).and_then(|i| s.key_coords[i]).map(|(x, y)| (c, x, y)))
            .collect();
        let csv = |v: &mut dyn Iterator<Item = f32>| v.map(|f| format!("{f:.4}")).collect::<Vec<_>>().join(",");
        let keys = format!(
            "{}\t{}\t{}",
            letters.iter().map(|l| l.0).collect::<String>(),
            csv(&mut letters.iter().map(|l| l.1)),
            csv(&mut letters.iter().map(|l| l.2))
        );
        let words: Vec<&str> = IT_DICT
            .lines()
            .filter_map(|l| l.split('\t').next())
            .filter(|w| w.len() >= 4 && w.chars().all(|c| c.is_ascii_lowercase()))
            .take(12)
            .collect();
        let mut out = String::new();
        for style in STYLES {
            for &word in &words {
                let (xs, ys) = synth_swipe(engine, word, style);
                let xs = &mut xs.into_iter().map(|v| (v + shift.0).clamp(0.0, 1.0));
                let ys = &mut ys.into_iter().map(|v| (v + shift.1).clamp(0.0, 1.0));
                out.push_str(&format!("{word}\t\t{}\t{}\t{keys}\n", csv(xs), csv(ys)));
            }
        }
        out
    }

    #[test]
    fn glide_calibration_fits_a_shifted_aim_then_keeps_it() {
        let mut engine = decode_test_engine();
        let lines = recorded_lines(&engine, (0.05, 0.1));
        let first = engine.calibrate_glide(&lines).expect("enough swipes on the current keys");
        assert!(first.changed && first.after > first.before, "{} -> {}", first.before, first.after);

        engine.set_glide_calibration(&first.spec);
        let again = engine.calibrate_glide(&lines).expect("enough swipes on the current keys");
        assert!(!again.changed, "a retune on the same swipes must keep the tuning in use");
        assert!(again.current >= first.after - 1e-6);

        let line = lines.lines().next().unwrap_or_default();
        assert!(engine.read_recorded(line).is_some_and(|(right, _)| right), "{line}");
        let mut cols: Vec<String> = line.split('\t').map(str::to_string).collect();
        cols[5] = cols[5].split(',').map(|x| format!("{:.4}", x.parse::<f32>().unwrap_or(0.0) * 0.8)).collect::<Vec<_>>().join(",");
        assert!(engine.read_recorded(&cols.join("\t")).is_none(), "a swipe drawn on other keys cannot be replayed");
    }

    #[test]
    fn glide_italian_long_words_beat_frequent_short_words() {
        assert_glide_top1(&["comunque", "messaggio", "tastiera", "attraverso"]);
    }

    #[test]
    fn glide_italian_q_words() {
        assert_glide_top1(&["quello", "questo"]);
    }

    #[test]
    fn glide_italian_accented_word() {
        assert_glide_top1(&["perché"]);
    }

    #[test]
    fn glide_english_confusable_words() {
        assert_glide_top1(&["through", "message"]);
    }

    #[test]
    fn glide_frequent_short_words_still_win_on_their_own_paths() {
        assert_glide_top1(&["che", "come", "per", "the"]);
    }

    /// A swipe for "tutto" whose last point sits halfway between `o` and `i`.
    fn ambiguous_tutto_tutti() -> (PredictorEngine, Vec<f32>, Vec<f32>) {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("tutto\t1000\ntutti\t1000\nche\t900000\nnon\t800000\n", LANG_IT);
        let (mut xs, ys) = synth_swipe(&engine, "tutto", STYLES[0]);
        let (o, i) = (engine.inner.key_coords[14].unwrap(), engine.inner.key_coords[8].unwrap());
        if let Some(last) = xs.last_mut() {
            *last = (o.0 + i.0) * 0.5;
        }
        (engine, xs, ys)
    }

    #[test]
    fn glide_uses_word_pairs_from_binary_dictionaries() {
        let (plain, xs, ys) = ambiguous_tutto_tutti();
        let without_context = plain.decode_glide(&xs, &ys, "", 3);
        let runner_up = without_context[1].clone();

        let mut engine = PredictorEngine::new();
        let dict = aosp_dict::tests::encode(
            &[("tutto", 120), ("tutti", 120), ("siamo", 200), ("che", 230)],
            &[("siamo", runner_up.as_str(), 12)],
        );
        assert_eq!(engine.merge_aosp_dictionary(&dict, LANG_IT), Ok(4));
        assert_eq!(engine.decode_glide(&xs, &ys, "", 3).first(), without_context.first());
        assert_eq!(engine.decode_glide(&xs, &ys, "Siamo", 3).first(), Some(&runner_up));
        engine.set_active_language_mask(LANG_IT);
        assert_eq!(engine.predict_next("siamo", 3), vec![runner_up.clone()]);

        engine.set_active_language_mask(LANG_EN);
        engine.merge_dictionary("tutto\t1000\ntutti\t1000\n", LANG_EN);
        assert_eq!(engine.decode_glide(&xs, &ys, "siamo", 3).first(), without_context.first());
    }

    #[test]
    fn blocked_words_are_never_suggested() {
        let (mut engine, xs, ys) = ambiguous_tutto_tutti();
        let before = engine.decode_glide(&xs, &ys, "", 3);
        let top = before[0].clone();
        engine.set_blocked_words(["  TUTTO ", top.as_str()].into_iter());
        let after = engine.decode_glide(&xs, &ys, "", 3);
        assert!(!after.contains(&top), "{after:?}");
        assert_eq!(after.first(), before.get(1));
        assert!(!engine.predict("tutt", &[], &[], "", 5).contains(&top));
        engine.set_blocked_words(std::iter::empty());
        assert_eq!(engine.decode_glide(&xs, &ys, "", 3), before);
    }

    #[test]
    fn names_give_way_to_far_more_common_words_a_slip_away() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("di\t9000000\nciao\t237000\nXiao\t5000\nsono\t237000\nsino\t5000\nfino\t200000\nGino\t20000\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        let top = |typed: &str, prev: &str| engine.predict(typed, &[], &[], prev, 3).into_iter().next();
        assert_eq!(top("xiao", "di").as_deref(), Some("ciao"));
        assert_eq!(top("Xiao", "").as_deref(), Some("Ciao"));
        // Capitalized mid-sentence, it is the name the user means.
        assert_eq!(top("Xiao", "con").as_deref(), Some("Xiao"));
        // A common word typed correctly stays, however much likelier its neighbour.
        assert_eq!(top("sino", "di").as_deref(), Some("sino"));
        // A name holds against a neighbour only ten times as common.
        assert_eq!(top("Gino", "").as_deref(), Some("Gino"));
    }

    #[test]
    fn removed_words_typed_in_full_stay_only_if_a_dictionary_lists_them() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("di\t9000000\nsono\t50000\nsonno\t3000\nciao\t400\n", LANG_IT);
        engine.merge_learned_words("cjao\t900\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        engine.set_blocked_words(["sono", "cjao"].into_iter());
        // Removing "sono" from the bar must not make autocorrect rewrite it when typed out...
        assert_eq!(engine.predict("sono", &[], &[], "", 3).first().map(String::as_str), Some("sono"));
        // ...but it is no longer offered for the letters on the way to it.
        assert!(!engine.predict("son", &[], &[], "", 3).iter().any(|w| w == "sono"));
        // A removed word only the user ever wrote is a slip again, and gets fixed.
        assert_eq!(engine.predict("cjao", &[], &[], "", 3).first().map(String::as_str), Some("ciao"));
    }

    #[test]
    fn glide_history_promotes_the_word_the_user_keeps_choosing() {
        let (mut engine, xs, ys) = ambiguous_tutto_tutti();
        let before = engine.decode_glide(&xs, &ys, "", 3);
        assert!(before.len() >= 2, "{before:?}");
        let runner_up = before[1].clone();
        engine.record_history("", &runner_up, 3);
        assert_eq!(engine.decode_glide(&xs, &ys, "", 3).first(), Some(&runner_up));
        engine.record_history("", &runner_up, -3);
        assert_eq!(engine.decode_glide(&xs, &ys, "", 3), before);
    }

    #[test]
    fn glide_history_context_applies_only_after_its_previous_word() {
        let (mut engine, xs, ys) = ambiguous_tutto_tutti();
        let runner_up = engine.decode_glide(&xs, &ys, "", 3)[1].clone();
        engine.load_history(&format!("sono\t{runner_up}\t1\n"));
        let h = &engine.history;
        let p_corpus = 1000.0 / engine.inner.active_total();
        let after_sono = h.bonus(&h.context("sono", LANG_IT), &runner_up, p_corpus);
        let elsewhere = h.bonus(&h.context("era", LANG_IT), &runner_up, p_corpus);
        assert!(after_sono > elsewhere && elsewhere > 0.0);
        assert!(after_sono <= h.context("sono", LANG_IT).max_bonus);
    }

    #[test]
    fn glide_history_does_not_boost_common_words_used_at_their_usual_rate() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("che\t500000\nchi\t500000\n", LANG_IT);
        engine.load_history("\tche\t50\n\tchi\t50\n");
        let h = &engine.history;
        assert_eq!(h.bonus(&h.context("", LANG_IT), "che", 0.5), 0.0);
    }

    fn top1_for(engine: &PredictorEngine, word: &str) -> Option<String> {
        let (xs, ys) = synth_swipe(engine, word, STYLES[0]);
        engine.decode_glide(&xs, &ys, "", 3).into_iter().next()
    }

    #[test]
    fn glide_prefers_italian_accented_spelling_over_unaccented_duplicate() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary(
            "perche\t489341\nperché\t417508\nperchè\t71521\npiu\t394239\npiù\t424219\n\
piu'\t29996\nla\t3887197\nlà\t43774\n",
            LANG_IT,
        );
        engine.merge_dictionary("esta\t1051900\nestá\t2433246\n", LANG_ES);
        engine.set_active_language_mask(LANG_ALL);
        assert_eq!(top1_for(&engine, "perche").as_deref(), Some("perché"));
        assert_eq!(top1_for(&engine, "piu").as_deref(), Some("più"));
        assert_eq!(top1_for(&engine, "la").as_deref(), Some("la"));
        let (xs, ys) = synth_swipe(&engine, "esta", STYLES[0]);
        let res = engine.decode_glide(&xs, &ys, "", 3);
        assert!(res.iter().any(|w| w == "esta") && res.iter().any(|w| w == "está"), "{res:?}");
    }

    #[test]
    fn glide_tells_an_enye_key_apart_from_n() {
        let mut engine = PredictorEngine::new();
        // Spanish Gboard rows: ñ closes the middle row, as KeyboardView lays it out.
        let mut chars = String::new();
        let (mut xs, mut ys) = (Vec::new(), Vec::new());
        for (row, y, x0) in [("qwertyuiop", 0.16f32, 0.05f32), ("asdfghjklñ", 0.50, 0.05), ("zxcvbnm", 0.84, 0.20)] {
            for (i, c) in row.chars().enumerate() {
                chars.push(c);
                xs.push(x0 + i as f32 * 0.10);
                ys.push(y);
            }
        }
        engine.update_key_geometry(&chars, &xs, &ys);
        engine.merge_dictionary("año\t3000\nano\t9000\nsueño\t2000\n", LANG_ES);
        engine.set_active_language_mask(LANG_ES);
        for word in ["año", "ano", "sueño"] {
            let (xs, ys) = synth_swipe(&engine, word, STYLES[0]);
            let res = engine.decode_glide(&xs, &ys, "", 3);
            assert_eq!(res.first().map(String::as_str), Some(word), "{word}: {res:?}");
        }
    }

    #[test]
    fn extra_keys_share_an_a_to_z_bucket() {
        for ch in EXTRA_KEYS {
            assert!(PredictorEngine::base_char(ch).is_ascii_lowercase(), "{ch}");
        }
    }

    fn typed_top(engine: &PredictorEngine, typed: &str) -> Option<String> {
        engine.predict(typed, &[], &[], "", 3).into_iter().next()
    }

    #[test]
    fn the_previous_word_ranks_typed_completions() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("pane\t1000\npace\t1000\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        engine.record_history("la", "pace", 5);
        engine.record_history("il", "pane", 5);
        assert_eq!(engine.predict("pa", &[], &[], "la", 3).first().map(String::as_str), Some("pace"));
        assert_eq!(engine.predict("pa", &[], &[], "il", 3).first().map(String::as_str), Some("pane"));
    }

    #[test]
    fn context_never_overrides_a_word_typed_correctly() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("pane\t1000\npace\t1000\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        engine.record_history("la", "pace", 500);
        assert_eq!(engine.predict("pane", &[], &[], "la", 3).first().map(String::as_str), Some("pane"));
    }

    #[test]
    fn next_words_come_from_the_user_and_the_dictionary_pairs() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("notte\t1000\nsera\t2000\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        engine.record_history("buona", "notte", 3);
        engine.record_history("buona", "sera", 1);
        assert_eq!(engine.predict_next("buona", 3), vec!["notte", "sera"]);
        assert!(engine.predict_next("ciao", 3).is_empty());
        engine.set_blocked_words(["notte"].into_iter());
        assert_eq!(engine.predict_next("buona", 3), vec!["sera"]);
    }

    #[test]
    fn words_typed_without_a_space_are_split() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("ciao\t5000\ncome\t6000\nstai\t3000\ncosa\t4000\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        assert_eq!(typed_top(&engine, "ciaocome").as_deref(), Some("ciao come"));
        assert_eq!(typed_top(&engine, "Ciaocome").as_deref(), Some("Ciao come"));
        // "b" sits above the space bar: hit instead of Space.
        assert_eq!(typed_top(&engine, "ciaobcome").as_deref(), Some("ciao come"));
        assert_eq!(typed_top(&engine, "come").as_deref(), Some("come"));
    }

    #[test]
    fn unlisted_words_running_along_known_ones_are_not_split() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("di\t9000000\naccende\t5000\nva\t40000\naccendevano\t800\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        // "accendev" leads on to "accendevano": a word the dictionary lacks, kept as typed.
        let bar = engine.predict("accendeva", &[], &[], "", 3);
        assert_ne!(bar.first().map(String::as_str), Some("accende va"), "{bar:?}");
    }

    #[test]
    fn removed_splits_are_not_offered_again() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("lombard\t300\nia\t300\nlombardo\t2000\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        assert_eq!(typed_top(&engine, "Lombardia").as_deref(), Some("Lombard ia"));
        engine.set_blocked_words(["lombard ia"].into_iter());
        let after = engine.predict("Lombardia", &[], &[], "", 3);
        assert!(!after.iter().any(|w| w.eq_ignore_ascii_case("lombard ia")), "{after:?}");
    }

    #[test]
    fn splits_can_be_turned_off() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("ciao\t5000\ncome\t6000\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        engine.set_split_words(false);
        assert!(!engine.predict("ciaocome", &[], &[], "", 3).iter().any(|w| w.contains(' ')));
        engine.set_split_words(true);
        assert_eq!(typed_top(&engine, "ciaocome").as_deref(), Some("ciao come"));
    }

    #[test]
    fn learned_slips_of_dictionary_words_are_flagged() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("di\t9000000\nciao\t400\nkilo\t20\nquando\t5000\ncome\t3000\n", LANG_IT);
        engine.merge_learned_words("cjao\t560\nkibo\t900\ncome\t600\nqundo\t560\nxyzzy\t560\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        let typos = engine.likely_typos("cjao\nkibo\ncome\nqundo\nxyzzy\nxiao\n");
        // "come" is a dictionary word, "kibo" too far from a common one, "xyzzy" near nothing;
        // "xiao" was only typed once, so the engine never learned it, and is a slip all the same.
        assert_eq!(typos, ["cjao\tciao", "qundo\tquando", "xiao\tciao"]);
    }

    #[test]
    fn one_slip_covers_each_kind_of_typo() {
        assert!(one_slip_apart("cjao", "ciao"));
        assert!(one_slip_apart("qundo", "quando"));
        assert!(one_slip_apart("ciaoo", "ciao"));
        assert!(one_slip_apart("caio", "ciao"));
        assert!(!one_slip_apart("ciao", "ciao"));
        assert!(!one_slip_apart("cjso", "ciao"));
        assert!(!one_slip_apart("ciaone", "ciao"));
    }

    #[test]
    fn left_out_letters_are_put_back() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("di\t9000000\nciao\t4000\ncome\t60000\nquando\t50000\nsono\t80000\ncane\t3000\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        assert_eq!(typed_top(&engine, "qundo").as_deref(), Some("quando"));
        assert_eq!(typed_top(&engine, "cme").as_deref(), Some("come"));
        assert_eq!(typed_top(&engine, "iao").as_deref(), Some("ciao"));
        assert_eq!(typed_top(&engine, "cane").as_deref(), Some("cane"));
    }

    #[test]
    fn unknown_words_are_kept_unless_a_correction_is_confident() {
        let mut engine = PredictorEngine::new();
        // Shares as in an AOSP dictionary: "ciao" ~2e-5 of all words, "kilo" ~1e-6.
        engine.merge_dictionary(
            "di\t9000000\ne\t9000000\nciao\t400\nkilo\t20\nquando\t5000\n",
            LANG_IT,
        );
        engine.set_active_language_mask(LANG_IT);
        // "j" for "i" is a diagonal neighbour, as near as "x" for "c" on the same row.
        assert_eq!(typed_top(&engine, "cjao").as_deref(), Some("ciao"));
        assert_eq!(typed_top(&engine, "xiao").as_deref(), Some("ciao"));
        // At a sentence start the slip comes capitalized, and so does the correction.
        assert_eq!(engine.predict("Xiao", &[], &[], "", 1).first().map(String::as_str), Some("Ciao"));
        assert_eq!(typed_top(&engine, "quabdo").as_deref(), Some("quando"));
        // A name one far key away from a rare word stays, with the word offered beside it.
        let kibo = engine.predict("Kibo", &[], &[], "", 3);
        assert_eq!(kibo.first().map(String::as_str), Some("Kibo"));
        assert!(kibo.iter().any(|w| w == "Kilo"));
    }

    #[test]
    fn typing_writes_accents_and_apostrophes_the_letters_leave_out() {
        let mut engine = PredictorEngine::new();
        // AOSP-like ratios: "lo" is ~270 times "l'ho", yet "lho" spells only "l'ho".
        engine.merge_dictionary("però\t300000\npero\t900\nl'ho\t300\nlo\t80000\nperché\t250000\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        assert_eq!(typed_top(&engine, "pero").as_deref(), Some("però"));
        assert_eq!(typed_top(&engine, "perche").as_deref(), Some("perché"));
        assert_eq!(typed_top(&engine, "lho").as_deref(), Some("l'ho"));
        assert_eq!(typed_top(&engine, "lo").as_deref(), Some("lo"));
    }

    #[test]
    fn typed_words_keep_their_spelling_unless_a_variant_is_far_more_common() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("esta\t1051900\nestá\t2433246\n", LANG_ES);
        engine.merge_dictionary("its\t300000\nit's\t900000\ncant\t500\ncan't\t90000\n", LANG_EN);
        engine.set_active_language_mask(LANG_ES);
        let esta = engine.predict("esta", &[], &[], "", 3);
        assert_eq!(esta.first().map(String::as_str), Some("esta"));
        assert!(esta.iter().any(|w| w == "está"), "{esta:?}");
        engine.set_active_language_mask(LANG_EN);
        assert_eq!(typed_top(&engine, "its").as_deref(), Some("its"));
        assert_eq!(typed_top(&engine, "cant").as_deref(), Some("can't"));
    }

    #[test]
    fn a_word_counts_only_in_the_languages_whose_dictionaries_hold_it() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("però\t40149\npero\t28057\n", LANG_IT);
        engine.merge_dictionary("pero\t2369484\n", LANG_ES);
        engine.set_active_language_mask(LANG_IT);
        assert_eq!(typed_top(&engine, "pero").as_deref(), Some("però"));
        assert_eq!(top1_for(&engine, "però").as_deref(), Some("però"));
        engine.set_active_language_mask(LANG_ES);
        assert_eq!(typed_top(&engine, "pero").as_deref(), Some("pero"));
    }

    #[test]
    fn habits_stay_in_the_language_they_were_written_in() {
        let mut engine = PredictorEngine::new();
        engine.load_history("\tpero\t50\t4\n");
        engine.set_active_language_mask(LANG_ES);
        engine.record_history("", "pero", 5);
        let h = &engine.history;
        assert!(h.bonus(&h.context("", LANG_ES), "pero", 1e-4) > 0.0);
        assert_eq!(h.bonus(&h.context("", LANG_IT), "pero", 1e-4), 0.0);
    }

    #[test]
    fn word_lists_lose_tokenizer_fragments_and_odd_apostrophes() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("don`t\t500\nit’s\t700\n's\t9000\ndon.t\t40\n'perche\t30\n", LANG_EN);
        assert!(engine.lexicon_freqs("don't").is_some());
        assert!(engine.lexicon_freqs("it's").is_some());
        for fragment in ["'s", "s", "don.t", "'perche", "perche"] {
            assert!(engine.lexicon_freqs(fragment).is_none(), "{fragment}");
        }
    }

    #[test]
    fn glide_ignores_frequency_from_inactive_languages() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("messa\t9000\nmesa\t300\n", LANG_IT);
        engine.merge_dictionary("mesa\t900000\n", LANG_ES);
        engine.set_active_language_mask(LANG_IT);
        assert_eq!(top1_for(&engine, "messa").as_deref(), Some("messa"));
    }

    #[test]
    fn glide_decodes_rare_words_buried_deep_in_a_bucket() {
        let mut dict = String::new();
        for i in 0..800 {
            dict.push_str(&format!("t{}a\t{}\n", ["e", "r", "y", "u"][i % 4].repeat(1 + i / 4 % 3), 90_000 - i));
        }
        dict.push_str("tastiera\t40\n");
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary(&dict, LANG_IT);
        assert_eq!(top1_for(&engine, "tastiera").as_deref(), Some("tastiera"));
    }

    #[test]
    fn elisions_keep_their_article_and_french_accents_stay_apart() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("acqua	40000
amico	50000
l'ho	300
della	90000
ce	70000
c'è	50000
", LANG_IT);
        engine.merge_dictionary("ou	300000
où	250000
homme	5000
ho	10
", LANG_FR);
        engine.set_active_language_mask(LANG_IT);
        assert_eq!(typed_top(&engine, "dell'acqua").as_deref(), Some("dell'acqua"));
        assert_eq!(typed_top(&engine, "l'acqua").as_deref(), Some("l'acqua"));
        assert_eq!(typed_top(&engine, "L'amcio").as_deref(), Some("L'amico"));
        assert_eq!(typed_top(&engine, "ce").as_deref(), Some("ce"));
        engine.set_active_language_mask(LANG_FR);
        assert_eq!(typed_top(&engine, "l'homme").as_deref(), Some("l'homme"));
        assert_eq!(typed_top(&engine, "ou").as_deref(), Some("ou"));
    }

    #[test]
    fn a_stray_letter_is_no_slip() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("caso\t50000\nciao\t5000\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        // "s" sits next to "a", "i" next to neither "c" nor "a".
        assert_eq!(typed_top(&engine, "ciaso").as_deref(), Some("ciao"));
        assert_eq!(typed_top(&engine, "cciao").as_deref(), Some("ciao"));
    }

    #[test]
    fn vouched_spellings_outrank_word_list_debris() {
        let mut engine = PredictorEngine::new();
        // Subtitle counts: the tokenizer split "l'ho" and left "lho" behind.
        engine.merge_dictionary("lo\t1507340\nho\t1823350\nlho\t170\ncera\t1793\n", LANG_IT);
        engine.merge_learned_words("l'ho\t296\nlo\t81978\ncera\t922\nc'era\t2700\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        assert_eq!(typed_top(&engine, "lho").as_deref(), Some("l'ho"));
        // Both spellings are vouched for: the typed one stays.
        assert_eq!(typed_top(&engine, "cera").as_deref(), Some("cera"));
    }

    #[test]
    fn elisions_are_learned_as_the_word_after_the_article() {
        let mut engine = PredictorEngine::new();
        engine.merge_dictionary("l'ho\t300\nacqua\t40000\n", LANG_IT);
        engine.set_active_language_mask(LANG_IT);
        assert_eq!(engine.learnable_form("dell\u{2019}Acqua"), "acqua");
        assert_eq!(engine.learnable_form("l'ho"), "l'ho");
        assert_eq!(engine.learnable_form("po'"), "po'");
        assert_eq!(engine.learnable_form("casa"), "casa");
    }
}
