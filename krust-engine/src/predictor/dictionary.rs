//! Building the trie: word lists, AOSP binary dictionaries, learned and personal words.

use std::cmp::Reverse;

use super::word_list::{self, ListedWord};
use super::*;

/// AOSP probability classes span 0..=255 on a log scale; mapping the full range onto 1..10^7
/// lines them up with the counts of the text frequency lists.
const AOSP_NATS_PER_CLASS: f32 = 16.118 / 255.0;
/// Words of the vocabulary Kibo comes with that are suggested, per language; the rest are `rare_words`.
const SUGGESTED_WORDS: usize = 60_000;
/// As common as a usual first name in the built-in lists: a contact's never beats an everyday word.
const CONTACT_NAME_FREQ: u32 = 3_000;
/// Likeliest next words kept per previous word and language.
const CORPUS_SUCCESSORS_KEPT: usize = 4;
/// Times more frequent an accented word may be than its unaccented twin for that to be a word as well,
/// rather than the same one written carelessly ("perche").
const FOLDED_WORD_RATIO: u32 = 8;

/// The most a word pair may add to a score: rare words lift too much.
pub(super) const CORPUS_BIGRAM_MAX_BONUS: f32 = 3.5;

/// The frequency-list count equivalent to an AOSP probability class.
pub(super) fn aosp_class_count(class: u8) -> u32 {
    (class as f32 * AOSP_NATS_PER_CLASS).exp().round().max(1.0) as u32
}

impl PredictorEngine {
    /// Merges an AOSP binary dictionary: its words like a frequency list, plus its word pairs as
    /// sentence context for glide. Returns the number of words read.
    pub fn merge_aosp_dictionary(&mut self, bytes: &[u8], lang_mask: u8) -> Result<usize, &'static str> {
        let dict = aosp_dict::parse(bytes)?;
        let mask = or_all(lang_mask);
        let mut tsv = String::with_capacity(dict.words.len() * 16);
        for (word, class) in &dict.words {
            // merge_dictionary splits columns on these characters.
            if word.contains(|c: char| c.is_whitespace() || c == ',' || c == ';') {
                continue;
            }
            tsv.push_str(word);
            tsv.push('\t');
            tsv.push_str(&aosp_class_count(*class).to_string());
            tsv.push('\n');
        }
        self.merge_words(&tsv, mask, Source::AOSP);

