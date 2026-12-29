//! Which of the candidates the user meant: the word before them, names, and what the typed letters
//! spell as they are.

use super::apostrophe::is_english_i;
use super::search::{Candidate, PredictScratch};
use super::*;
use crate::predictor::dictionary::CORPUS_BIGRAM_MAX_BONUS;
use crate::predictor::history::AfterWord;

/// Words the typed letters spell exactly, up to accents and apostrophes ("lho" -> "l'ho"), are
/// what was typed: a correction that needs edits must be about a hundred times as likely.
const SPELLED_WORD_MARGIN: f32 = TYPING_FREQ_W * 2.0 * std::f32::consts::LN_10;
/// Share of that margin lost when a tap is on the border between two keys: the word next door may
/// be the one meant ("un" for "in").
const DOUBTFUL_TAP_SHARE: f32 = 0.5;
/// The literal typed word also beats those variants unless one is about ten times as likely:
/// Italian "pero" becomes "però", Spanish "esta" stays next to "está".
const TYPED_WORD_MARGIN: f32 = TYPING_FREQ_W * std::f32::consts::LN_10;
/// What a name typed where a capital proves nothing keeps: a word a neighbouring key away must
/// be some fifteen times as common to win ("xiao" -> "ciao", while "Gino" stays beside "fino").
const NAME_MARGIN: f32 = TYPED_WORD_MARGIN * 0.5;
/// The same for a name typed with its capital at the start of a sentence, where it may still be
/// the keyboard's.
const CAPITAL_NAME_MARGIN: f32 = 2.5;
/// Share of the glide's sentence context a typed word gets. Capped below `SPELLED_WORD_MARGIN`,
/// so context ranks the corrections of a typo but never overrides a word typed with clear taps.
const CONTEXT_W: f32 = TYPING_FREQ_W / 0.85;
const CONTEXT_MAX: f32 = TYPED_WORD_MARGIN;
/// What each letter a word adds costs, beyond its price as a completion, where Space would write it:
/// who ends a word has typed all of it ("ul" is "il", not "ulivi").
const WHOLE_WORD_COST: f32 = 1.0;

/// What is known to follow the word before the typed one.
struct Context<'a> {
    engine: &'a PredictorEngine,
    written: Option<AfterWord<'a>>,
    pairs: Option<&'a [CorpusBigram]>,
    inv_corpus_total: f32,
}

impl Context<'_> {
    /// What `word` gains by coming here. Only the pair counts: the user's single-word habits are
    /// already in the frequencies.
    fn bonus(&self, word: &str, freqs: &LangFreqs) -> f32 {
        let s = &self.engine.inner;
        let p_corpus = freqs.max_in(s.active_lang_mask) as f32 * self.inv_corpus_total;
        let habit = self.written.as_ref().map_or(0.0, |after| after.bonus(word, p_corpus));
        let pair = self
            .pairs
            .and_then(|pairs| self.engine.lift_of(word, pairs))
            .map_or(0.0, |lift| (s.glide_params.bigram_w * lift).min(CORPUS_BIGRAM_MAX_BONUS));
        ((habit + pair) * CONTEXT_W).clamp(0.0, CONTEXT_MAX)
    }
}

/// How the letters were typed, which every candidate that spells them is judged by.
struct Manner {
    title_case: bool,
    has_apostrophe: bool,
    is_elision: bool,
    means_a_name: bool,
    /// What a word earns by spelling the letters: less the less clear the taps are.
    spelled_margin: f32,
    /// What the literal word earns over its variants, less in the same way.
    literal_margin: f32,
}

impl Manner {
    /// What a word earns by spelling the letters, `literal`ly or up to accents and apostrophes.
    fn margin(&self, is_name: bool, literal: bool) -> f32 {
        match (is_name && !self.means_a_name, literal) {
            (true, true) if self.title_case => CAPITAL_NAME_MARGIN,
            (true, true) => NAME_MARGIN,
            (true, false) => 0.0,
            (false, true) => self.spelled_margin + self.literal_margin,
            (false, false) => self.spelled_margin,
        }
    }
}

/// The candidates that spell the typed letters up to accents and apostrophes, taken together.
#[derive(Default)]
struct Spelled {
    any: bool,
    vouched: bool,
    /// The name these letters spell as they are, by index, and its score.
    name: Option<(usize, f32)>,
}

