//! Words with an apostrophe no dictionary lists whole: each side is read on its own.

use super::taps::{Taps, NEIGHBOUR_TAP_COST, NEIGHBOUR_TAP_W};
use super::*;
use crate::predictor::italian::ELIDED;

/// What French shortens before a vowel ("j'aime", "qu'il").
const FRENCH_ELIDED: [&str; 15] =
    ["c", "d", "j", "l", "m", "n", "s", "t", "qu", "jusqu", "lorsqu", "puisqu", "quoiqu", "presqu", "quelqu"];
/// What follows the apostrophe of an English contraction, and never one that shortens a word.
const ENGLISH_ENDINGS: [&str; 7] = ["t", "s", "d", "m", "ll", "re", "ve"];
/// Farthest a slip may be, as a cost, to turn the start of an elision into a known one: a tap in the
/// middle of the next key, or a little past it.
const ELISION_SLIP_MAX_COST: f32 = NEIGHBOUR_TAP_COST + 1.125 * NEIGHBOUR_TAP_W;

/// The English pronoun with what is shortened after it ("i'm"), which takes a capital wherever it is.
pub(super) fn is_english_i(word: &str) -> bool {
    word.strip_prefix("i'").is_some_and(|end| ENGLISH_ENDINGS.contains(&end))
}

fn split_at_apostrophe(word: &str) -> Option<(&str, &str)> {
    word.rsplit_once(|c| normalize_apostrophe(c) == '\'')
}

impl PredictorEngine {
    /// An Italian or French apostrophe that spells no word is an elision ("dell'acqua", "j'aime"):
    /// the word after it is predicted on its own, so the article in front is never corrected away.
    /// In other languages it is a letter like any other ("didn'r" is "didn't"), so beside English
    /// only the words that do get shortened count: "Ken's" is no "ken'" before a "si".
    pub(super) fn predict_after_elision(&self, typed: Typed, max_results: usize) -> Option<Vec<String>> {
        if self.inner.active_lang_mask & (LANG_IT | LANG_FR) == 0 {
            return None;
        }
        let (head, tail) = split_at_apostrophe(typed.word)?;
        let mark = &typed.word[head.len()..typed.word.len() - tail.len()];
        let beside_english = self.inner.active_lang_mask & LANG_EN != 0;
        if tail.is_empty() || (beside_english && ENGLISH_ENDINGS.iter().any(|end| end.eq_ignore_ascii_case(tail))) {
            return None;
        }
        let article = match self.elided_meant(head, typed.taps) {
            Some(meant) => meant,
            None if beside_english && !self.elides(head) => return None,
            None => head,
        };
        let after = format!("{}'", article.to_lowercase());
        let tail = Typed { word: tail, taps: typed.taps.from(head.chars().count() + 1), prev: &after };
        Some(self.suggest(tail, max_results).into_iter().map(|w| format!("{article}{mark}{w}")).collect())
    }

    /// An English possessive no dictionary lists ("Yumi's"): its owner is what may need correcting.
    pub(super) fn predict_possessive(&self, typed: Typed, max_results: usize) -> Option<Vec<String>> {
        if self.inner.active_lang_mask & LANG_EN == 0 {
            return None;
        }
        let owner = ["'s", "\u{2019}s"].iter().find_map(|end| typed.word.strip_suffix(end))?;
        let ending = &typed.word[owner.len()..];
        let owners = self.suggest(Typed { word: owner, ..typed }, max_results);
        (!owners.is_empty()).then(|| owners.into_iter().map(|w| format!("{w}{ending}")).collect())
    }

    /// Whether `word` is a shortened word and one after it.
    pub(super) fn is_elision(&self, word: &str) -> bool {
        split_at_apostrophe(word).is_some_and(|(head, tail)| !tail.is_empty() && self.elides(head))
    }

    /// Whether `head` is a word one of the active languages writes shortened before an apostrophe.
    fn elides(&self, head: &str) -> bool {
        let mask = self.inner.active_lang_mask;
        let is_head = |word: &&str| word.eq_ignore_ascii_case(head);
        (mask & LANG_IT != 0 && ELIDED.iter().any(is_head)) || (mask & LANG_FR != 0 && FRENCH_ELIDED.iter().any(is_head))
    }

    /// The shortened word (lowercase) a slip turned into `head` ("dwll'" for "dell'"), if it is one.
    fn elided_meant(&self, head: &str, taps: Taps) -> Option<&'static str> {
        if self.inner.active_lang_mask & LANG_IT == 0 || ELIDED.contains(&head) || !head.chars().all(char::is_lowercase) {
            return None;
        }
        let one_slip_cost = |word: &str| -> Option<f32> {
            let mut slips = 0;
            let mut cost = 0.0;
            for (i, (typed, meant)) in head.chars().zip(word.chars()).enumerate() {
                slips += (typed != meant) as usize;
                cost += self.spatial_cost(taps.at(i), typed, meant);
            }
            (slips == 1 && cost <= ELISION_SLIP_MAX_COST).then_some(cost)
        };
        let letters = head.chars().count();
        ELIDED
            .iter()
            .filter(|word| word.chars().count() == letters)
            .filter_map(|&word| Some((one_slip_cost(word)?, word)))
            .min_by(|a, b| a.0.total_cmp(&b.0))
            .map(|(_, word)| word)
    }
}