        let lower: Vec<String> = dict.words.iter().map(|(w, _)| w.to_lowercase()).collect();
        let s = Arc::make_mut(&mut self.inner);
        // The file lists a word's pairs together.
        for pairs in dict.bigrams.chunk_by(|a, b| a.0 == b.0) {
            let nexts = pairs.iter().map(|&(_, next, lift)| (lower[next as usize].as_str(), lift * AOSP_NATS_PER_CLASS));
            Self::add_pairs(s, &lower[pairs[0].0 as usize], nexts, mask);
        }
        Self::merge_corpus_successors(s, &dict, &lower, mask);
        self.shrink();
        Ok(dict.words.len())
    }

    /// Merges word pairs, as sentence context: lines of a word, a tab, and the words that follow it,
    /// each with its lift in tenths of a nat. They list no word by themselves.
    pub fn merge_pairs(&mut self, raw_text: &str, lang_mask: u8) {
        let s = Arc::make_mut(&mut self.inner);
        for line in raw_text.lines().filter(|line| !line.starts_with('#')) {
            let Some((prev, nexts)) = line.split_once('\t') else { continue };
            let mut cols = nexts.split_whitespace();
            let pairs = std::iter::from_fn(|| Some((cols.next()?, cols.next()?.parse::<f32>().ok()? / 10.0)));
            Self::add_pairs(s, prev, pairs, lang_mask);
        }
    }

    /// The pairs of the word before. After "dell'acqua" those of "acqua" do, if it has none itself.
    pub(super) fn pairs_after(&self, prev: &str) -> Option<&[CorpusBigram]> {
        let pairs = &self.inner.corpus_bigrams;
        pairs.get(prev).or_else(|| pairs.get(prev.split_once('\'')?.1)).map(Vec::as_slice)
    }

    /// How much likelier `next` is after the word `pairs` are of, in nats; None if no language in use pairs them.
    pub(super) fn lift_of(&self, next: &str, pairs: &[CorpusBigram]) -> Option<f32> {
        let at = pairs.binary_search_by_key(&word_hash(next), |b| b.next_hash).ok()?;
        (pairs[at].lang_mask & self.inner.active_lang_mask != 0).then_some(pairs[at].lift)
    }

    /// Adds the words that follow `prev`, with their lifts in nats; a pair known already keeps the higher.
    fn add_pairs<'a>(s: &mut PredictorState, prev: &str, nexts: impl Iterator<Item = (&'a str, f32)>, lang_mask: u8) {
        let list = s.corpus_bigrams.entry(prev.to_string()).or_default();
        list.extend(nexts.map(|(next, lift)| CorpusBigram { next_hash: word_hash(next), lift, lang_mask }));
        list.sort_unstable_by(|a, b| a.next_hash.cmp(&b.next_hash).then(b.lift.total_cmp(&a.lift)));
        list.dedup_by(|dup, kept| {
            let same = dup.next_hash == kept.next_hash;
            if same {
                kept.lang_mask |= dup.lang_mask;
            }
            same
        });
        list.shrink_to_fit();
    }

    /// Merges the words that follow others most: lines of a word, a tab, and what follows it, each with tenths
    /// of -ln P(next | word). The word is "" at the start of a sentence, and `ANY_WORD` for those with no line.
    pub fn merge_next_words(&mut self, raw_text: &str, lang_mask: u8) {
        let s = Arc::make_mut(&mut self.inner);
        let mut ids = Self::successor_ids(s);
        for line in raw_text.lines().filter(|line| !line.starts_with('#')) {
            let Some((prev, nexts)) = line.split_once('\t') else { continue };
            let mut cols = nexts.split_whitespace();
            let nexts = std::iter::from_fn(|| Some((cols.next()?, cols.next()?.parse::<f32>().ok()? / -10.0)));
            Self::add_successors(s, &mut ids, prev, nexts, lang_mask);
        }
    }

    /// Where each of the `successor_words` is.
    fn successor_ids(s: &PredictorState) -> HashMap<Box<str>, u32> {
        s.successor_words.iter().enumerate().map(|(i, w)| (w.clone(), i as u32)).collect()
    }

    /// Adds the words that follow `prev`, each with ln P(next | prev), and keeps the likeliest of each language.
    fn add_successors<'a>(
        s: &mut PredictorState,
        ids: &mut HashMap<Box<str>, u32>,
        prev: &str,
        nexts: impl Iterator<Item = (&'a str, f32)>,
        mask: u8,
    ) {
        let list = s.corpus_successors.entry(prev.to_string()).or_default();
        for (word, ln_p) in nexts {
            let id = *ids.entry(word.into()).or_insert_with(|| {
                s.successor_words.push(word.into());
                (s.successor_words.len() - 1) as u32
            });
            match list.iter_mut().find(|e| e.0 == id) {
                Some(entry) => {
                    entry.1 = entry.1.max(ln_p);
                    entry.2 |= mask;
                }
                None => list.push((id, ln_p, mask)),
            }
        }
        list.sort_unstable_by(|a, b| b.1.total_cmp(&a.1));
        let mut kept = [0; LANG_COUNT];
        list.retain(|&(_, _, langs)| {
            let is_wanted = langs_in(langs).any(|bit| kept[bit] < CORPUS_SUCCESSORS_KEPT);
            langs_in(langs).for_each(|bit| kept[bit] += 1);
            is_wanted
        });
        list.shrink_to_fit();
    }

    /// Keeps each previous word's `CORPUS_SUCCESSORS_KEPT` likeliest next words, by
    /// ln P(next | prev) = lift + ln P(next).
    fn merge_corpus_successors(s: &mut PredictorState, dict: &aosp_dict::AospDict, lower: &[String], mask: u8) {
        let ln_total = dict
            .words
            .iter()
            .map(|&(_, class)| aosp_class_count(class) as f64)
            .sum::<f64>()
            .max(1.0)
            .ln() as f32;
        let mut ids = Self::successor_ids(s);
        let mut nexts: Vec<(u32, f32)> = Vec::new();
        for pairs in dict.bigrams.chunk_by(|a, b| a.0 == b.0) {
            nexts.clear();
            nexts.extend(pairs.iter().map(|&(_, next, lift)| {
                let ln_next = (aosp_class_count(dict.words[next as usize].1) as f32).ln() - ln_total;
                (next, lift * AOSP_NATS_PER_CLASS + ln_next)
            }));
            nexts.sort_unstable_by(|a, b| b.1.total_cmp(&a.1));
            let kept = nexts.iter().take(CORPUS_SUCCESSORS_KEPT).map(|&(next, ln_p)| (lower[next as usize].as_str(), ln_p));
            Self::add_successors(s, &mut ids, &lower[pairs[0].0 as usize], kept, mask);
        }
    }

    /// Merges a word list: lines formatted as `word freq`, `word\tfreq`, `rank\tword\tfreq`, or
    /// plain `word`.
    pub fn merge_dictionary(&mut self, raw_text: &str, lang_mask: u8) {
        self.merge_words(raw_text, lang_mask, Source::WORD_LIST);
    }

    /// Merges words from an AOSP dictionary cut down to a word list, in `merge_dictionary`'s format:
    /// spellings as curated, and names capitalized, as in the whole one.
    pub fn merge_vocabulary(&mut self, raw_text: &str, lang_mask: u8) {
        self.merge_most_frequent(raw_text, lang_mask, Source::AOSP, SUGGESTED_WORDS);
        self.shrink();
    }

    /// Merges words the user wrote, in `merge_dictionary`'s format: their spellings are vouched for.
    pub fn merge_learned_words(&mut self, raw_text: &str, lang_mask: u8) {
        self.merge_words(raw_text, lang_mask, Source::USER);
    }

    /// Merges the names of people the user knows, one a line and spelled as they are written. In a
    /// language where one is an everyday word too ("Rosa"), it stays that word.
    pub fn merge_contact_names(&mut self, names: &str) {
        let s = Arc::make_mut(&mut self.inner);
        let mut staged: HashMap<(char, char), Vec<DictEntry>> = HashMap::new();
        for name in names.lines().map(str::trim) {
            let word: String = name.chars().map(normalize_apostrophe).flat_map(char::to_lowercase).collect();
            let mask = LANG_ALL & !s.freqs_spelled(word.chars()).map_or(0, |freqs| freqs.lowercase);
            if mask == 0 || !is_lexicon_word(&word) || s.contact_names.contains_key(&word) {
                continue;
            }
            let id = s.insert_into_trie(&word, CONTACT_NAME_FREQ, mask, Source::USER, false);
            if let Some(ends) = glide_bucket_key(&word) {
                staged.entry(ends).or_default().push(s.glide_entry(id, CONTACT_NAME_FREQ, mask));
            }
            s.contact_names.insert(word, (name.to_string(), mask));
        }
        for (ends, mut words) in staged {
            words.sort_unstable_by(|a, b| s.words.spelling(a.word).cmp(s.words.spelling(b.word)));
            s.merge_glide_bucket(ends, words);
        }
    }

    fn merge_words(&mut self, raw_text: &str, lang_mask: u8, source: Source) {
        self.merge_most_frequent(raw_text, lang_mask, source, usize::MAX);
    }

    /// Merges the `suggested` most frequent words of a list, and those after them as `rare_words`.
    fn merge_most_frequent(&mut self, raw_text: &str, lang_mask: u8, source: Source, suggested: usize) {
        let words = word_list::parse(raw_text);
        if words.is_empty() {
            return;
        }
        let mask = or_all(lang_mask);
        let least_suggested = nth_highest_freq(&words, suggested);
        let s = Arc::make_mut(&mut self.inner);
        // French "ou"/"où" and "a"/"à" are distinct words that a fold would merge.
        let freqs = if mask & LANG_IT != 0 {
            let (freqs, right) = fold_italian_accent_variants(&words);
            if source.vouched {
                s.folded_but_right.extend(right.into_iter().map(|i| words[i].word.clone()));
            }
            freqs
        } else {
            words.iter().map(|w| w.freq).collect()
        };

        if mask & LANG_DE != 0 && source.listed {
            s.german_nouns.extend(words.iter().filter(|w| w.capitalized && !w.lowercase).map(|w| word_hash(&w.word)));
            s.german_nouns.sort_unstable();
            s.german_nouns.dedup();
            s.german_nouns.shrink_to_fit();
        }

        let mut rare: Vec<u64> = Vec::new();
        let mut staged: HashMap<(char, char), Vec<DictEntry>> = HashMap::new();
        for (ListedWord { word, lowercase, .. }, freq) in words.into_iter().zip(freqs) {
            if freq == 0 {
                continue;
            }
            if freq < least_suggested {
                // A name is one only with its capital.
                rare.push(if lowercase { word_hash(&word) } else { word_hash(&capitalized(&word)) });
                continue;
            }
            let id = s.insert_into_trie(&word, freq, mask, source, lowercase);
            if let Some(ends) = glide_bucket_key(&word) {
                s.add_lang_total(freq, mask);
                staged.entry(ends).or_default().push(s.glide_entry(id, freq, mask));
            }
        }
        s.add_rare_words(&rare, mask);
        // Whole buckets at a time: looking each word up in its bucket would take far longer.
        for (ends, words) in staged {
            s.merge_glide_bucket(ends, words);
        }
    }

    pub fn insert_word(&mut self, raw_word: &str, freq: u32) {
        let mask = self.inner.active_lang_mask;
        self.insert_word_with_lang(raw_word, freq, mask);
    }

    pub fn insert_word_with_lang(&mut self, raw_word: &str, freq: u32, lang_mask: u8) {
        Arc::make_mut(&mut self.inner).insert_word(raw_word, freq, lang_mask, false);
    }

    /// Takes back a boost `insert_word` gave in the active language, for a word the user undid.
    /// `max_subtree_freq` keeps it: that is an upper bound, and stays one.
    pub fn unlearn_word(&mut self, word: &str, boost: u32) {
        let s = Arc::make_mut(&mut self.inner);
        let mask = s.active_lang_mask;
        let word = word.to_lowercase();
        let Some(node) = s.find_node(word.chars()) else { return };
        let Some(id) = s.nodes.word_at(node) else { return };
        s.words.freqs[id as usize].take(boost, mask);
        let Some(ends) = glide_bucket_key(&word) else { return };
        if let Some(bucket) = s.glide_buckets.get_mut(&ends) {
            if let Some(entry) = bucket.iter_mut().find(|e| e.word == id) {
                entry.freq = entry.freq.saturating_sub(boost);
            }
            bucket.sort_unstable_by_key(|e| Reverse(e.freq));
        }
    }

    /// The frequencies of `word` (lowercase) if the trie holds it.
    pub(super) fn lexicon_freqs(&self, word: &str) -> Option<&LangFreqs> {
        self.inner.freqs_spelled(word.chars())
    }

    /// Whether `word` is one of the `rare_words` of the languages in `mask`, in lowercase or as written.
    pub(super) fn is_rare_word(&self, word: &str, mask: u8) -> bool {
        let word: String = word.chars().map(normalize_apostrophe).collect();
        let lower = word_hash(&word.to_lowercase());
        let name = if word.starts_with(char::is_uppercase) { word_hash(&capitalized(&word.to_lowercase())) } else { lower };
        langs_in(mask)
            .map(|bit| &self.inner.rare_words[bit])
            .any(|words| words.binary_search(&lower).is_ok() || words.binary_search(&name).is_ok())
    }

    /// What learning a written word records. An elision no dictionary holds ("dell'acqua") is an
    /// article and a word, and only the word ("acqua") is learned; "l'ho" and "don't" stay whole.
    pub fn learnable_form(&self, word: &str) -> String {
        let word: String = word.chars().map(normalize_apostrophe).flat_map(char::to_lowercase).collect();
        let known = self
            .lexicon_freqs(&word)
            .is_some_and(|f| f.mask & self.inner.active_lang_mask != 0);
        match word.rsplit_once('\'') {
            Some((_, tail)) if !known && !tail.is_empty() => tail.to_string(),
            _ => word,
        }
    }
}

