//! Which of the languages written together the sentence is in, judged by its last words.

use super::*;

/// The most one word tells two languages apart, in nats: names and loanwords mislead.
const WORD_EVIDENCE_MAX: f32 = 3.0;
/// What each word back counts for, compared with the one after it.
const WORD_EVIDENCE_DECAY: f32 = 0.6;
/// The least a language in use weighs, as ln: a word of it may come up in any sentence. Lower, the
/// sentence's own words gain little and such guests are corrected far worse (typing_eval's mix).
const UNLIKELY_LANGUAGE_MIN: f32 = -2.0;
/// A language with less than this share of the words of the fullest one has no dictionary, at most
/// a few words the user wrote: any word would look likely among so few.
const KNOWN_LANGUAGE_SHARE: f32 = 0.05;

impl PredictorEngine {
    /// Weighs the languages in use by the words of `recent`, the text before the word being written.
    pub fn follow_sentence(&mut self, recent: &str) {
        let s = &self.inner;
        let least_known = KNOWN_LANGUAGE_SHARE * s.active_total();
        let known = |bit: &usize| s.lang_totals[*bit] as f32 >= least_known;
        let in_use = || langs_in(s.active_lang_mask).filter(known);
        let mut evidence = [0.0f32; LANG_COUNT];
        let mut worth = 1.0;
        let words = recent
            .rsplit(|c: char| !c.is_alphabetic() && normalize_apostrophe(c) != '\'')
            .filter(|w| !w.is_empty());
        for word in words {
            let letters = word.chars().map(normalize_apostrophe).flat_map(char::to_lowercase);
            let Some(freqs) = s.freqs_spelled(letters) else { continue };
            if freqs.mask & s.active_lang_mask == 0 {
                continue;
            }
            let ln_p = |bit: usize| (freqs.by_lang[bit].max(1) as f32 / s.lang_totals[bit].max(1) as f32).ln();
            let best = in_use().map(ln_p).fold(f32::NEG_INFINITY, f32::max);
            for bit in in_use() {
                evidence[bit] += worth * (ln_p(bit) - best).max(-WORD_EVIDENCE_MAX);
            }
            worth *= WORD_EVIDENCE_DECAY;
        }
        let best = in_use().map(|bit| evidence[bit]).fold(f32::NEG_INFINITY, f32::max);
        let mut weights = [1.0; LANG_COUNT];
        for bit in in_use() {
            weights[bit] = (evidence[bit] - best).max(UNLIKELY_LANGUAGE_MIN).exp();
        }
        self.lang_weights = weights;
    }

    /// The weight of the likeliest of the languages in `mask`.
    pub(super) fn lang_weight(&self, mask: u8) -> f32 {
        langs_in(mask).map(|bit| self.lang_weights[bit]).fold(f32::MIN_POSITIVE, f32::max)
    }
}
