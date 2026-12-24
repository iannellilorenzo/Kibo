//! Reading typed letters as two words run together.

use super::*;

/// Reading a typo as two words run together ("ciaocome") costs this much, plus
/// `SLIP_COST` when a key above the space bar stood in for it ("ciaobcome").
const SPLIT_COST: f32 = 0.8;
const SLIP_COST: f32 = 0.6;
/// Weight of the lift of two words that go together ("nonho" is "non ho", not "nonno").
const PAIR_W: f32 = 0.5;
/// A real word missing from the dictionaries ("accendeva", "lombardia") still runs along known
/// words past the split ("accendevano", "lombardi") and ends a letter or two short of one; two
/// words typed together rarely do. Charged per such letter, these cut splits of unlisted Italian
/// words from 42% to 20% while keeping 95% of run-together pairs (`split_eval`).
const PAST_COST: f32 = 1.0;
const NEAR_WORD_COST: f32 = 1.0;
/// Letters this few and a word rarer than this are an abbreviation or a scrap ("gg", "rs"), no half of a split.
const SCRAP_MAX_LETTERS: usize = 3;
const SCRAP_FREQ: f32 = 800.0;
/// Longer than this, letters are no two words but a string of its own.
const MAX_LETTERS: usize = 48;

/// Two words in a run of letters: the first ends at `at`, the other starts `skip` letters later.
#[derive(Clone, Copy)]
struct Split {
    at: usize,
    skip: usize,
    score: f32,
}

impl PredictorEngine {
    /// Reads `typed` as two words run together, or joined by a key above the space bar typed in
    /// place of Space: the most frequent such pair and its score, comparable to a prediction's.
    pub(super) fn split_run_together(&self, typed: &str) -> Option<(String, f32)> {
        if !self.inner.split_words {
            return None;
        }
        // On the stack since this runs on every keystroke.
        let mut buf = ['\0'; MAX_LETTERS];
        let mut len = 0;
        for c in typed.chars().flat_map(char::to_lowercase) {
            *buf.get_mut(len)? = c;
            len += 1;
        }
        let letters = &buf[..len];
        // Lowercasing that changes the length ("İ") would misalign the split with `typed`.
        if len < 5 || typed.chars().count() != len || !letters.iter().all(|c| c.is_alphabetic()) {
            return None;
        }
        let known = self.known_start(letters);
        let mut best: Option<Split> = None;
        for at in 2..=len - 2 {
            let may_be_space = at + 3 <= len && self.is_above_space(letters[at]);
            for skip in 0..=may_be_space as usize {
                let Some(score) = self.split_score(letters, at, skip, known) else { continue };
                if best.is_none_or(|best| score > best.score) {
                    best = Some(Split { at, skip, score });
                }
            }
        }
        best.map(|split| (split.write(typed, letters), split.score))
    }

    /// The score of `letters` as a word of `at` letters and one `skip` letters later, or None when they are
    /// no two words; `known` is how far the letters run along known words.
    fn split_score(&self, letters: &[char], at: usize, skip: usize, known: usize) -> Option<f32> {
        let s = &self.inner;
        let (left, right) = (&letters[..at], &letters[at + skip..]);
        let freq = self.half_freq(left)?.min(self.half_freq(right)?);
        let mut buf = [0u8; MAX_LETTERS * 4 + 1];
        let mut len = 0;
        for &c in left.iter().chain(&[' ']).chain(right) {
            len += c.encode_utf8(&mut buf[len..]).len();
        }
        let pair = std::str::from_utf8(&buf[..len]).unwrap_or_default();
        // A split removed from the bar is blocked as a whole.
        if s.blocked_words.contains(pair) {
            return None;
        }
        let lift = pair
            .split_once(' ')
            .and_then(|(prev, next)| self.lift_of(next, s.corpus_bigrams.get(prev)?))
            .unwrap_or(0.0);
        Some(
            TYPING_FREQ_W * (freq + 1.0).ln()
                + PAIR_W * lift
                + Self::language_score_offset(s.active_lang_mask, s.active_lang_mask)
                - SPLIT_COST
                - PAST_COST * known.saturating_sub(at) as f32
                - NEAR_WORD_COST * 3usize.saturating_sub(letters.len() - known) as f32
                - skip as f32 * SLIP_COST,
        )
    }

    /// How frequent `half` is as a word, None when it is none or a scrap.
    fn half_freq(&self, half: &[char]) -> Option<f32> {
        let s = &self.inner;
        let min_freq = if half.len() <= SCRAP_MAX_LETTERS { SCRAP_FREQ } else { 1.0 };
        let freqs = s.freqs_spelled(half.iter().copied())?;
        Some(freqs.likeliest_in(s.active_lang_mask, &self.lang_weights)).filter(|&freq| freq >= min_freq)
    }

    /// How many of `letters` begin some known word.
    fn known_start(&self, letters: &[char]) -> usize {
        let nodes = &self.inner.nodes;
        let mut node = 0;
        let steps = letters.iter().map_while(|&ch| {
            node = nodes[node].find_child(ch)?;
            Some(node)
        });
        steps.count()
    }

    /// Whether the key of `letter` lies just above the space bar.
    fn is_above_space(&self, letter: char) -> bool {
        let s = &self.inner;
        let last_row = s.key_coords.iter().flatten().map(|&(_, y)| y).fold(f32::NEG_INFINITY, f32::max);
        s.key_of(letter).is_some_and(|(x, y)| (y - last_row).abs() < 0.05 && (0.2..=0.8).contains(&x))
    }
}

impl Split {
    /// The two words of `typed`, the second in capitals only if all of it is. `letters` are its own in lowercase.
    fn write(self, typed: &str, letters: &[char]) -> String {
        let left_end = typed.char_indices().nth(self.at).map_or(typed.len(), |(i, _)| i);
        let right = letters[self.at + self.skip..].iter();
        let mut split = String::with_capacity(typed.len() + 1);
        split.push_str(&typed[..left_end]);
        split.push(' ');
        if typed.chars().all(char::is_uppercase) {
            split.extend(right.flat_map(|c| c.to_uppercase()));
        } else {
            split.extend(right);
        }
        split
    }
}
