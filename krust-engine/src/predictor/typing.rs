//! Typed words: what the letters stand for, how they may go on, and the words that come next.

use super::history::count_in;
use super::*;

mod apostrophe;
mod ranking;
mod search;
mod split;
mod taps;

use search::PredictScratch;
use taps::Taps;

/// Weight of ln(frequency) in a typed word's score.
const TYPING_FREQ_W: f32 = 0.65;
/// How likely a word no dictionary knows is taken to be (a name, slang): typed letters spelling
/// nothing are kept unless a correction beats such a word. A frequent word then wins over a slip
/// or two, a rare one only over a near miss, as on Gboard.
const UNKNOWN_WORD_P: f32 = 3e-8;
/// A capital the user typed mid-sentence says name: a correction must be that much better. German
/// capitalizes every noun, so there it says nothing.
const CAPITAL_MARGIN: f32 = 2.0;
/// Capitals throughout, in words this short, are an acronym: never corrected.
const ACRONYM_MAX_LETTERS: usize = 4;
/// Shorter letters are more often a slip than a rare word.
const RARE_WORD_MIN_LETTERS: usize = 3;
/// How far a correction must score above one of an unknown word to replace a rare word:
/// "cpn" is listed too, and still "con".
const RARE_WORD_MARGIN: f32 = 4.0;
/// The same for a regular form of an Italian verb: "domai" is one of "domare", and still "domani".
const VERB_FORM_MARGIN: f32 = 5.0;
/// The same for a word made from another: slips end in "-ino" or "-one" by chance more often.
const DERIVED_WORD_MARGIN: f32 = 2.0;
/// A split replaces the typed letters only this far above keeping them; below it is offered in
/// the bar, so a wrong split costs a glance rather than an autocorrection. With the costs in [split]
/// it brings autocorrections of unlisted words into two from 42% to 10%.
const SPLIT_AUTOCORRECT_MARGIN: f32 = 1.5;
/// How far above the best single word a split must score to come before it: a typo is far more common
/// than a forgotten space.
const SPLIT_OVER_WORD_MARGIN: f32 = 1.0;
/// A word the user wrote after the previous word before outranks the dictionary's guesses.
const USER_SUCCESSOR_BONUS: f32 = 2.0;
/// A next word both the user and the dictionary pairs back is likelier than either says alone.
const AGREED_SUCCESSOR_BONUS: f32 = 0.5;
/// Stands for any word in the lists of next words: what follows it, follows those that have no list.
const ANY_WORD: &str = "*";
/// Misspellings so common that they are known by heart, where another word is nearer to the letters.
const EVERYDAY_SLIPS: [(u8, &str, &str); 11] = [
    (LANG_IT, "pò", "po'"),
    (LANG_IT, "sè", "sé"),
    (LANG_IT, "qual'è", "qual è"),
    (LANG_IT, "qual'e", "qual è"),
    (LANG_IT, "qual'era", "qual era"),
    (LANG_IT, "nonè", "non è"),
    (LANG_IT, "aereoporto", "aeroporto"),
    (LANG_IT, "sopratutto", "soprattutto"),
    (LANG_EN, "alot", "a lot"),
    (LANG_EN, "infact", "in fact"),
    (LANG_EN, "definately", "definitely"),
];

thread_local! {
    static PREDICT_SCRATCH: RefCell<PredictScratch> = RefCell::new(PredictScratch::default());
}

/// The letters of a word as typed, with the word before them in lowercase, "" for none.
#[derive(Clone, Copy)]
struct Typed<'a> {
    word: &'a str,
    taps: Taps<'a>,
    prev: &'a str,
}

impl<'a> Typed<'a> {
    fn without_taps(word: &'a str, prev: &'a str) -> Self {
        Self { word, taps: Taps::default(), prev }
    }

    /// A capital mid-sentence says the user means a name, as capitals throughout do; one at a
    /// sentence start is the keyboard's, and lowercase letters spell a name only by chance.
    fn starts_a_name(&self) -> bool {
        self.word.starts_with(char::is_uppercase) && (!self.prev.is_empty() || is_all_caps(self.word))
    }
}

struct Prediction {
    words: Vec<String>,
    /// Some candidate is what the letters spell up to accents and apostrophes.
    spells_a_word: bool,
    /// Score of the best candidate as a whole word, or -inf when there is none.
    top_score: f32,
}

