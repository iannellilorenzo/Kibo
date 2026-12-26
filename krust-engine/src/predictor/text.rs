//! Letters and spellings, whatever the dictionaries hold.

/// Typographic and backtick apostrophes ("don’t", or "don`t" in some word lists) mean the
/// plain one, which is what the keyboard types.
pub(super) fn normalize_apostrophe(c: char) -> char {
    match c {
        '\u{2019}' | '\u{2018}' | '\u{02BC}' | '`' | '\u{00B4}' => '\'',
        other => other,
    }
}

/// A word as taps spell it: lowercase base letters, without accents or apostrophes.
pub(super) fn skeleton(word: &str) -> impl Iterator<Item = char> + '_ {
    word.chars().filter(|&c| c != '\'').map(base_char)
}

/// Word-list tokens worth indexing: letters with inner apostrophes or hyphens. Drops the
/// tokenizer fragments of subtitle-derived lists ("'s", "don.t", "'perche").
pub(super) fn is_lexicon_word(word: &str) -> bool {
    word.chars().any(char::is_alphabetic)
        && !word.starts_with('\'')
        && word.chars().all(|c| c.is_alphabetic() || c == '\'' || c == '-')
}

/// FNV-1a: stable, allocation-free and good enough to key a few hundred thousand words.
pub(super) fn word_hash(word: &str) -> u64 {
    parts_hash(&[word])
}

/// The [word_hash] of the word that `parts` make up.
pub(super) fn parts_hash(parts: &[&str]) -> u64 {
    parts
        .iter()
        .flat_map(|part| part.bytes())
        .fold(0xcbf2_9ce4_8422_2325, |h, b| (h ^ b as u64).wrapping_mul(0x0100_0000_01b3))
}

/// `word` with a capital first letter.
pub(super) fn capitalized(word: &str) -> String {
    let mut chars = word.chars();
    chars.next().map_or_else(String::new, |first| first.to_uppercase().chain(chars).collect())
}

/// `word` with the capitals `typed` has: on all letters, on the first or on none.
pub(super) fn with_case_of(typed: &str, word: String) -> String {
    let mut letters = typed.chars().filter(|c| c.is_alphabetic());
    match (letters.next().is_some_and(char::is_uppercase), letters.next().is_some_and(char::is_uppercase)) {
        (true, true) => word.to_uppercase(),
        (true, false) => capitalized(&word),
        _ => word,
    }
}

/// Whether some letter of `word` carries an accent.
pub(super) fn has_accent(word: &str) -> bool {
    word.chars().any(|c| c.is_alphabetic() && !c.is_ascii() && base_char(c).is_ascii())
}

/// The plain letter an accented one is a variant of, in lowercase.
#[inline]
pub(super) fn base_char(ch: char) -> char {
    if ch.is_ascii() {
        return ch.to_ascii_lowercase();
    }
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
