//! Building the trie: word lists, AOSP binary dictionaries, learned and personal words.

use std::cmp::Reverse;

use super::*;

impl PredictorEngine {
    /// Merges an AOSP binary dictionary: its words like a frequency list, plus its word pairs as
    /// sentence context for glide. Returns the number of words read.
    pub fn merge_aosp_dictionary(&mut self, bytes: &[u8], lang_mask: u8) -> Result<usize, &'static str> {
        let dict = aosp_dict::parse(bytes)?;
        let effective_mask = if lang_mask == 0 { LANG_ALL } else { lang_mask };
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
        self.merge_words(&tsv, effective_mask, Source::AOSP);

        let lower: Vec<String> = dict.words.iter().map(|(w, _)| w.to_lowercase()).collect();
        let s = Arc::make_mut(&mut self.inner);
        // The file lists a word's pairs together.
        for pairs in dict.bigrams.chunk_by(|a, b| a.0 == b.0) {
            let nexts = pairs.iter().map(|&(_, next, lift)| (lower[next as usize].as_str(), lift * AOSP_NATS_PER_CLASS));
            Self::add_pairs(s, &lower[pairs[0].0 as usize], nexts, effective_mask);
        }
        Self::merge_corpus_successors(s, &dict, &lower, effective_mask);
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
    pub(super) fn pairs_after(&self, prev: &str) -> Option<&Vec<CorpusBigram>> {
        let pairs = &self.inner.corpus_bigrams;
        pairs.get(prev).or_else(|| pairs.get(prev.split_once('\'')?.1))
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
        let mut ids: HashMap<Box<str>, u32> =
            s.successor_words.iter().enumerate().map(|(i, w)| (w.clone(), i as u32)).collect();
        let mut nexts: Vec<(u32, f32)> = Vec::new();
        for pairs in dict.bigrams.chunk_by(|a, b| a.0 == b.0) {
            nexts.clear();
            nexts.extend(pairs.iter().map(|&(_, next, lift)| {
                let ln_next = (aosp_class_count(dict.words[next as usize].1) as f32).ln() - ln_total;
                (next, lift * AOSP_NATS_PER_CLASS + ln_next)
            }));
            nexts.sort_unstable_by(|a, b| b.1.total_cmp(&a.1));
            let list = s.corpus_successors.entry(lower[pairs[0].0 as usize].clone()).or_default();
            for &(next, ln_p) in nexts.iter().take(CORPUS_SUCCESSORS_KEPT) {
                let word = lower[next as usize].as_str();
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
            list.truncate(CORPUS_SUCCESSORS_KEPT);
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

    fn merge_words(&mut self, raw_text: &str, lang_mask: u8, source: Source) {
        self.merge_most_frequent(raw_text, lang_mask, source, usize::MAX);
    }

    /// Merges the `suggested` most frequent words of a list, and those after them as `rare_words`.
    fn merge_most_frequent(&mut self, raw_text: &str, lang_mask: u8, source: Source, suggested: usize) {
        let effective_mask = if lang_mask == 0 { LANG_ALL } else { lang_mask };
        let mut rank_fallback: u32 = 60_000;
        let mut parsed_entries: Vec<(String, u32, bool)> = Vec::with_capacity(raw_text.len() / 12 + 16);

        for raw_line in raw_text.lines() {
            let trimmed = raw_line.trim().trim_start_matches('\u{feff}');
            if trimmed.is_empty() || trimmed.starts_with('#') {
                continue;
            }
            let mut cols_iter = trimmed
                .split(|c: char| c.is_whitespace() || c == ',' || c == ';')
                .filter(|s| !s.is_empty());
            let Some(c0) = cols_iter.next() else {
                continue;
            };
            let c1 = cols_iter.next();
            let c2 = cols_iter.next();

            // Support both `word freq` and `rank word freq` formats
            let (word_col, freq_col) = if let (Some(col1), Some(col2)) = (c1, c2) {
                if c0.chars().all(|c| c.is_ascii_digit()) && col1.chars().any(|c| c.is_alphabetic()) {
                    (col1, Some(col2))
                } else {
                    (c0, Some(col1))
                }
            } else {
                (c0, c1)
            };

            let lower_word: String = word_col
                .chars()
                .map(normalize_apostrophe)
                .flat_map(|c| c.to_lowercase())
                .collect();
            if !is_lexicon_word(&lower_word) {
                continue;
            }

            let parsed_freq: u32 = match freq_col.and_then(|f| f.parse::<u64>().ok()) {
                Some(raw_val) => {
                    if raw_val > 10_000_000 {
                        (10_000_000 + (raw_val / 1_000).min(u32::MAX as u64 - 10_000_000)) as u32
                    } else {
                        raw_val.max(1) as u32
                    }
                }
                None => {
                    let f = rank_fallback;
                    rank_fallback = rank_fallback.saturating_sub(1).max(10);
                    f
                }
            };

            let lowercase = !word_col.starts_with(char::is_uppercase);
            parsed_entries.push((lower_word, parsed_freq, lowercase));
        }

        if parsed_entries.is_empty() {
            return;
        }

        // Bulk sort & deduplicate outside O(N^2) bucket scans
        parsed_entries.sort_unstable_by(|a, b| a.0.cmp(&b.0));
        let mut deduped: Vec<(String, u32)> = Vec::with_capacity(parsed_entries.len());
        let mut written_lowercase: Vec<bool> = Vec::with_capacity(parsed_entries.len());
        for (w, f, lowercase) in parsed_entries {
            if let (Some(last), Some(last_lowercase)) = (deduped.last_mut(), written_lowercase.last_mut()) {
                if last.0 == w {
                    last.1 = last.1.saturating_add(f);
                    *last_lowercase |= lowercase;
                    continue;
                }
            }
            deduped.push((w, f));
            written_lowercase.push(lowercase);
        }

        let least_suggested = if deduped.len() > suggested {
            let mut freqs: Vec<u32> = deduped.iter().map(|w| w.1).collect();
            *freqs.select_nth_unstable_by_key(suggested, |&f| Reverse(f)).1
        } else {
            0
        };
        let mut rare: Vec<u64> = Vec::new();

        let s = Arc::make_mut(&mut self.inner);
        let inv_sx = 1.0 / s.scale_x;
        let inv_sy = 1.0 / s.scale_y;
        let mut staged_buckets: HashMap<(char, char), Vec<DictEntry>> = HashMap::new();
        // French "ou"/"où" and "a"/"à" are distinct words that a fold would merge.
        let indexed_freqs = if effective_mask & LANG_IT != 0 {
            let (freqs, right) = Self::fold_italian_accent_variants(&deduped);
            if source.vouched {
                s.folded_but_right.extend(right.into_iter().map(|i| deduped[i].0.clone()));
            }
            freqs
        } else {
            deduped.iter().map(|w| w.1).collect()
        };

        for (((word, _), freq), lowercase) in deduped.into_iter().zip(indexed_freqs).zip(written_lowercase) {
            if freq == 0 {
                continue;
            }
            if freq < least_suggested {
                // A name is one only with its capital.
                rare.push(if lowercase { word_hash(&word) } else { word_hash(&capitalized(&word)) });
                continue;
            }
            Self::insert_trie_only(s, &word, freq, effective_mask, source, lowercase);
            if let Some(bucket_key) = Self::glide_bucket_key(&word) {
                let is_personal = s
                    .personal_words
                    .iter()
                    .any(|(pw, _)| pw.eq_ignore_ascii_case(&word));
                let (keys, ideal_len) =
                    Self::build_key_seq_and_len(&s.key_coords, inv_sx, inv_sy, &word);
                let entry = DictEntry::new(word, keys, ideal_len, is_personal, freq, effective_mask);
                s.add_lang_total(freq, effective_mask);
                staged_buckets.entry(bucket_key).or_default().push(entry);
            }
        }

        for (_, words) in s.rare_words.iter_mut().enumerate().filter(|(bit, _)| effective_mask & (1 << bit) != 0) {
            words.extend_from_slice(&rare);
            words.sort_unstable();
            words.dedup();
            words.shrink_to_fit();
        }

        for (bucket_key, mut incoming) in staged_buckets {
            let bucket = s.glide_buckets.entry(bucket_key).or_default();
            if bucket.is_empty() {
                *bucket = incoming;
            } else {
                bucket.append(&mut incoming);
                bucket.sort_unstable_by(|a, b| a.word.cmp(&b.word));
                bucket.dedup_by(|same, kept| {
                    let is_same = same.word == kept.word;
                    if is_same {
                        kept.freq = kept.freq.saturating_add(same.freq);
                        kept.freqs.merge(&same.freqs);
                        kept.is_personal |= same.is_personal;
                    }
                    is_same
                });
            }
            bucket.sort_unstable_by_key(|e| Reverse(e.freq));
        }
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
    fn fold_italian_accent_variants(words: &[(String, u32)]) -> (Vec<u32>, Vec<usize>) {
        let mut maybe_words = Vec::new();
        let mut glide_freqs: Vec<u32> = words.iter().map(|w| w.1).collect();
        let mut groups: HashMap<String, Vec<usize>> = HashMap::new();
        for (i, (w, _)) in words.iter().enumerate() {
            // An inner apostrophe makes another word ("c'è" is not "ce"); only a trailing one
            // stands for an accent.
            if (w.is_ascii() && !w.ends_with('\'')) || w.trim_end_matches('\'').contains('\'') {
                continue;
            }
            let base: String = w.chars().filter(|&c| c != '\'').map(Self::base_char).collect();
            groups.entry(base).or_default().push(i);
        }
        let lists = |word: &str| words.binary_search_by(|(w, _)| w.as_str().cmp(word));
        for (base, mut idxs) in groups {
            if let Ok(plain) = lists(&base) {
                // "penso" is no unaccented "pensò": encyclopedic lists favour the past, but people
                // write the present far more often, so it takes the frequency of both.
                let present = [("o", "are"), ("i", "ire")].iter().any(|(ending, infinitive)| {
                    base.strip_suffix(ending).is_some_and(|stem| stem.len() >= 3 && lists(&format!("{stem}{infinitive}")).is_ok())
                });
                if present {
                    for &i in &idxs {
                        glide_freqs[plain] = glide_freqs[plain].saturating_add(words[i].1);
                    }
                    continue;
                }
                idxs.push(plain);
            }
            let Some(&acc) = idxs
                .iter()
                .filter(|&&i| words[i].0.chars().any(|c| "àèìòù".contains(c)) || words[i].0.ends_with("ché"))
                .max_by_key(|&&i| words[i].1)
            else {
                continue;
            };
            let limit = words[acc].1.saturating_add(words[acc].1 / 2);
            for i in idxs {
                if i != acc && words[i].1 <= limit {
                    glide_freqs[acc] = glide_freqs[acc].saturating_add(glide_freqs[i]);
                    glide_freqs[i] = 0;
                    if words[i].1.saturating_mul(FOLDED_WORD_RATIO) >= words[acc].1 {
                        maybe_words.push(i);
                    }
                }
            }
        }
        (glide_freqs, maybe_words)
    }

    pub fn insert_word(&mut self, raw_word: &str, freq: u32) {
        let mask = self.inner.active_lang_mask;
        self.insert_word_with_lang(raw_word, freq, mask);
    }

    pub fn insert_word_with_lang(&mut self, raw_word: &str, freq: u32, lang_mask: u8) {
        let s = Arc::make_mut(&mut self.inner);
        Self::insert_word_internal(s, raw_word, freq, lang_mask, false);
    }

    /// Takes back a boost `insert_word` gave in the active language, for a word the user undid.
    /// `max_subtree_freq` keeps it: that is an upper bound, and stays one.
    pub fn unlearn_word(&mut self, word: &str, boost: u32) {
        let s = Arc::make_mut(&mut self.inner);
        let mask = s.active_lang_mask;
        let word = word.to_lowercase();
        let Some(node) = Self::find_node(s, &word) else {
            return;
        };
        let Some(freqs) = s.word_freqs.get_mut(s.nodes[node].word as usize) else {
            return;
        };
        freqs.take(boost, mask);
        let Some(key) = Self::glide_bucket_key(&word) else {
            return;
        };
        if let Some(bucket) = s.glide_buckets.get_mut(&key) {
            if let Some(entry) = bucket.iter_mut().find(|e| e.word == word) {
                entry.freq = entry.freq.saturating_sub(boost);
                entry.freqs.take(boost, mask);
            }
            bucket.sort_unstable_by_key(|e| Reverse(e.freq));
        }
    }

    fn find_node(s: &PredictorState, word: &str) -> Option<usize> {
        word.chars().try_fold(0usize, |node, ch| s.nodes[node].find_child(ch))
    }

    /// The first and last letters of `word`, or None with fewer than two to draw a line between.
    pub(super) fn glide_bucket_key(word: &str) -> Option<(char, char)> {
        let mut letters = word.chars().map(Self::base_char).filter(char::is_ascii_lowercase);
        let first = letters.next()?;
        Some((first, letters.next_back()?))
    }

    fn insert_trie_only(s: &mut PredictorState, word: &str, freq: u32, effective_mask: u8, source: Source, lowercase: bool) {
        let mut curr = 0usize;
        if freq > s.nodes[curr].max_subtree_freq {
            s.nodes[curr].max_subtree_freq = freq;
        }
        for ch in word.chars() {
            let next_candidate = s.nodes.len();
            let child_idx = s.nodes[curr].get_or_insert_child(ch, next_candidate);
            if child_idx == next_candidate {
                s.nodes.push(TrieNode::new());
            }
            curr = child_idx;
            if freq > s.nodes[curr].max_subtree_freq {
                s.nodes[curr].max_subtree_freq = freq;
            }
        }
        if s.nodes[curr].word == NO_WORD {
            s.nodes[curr].word = s.word_freqs.len() as u32;
            s.word_freqs.push(LangFreqs::default());
        }
        let freqs = &mut s.word_freqs[s.nodes[curr].word as usize];
        freqs.add(freq, effective_mask);
        if source.vouched {
            freqs.vouched |= effective_mask;
        }
        if lowercase {
            freqs.lowercase |= effective_mask;
        }
        freqs.listed |= source.listed;
        let best = freqs.max_in(LANG_ALL);
        if best > s.nodes[curr].max_subtree_freq {
            s.nodes[curr].max_subtree_freq = best;
        }
    }

    /// The frequencies of `word` (lowercase) if the trie holds it.
    pub(super) fn lexicon_freqs(&self, word: &str) -> Option<&LangFreqs> {
        let s = &self.inner;
        s.word_freqs_of(&s.nodes[Self::find_node(s, word)?])
    }

    /// Whether `word` is one of the `rare_words` of the languages in `mask`, in lowercase or as written.
    pub(super) fn is_rare_word(&self, word: &str, mask: u8) -> bool {
        let word: String = word.chars().map(normalize_apostrophe).collect();
        let lower = word_hash(&word.to_lowercase());
        let name = if word.starts_with(char::is_uppercase) { word_hash(&capitalized(&word)) } else { lower };
        (0..LANG_COUNT)
            .filter(|bit| mask & (1 << bit) != 0)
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

    pub(super) fn insert_word_internal(
        s: &mut PredictorState,
        raw_word: &str,
        freq: u32,
        lang_mask: u8,
        force_personal: bool,
    ) {
        let word: String = raw_word
            .trim()
            .trim_start_matches('\u{feff}')
            .chars()
            .flat_map(|c| c.to_lowercase())
            .collect();
        if word.is_empty() {
            return;
        }
        let effective_mask = if lang_mask == 0 { LANG_ALL } else { lang_mask };
        Self::insert_trie_only(s, &word, freq, effective_mask, Source::USER, true);

        if let Some(bucket_key) = Self::glide_bucket_key(&word) {
            let is_personal = force_personal
                || s.personal_words
                    .iter()
                    .any(|(pw, _)| pw.eq_ignore_ascii_case(&word));
            let inv_sx = 1.0 / s.scale_x;
            let inv_sy = 1.0 / s.scale_y;
            let (keys, ideal_len) =
                Self::build_key_seq_and_len(&s.key_coords, inv_sx, inv_sy, &word);
            if !force_personal {
                s.add_lang_total(freq, effective_mask);
            }
            let bucket = s.glide_buckets.entry(bucket_key).or_default();
            if let Some(existing) = bucket.iter_mut().find(|e| e.word == word) {
                existing.add_freq(freq, effective_mask);
                existing.is_personal |= is_personal;
            } else {
                bucket.push(DictEntry::new(word, keys, ideal_len, is_personal, freq, effective_mask));
            }
            bucket.sort_unstable_by_key(|e| Reverse(e.freq));
        }
    }
}