impl PredictorEngine {
    /// Adds to the candidates' scores what the word before and the letters as typed say for them.
    /// Returns whether some candidate spells those letters.
    pub(super) fn judge_candidates(&self, sc: &mut PredictScratch, typed: Typed) -> bool {
        let s = &self.inner;
        let context = Context {
            engine: self,
            written: self.history.after(typed.prev, s.active_lang_mask),
            pairs: self.pairs_after(typed.prev),
            inv_corpus_total: 1.0 / s.active_total(),
        };
        let manner = self.manner_of(&sc.input, typed);
        let mut spelled = Spelled::default();
        for i in 0..sc.candidates.len() {
            let mut candidate = sc.candidates[i];
            sc.spell(candidate.path);
            let (word, typed_lower) = (sc.word.as_str(), sc.typed_lower.as_str());
            let freqs = s.word_freqs_of(&s.nodes[candidate.node_idx]);
            if self.is_removed(word, typed_lower, freqs) {
                candidate.score = f32::NEG_INFINITY;
            } else if let Some(freqs) = freqs.filter(|f| f.mask & s.active_lang_mask != 0) {
                candidate.score += context.bonus(word, freqs);
                let drops_apostrophe = manner.has_apostrophe && !word.contains('\'');
                // "l'etto" is an article and a word, whatever "letto" is.
                if skeleton(word).eq(skeleton(typed_lower)) && !(drops_apostrophe && manner.is_elision) {
                    let vouched = freqs.vouched & s.active_lang_mask != 0;
                    spelled.any = true;
                    spelled.vouched |= vouched;
                    if !drops_apostrophe {
                        let literal = word == typed_lower;
                        // Who the user knows is meant as often as any word: the name stays as typed.
                        let is_name = freqs.is_name_in(s.active_lang_mask) && !is_english_i(word) && s.contact_name(word).is_none();
                        candidate.vouched = vouched;
                        candidate.margin = manner.margin(is_name, literal);
                        if is_name && literal {
                            spelled.name = Some((i, candidate.score));
                        }
                    }
                }
            }
            sc.candidates[i] = candidate;
        }
        // Once a vouched word spells the letters, only vouched words count as spelling them, and
        // beside a name only the more frequent ones ("Marco" is no "marcò"), or none if it is meant.
        for (i, candidate) in sc.candidates.iter_mut().enumerate() {
            let gives_way =
                spelled.name.is_some_and(|(at, score)| i != at && (manner.means_a_name || candidate.score < score));
            if (candidate.vouched || !spelled.vouched) && !gives_way {
                candidate.score += candidate.margin;
            }
        }
        spelled.any
    }

    fn manner_of(&self, input: &[char], typed: Typed) -> Manner {
        let doubt = self.tap_doubt(input, typed.taps);
        Manner {
            title_case: input[0].is_uppercase(),
            // Nobody types one by accident: "dov'e" is "dov'è", never "dove".
            has_apostrophe: input[..input.len() - 1].contains(&'\''),
            is_elision: self.is_elision(typed.word),
            means_a_name: typed.starts_a_name(),
            spelled_margin: SPELLED_WORD_MARGIN * (1.0 - DOUBTFUL_TAP_SHARE * doubt),
            literal_margin: TYPED_WORD_MARGIN * (1.0 - doubt),
        }
    }

    /// A removed dictionary word typed out in full is still a word: offered for no other
    /// letters, but never autocorrected away. One only the user wrote is a slip again.
    fn is_removed(&self, word: &str, typed_lower: &str, freqs: Option<&LangFreqs>) -> bool {
        self.inner.blocked_words.contains(word) && !(word == typed_lower && freqs.is_some_and(|f| f.listed))
    }

    /// Sorts the candidates best first, but for the one Space writes, which goes before them all.
    /// Returns its score as a whole word, -inf when there is none.
    pub(super) fn rank_candidates(&self, candidates: &mut [Candidate]) -> f32 {
        candidates.sort_unstable_by(|a, b| b.score.total_cmp(&a.score).then(a.node_idx.cmp(&b.node_idx)));
        // A correction goes there before a completion.
        let as_whole_word = |c: &Candidate| c.score - WHOLE_WORD_COST * c.added as f32;
        let whole = candidates.iter().map(as_whole_word).enumerate();
        let Some((first, top_score)) = whole.max_by(|a, b| a.1.total_cmp(&b.1).then(b.0.cmp(&a.0))) else {
            return f32::NEG_INFINITY;
        };
        if top_score >= self.unknown_word_score() {
            candidates[..=first].rotate_right(1);
        }
        top_score
    }
}

/// The best `max_results` words, with the capitals of `typed`.
pub(super) fn write_out(sc: &mut PredictScratch, typed: &str, max_results: usize) -> Vec<String> {
    let (all_caps, title_case) = (is_all_caps(typed), sc.input[0].is_uppercase());
    let mut words = Vec::with_capacity(max_results);
    for i in 0..sc.candidates.len().min(max_results) {
        let candidate = sc.candidates[i];
        if candidate.score == f32::NEG_INFINITY {
            break;
        }
        sc.spell(candidate.path);
        words.push(if all_caps {
            sc.word.to_uppercase()
        } else if title_case || is_english_i(&sc.word) {
            capitalized(&sc.word)
        } else {
            sc.word.clone()
        });
    }
    words
}
