//! The spelling of words already written, for Android's spell checker.

use super::*;

/// A language with less than this share of the words of the fullest one has no dictionary to check
/// against, at most the few words the user wrote.
const CHECKED_LANGUAGE_SHARE: f32 = 0.05;

impl PredictorEngine {
    /// Better spellings of `word`, best first; none when it may well be right. An unknown word is not
    /// enough, since no dictionary holds every form or name: it takes one that autocorrect would
    /// replace. Words of the languages not in use are right too: a text may be in any of them.
    pub fn misspelled(&self, word: &str, prev_word: &str, max_results: usize) -> Vec<String> {
        let lower = |w: &str| w.chars().map(normalize_apostrophe).flat_map(char::to_lowercase).collect::<String>();
        let written = lower(word);
        if !self.has_active_dictionary() || self.is_a_word(&written) || self.is_rare_word(word, LANG_ALL) {
            return Vec::new();
        }
        let mut better = self.predict(word, &[], &[], prev_word, max_results);
        if better.first().is_none_or(|top| lower(top) == written) {
            return Vec::new();
        }
        // Beside typing, a word of another language is a guess worth offering; as a correction it is noise.
        better.retain(|w| {
            let w = lower(w);
            w != written && self.lexicon_freqs(&w).is_none_or(|f| f.mask & self.inner.active_lang_mask != 0)
        });
        better
    }

    /// Whether some language or the user writes `word` (lowercase) so. Of the languages in use, a list
    /// cut from texts is not enough: it may hold "lho" for "l'ho", which the prediction tells apart.
    fn is_a_word(&self, word: &str) -> bool {
        let s = &self.inner;
        if s.folded_but_right.contains(word) {
            return true;
        }
        self.lexicon_freqs(word).is_some_and(|f| {
            (f.vouched != 0 || f.mask & !s.active_lang_mask != 0) && (f.listed || !s.blocked_words.contains(word))
        })
    }

    /// Whether a dictionary that can be trusted, or the user's own, holds `word`: what Kibo only learned does not count.
    pub fn is_in_dictionary(&self, word: &str) -> bool {
        let s = &self.inner;
        let lower: String = word.chars().map(normalize_apostrophe).flat_map(char::to_lowercase).collect();
        self.lexicon_freqs(&lower).is_some_and(|f| f.listed && f.vouched != 0)
            || s.folded_but_right.contains(&lower)
            || self.is_rare_word(word, LANG_ALL)
            || s.personal_words.iter().any(|(own, _)| own.to_lowercase() == lower)
    }

    fn has_active_dictionary(&self) -> bool {
        let fullest = self.inner.lang_totals.iter().max().copied().unwrap_or(0) as f32;
        fullest > 0.0 && self.inner.active_total() >= CHECKED_LANGUAGE_SHARE * fullest
    }
}
