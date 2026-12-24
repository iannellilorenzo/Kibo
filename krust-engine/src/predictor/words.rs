//! The words of the engine: the trie that ends in them, and how often each language uses them.

use super::*;

/// Trie nodes that end no word.
pub(super) const NO_WORD: u32 = u32::MAX;

#[derive(Clone, Debug)]
pub(super) struct TrieNode {
    /// Sorted by letter. Narrow indices: with several languages there are hundreds of thousands of edges.
    pub(super) children: Vec<(char, u32)>,
    pub(super) max_subtree_freq: u32,
    /// Index into `PredictorState::word_freqs`, or `NO_WORD`.
    pub(super) word: u32,
}

impl TrieNode {
    pub(super) fn new() -> Self {
        Self {
            children: Vec::new(),
            max_subtree_freq: 0,
            word: NO_WORD,
        }
    }

    pub(super) fn children(&self) -> impl Iterator<Item = (char, usize)> + '_ {
        self.children.iter().map(|&(ch, idx)| (ch, idx as usize))
    }

    pub(super) fn find_child(&self, ch: char) -> Option<usize> {
        self.children
            .binary_search_by_key(&ch, |&(c, _)| c)
            .ok()
            .map(|idx| self.children[idx].1 as usize)
    }

    pub(super) fn get_or_insert_child(&mut self, ch: char, next_idx: usize) -> usize {
        match self.children.binary_search_by_key(&ch, |&(c, _)| c) {
            Ok(idx) => self.children[idx].1 as usize,
            Err(insert_pos) => {
                // Most nodes have a single child, where growing as usual would make room for four.
                if self.children.is_empty() {
                    self.children.reserve_exact(1);
                }
                self.children.insert(insert_pos, (ch, next_idx as u32));
                next_idx
            }
        }
    }
}

/// A word's frequency in each language, so that it only counts in the languages whose
/// dictionaries hold it: Spanish "pero" must not outrank Italian "però".
#[derive(Clone, Copy, Debug, Default)]
pub(super) struct LangFreqs {
    pub(super) by_lang: [u32; LANG_COUNT],
    pub(super) mask: u8,
    /// Languages in which the spelling is vouched for: by an AOSP dictionary, whose spellings are
    /// curated, or by the user writing the word. Frequency lists cut from text by a tokenizer also
    /// hold its debris ("lho" for "l'ho"), which must not stand against a vouched spelling.
    pub(super) vouched: u8,
    /// Some dictionary lists the word: it is not only something the user wrote.
    pub(super) listed: bool,
    /// Languages in which some source writes the word in lowercase. AOSP dictionaries keep the
    /// case of names ("Xiao"), so one never written in lowercase there is a name.
    pub(super) lowercase: u8,
}

impl LangFreqs {
    pub(super) fn add(&mut self, freq: u32, mask: u8) {
        self.mask |= mask;
        for bit in langs_in(mask) {
            self.by_lang[bit] = self.by_lang[bit].saturating_add(freq);
        }
    }

    pub(super) fn take(&mut self, freq: u32, mask: u8) {
        for bit in langs_in(mask) {
            self.by_lang[bit] = self.by_lang[bit].saturating_sub(freq);
        }
    }

    pub(super) fn merge(&mut self, other: &LangFreqs) {
        self.mask |= other.mask;
        self.vouched |= other.vouched;
        self.listed |= other.listed;
        self.lowercase |= other.lowercase;
        for (f, o) in self.by_lang.iter_mut().zip(other.by_lang) {
            *f = f.saturating_add(o);
        }
    }

    /// The highest frequency among the languages in `mask`, 0 when the word is in none of them.
    pub(super) fn max_in(&self, mask: u8) -> u32 {
        langs_in(mask).map(|bit| self.by_lang[bit]).max().unwrap_or(0)
    }

    /// [`Self::max_in`] with each language's frequencies scaled by its weight, 1 at most.
    pub(super) fn likeliest_in(&self, mask: u8, weights: &[f32; LANG_COUNT]) -> f32 {
        langs_in(mask).map(|bit| self.by_lang[bit] as f32 * weights[bit]).fold(0.0, f32::max)
    }

    /// Only ever written capitalized in the languages of `mask`. German capitalizes every
    /// noun, so a capital there tells nothing.
    pub(super) fn is_name_in(&self, mask: u8) -> bool {
        let mask = mask & !LANG_DE;
        self.mask & mask != 0 && self.lowercase & mask == 0
    }
}

/// Where merged words come from, which decides how far their spellings are trusted.
#[derive(Clone, Copy)]
pub(super) struct Source {
    pub(super) vouched: bool,
    pub(super) listed: bool,
}

impl Source {
    pub(super) const WORD_LIST: Source = Source { vouched: false, listed: true };
    pub(super) const AOSP: Source = Source { vouched: true, listed: true };
    pub(super) const USER: Source = Source { vouched: true, listed: false };
}

#[derive(Clone, Debug)]
pub(super) struct DictEntry {
    pub(super) word: String,
    /// Sum over every language; buckets are sorted by it.
    pub(super) freq: u32,
    pub(super) freqs: LangFreqs,
    pub(super) is_personal: bool,
    /// Letter indices with consecutive repeats collapsed (a double letter is one key).
    pub(super) keys: GlideKeys,
    pub(super) ideal_len: f32,
}

impl DictEntry {
    pub(super) fn new(word: String, (keys, ideal_len): (GlideKeys, f32), is_personal: bool, freq: u32, lang_mask: u8) -> Self {
        let mut entry = Self { word, freq: 0, freqs: LangFreqs::default(), is_personal, keys, ideal_len };
        entry.add_freq(freq, lang_mask);
        entry
    }

    pub(super) fn add_freq(&mut self, freq: u32, lang_mask: u8) {
        self.freq = self.freq.saturating_add(freq);
        self.freqs.add(freq, lang_mask);
    }

    /// Frequency under the active languages only, so a word common in an inactive language
    /// ("mesa" in Spanish) does not outrank its look-alikes in the active one ("messa").
    /// Never above `freq`, which keeps the bucket order a valid pruning bound.
    pub(super) fn active_freq(&self, active_mask: u8) -> u32 {
        if self.is_personal {
            return self.freq;
        }
        self.freqs.max_in(active_mask)
    }
}
