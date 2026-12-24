//! What the user has typed: word counts and pairs that adapt the dictionary's priors to them.

use super::*;

/// Weight of ln(1 + times the user committed the word).
const UNIGRAM_W: f32 = 0.7;
/// Weight of ln(1 + times the user committed the word right after the current previous word).
const BIGRAM_W: f32 = 1.1;
/// Habit can tip close calls but never outweigh a clearly better-matching gesture.
const MAX_BONUS: f32 = 4.0;

/// Times a word was committed, per language it was written in.
pub(super) type LangCounts = [u32; LANG_COUNT];

pub(super) fn count_in(counts: &LangCounts, mask: u8) -> u32 {
    langs_in(mask).map(|bit| counts[bit]).sum()
}

/// What this user actually writes: committed words and the word preceding each one, per
/// language, so that a word written in Spanish ("pero") is no habit in Italian. Corpus
/// frequencies describe people in general; these counts adapt the glide prior to the user and
/// to the sentence context. Kept outside `PredictorState` so that recording a word never
/// triggers a copy-on-write of the whole dictionary.
#[derive(Clone, Debug, Default)]
pub(super) struct UserHistory {
    unigrams: HashMap<String, LangCounts>,
    /// Previous word ("" = start of the text) -> next word -> counts.
    bigrams: HashMap<String, HashMap<String, LangCounts>>,
}

impl UserHistory {
    pub(super) fn record(&mut self, prev: &str, word: &str, delta: i32, lang_mask: u8) {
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
        for bit in langs_in(lang_mask) {
            counts[bit] = counts[bit].saturating_add_signed(delta);
        }
        if counts.iter().all(|&c| c == 0) {
            map.remove(key);
        }
    }

    /// The words the user wrote after `prev`, with their counts.
    pub(super) fn successors(&self, prev: &str) -> Option<&HashMap<String, LangCounts>> {
        self.bigrams.get(prev)
    }

    /// What the user wrote after `prev` in the languages of `lang_mask`, if anything.
    pub(super) fn after(&self, prev: &str, lang_mask: u8) -> Option<AfterWord<'_>> {
        let counts = self.bigrams.get(prev)?;
        let (mut total, mut max) = (0u64, 0u32);
        for c in counts.values() {
            let c = count_in(c, lang_mask);
            total += c as u64;
            max = max.max(c);
        }
        Some(AfterWord { counts, lang_mask, total, max })
    }

    /// Per-gesture totals in the active languages, computed once so that scoring a candidate
    /// costs two hash lookups. Goes through every word of the history: too much for a key press.
    pub(super) fn context(&self, prev: &str, lang_mask: u8) -> HistoryContext<'_> {
        let after_prev = self.after(prev, lang_mask);
        let (mut total, mut max_uni) = (0u64, 0u32);
        for c in self.unigrams.values() {
            let c = count_in(c, lang_mask);
            total += c as u64;
            max_uni = max_uni.max(c);
        }
        let max_bi = after_prev.as_ref().map_or(0, |after| after.max);
        HistoryContext {
            after_prev,
            lang_mask,
            total,
            // Upper bound of `bonus`, since the expected count in `excess` is never negative.
            max_bonus: (UNIGRAM_W * (max_uni as f32).ln_1p() + BIGRAM_W * (max_bi as f32).ln_1p()).min(MAX_BONUS),
        }
    }

    pub(super) fn bonus(&self, ctx: &HistoryContext, word: &str, p_corpus: f32) -> f32 {
        let unigram = self.unigrams.get(word).map_or(0, |c| count_in(c, ctx.lang_mask));
        let after_prev = ctx.after_prev.as_ref().map_or(0.0, |after| after.bonus(word, p_corpus));
        (excess(UNIGRAM_W, unigram, ctx.total, p_corpus) + after_prev).min(MAX_BONUS)
    }
}

/// `weight * ln((1 + count) / (1 + expected))`, where `expected` is how often the corpus
/// predicts the word among `total` words. Common words used at their usual rate get
/// nothing: habit only lifts what the user writes more than people in general.
fn excess(weight: f32, count: u32, total: u64, p_corpus: f32) -> f32 {
    weight * ((1.0 + count as f32) / (1.0 + total as f32 * p_corpus)).ln().max(0.0)
}

pub(super) struct AfterWord<'a> {
    counts: &'a HashMap<String, LangCounts>,
    lang_mask: u8,
    total: u64,
    max: u32,
}

impl AfterWord<'_> {
    /// What `word` gains by how often the user wrote it here, `p_corpus` being how often people do anywhere.
    pub(super) fn bonus(&self, word: &str, p_corpus: f32) -> f32 {
        let count = self.counts.get(word).map_or(0, |c| count_in(c, self.lang_mask));
        excess(BIGRAM_W, count, self.total, p_corpus)
    }
}

pub(super) struct HistoryContext<'a> {
    after_prev: Option<AfterWord<'a>>,
    lang_mask: u8,
    total: u64,
    pub(super) max_bonus: f32,
}

