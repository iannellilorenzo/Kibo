//! Glide decoding: the swipe path matched against the words its first and last keys allow.

use super::dictionary::{glide_bucket_key, CORPUS_BIGRAM_MAX_BONUS};
use super::history::HistoryContext;
use super::*;

mod cost;
mod trace;

use cost::{path_cost, CostScratch};
use trace::{seg_dist_sq, GlideTrace};

/// Where the keys the layout lacks lie: out of reach of any swipe.
const MISSING_KEY: Point = (1.0e3, 1.0e3);
/// How far a swipe may begin or end from the key meant, and how many keys are tried at each end.
const ENDPOINT_RADIUS_SQ: f32 = 1.9 * 1.9;
const START_KEYS: usize = 4;
const END_KEYS: usize = 5;
const PERSONAL_BONUS: f32 = 5.5;
/// Suggestions the bar has room for.
const BAR_SLOTS: usize = 3;
/// A rarer word on the keys of the one swiped does not deserve one of the `BAR_SLOTS`.
const TWIN_MIN_FREQ: u32 = 300;

/// How much better another reading must be, in nats, to take the place of a word already written. Measured
/// with `glide_revision_eval`.
pub(super) const REVISION_MARGIN: f32 = 1.5;

/// Weights of the glide likelihood, in key units. `*_w` terms are 1/(2σ²) of a Gaussian.
#[derive(Clone, Copy, Debug, PartialEq)]
pub(super) struct GlideParams {
    /// Aim error of a letter the trace passes by.
    pub(super) hit_w: f32,
    /// Deviation of the trace from the straight stroke between two letters, per key travelled.
    pub(super) path_w: f32,
    /// Trace moving against the direction of the stroke it is aligned to, per key travelled.
    pub(super) dir_w: f32,
    pub(super) start_w: f32,
    pub(super) end_w: f32,
    /// Finger slowing down away from the letters of the stroke it is aligned to.
    pub(super) pause_w: f32,
    /// Finger stopped, far longer than a slow corner takes, away from those letters: it was put
    /// there on purpose, to say which of the letters along a stroke is in the word.
    pub(super) stop_w: f32,
    /// Weight of ln(frequency), the unigram language model.
    pub(super) lm_w: f32,
    /// Weight of a word pair's log-lift, ln P(word | prev) - ln P(word). The lists leave out the
    /// pairs that say little, so one they hold counts for more than `lm_w`; the bonus is capped, as
    /// rare words lift too much.
    pub(super) bigram_w: f32,
    /// A word is decoded only if every letter is this close to the trace, in order.
    pub(super) near_radius: f32,
}

impl Default for GlideParams {
    fn default() -> Self {
        Self {
            hit_w: 1.5,
            path_w: 5.0,
            dir_w: 8.0,
            start_w: 2.5,
            end_w: 2.5,
            pause_w: 0.75,
            stop_w: 2.0,
            lm_w: 0.85,
            bigram_w: 1.1,
            near_radius: 1.5,
        }
    }
}

impl PredictorEngine {
    pub fn decode_glide(&self, raw_xs: &[f32], raw_ys: &[f32], prev_word: &str, max_results: usize) -> Vec<String> {
        let s = &self.inner;
        self.decode_glide_with(raw_xs, raw_ys, prev_word, max_results, &s.glide_params, s.glide_offset)
    }

    /// [`Self::decode_glide`] with other weights and aim offset, as calibration tries them.
    pub(super) fn decode_glide_with(
        &self,
        raw_xs: &[f32],
        raw_ys: &[f32],
        prev_word: &str,
        max_results: usize,
        p: &GlideParams,
        offset: Point,
    ) -> Vec<String> {
        let top = self.search_glide(raw_xs, raw_ys, prev_word, max_results, p, offset);
        self.with_personal_spellings(self.with_twin(&top, max_results), max_results)
    }