impl PredictorState {
    /// The node `letters` lead to.
    fn find_node(&self, mut letters: impl Iterator<Item = char>) -> Option<usize> {
        letters.try_fold(0, |node, ch| self.nodes.find_child(node, ch))
    }

    /// The frequencies of the word `letters` spell, if the trie holds it.
    pub(super) fn freqs_spelled(&self, letters: impl Iterator<Item = char>) -> Option<&LangFreqs> {
        self.word_freqs_of(self.find_node(letters)?)
    }

    /// Whether a German dictionary has `word` (lowercase) only with a capital, and no other language in use has
    /// it without one.
    pub(super) fn is_german_noun(&self, word: &str) -> bool {
        self.active_lang_mask & LANG_DE != 0
            && self.german_nouns.binary_search(&word_hash(word)).is_ok()
            && self.freqs_spelled(word.chars()).is_none_or(|f| f.lowercase & self.active_lang_mask & !LANG_DE == 0)
    }

    /// Adds a word the user wrote or, with `personal`, one of their dictionary.
    pub(super) fn insert_word(&mut self, raw_word: &str, freq: u32, lang_mask: u8, personal: bool) {
        let word: String = raw_word.trim().trim_start_matches('\u{feff}').chars().flat_map(char::to_lowercase).collect();
        if word.is_empty() {
            return;
        }
        let mask = or_all(lang_mask);
        let id = self.insert_into_trie(&word, freq, mask, Source::USER, true);
        let Some(ends) = glide_bucket_key(&word) else { return };
        if !personal {
            self.add_lang_total(freq, mask);
        }
        let mut entry = self.glide_entry(id, freq, mask);
        entry.is_personal |= personal;
        let bucket = self.glide_buckets.entry(ends).or_default();
        match bucket.iter_mut().find(|e| e.word == entry.word) {
            Some(known) => {
                known.freq = known.freq.saturating_add(freq);
                known.mask |= mask;
                known.is_personal |= entry.is_personal;
            }
            None => bucket.push(entry),
        }
        bucket.sort_unstable_by_key(|e| Reverse(e.freq));
    }

