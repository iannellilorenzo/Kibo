//! Reading word lists: one word a line, with how often it is used if the list says.

use super::*;

/// Counts above this are compressed, so that lists cut from huge corpora stay comparable with the others.
const LARGE_COUNT: u64 = 10_000_000;
/// The first word of a list without counts, which comes in order of frequency, counts as this many
/// uses, each next one as one less.
const FIRST_UNCOUNTED: u32 = 60_000;

pub(super) struct ListedWord {
    /// In lowercase.
    pub(super) word: String,
    pub(super) freq: u32,
    /// The list writes it in lowercase somewhere: it is no name.
    pub(super) lowercase: bool,
    /// The list writes it with a capital on its first letter alone somewhere: it is no "SMS" or "McDonald".
    pub(super) capitalized: bool,
}

/// The words of `text`, sorted, each once: lines of `word freq`, `rank word freq` or plain `word`,
/// split at blanks, commas or semicolons.
pub(super) fn parse(text: &str) -> Vec<ListedWord> {
    let mut uncounted = FIRST_UNCOUNTED;
    let mut words: Vec<ListedWord> = Vec::with_capacity(text.len() / 12 + 16);
    for line in text.lines() {
        let line = line.trim().trim_start_matches('\u{feff}');
        if line.starts_with('#') {
            continue;
        }
        let Some((written, count)) = word_and_count(line) else { continue };
        let word: String = written.chars().map(normalize_apostrophe).flat_map(char::to_lowercase).collect();
        if !is_lexicon_word(&word) {
            continue;
        }
        let freq = count.and_then(|count| count.parse().ok()).map_or_else(
            || {
                let freq = uncounted;
                uncounted = (uncounted - 1).max(10);
                freq
            },
            freq_of_count,
        );
        let lowercase = !written.starts_with(char::is_uppercase);
        let capitalized = !lowercase && !written.chars().skip(1).any(char::is_uppercase);
        words.push(ListedWord { word, freq, lowercase, capitalized });
    }
    words.sort_unstable_by(|a, b| a.word.cmp(&b.word));
    words.dedup_by(|again, kept| {
        let same = again.word == kept.word;
        if same {
            kept.freq = kept.freq.saturating_add(again.freq);
            kept.lowercase |= again.lowercase;
            kept.capitalized |= again.capitalized;
        }
        same
    });
    words
}

/// The columns of a line that hold the word and its count.
fn word_and_count(line: &str) -> Option<(&str, Option<&str>)> {
    let mut cols = line.split(|c: char| c.is_whitespace() || c == ',' || c == ';').filter(|col| !col.is_empty());
    let (first, second, third) = (cols.next()?, cols.next(), cols.next());
    let is_rank = first.chars().all(|c| c.is_ascii_digit());
    match second {
        Some(word) if is_rank && third.is_some() && word.chars().any(char::is_alphabetic) => Some((word, third)),
        _ => Some((first, second)),
    }
}

fn freq_of_count(count: u64) -> u32 {
    if count > LARGE_COUNT {
        (LARGE_COUNT + count / 1_000).min(u32::MAX as u64) as u32
    } else {
        count.max(1) as u32
    }
}