    /// The words the swipe fits best, with their scores.
    fn search_glide(
        &self,
        raw_xs: &[f32],
        raw_ys: &[f32],
        prev_word: &str,
        max_results: usize,
        p: &GlideParams,
        offset: Point,
    ) -> Vec<(f32, &DictEntry)> {
        let s = &self.inner;
        if max_results == 0 || s.key_coords.iter().all(Option::is_none) {
            return Vec::new();
        }
        let (inv_sx, inv_sy) = (1.0 / s.scale_x, 1.0 / s.scale_y);
        let key_pos = s.key_coords.map(|key| key.map_or(MISSING_KEY, |(x, y)| (x * inv_sx, y * inv_sy)));
        let Some(trace) = GlideTrace::read(raw_xs, raw_ys, s, offset, &key_pos, p.near_radius) else {
            return Vec::new();
        };
        let starts = nearest_keys(&key_pos, trace.pts[0], START_KEYS);
        let ends = nearest_keys(&key_pos, trace.pts[trace.pts.len() - 1], END_KEYS);

        let mut search = GlideSearch::new(self, *p, trace, key_pos, &prev_word.trim().to_lowercase(), max_results);
        for &(start, start_d) in &starts {
            for &(end, end_d) in &ends {
                if let Some(entries) = s.glide_buckets.get(&(slot_bucket_char(start), slot_bucket_char(end))) {
                    search.scan(entries, p.start_w * start_d + p.end_w * end_d);
                }
            }
        }
        search.top
    }

    /// What a swipe read as `written` should have been, now that `next` came after it: one of the `others`
    /// it also fitted, if that goes with `next` so much better that it leaves no doubt.
    pub fn revise_glide(
        &self,
        raw_xs: &[f32],
        raw_ys: &[f32],
        prev_word: &str,
        written: &str,
        others: &[&str],
        next: &str,
    ) -> Option<String> {
        self.weigh_revision(raw_xs, raw_ys, prev_word, written, others, next)
            .filter(|&(margin, _)| margin >= REVISION_MARGIN)
            .map(|(_, word)| word)
    }

    /// The best of `others` once `next` counts too, and by how much it beats `written`.
    pub(super) fn weigh_revision(
        &self,
        raw_xs: &[f32],
        raw_ys: &[f32],
        prev_word: &str,
        written: &str,
        others: &[&str],
        next: &str,
    ) -> Option<(f32, String)> {
        let next = next.to_lowercase();
        let written = written.to_lowercase();
        let others: Vec<String> = others.iter().map(|other| other.to_lowercase()).collect();
        let of_written = self.gain_before(&written, &next);
        // Nearly always nothing goes with `next` better: no need to read the swipe again.
        if !others.iter().any(|other| self.gain_before(other, &next) > of_written) {
            return None;
        }
        let s = &self.inner;
        let read = self.search_glide(raw_xs, raw_ys, prev_word, others.len().max(BAR_SLOTS), &s.glide_params, s.glide_offset);
        let mut best: Option<(f32, &str)> = None;
        let mut own = None;
        for (score, entry) in read {
            let word = s.words.spelling(entry.word);
            if word == written {
                own = Some(score + of_written);
            } else if others.iter().any(|other| other == word) {
                let score = score + self.gain_before(word, &next);
                if best.is_none_or(|(top, _)| score > top) {
                    best = Some((score, word));
                }
            }
        }
        let (score, word) = best?;
        Some((score - own?, word.to_string()))
    }

    /// How much likelier `word` is for being followed by `next`, both in lowercase.
    fn gain_before(&self, word: &str, next: &str) -> f32 {
        let s = &self.inner;
        let pair = self
            .pairs_after(word)
            .and_then(|pairs| self.lift_of(next, pairs))
            .map_or(0.0, |lift| (s.glide_params.bigram_w * lift).min(CORPUS_BIGRAM_MAX_BONUS));
        let p_corpus = self.lexicon_freqs(next).map_or(0.0, |f| f.max_in(s.active_lang_mask) as f32 / s.active_total());
        pair + self.history.after(word, s.active_lang_mask).map_or(0.0, |after| after.bonus(next, p_corpus))
    }

