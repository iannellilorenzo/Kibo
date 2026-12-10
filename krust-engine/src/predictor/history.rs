//! What the user has typed: word counts and pairs that adapt the dictionary's priors to them.

use super::*;

/// Times a word was committed, per language it was written in.
pub(super) type LangCounts = [u32; LANG_COUNT];

pub(super) fn count_in(counts: &LangCounts, mask: u8) -> u32 {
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
    /// The words the user wrote after `prev`, with their counts.
    pub(super) fn successors(&self, prev: &str) -> Option<&HashMap<String, LangCounts>> {
        self.bigrams.get(prev)
    }

    pub(super) fn context(&self, prev: &str, lang_mask: u8) -> HistoryContext<'_> {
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
    pub(super) fn excess(weight: f32, count: u32, total: u64, p_corpus: f32) -> f32 {
        weight * ((1.0 + count as f32) / (1.0 + total as f32 * p_corpus)).ln().max(0.0)
    }

    pub(super) fn bonus(&self, ctx: &HistoryContext, word: &str, p_corpus: f32) -> f32 {
        let unigram = self.unigrams.get(word).map_or(0, |c| count_in(c, ctx.lang_mask));
        let bigram = ctx.after_prev.and_then(|m| m.get(word)).map_or(0, |c| count_in(c, ctx.lang_mask));
        (Self::excess(HISTORY_UNIGRAM_W, unigram, ctx.total, p_corpus)
            + Self::excess(HISTORY_BIGRAM_W, bigram, ctx.prev_total, p_corpus))
        .min(HISTORY_MAX_BONUS)
    }
}

pub(super) struct HistoryContext<'a> {
    pub(super) after_prev: Option<&'a HashMap<String, LangCounts>>,
    lang_mask: u8,
    total: u64,
    pub(super) prev_total: u64,
    pub(super) max_bonus: f32,
}