impl Prediction {
    /// `word` may be among the candidates already.
    fn put_first(&mut self, word: String) {
        self.words.retain(|w| *w != word);
        self.words.insert(0, word);
    }
}

fn is_all_caps(word: &str) -> bool {
    word.chars().nth(1).is_some() && word.chars().all(|c| !c.is_alphabetic() || c.is_uppercase())
}

/// One letter replaced, left out, added or swapped with its neighbour.
pub(super) fn one_slip_apart(a: &str, b: &str) -> bool {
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

impl PredictorEngine {
    /// Suggestions for the typed letters, the first being what Space writes. `prev_word` (lowercase,
    /// "" for none) is the word before them, whose usual successors win close calls.
    pub fn predict(
        &self,
        typed_word: &str,
        tap_xs: &[f32],
        tap_ys: &[f32],
        prev_word: &str,
        max_results: usize,
    ) -> Vec<String> {
        let taps = Taps { xs: tap_xs, ys: tap_ys };
        self.suggest(Typed { word: typed_word, taps, prev: prev_word }, max_results)
    }

    fn suggest(&self, typed: Typed, max_results: usize) -> Vec<String> {
        // Never panics across JNI: a call that finds the buffers in use gets fresh ones.
        let mut prediction = PREDICT_SCRATCH.with(|cell| match cell.try_borrow_mut() {
            Ok(mut scratch) => self.search(&mut scratch, typed, max_results),
            Err(_) => self.search(&mut PredictScratch::default(), typed, max_results),
        });
        let to_beat = self.score_to_correct(typed);
        if let Some(written) = self.known_by_rule(typed, &prediction, to_beat) {
            prediction.put_first(written);
        } else if !prediction.spells_a_word {
            if let Some(words) = self.predict_after_elision(typed, max_results) {
                return elision_or_listed(typed.word, words, prediction.words, max_results);
            }
            if prediction.top_score < self.unknown_word_score() {
                if let Some(words) = self.predict_possessive(typed, max_results) {
                    return words;
                }
            }
            self.add_split(&mut prediction, typed.word, to_beat);
            if !prediction.words.is_empty() && prediction.top_score < to_beat {
                prediction.put_first(typed.word.to_string());
            }
        }
        prediction.words.truncate(max_results.max(1));
        self.with_personal_spellings(prediction.words, max_results)
    }

    /// The candidates for the typed letters, ranked; `sc` keeps them with their scores.
    fn search(&self, sc: &mut PredictScratch, typed: Typed, max_results: usize) -> Prediction {
        sc.start(typed.word);
        if max_results == 0 || self.inner.nodes.len() <= 1 || sc.input.is_empty() {
            return Prediction { words: Vec::new(), spells_a_word: true, top_score: f32::NEG_INFINITY };
        }
        self.find_candidates(sc, typed.taps);
        let spells_a_word = self.judge_candidates(sc, typed);
        let top_score = self.rank_candidates(&mut sc.candidates);
        Prediction { words: ranking::write_out(sc, typed.word, max_results), spells_a_word, top_score }
    }

    /// The score typed letters spelling no word would have as a word of `UNKNOWN_WORD_P`.
    fn unknown_word_score(&self) -> f32 {
        let s = &self.inner;
        TYPING_FREQ_W * (UNKNOWN_WORD_P * s.active_total() + 1.0).ln()
            + Self::language_score_offset(s.active_lang_mask, s.active_lang_mask)
    }

    /// What a correction must score to be written over these letters, when no dictionary knows them.
    fn score_to_correct(&self, typed: Typed) -> f32 {
        if is_all_caps(typed.word) && typed.word.chars().count() <= ACRONYM_MAX_LETTERS {
            f32::INFINITY
        } else if typed.starts_a_name() && self.inner.active_lang_mask & LANG_DE == 0 {
            self.unknown_word_score() + CAPITAL_MARGIN
        } else {
            self.unknown_word_score()
        }
    }

    /// What the letters stand for whatever the candidates of `prediction`: a slip known by heart, an accent
    /// typed on purpose, a word the one before leaves no doubt about, a rare word or a regular form.
    fn known_by_rule(&self, typed: Typed, prediction: &Prediction, to_beat: f32) -> Option<String> {
        let top_score = prediction.top_score;
        self.everyday_slip(typed.word)
            .or_else(|| self.accent_is_meant(typed.word, prediction.words.first()).then(|| typed.word.to_string()))
            .or_else(|| self.accented_after(typed.word, typed.prev))
            .or_else(|| {
                let is_rare = top_score < to_beat + RARE_WORD_MARGIN
                    && typed.word.chars().count() >= RARE_WORD_MIN_LETTERS
                    && self.is_rare_word(typed.word, self.inner.active_lang_mask);
                is_rare.then(|| typed.word.to_string())
            })
            .or_else(|| {
                self.unlisted_italian(typed.word)
                    .filter(|form| form != typed.word || top_score < to_beat + VERB_FORM_MARGIN)
            })
            .or_else(|| {
                let is_derived = top_score < to_beat + DERIVED_WORD_MARGIN && self.derives(typed.word);
                is_derived.then(|| typed.word.to_string())
            })
    }

    /// What a slip of `EVERYDAY_SLIPS` stands for, with the case it was typed in. One the user made
    /// a word of their own stays.
    fn everyday_slip(&self, typed: &str) -> Option<String> {
        let letters = || typed.chars().map(normalize_apostrophe).flat_map(char::to_lowercase);
        let &(_, _, meant) = EVERYDAY_SLIPS
            .iter()
            .find(|(lang, slip, _)| self.inner.active_lang_mask & lang != 0 && slip.chars().eq(letters()))
            .filter(|(_, slip, _)| self.lexicon_freqs(slip).is_none_or(|freqs| freqs.listed))?;
        Some(with_case_of(typed, meant.to_string()))
    }

    /// Offers the letters read as two words: first when that is surely what they are, else second. In German
    /// they are never surely two: it joins words into new ones no dictionary has ("Winternebel").
    fn add_split(&self, prediction: &mut Prediction, typed: &str, to_beat: f32) {
        let Some((split, score)) = self.split_run_together(typed) else { return };
        let may_be_two = self.inner.active_lang_mask & LANG_DE == 0;
        let confident = may_be_two && score >= to_beat + SPLIT_AUTOCORRECT_MARGIN;
        let beats_word = score > prediction.top_score + SPLIT_OVER_WORD_MARGIN;
        let goes_first = may_be_two && beats_word && (confident || prediction.top_score < to_beat);
        prediction.words.insert(if goes_first { 0 } else { 1.min(prediction.words.len()) }, split);
        if confident {
            prediction.top_score = prediction.top_score.max(score);
        }
    }

    /// Words likely to follow `prev_word` (lowercase; "" at the start of a sentence): the ones the user wrote
    /// after it and, with `everyones`, those that follow it in the dictionaries, or any word if they are too few.
    pub fn predict_next(&self, prev_word: &str, max_results: usize, everyones: bool) -> Vec<String> {
        let s = &self.inner;
        let mask = s.active_lang_mask;
        let mut ranked: Vec<(&str, f32)> = Vec::new();
        if let Some(after) = self.history.successors(prev_word) {
            let total = after.values().map(|c| count_in(c, mask) as f32).sum::<f32>().max(1.0);
            for (word, counts) in after {
                let count = count_in(counts, mask);
                if count > 0 {
                    ranked.push((word, (count as f32 / total).ln() + USER_SUCCESSOR_BONUS));
                }
            }
        }
        if everyones {
            for (word, ln_p) in self.corpus_successors(prev_word) {
                match ranked.iter_mut().find(|(w, _)| w.eq_ignore_ascii_case(word)) {
                    // Spelled as the dictionaries do: the user's own are all in lowercase, "i" too.
                    Some(entry) => *entry = (word, entry.1.max(ln_p) + AGREED_SUCCESSOR_BONUS),
                    None => ranked.push((word, ln_p)),
                }
            }
        }
        let is_blocked = |word: &str| s.blocked_words.contains(&word.to_lowercase());
        ranked.retain(|(w, _)| !is_blocked(w));
        ranked.sort_unstable_by(|a, b| b.1.total_cmp(&a.1).then(a.0.cmp(b.0)));
        if everyones && ranked.len() < max_results {
            let mut usual: Vec<(&str, f32)> = Vec::new();
            for (word, ln_p) in self.corpus_successors(ANY_WORD) {
                match ranked.iter_mut().find(|(w, _)| w.eq_ignore_ascii_case(word)) {
                    Some(entry) => entry.0 = word,
                    None if word.eq_ignore_ascii_case(prev_word) || is_blocked(word) => {}
                    None => usual.push((word, ln_p)),
                }
            }
            usual.sort_unstable_by(|a, b| b.1.total_cmp(&a.1));
            ranked.append(&mut usual);
        }
        let spelled = |word: &str| if s.is_german_noun(word) { capitalized(word) } else { word.to_string() };
        ranked.into_iter().take(max_results).map(|(w, _)| spelled(w)).collect()
    }

    /// What follows `prev` in the dictionaries of the languages in use, each with ln P(next | prev).
    /// After "dell'acqua" what follows "acqua", if it has nothing itself.
    fn corpus_successors(&self, prev: &str) -> impl Iterator<Item = (&str, f32)> {
        let s = &self.inner;
        let mask = s.active_lang_mask;
        let known = &s.corpus_successors;
        let list = known.get(prev).or_else(|| known.get(prev.split_once('\'').filter(|(_, word)| !word.is_empty())?.1));
        list.into_iter().flatten().filter(move |(_, _, langs)| langs & mask != 0).map(move |&(id, ln_p, langs)| {
            (&*s.successor_words[id as usize], ln_p + self.lang_weight(langs & mask).ln())
        })
    }

    /// Learned words that look like slips: listed in no dictionary, one key or letter away from
    /// a dictionary word autocorrect would confidently have written instead, as `word\tfix`.
    /// Off the typing path, for the learned-words screen.
    pub fn likely_typos(&self, words: &str) -> Vec<String> {
        let mut sc = PredictScratch::default();
        words
            .lines()
            .map(|word| word.trim().to_lowercase())
            .filter(|word| word.chars().count() >= 2)
            .filter(|word| !self.lexicon_freqs(word).is_some_and(|f| f.listed) && !self.is_rare_word(word, LANG_ALL))
            .filter_map(|word| Some(format!("{word}\t{}", self.slip_of(&mut sc, &word)?)))
            .collect()
    }

    /// The dictionary word that `word` is one slip away from, if autocorrect would write it.
    fn slip_of(&self, sc: &mut PredictScratch, word: &str) -> Option<String> {
        let s = &self.inner;
        self.search(sc, Typed::without_taps(word, ""), 3);
        for i in 0..sc.candidates.len() {
            let candidate = sc.candidates[i];
            if candidate.score < self.unknown_word_score() {
                break;
            }
            if s.word_freqs_of(candidate.node_idx).is_some_and(|f| f.listed) {
                sc.spell(candidate.path);
                if sc.word != word && one_slip_apart(word, &sc.word) {
                    return Some(sc.word.clone());
                }
            }
        }
        None
    }

    /// How the typed letters are read, for the diagnostics in Settings: the best candidates with
    /// their scores and dictionary counts, and the score an unknown word is kept at. Not on the
    /// typing path, so it allocates freely.
    pub fn explain(&self, typed_word: &str, prev_word: &str) -> String {
        use std::fmt::Write;
        let s = &self.inner;
        let mut sc = PredictScratch::default();
        let prediction = self.search(&mut sc, Typed::without_taps(typed_word, prev_word), 3);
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
            let freqs = s.word_freqs_of(candidate.node_idx);
            let count = freqs.map_or(0, |f| f.max_in(LANG_ALL));
            let name = if freqs.is_some_and(|f| f.is_name_in(s.active_lang_mask)) { " name" } else { "" };
            let _ = writeln!(out, "{:<16} {:>7.2} {:>8}{name}", sc.word, candidate.score, count);
        }
        let _ = write!(out, "bar: {}", self.predict(typed_word, &[], &[], prev_word, 3).join(" | "));
        out
    }
}

/// The words read after an elision, unless a listed one is a letter away. The rest alone does not
/// know what the article goes with: "un'altr" begins "un'altra", which is listed whole, and not the
/// commoner "altri". More letters away, a slip is likelier ("dell'aqua" is no "dell'aquario").
fn elision_or_listed(typed: &str, mut words: Vec<String>, listed: Vec<String>, max_results: usize) -> Vec<String> {
    if words.first().is_none_or(|top| top == typed) {
        return words;
    }
    let begun = typed.to_lowercase().replace('\u{2019}', "'");
    let lacks_a_letter =
        |w: &String| w.to_lowercase().strip_prefix(&begun).is_some_and(|left| left.chars().count() == 1);
    if let Some(whole) = listed.into_iter().find(lacks_a_letter) {
        words.retain(|w| w.replace('\u{2019}', "'") != whole);
        words.insert(0, whole);
        words.truncate(max_results.max(1));
    }
    words
}