    /// The words of `top`, with the twin of the best one among those the bar shows.
    fn with_twin(&self, top: &[(f32, &DictEntry)], max_results: usize) -> Vec<String> {
        let mut words: Vec<String> = top.iter().map(|(_, entry)| self.inner.words.spelling(entry.word).to_string()).collect();
        if let Some(twin) = top.first().and_then(|(_, best)| self.twin_of(best)) {
            if words.len() >= BAR_SLOTS && !words[..BAR_SLOTS].iter().any(|w| w == twin) {
                words.retain(|w| w != twin);
                words.insert(BAR_SLOTS - 1, twin.to_string());
                words.truncate(max_results);
            }
        }
        words
    }

    /// The commonest other word on the same keys ("sete" for "sette"): no swipe can tell the two
    /// apart, so the bar must always offer it.
    fn twin_of(&self, word: &DictEntry) -> Option<&str> {
        let s = &self.inner;
        let same_ends = s.glide_buckets.get(&glide_bucket_key(s.words.spelling(word.word))?)?;
        same_ends
            .iter()
            .filter(|e| *e.keys == *word.keys && e.word != word.word && s.active_freq(e) >= TWIN_MIN_FREQ)
            .map(|e| s.words.spelling(e.word))
            .find(|twin| !s.blocked_words.contains(*twin))
    }
}

/// The `limit` keys closest to `point` and their squared distances. A ñ key and the n key share a
/// bucket, so only the closer of the two stays and no bucket is scored twice.
fn nearest_keys(key_pos: &[Point; KEY_SLOTS], point: Point, limit: usize) -> Vec<(u8, f32)> {
    let mut near: Vec<(u8, f32)> = Vec::with_capacity(KEY_SLOTS);
    near.extend((0u8..).zip(key_pos).map(|(slot, &pos)| (slot, dist_sq(point, pos))).filter(|key| key.1 <= ENDPOINT_RADIUS_SQ));
    near.sort_unstable_by(|a, b| a.1.total_cmp(&b.1));
    let mut kept: Vec<(u8, f32)> = Vec::with_capacity(limit);
    for key in near {
        if kept.len() < limit && kept.iter().all(|k| slot_bucket_char(k.0) != slot_bucket_char(key.0)) {
            kept.push(key);
        }
    }
    kept
}

/// One swipe being decoded: what every candidate is scored against, and the best ones so far.
struct GlideSearch<'a> {
    engine: &'a PredictorEngine,
    p: GlideParams,
    trace: GlideTrace,
    key_pos: [Point; KEY_SLOTS],
    history: HistoryContext<'a>,
    pairs: Option<&'a [CorpusBigram]>,
    /// The most the word before can add to a score, which the pruning has to leave room for.
    context_cap: f32,
    inv_corpus_total: f32,
    max_results: usize,
    /// Best first.
    top: Vec<(f32, &'a DictEntry)>,
    scratch: CostScratch,
}

impl<'a> GlideSearch<'a> {
    fn new(
        engine: &'a PredictorEngine,
        p: GlideParams,
        trace: GlideTrace,
        key_pos: [Point; KEY_SLOTS],
        prev_word: &str,
        max_results: usize,
    ) -> Self {
        let s = &engine.inner;
        let history = engine.history.context(prev_word, s.active_lang_mask);
        let pairs = engine.pairs_after(prev_word);
        Self {
            engine,
            p,
            trace,
            key_pos,
            context_cap: history.max_bonus + pairs.map_or(0.0, |_| CORPUS_BIGRAM_MAX_BONUS),
            history,
            pairs,
            inv_corpus_total: 1.0 / s.active_total(),
            max_results,
            top: Vec::with_capacity(max_results + 1),
            scratch: CostScratch::default(),
        }
    }

