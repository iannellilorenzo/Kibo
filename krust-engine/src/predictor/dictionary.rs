//! Building the trie: word lists, AOSP binary dictionaries, learned and personal words.

use super::*;

impl PredictorEngine {
    pub fn load_dictionary(&mut self, raw_text: &str) {
        self.clear_dictionary();
        self.merge_dictionary(raw_text, LANG_ALL);
    }

    pub fn clear_dictionary(&mut self) {
        let s = Arc::make_mut(&mut self.inner);
        s.nodes.clear();
        s.nodes.push(TrieNode::new());
        s.word_freqs.clear();
        s.glide_buckets.clear();
        s.lang_totals = [0; LANG_COUNT];
        s.corpus_bigrams.clear();
        s.corpus_successors.clear();
        s.successor_words.clear();
    }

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
        for &(prev, next, lift) in &dict.bigrams {
            s.corpus_bigrams.entry(lower[prev as usize].clone()).or_default().push(CorpusBigram {
                next_hash: word_hash(&lower[next as usize]),
                lift: lift * AOSP_NATS_PER_CLASS,
                lang_mask: effective_mask,
            });
        }
        for list in s.corpus_bigrams.values_mut() {
            list.sort_unstable_by(|a, b| a.next_hash.cmp(&b.next_hash).then(b.lift.total_cmp(&a.lift)));
            list.dedup_by(|dup, kept| {
                let same = dup.next_hash == kept.next_hash;
                if same {
                    kept.lang_mask |= dup.lang_mask;
                }
                same
            });
        }
        Self::merge_corpus_successors(s, &dict, &lower, effective_mask);
        Ok(dict.words.len())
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
        let mut by_prev: HashMap<u32, Vec<(u32, f32)>> = HashMap::new();
        for &(prev, next, lift) in &dict.bigrams {
            let ln_next = (aosp_class_count(dict.words[next as usize].1) as f32).ln() - ln_total;
            by_prev.entry(prev).or_default().push((next, lift * AOSP_NATS_PER_CLASS + ln_next));
        }
        let mut ids: HashMap<Box<str>, u32> =
            s.successor_words.iter().enumerate().map(|(i, w)| (w.clone(), i as u32)).collect();
        for (prev, mut nexts) in by_prev {
            nexts.sort_unstable_by(|a, b| b.1.total_cmp(&a.1));
            let list = s.corpus_successors.entry(lower[prev as usize].clone()).or_default();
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

    /// Merges words the user wrote, in `merge_dictionary`'s format: their spellings are vouched for.
    pub fn merge_learned_words(&mut self, raw_text: &str, lang_mask: u8) {
        self.merge_words(raw_text, lang_mask, Source::USER);
    }

    fn merge_words(&mut self, raw_text: &str, lang_mask: u8, source: Source) {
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

        let s = Arc::make_mut(&mut self.inner);
        if s.nodes.is_empty() {
            s.nodes.push(TrieNode::new());
        }
        let inv_sx = 1.0 / s.scale_x;
        let inv_sy = 1.0 / s.scale_y;
        let mut staged_buckets: HashMap<(char, char), Vec<DictEntry>> = HashMap::new();
        // French "ou"/"où" and "a"/"à" are distinct words that a fold would merge.
        let indexed_freqs = if effective_mask & LANG_IT != 0 {
            Self::fold_italian_accent_variants(&deduped)
        } else {
            deduped.iter().map(|w| w.1).collect()
        };

        for (((word, _), freq), lowercase) in deduped.into_iter().zip(indexed_freqs).zip(written_lowercase) {
            if freq == 0 {
                continue;
            }
            Self::insert_trie_only(s, &word, freq, effective_mask, source, lowercase);
            let mut first_ch = None;
            let mut last_ch = None;
            let mut alpha_count = 0usize;
            for ch in word.chars() {
                let b = Self::base_char(ch);
                if b.is_ascii_lowercase() {
                    if first_ch.is_none() {
                        first_ch = Some(b);
                    }
                    last_ch = Some(b);
                    alpha_count += 1;
                }
            }
            if alpha_count >= 2 {
                let bucket_key = (first_ch.unwrap(), last_ch.unwrap());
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

        for (bucket_key, mut incoming) in staged_buckets {
            let bucket = s.glide_buckets.entry(bucket_key).or_default();
            if bucket.is_empty() {
                incoming.sort_unstable_by(|a, b| b.freq.cmp(&a.freq));
                *bucket = incoming;
            } else {
                bucket.sort_unstable_by(|a, b| a.word.cmp(&b.word));
                let mut merged = Vec::with_capacity(bucket.len() + incoming.len());
                let mut old_iter = std::mem::take(bucket).into_iter().peekable();
                let mut new_iter = incoming.into_iter().peekable();
                loop {
                    match (old_iter.peek(), new_iter.peek()) {
                        (Some(o), Some(n)) => match o.word.cmp(&n.word) {
                            Ordering::Less => merged.push(old_iter.next().unwrap()),
                            Ordering::Greater => merged.push(new_iter.next().unwrap()),
                            Ordering::Equal => {
                                let mut o_val = old_iter.next().unwrap();
                                let n_val = new_iter.next().unwrap();
                                o_val.freq = o_val.freq.saturating_add(n_val.freq);
                                o_val.freqs.merge(&n_val.freqs);
                                o_val.is_personal |= n_val.is_personal;
                                merged.push(o_val);
                            }
                        },
                        (Some(_), None) => {
                            merged.extend(old_iter);
                            break;
                        }
                        (None, Some(_)) => {
                            merged.extend(new_iter);
                            break;
                        }
                        (None, None) => break,
                    }
                }
                merged.sort_unstable_by(|a, b| b.freq.cmp(&a.freq));
                *bucket = merged;
            }
        }
    }

    /// Frequency each word is indexed with, 0 when it is folded into another spelling: the folded
    /// spelling then is no word for typing either, so autocorrect writes the dominant one.
    ///
    /// Subtitle-derived Italian lists spell many words both with and without the accent
    /// ("perche"/"perché", "piu'"/"più"). A gesture cannot tell them apart, so the less frequent
    /// spellings are folded into the dominant accented one, unless the plain word is clearly a
    /// different, more common word ("la"/"là", "si"/"sì"). Only Italian orthography (grave
    /// accents, "-ché") qualifies: Spanish acute pairs like "esta"/"está" are distinct words.
    fn fold_italian_accent_variants(words: &[(String, u32)]) -> Vec<u32> {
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
                }
            }
        }
        glide_freqs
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
            bucket.sort_unstable_by(|a, b| b.freq.cmp(&a.freq));
        }
    }

    fn find_node(s: &PredictorState, word: &str) -> Option<usize> {
        word.chars().try_fold(0usize, |node, ch| s.nodes[node].find_child(ch))
    }

    /// The first and last letters of `word`, or None with fewer than two to draw a line between.
    fn glide_bucket_key(word: &str) -> Option<(char, char)> {
        let mut letters = word.chars().map(Self::base_char).filter(char::is_ascii_lowercase);
        let first = letters.next()?;
        Some((first, letters.last()?))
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
            bucket.sort_unstable_by(|a, b| b.freq.cmp(&a.freq));
        }
    }
}