    /// Returns the word's index in `words`.
    fn insert_into_trie(&mut self, word: &str, freq: u32, mask: u8, source: Source, lowercase: bool) -> u32 {
        let new = self.words.len() as u32;
        let (node, id) = self.nodes.insert(word, freq, new);
        if id == new {
            self.words.push(word);
        }
        let freqs = &mut self.words.freqs[id as usize];
        freqs.add(freq, mask);
        freqs.listed |= source.listed;
        if source.vouched {
            freqs.vouched |= mask;
        }
        if lowercase {
            freqs.lowercase |= mask;
        }
        self.nodes.count(node, freqs.max_in(LANG_ALL));
        id
    }

    fn glide_entry(&self, word: u32, freq: u32, mask: u8) -> DictEntry {
        let spelling = self.words.spelling(word);
        let is_personal = self.personal_words.iter().any(|(own, _)| own.eq_ignore_ascii_case(spelling));
        let (keys, ideal_len) = swipe_of(spelling, &self.key_coords, self.scale_x, self.scale_y);
        DictEntry { word, freq, ideal_len, mask, is_personal, keys }
    }

    /// Adds `words`, sorted and each there once, to those that begin and end on the same keys.
    fn merge_glide_bucket(&mut self, ends: (char, char), mut words: Vec<DictEntry>) {
        let bucket = self.glide_buckets.entry(ends).or_default();
        if bucket.is_empty() {
            *bucket = words;
        } else {
            bucket.append(&mut words);
            bucket.sort_unstable_by(|a, b| self.words.spelling(a.word).cmp(self.words.spelling(b.word)));
            bucket.dedup_by(|again, kept| {
                let same = again.word == kept.word;
                if same {
                    kept.freq = kept.freq.saturating_add(again.freq);
                    kept.mask |= again.mask;
                    kept.is_personal |= again.is_personal;
                }
                same
            });
        }
        bucket.sort_unstable_by_key(|e| Reverse(e.freq));
    }