    /// The score a word must beat to be among the best.
    fn worst(&self) -> f32 {
        if self.top.len() < self.max_results { f32::NEG_INFINITY } else { self.top[self.top.len() - 1].0 }
    }

    /// Scores the words of a bucket, `anchor_cost` being what its two keys cost already.
    fn scan(&mut self, entries: &'a [DictEntry], anchor_cost: f32) {
        let mask = self.engine.inner.active_lang_mask;
        // Buckets are sorted by total frequency, an upper bound of the active one: once
        // lm_w * ln(freq) cannot lift an active word above the current top, no later entry
        // can. Kept as a frequency cut so the loop needs no ln() per entry; it only moves
        // when the top does.
        let (lm_w, context_cap) = (self.p.lm_w, self.context_cap);
        let active_offset = PredictorEngine::language_score_offset(mask, mask);
        let freq_cut_for = |worst: f32| ((worst - active_offset - context_cap + anchor_cost) / lm_w).exp();
        let mut worst = self.worst();
        let mut freq_cut = freq_cut_for(worst);
        for entry in entries {
            if !entry.is_personal && entry.mask & mask == 0 {
                continue;
            }
            if !entry.is_personal && entry.freq.max(1) as f32 <= freq_cut {
                break;
            }
            if !self.may_draw(entry) {
                continue;
            }
            let Some(score) = self.score(entry, anchor_cost, worst) else { continue };
            let at = self.top.partition_point(|&(other, _)| other >= score);
            self.top.insert(at, (score, entry));
            self.top.truncate(self.max_results);
            worst = self.worst();
            freq_cut = freq_cut_for(worst);
        }
    }

    /// Whether the trace is about as long as the word's path and passes near all its letters.
    fn may_draw(&self, entry: &DictEntry) -> bool {
        let max_len_diff = if entry.is_personal { 5.0 } else { 3.8 + entry.ideal_len * 0.38 };
        entry.keys.len() >= 2
            && (self.trace.len - entry.ideal_len).abs() <= max_len_diff
            && self.trace.visits_in_order(&entry.keys)
    }

    /// The word's score, or None when it does not beat `worst`: bounds of what is left to pay are
    /// tried from the cheapest to compute to the dearest.
    fn score(&mut self, entry: &DictEntry, anchor_cost: f32, worst: f32) -> Option<f32> {
        let (engine, p, trace) = (self.engine, &self.p, &self.trace);
        let s = &engine.inner;
        let active_freq = s.active_freq(entry).max(1) as f32;
        let likely_freq = if entry.is_personal {
            active_freq
        } else {
            s.words.freqs[entry.word as usize].likeliest_in(s.active_lang_mask, &engine.lang_weights).max(1.0)
        };
        let mut prior = p.lm_w * likely_freq.ln()
            + PredictorEngine::language_score_offset(s.active_lang_mask, entry.mask)
            + if entry.is_personal { PERSONAL_BONUS } else { 0.0 };
        if prior + self.context_cap - anchor_cost <= worst {
            return None;
        }
        let word = s.words.spelling(entry.word);
        if self.history.max_bonus > 0.0 {
            prior += engine.history.bonus(&self.history, word, active_freq * self.inv_corpus_total);
        }
        if let Some(lift) = self.pairs.and_then(|pairs| engine.lift_of(word, pairs)) {
            prior += (p.bigram_w * lift).min(CORPUS_BIGRAM_MAX_BONUS);
        }
        let nearest_hits = entry.keys[1..].iter().map(|&k| trace.min_hit[k as usize]).sum::<f32>();
        if prior - (anchor_cost + p.hit_w * nearest_hits) <= worst {
            return None;
        }
        let score = prior - path_cost(p, trace, &self.key_pos, &entry.keys, prior - worst, &mut self.scratch);
        (score > worst && !s.blocked_words.contains(word)).then_some(score)
    }
}
