//! The words of the engine: the trie that ends in them, and how often each language uses them.

use super::*;

/// Trie nodes that end no word.
const NO_WORD: u32 = u32::MAX;
/// The root is no node's child, nor next to another.
const NO_NODE: u32 = 0;

/// A letter of the words that go through it. Nodes are the bulk of the engine, hundreds of thousands of
/// them: indices to the first child and the next one of the same parent spare each a list of its own.
#[derive(Clone, Debug)]
pub(super) struct TrieNode {
    letter: char,
    first_child: u32,
    /// The parent's children are in order of letter.
    next: u32,
    pub(super) max_subtree_freq: u32,
    /// Index into `PredictorState::words`, or `NO_WORD`.
    word: u32,
}

/// Every word by its letters, from the node at 0.
#[derive(Clone, Debug)]
pub(super) struct Trie(Vec<TrieNode>);

impl std::ops::Index<usize> for Trie {
    type Output = TrieNode;

    fn index(&self, node: usize) -> &TrieNode {
        &self.0[node]
    }
}

impl Trie {
    pub(super) fn new() -> Self {
        let mut trie = Self(Vec::new());
        trie.push('\0', NO_NODE);
        trie
    }

    fn push(&mut self, letter: char, next: u32) -> usize {
        self.0.push(TrieNode { letter, first_child: NO_NODE, next, max_subtree_freq: 0, word: NO_WORD });
        self.0.len() - 1
    }

    pub(super) fn len(&self) -> usize {
        self.0.len()
    }

    pub(super) fn shrink_to(&mut self, capacity: usize) {
        self.0.shrink_to(capacity);
    }

    /// The nodes under `node` and their letters, in order of letter.
    #[inline]
    pub(super) fn children(&self, node: usize) -> impl Iterator<Item = (char, usize)> + '_ {
        let mut at = self.0[node].first_child;
        std::iter::from_fn(move || {
            let child = (at != NO_NODE).then_some(at as usize)?;
            at = self.0[child].next;
            Some((self.0[child].letter, child))
        })
    }

    pub(super) fn find_child(&self, node: usize, letter: char) -> Option<usize> {
        self.children(node).take_while(|&(ch, _)| ch <= letter).find(|&(ch, _)| ch == letter).map(|(_, child)| child)
    }

    fn child_or_new(&mut self, node: usize, letter: char) -> usize {
        let before = self.children(node).take_while(|&(ch, _)| ch <= letter).last();
        match before {
            Some((ch, child)) if ch == letter => child,
            Some((_, child)) => {
                let new = self.push(letter, self.0[child].next);
                self.0[child].next = new as u32;
                new
            }
            None => {
                let new = self.push(letter, self.0[node].first_child);
                self.0[node].first_child = new as u32;
                new
            }
        }
    }

    /// The word `node` ends, if it ends one.
    #[inline]
    pub(super) fn word_at(&self, node: usize) -> Option<u32> {
        Some(self.0[node].word).filter(|&word| word != NO_WORD)
    }

    /// The word `letters` spell, which is `new` if none does yet. No word under a node counts more than its `max_subtree_freq`.
    pub(super) fn insert(&mut self, letters: &str, freq: u32, new: u32) -> (usize, u32) {
        let mut at = 0;
        self.count(at, freq);
        for letter in letters.chars() {
            at = self.child_or_new(at, letter);
            self.count(at, freq);
        }
        let node = &mut self.0[at];
        if node.word == NO_WORD {
            node.word = new;
        }
        (at, node.word)
    }

    pub(super) fn count(&mut self, node: usize, freq: u32) {
        let node = &mut self.0[node];
        node.max_subtree_freq = node.max_subtree_freq.max(freq);
    }
}

/// The words the trie ends: how often each is used, and its letters, all in one text.
#[derive(Clone, Debug, Default)]
pub(super) struct Words {
    pub(super) freqs: Vec<LangFreqs>,
    letters: String,
    /// Where each one ends in `letters`: it begins where the one before ends.
    ends: Vec<u32>,
}

impl Words {
    pub(super) fn len(&self) -> usize {
        self.freqs.len()
    }

    pub(super) fn push(&mut self, word: &str) {
        self.freqs.push(LangFreqs::default());
        self.letters.push_str(word);
        self.ends.push(self.letters.len() as u32);
    }

    pub(super) fn spelling(&self, word: u32) -> &str {
        let at = word as usize;
        let start = if at == 0 { 0 } else { self.ends[at - 1] };
        &self.letters[start as usize..self.ends[at] as usize]
    }

    /// Leaves room for `spare` more words.
    pub(super) fn shrink(&mut self, spare: usize) {
        self.freqs.shrink_to(self.freqs.len() + spare);
        self.ends.shrink_to(self.ends.len() + spare);
        self.letters.shrink_to(self.letters.len() + spare * 8);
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

/// A word as swipes look for it.
#[derive(Clone, Debug)]
pub(super) struct DictEntry {
    /// Index into `PredictorState::words`, which know its letters and its frequency in each language.
    pub(super) word: u32,
    /// Sum over every language; buckets are sorted by it.
    pub(super) freq: u32,
    pub(super) ideal_len: f32,
    /// The languages it is a word of: most candidates go no further than this.
    pub(super) mask: u8,
    pub(super) is_personal: bool,
    /// Letter indices with consecutive repeats collapsed (a double letter is one key).
    pub(super) keys: GlideKeys,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn children_are_in_order_however_they_came() {
        let mut trie = Trie::new();
        for (id, word) in ["mo", "ma", "mè", "mi", "ma"].iter().enumerate() {
            trie.insert(word, id as u32 + 1, id as u32);
        }
        let m = trie.find_child(0, 'm').unwrap();
        assert_eq!(trie.children(m).map(|(ch, _)| ch).collect::<String>(), "aioè");
        assert_eq!(trie.find_child(m, 'a').and_then(|a| trie.word_at(a)), Some(1), "a word keeps its first index");
        assert_eq!(trie.find_child(m, 'e'), None);
        assert_eq!(trie[m].max_subtree_freq, 5);
        assert_eq!(trie.word_at(m), None);
    }

    #[test]
    fn words_are_spelled_out_of_one_text() {
        let mut words = Words::default();
        ["è", "perché", "no"].iter().for_each(|word| words.push(word));
        assert_eq!([0, 1, 2].map(|id| words.spelling(id)), ["è", "perché", "no"]);
    }
}