    fn add_rare_words(&mut self, hashes: &[u64], mask: u8) {
        for bit in langs_in(mask) {
            let words = &mut self.rare_words[bit];
            words.extend_from_slice(hashes);
            words.sort_unstable();
            words.dedup();
            words.shrink_to_fit();
        }
    }
}

/// The first and last letters of `word`, or None with fewer than two to draw a line between.
pub(super) fn glide_bucket_key(word: &str) -> Option<(char, char)> {
    let mut letters = word.chars().map(base_char).filter(char::is_ascii_lowercase);
    let first = letters.next()?;
    Some((first, letters.next_back()?))
}

/// The frequency only `n` of `words` are above, 0 when there are no more than that.
fn nth_highest_freq(words: &[ListedWord], n: usize) -> u32 {
    if words.len() <= n {
        return 0;
    }
    let mut freqs: Vec<u32> = words.iter().map(|w| w.freq).collect();
    *freqs.select_nth_unstable_by_key(n, |&freq| Reverse(freq)).1
}

/// Frequency each word is indexed with, 0 when it is folded into another spelling: the folded
/// spelling then is no word for typing either, so autocorrect writes the dominant one. With them
/// the folded words about as frequent as that one, which may be words too ("onesta"/"onestà").
///
/// Subtitle-derived Italian lists spell many words both with and without the accent
/// ("perche"/"perché", "piu'"/"più"). A gesture cannot tell them apart, so the less frequent
/// spellings are folded into the dominant accented one, unless the plain word is clearly a
/// different, more common word ("la"/"là", "si"/"sì"). Only Italian orthography (grave
/// accents, "-ché") qualifies: Spanish acute pairs like "esta"/"está" are distinct words.
fn fold_italian_accent_variants(words: &[ListedWord]) -> (Vec<u32>, Vec<usize>) {
    let mut maybe_words = Vec::new();
    let mut freqs: Vec<u32> = words.iter().map(|w| w.freq).collect();
    let mut groups: HashMap<String, Vec<usize>> = HashMap::new();
    for (i, w) in words.iter().map(|w| &w.word).enumerate() {
        // An inner apostrophe makes another word ("c'è" is not "ce"); only a trailing one
        // stands for an accent.
        if (w.is_ascii() && !w.ends_with('\'')) || w.trim_end_matches('\'').contains('\'') {
            continue;
        }
        let base: String = w.chars().filter(|&c| c != '\'').map(base_char).collect();
        groups.entry(base).or_default().push(i);
    }
    let lists = |word: &str| words.binary_search_by(|w| w.word.as_str().cmp(word));
    for (base, mut idxs) in groups {
        if let Ok(plain) = lists(&base) {
            // "penso" is no unaccented "pensò": encyclopedic lists favour the past, but people
            // write the present far more often, so it takes the frequency of both.
            let present = [("o", "are"), ("i", "ire")].iter().any(|(ending, infinitive)| {
                base.strip_suffix(ending).is_some_and(|stem| stem.len() >= 3 && lists(&format!("{stem}{infinitive}")).is_ok())
            });
            if present {
                for &i in &idxs {
                    freqs[plain] = freqs[plain].saturating_add(words[i].freq);
                }
                continue;
            }
            idxs.push(plain);
        }
        let Some(&acc) = idxs
            .iter()
            .filter(|&&i| words[i].word.chars().any(|c| "àèìòù".contains(c)) || words[i].word.ends_with("ché"))
            .max_by_key(|&&i| words[i].freq)
        else {
            continue;
        };
        let limit = words[acc].freq.saturating_add(words[acc].freq / 2);
        for i in idxs {
            if i != acc && words[i].freq <= limit {
                freqs[acc] = freqs[acc].saturating_add(freqs[i]);
                freqs[i] = 0;
                if words[i].freq.saturating_mul(FOLDED_WORD_RATIO) >= words[acc].freq {
                    maybe_words.push(i);
                }
            }
        }
    }
    (freqs, maybe_words)
}
