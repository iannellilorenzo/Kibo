//! Offline glide accuracy benchmark on real frequency dictionaries.
//!
//! `KIBO_DICT_IT`, `KIBO_DICT_EN`, `KIBO_DICT_ES` point at `word freq` lists or AOSP binary
//! `.dict` files (the ones imported on device). Run with:
//! `cargo test --release --lib glide_eval -- --ignored --nocapture`
//!
//! `glide_eval_recorded_swipes` replays real swipes exported from the app (Settings > Record
//! swipes for tuning) instead: `KIBO_GLIDE_SAMPLES=path\to\kibo_glide_samples.tsv`.
//!
//! Swipes are synthesized in key units: every letter target gets Gaussian aim noise, the
//! finger follows a blended constant-velocity/minimum-jerk profile between targets, a temporal
//! moving average rounds the corners and the trace is sampled at the touch frame rate.

use super::glide::REVISION_MARGIN;
use super::glide_calibration::{parse_recorded, parse_spec, RecordedSwipe};
use super::*;
use std::time::Instant;

// No layout: every letter maps to its a-z base key, enough to tell which words are glideable.
const NO_KEYS: [Option<(f32, f32)>; KEY_SLOTS] = [None; KEY_SLOTS];

pub(super) struct Rng(pub(super) u64);

impl Rng {
    fn next_u32(&mut self) -> u32 {
        self.0 ^= self.0 << 13;
        self.0 ^= self.0 >> 7;
        self.0 ^= self.0 << 17;
        (self.0 >> 16) as u32
    }

    pub(super) fn uniform(&mut self) -> f32 {
        (self.next_u32() as f32 + 0.5) / 4_294_967_296.0
    }

    pub(super) fn gauss(&mut self) -> f32 {
        let u1 = self.uniform().max(1e-7);
        let u2 = self.uniform();
        (-2.0 * u1.ln()).sqrt() * (std::f32::consts::TAU * u2).cos()
    }
}

#[derive(Clone, Copy)]
struct Style {
    name: &'static str,
    aim_sigma: (f32, f32),
    /// 0 = full stop on every letter, 1 = constant speed.
    linearity: f32,
    sec_per_key: f32,
    sec_per_letter: f32,
    smooth_frames: usize,
    frame_hz: f32,
}

const STYLES: [Style; 3] = [
    Style { name: "careful", aim_sigma: (0.18, 0.15), linearity: 0.35, sec_per_key: 0.060, sec_per_letter: 0.070, smooth_frames: 1, frame_hz: 120.0 },
    Style { name: "normal", aim_sigma: (0.27, 0.22), linearity: 0.60, sec_per_key: 0.042, sec_per_letter: 0.045, smooth_frames: 2, frame_hz: 120.0 },
    Style { name: "fast", aim_sigma: (0.36, 0.28), linearity: 0.85, sec_per_key: 0.030, sec_per_letter: 0.025, smooth_frames: 3, frame_hz: 90.0 },
];

fn synth(engine: &PredictorEngine, word: &str, style: Style, rng: &mut Rng) -> Option<(Vec<f32>, Vec<f32>)> {
    let s = &engine.inner;
    let mut centers: Vec<(f32, f32)> = Vec::new();
    for c in word.chars() {
        let p = s.key_coords[PredictorEngine::letter_index(&s.key_coords, c)?]?;
        if centers.last() != Some(&p) {
            centers.push(p);
        }
    }
    if centers.len() < 2 {
        return None;
    }
    let targets: Vec<(f32, f32)> = centers
        .iter()
        .map(|&(x, y)| {
            (
                x + rng.gauss() * style.aim_sigma.0 * s.scale_x,
                y + rng.gauss() * style.aim_sigma.1 * s.scale_y,
            )
        })
        .collect();

    let dt = 1.0 / style.frame_hz;
    let mut dense: Vec<(f32, f32)> = Vec::new();
    for w in targets.windows(2) {
        let (a, b) = (w[0], w[1]);
        let d_keys = (((b.0 - a.0) / s.scale_x).powi(2) + ((b.1 - a.1) / s.scale_y).powi(2)).sqrt();
        let dur = style.sec_per_letter + style.sec_per_key * d_keys;
        let steps = ((dur / dt).round() as usize).max(1);
        for k in 0..steps {
            let tau = k as f32 / steps as f32;
            let mj = tau * tau * tau * (10.0 - 15.0 * tau + 6.0 * tau * tau);
            let u = style.linearity * tau + (1.0 - style.linearity) * mj;
            dense.push((a.0 + (b.0 - a.0) * u, a.1 + (b.1 - a.1) * u));
        }
    }
    dense.push(*targets.last()?);

    let w = style.smooth_frames;
    let n = dense.len();
    let mut xs = Vec::with_capacity(n);
    let mut ys = Vec::with_capacity(n);
    for i in 0..n {
        // Symmetric window: the touch-down and lift points stay where the finger was.
        let w = w.min(i).min(n - 1 - i);
        let lo = i - w;
        let hi = i + w + 1;
        let k = (hi - lo) as f32;
        let (sx, sy) = dense[lo..hi].iter().fold((0.0, 0.0), |acc, p| (acc.0 + p.0, acc.1 + p.1));
        let jitter = (rng.gauss() * 0.02 * s.scale_x, rng.gauss() * 0.02 * s.scale_y);
        xs.push((sx / k + jitter.0).clamp(0.0, 1.0));
        ys.push((sy / k + jitter.1).clamp(0.0, 1.0));
    }
    Some((xs, ys))
}

pub(super) struct EvalDict {
    /// `word freq` lines, most frequent first: the vocabulary test words are drawn from.
    pub(super) text: String,
    pub(super) aosp: Option<Vec<u8>>,
    /// (previous word, word) pairs of an AOSP dictionary whose previous word is common.
    pairs: Vec<(String, String)>,
}

pub(super) fn read_dict(var: &str) -> Option<EvalDict> {
    let bytes = std::fs::read(std::env::var(var).ok()?).ok()?;
    if !aosp_dict::is_aosp_dict(&bytes) {
        return Some(EvalDict { text: String::from_utf8_lossy(&bytes).into_owned(), aosp: None, pairs: Vec::new() });
    }
    let t0 = Instant::now();
    let dict = aosp_dict::parse(&bytes).expect("readable AOSP dictionary");
    println!(
        "{var}: {} AOSP words, {} word pairs parsed in {:.0} ms",
        dict.words.len(),
        dict.bigrams.len(),
        t0.elapsed().as_secs_f64() * 1000.0
    );
    let common = |i: u32| dict.words[i as usize].1 >= 180;
    let pairs = dict
        .bigrams
        .iter()
        .filter(|&&(prev, _, _)| common(prev))
        .map(|&(prev, next, _)| (dict.words[prev as usize].0.to_lowercase(), dict.words[next as usize].0.to_lowercase()))
        .filter(|(_, next)| next.chars().count() >= 2 && next.chars().all(|c| PredictorEngine::letter_index(&NO_KEYS, c).is_some()))
        .collect();
    let mut words = dict.words;
    words.sort_by_key(|word| std::cmp::Reverse(word.1));
    let text = words
        .iter()
        .map(|(w, class)| format!("{w} {}\n", dictionary::aosp_class_count(*class)))
        .collect();
    Some(EvalDict { text, aosp: Some(bytes), pairs })
}

fn parse_words(text: &str, limit: usize) -> Vec<(String, u64)> {
    text.lines()
        .filter_map(|l| {
            let mut it = l.split_whitespace();
            let w = it.next()?.to_lowercase();
            let f = it.next()?.parse::<u64>().ok()?;
            let letters = w.chars().filter(|c| PredictorEngine::letter_index(&NO_KEYS, *c).is_some()).count();
            (letters >= 2 && w.chars().all(|c| c.is_alphabetic())).then_some((w, f))
        })
        .take(limit)
        .collect()
}

/// Test words drawn proportionally to corpus frequency (what a user actually types) and
/// uniformly over the vocabulary (rare-word recall).
fn sample_words(vocab: &[(String, u64)], n_freq: usize, n_uniform: usize, rng: &mut Rng) -> (Vec<String>, Vec<String>) {
    let total: f64 = vocab.iter().map(|(_, f)| *f as f64).sum();
    let mut by_freq = Vec::with_capacity(n_freq);
    while by_freq.len() < n_freq {
        let mut r = rng.uniform() as f64 * total;
        for (w, f) in vocab {
            r -= *f as f64;
            if r <= 0.0 {
                by_freq.push(w.clone());
                break;
            }
        }
    }
    let uniform = (0..n_uniform)
        .map(|_| vocab[(rng.next_u32() as usize) % vocab.len()].0.clone())
        .collect();
    (by_freq, uniform)
}

struct Score {
    top1: usize,
    top3: usize,
    n: usize,
}

/// Spellings that differ only by accents or apostrophes draw the same gesture; which one is
/// shown is a dictionary policy, not a decoding error.
fn gesture_form(w: &str) -> String {
    skeleton(w).collect()
}

fn evaluate(engine: &PredictorEngine, words: &[String], style: Style, seed: u64, misses: &mut Vec<String>) -> Score {
    let mut rng = Rng(seed);
    let mut sc = Score { top1: 0, top3: 0, n: 0 };
    // An unrelated previous word measures what context lookups cost and that they do no harm.
    let prev = std::env::var("KIBO_EVAL_PREV").unwrap_or_default();
    for w in words {
        let Some((xs, ys)) = synth(engine, w, style, &mut rng) else { continue };
        let res = engine.decode_glide(&xs, &ys, &prev, 3);
        sc.n += 1;
        let target = gesture_form(w);
        if res.first().map(|r| gesture_form(r)) == Some(target.clone()) {
            sc.top1 += 1;
        } else if misses.len() < 40 && std::env::var("KIBO_EVAL_STYLE").map_or(true, |s| s == style.name) {
            misses.push(format!("{w} [{}] -> {:?}", style.name, res));
        }
        if res.iter().any(|r| gesture_form(r) == target) {
            sc.top3 += 1;
        }
    }
    sc
}

fn build_engine(it: &EvalDict, en: &EvalDict, es: &EvalDict, split_langs: bool) -> PredictorEngine {
    let mut engine = PredictorEngine::new();
    let (mi, me, ms) = if split_langs { (LANG_IT, LANG_EN, LANG_ES) } else { (LANG_ALL, LANG_ALL, LANG_ALL) };
    for (dict, mask) in [(es, ms), (en, me), (it, mi)] {
        match &dict.aosp {
            Some(bytes) => {
                engine.merge_aosp_dictionary(bytes, mask).expect("readable AOSP dictionary");
            }
            None => engine.merge_dictionary(&dict.text, mask),
        }
    }
    engine.set_active_language_mask(if split_langs { LANG_IT | LANG_EN } else { LANG_IT });
    engine
}

/// `KIBO_GLIDE_PARAMS="hit=2.5,dir=1;hit=3"`: one line per `;`-separated override set.
fn param_sets() -> Vec<(String, GlideParams)> {
    let Ok(spec) = std::env::var("KIBO_GLIDE_PARAMS") else {
        return vec![("default".into(), GlideParams::default())];
    };
    spec.split(';')
        .map(|set| {
            let mut p = GlideParams::default();
            for kv in set.split(',').filter(|kv| !kv.is_empty()) {
                let (k, v) = kv.split_once('=').expect("key=value");
                let v: f32 = v.parse().expect("number");
                match k {
                    "hit" => p.hit_w = v,
                    "path" => p.path_w = v,
                    "dir" => p.dir_w = v,
                    "start" => p.start_w = v,
                    "end" => p.end_w = v,
                    "pause" => p.pause_w = v,
                    "stop" => p.stop_w = v,
                    "lm" => p.lm_w = v,
                    "bigram" => p.bigram_w = v,
                    "near" => p.near_radius = v,
                    _ => panic!("unknown param {k}"),
                }
            }
            (set.to_string(), p)
        })
        .collect()
}

#[test]
#[ignore]
fn glide_eval_real_dictionaries() {
    let (Some(it), Some(en), Some(es)) = (read_dict("KIBO_DICT_IT"), read_dict("KIBO_DICT_EN"), read_dict("KIBO_DICT_ES")) else {
        println!("KIBO_DICT_IT/EN/ES not set, skipping");
        return;
    };
    let it_vocab = parse_words(&it.text, 30_000);
    let en_vocab = parse_words(&en.text, 30_000);
    let mut rng = Rng(0x9E37_79B9_7F4A_7C15);
    let (it_freq, it_uniform) = sample_words(&it_vocab, 300, 300, &mut rng);
    let (en_freq, _) = sample_words(&en_vocab, 150, 0, &mut rng);
    let sets = param_sets();
    let verbose = sets.len() == 1;
    let splits: &[bool] = if std::env::var("KIBO_EVAL_SPLIT_ONLY").is_ok() { &[true] } else { &[true, false] };

    for &split in splits {
        let mut engine = build_engine(&it, &en, &es, split);
        // A typical user: 5000 committed words drawn from the corpus distribution. Their history
        // must not hurt decoding (and costs latency through weaker pruning).
        if std::env::var("KIBO_EVAL_HISTORY").is_ok() {
            let (typed, _) = sample_words(&it_vocab, 5000, 0, &mut Rng(7));
            let tsv: String = typed.iter().map(|w| format!("\t{w}\t1\n")).collect();
            engine.load_history(&tsv);
        }
        println!("\n=== langs {} ===", if split { "IT|EN active, ES separate" } else { "all dicts tagged IT+EN+ES (device config)" });
        for (label, params) in &sets {
            Arc::make_mut(&mut engine.inner).glide_params = *params;
            let mut misses = Vec::new();
            let mut agg = (0usize, 0usize, 0usize);
            let mut fast = (0usize, 0usize);
            let mut per_set = String::new();
            let t0 = Instant::now();
            for (set_name, set) in [("it-freq", &it_freq), ("it-uniform", &it_uniform), ("en-freq", &en_freq)] {
                let mut set_hits = (0usize, 0usize);
                for (si, style) in STYLES.iter().enumerate() {
                    let sc = evaluate(&engine, set, *style, 1000 + si as u64, &mut misses);
                    agg = (agg.0 + sc.top1, agg.1 + sc.top3, agg.2 + sc.n);
                    set_hits = (set_hits.0 + sc.top1, set_hits.1 + sc.n);
                    if style.name == "fast" {
                        fast = (fast.0 + sc.top1, fast.1 + sc.n);
                    }
                    if verbose {
                        println!(
                            "{set_name:<11} {:<8} top1 {:5.1}%  top3 {:5.1}%  (n={})",
                            style.name,
                            100.0 * sc.top1 as f32 / sc.n as f32,
                            100.0 * sc.top3 as f32 / sc.n as f32,
                            sc.n
                        );
                    }
                }
                per_set.push_str(&format!(" {set_name} {:.1}", 100.0 * set_hits.0 as f32 / set_hits.1 as f32));
            }
            let ms_per = t0.elapsed().as_secs_f64() * 1000.0 / agg.2 as f64;
            // Word pairs drawn from the dictionary's own lists: how much context recovers when
            // the user does write a likely continuation (an upper bound on real text).
            if !en.pairs.is_empty() && split {
                let mut rng = Rng(99);
                let (mut with_ctx, mut without, mut n) = (0usize, 0usize, 0usize);
                for _ in 0..600 {
                    let (prev, word) = &en.pairs[rng.next_u32() as usize % en.pairs.len()];
                    let style = STYLES[1 + n % 2];
                    let Some((xs, ys)) = synth(&engine, word, style, &mut rng) else { continue };
                    let hit = |prev: &str| {
                        engine.decode_glide(&xs, &ys, prev, 3).first().map(|t| gesture_form(t)) == Some(gesture_form(word))
                    };
                    with_ctx += hit(prev) as usize;
                    without += hit("") as usize;
                    n += 1;
                }
                per_set.push_str(&format!(
                    " | en-pairs {:.1} (no ctx {:.1})",
                    100.0 * with_ctx as f32 / n as f32,
                    100.0 * without as f32 / n as f32
                ));
            }
            println!(
                "OVERALL top1 {:.1}%  top3 {:.1}%  fast-top1 {:.1}% |{per_set} | {:.2} ms  [{label}]",
                100.0 * agg.0 as f32 / agg.2 as f32,
                100.0 * agg.1 as f32 / agg.2 as f32,
                100.0 * fast.0 as f32 / fast.1 as f32,
                ms_per
            );
            if verbose && std::env::var("KIBO_EVAL_MISSES").is_ok() {
                for m in &misses {
                    println!("  miss: {m}");
                }
            }
        }
    }
}

/// (top-1, top-3) hits over the swipes, decoding each on the keyboard geometry it was drawn on.
fn replay(engine: &mut PredictorEngine, swipes: &[RecordedSwipe], use_context: bool, misses: &mut Vec<String>) -> (usize, usize) {
    let (mut top1, mut top3) = (0, 0);
    for s in swipes {
        engine.update_key_geometry(&s.key_chars, &s.key_xs, &s.key_ys);
        let prev = if use_context { s.prev.as_str() } else { "" };
        let res = engine.decode_glide(&s.xs, &s.ys, prev, 3);
        let target = gesture_form(&s.word);
        if res.first().map(|w| gesture_form(w)) == Some(target.clone()) {
            top1 += 1;
        } else if use_context && misses.len() < 60 {
            misses.push(format!("{} (after '{}') -> {:?}", s.word, s.prev, res));
        }
        if res.iter().any(|w| gesture_form(w) == target) {
            top3 += 1;
        }
    }
    (top1, top3)
}

#[test]
#[ignore]
fn glide_eval_recorded_swipes() {
    let Some(text) = std::env::var("KIBO_GLIDE_SAMPLES").ok().and_then(|p| std::fs::read_to_string(p).ok()) else {
        println!("KIBO_GLIDE_SAMPLES not set, skipping");
        return;
    };
    let (Some(it), Some(en), Some(es)) = (read_dict("KIBO_DICT_IT"), read_dict("KIBO_DICT_EN"), read_dict("KIBO_DICT_ES")) else {
        println!("KIBO_DICT_IT/EN/ES not set, skipping");
        return;
    };
    let swipes: Vec<RecordedSwipe> = text.lines().filter_map(parse_recorded).collect();
    println!("{} recorded swipes", swipes.len());
    let mut engine = build_engine(&it, &en, &es, true);
    let sets = param_sets();
    for (label, params) in &sets {
        Arc::make_mut(&mut engine.inner).glide_params = *params;
        let mut misses = Vec::new();
        let t0 = Instant::now();
        let (top1, top3) = replay(&mut engine, &swipes, true, &mut misses);
        let ms_per = t0.elapsed().as_secs_f64() * 1000.0 / swipes.len().max(1) as f64;
        let (plain1, _) = replay(&mut engine, &swipes, false, &mut Vec::new());
        let pct = |n: usize| 100.0 * n as f32 / swipes.len().max(1) as f32;
        println!(
            "RECORDED top1 {:.1}%  top3 {:.1}%  (without context {:.1}%) | {ms_per:.2} ms  [{label}]",
            pct(top1),
            pct(top3),
            pct(plain1)
        );
        if sets.len() == 1 && std::env::var("KIBO_EVAL_MISSES").is_ok() {
            for m in &misses {
                println!("  miss: {m}");
            }
        }
    }
}

#[test]
fn recorded_swipe_lines_replay_on_their_own_geometry() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("ciao\t5000\ncome\t9000\ncasa\t7000\n", LANG_IT);
    let (xs, ys) = synth(&engine, "ciao", STYLES[0], &mut Rng(3)).expect("ciao is drawable");
    let csv = |v: &[f32]| v.iter().map(|f| format!("{f:.4}")).collect::<Vec<_>>().join(",");
    let keys: Vec<(char, (f32, f32))> = engine
        .inner
        .key_coords
        .iter()
        .enumerate()
        .filter_map(|(i, c)| c.map(|p| ((b'a' + i as u8) as char, p)))
        .collect();
    let line = format!(
        "ciao\tsono\t{}\t{}\t{}\t{}\t{}\n",
        csv(&xs),
        csv(&ys),
        keys.iter().map(|k| k.0).collect::<String>(),
        csv(&keys.iter().map(|k| k.1 .0).collect::<Vec<_>>()),
        csv(&keys.iter().map(|k| k.1 .1).collect::<Vec<_>>()),
    );
    let swipe = parse_recorded(&line).expect("well-formed line");
    assert_eq!((swipe.word.as_str(), swipe.prev.as_str()), ("ciao", "sono"));
    assert_eq!(replay(&mut engine, &[swipe], true, &mut Vec::new()), (1, 1));
    assert!(parse_recorded("ciao\tsono\t0.1,abc\t0.2\tq\t0.1\t0.1").is_none());
}

/// Run-together words: how often two words typed without a space are split (wanted), against
/// how often a real but unlisted word gets split instead (the IT list is cut at 60k words and
/// the next ones are typed). Pairs come three ways: frequency-weighted IT words, uniform IT words
/// from the top 3000, and real English pairs from the AOSP dictionary.
/// `KIBO_SPLIT_WORDS=a,b` also prints how each is read.
#[test]
#[ignore]
fn split_eval() {
    let (Some(it), Some(en)) = (read_dict("KIBO_DICT_IT"), read_dict("KIBO_DICT_EN")) else {
        println!("KIBO_DICT_IT/EN not set, skipping");
        return;
    };
    let it_all = parse_words(&it.text, 200_000);
    let kept: String = it.text.lines().take(60_000).map(|l| format!("{l}\n")).collect();
    let mut engine = PredictorEngine::new();
    match &en.aosp {
        Some(bytes) => {
            engine.merge_aosp_dictionary(bytes, LANG_EN).expect("readable AOSP dictionary");
        }
        None => engine.merge_dictionary(&en.text, LANG_EN),
    }
    engine.merge_dictionary(&kept, LANG_IT);
    engine.set_active_language_mask(LANG_IT | LANG_EN);

    if let Ok(words) = std::env::var("KIBO_SPLIT_WORDS") {
        for w in words.split(',') {
            println!("--- {w}\n{}", engine.explain(w, ""));
        }
    }

    let top = |w: &str| engine.predict(w, &[], &[], "", 3).into_iter().next().unwrap_or_default();
    let kept_words: std::collections::HashSet<&str> = it_all.iter().take(60_000).map(|(w, _)| w.as_str()).collect();
    let mut rng = Rng(0x5EED);
    let (weighted, _) = sample_words(&it_all[..60_000.min(it_all.len())], 800, 0, &mut rng);
    let common: Vec<String> = it_all.iter().take(3000).map(|(w, _)| w.clone()).collect();
    let uniform: Vec<String> = (0..800).map(|_| common[(rng.next_u32() as usize) % common.len()].clone()).collect();
    let en_pairs: Vec<(String, String)> = en.pairs.iter().step_by((en.pairs.len() / 400).max(1)).cloned().collect();
    let pair_sets: [(&str, Vec<(String, String)>); 3] = [
        ("it-weighted", weighted.chunks(2).map(|p| (p[0].clone(), p[1].clone())).collect()),
        ("it-uniform", uniform.chunks(2).map(|p| (p[0].clone(), p[1].clone())).collect()),
        ("en-pairs", en_pairs),
    ];
    for (name, pairs) in &pair_sets {
        let mut hit = (0usize, 0usize);
        let mut in_bar = 0usize;
        let mut missed = Vec::new();
        for (a, b) in pairs {
            let typed = format!("{a}{b}");
            if a.chars().count() < 2 || b.chars().count() < 2 || kept_words.contains(typed.as_str()) {
                continue;
            }
            hit.1 += 1;
            let want = format!("{a} {b}");
            let bar = engine.predict(&typed, &[], &[], "", 3);
            if bar.contains(&want) {
                in_bar += 1;
            }
            let t = bar.into_iter().next().unwrap_or_default();
            if t == want {
                hit.0 += 1;
            } else if missed.len() < 10 {
                missed.push(format!("{typed}->{t}"));
            }
        }
        println!(
            "{name}: split {}/{} ({:.1}%), in bar {:.1}%  missed: {}",
            hit.0,
            hit.1,
            100.0 * hit.0 as f64 / hit.1 as f64,
            100.0 * in_bar as f64 / hit.1 as f64,
            missed.join(" ")
        );
    }
    let mut unlisted = (0usize, 0usize);
    let mut split_wrongly = Vec::new();
    for (w, _) in it_all.iter().skip(60_000).filter(|(w, _)| w.chars().count() >= 5 && !kept_words.contains(w.as_str())) {
        unlisted.1 += 1;
        let t = top(w);
        if t.contains(' ') {
            unlisted.0 += 1;
            if split_wrongly.len() < 25 {
                split_wrongly.push(format!("{w}->{t}"));
            }
        }
        if unlisted.1 >= 4000 {
            break;
        }
    }
    println!(
        "unlisted IT words autocorrected into two: {}/{} ({:.2}%)  e.g. {}",
        unlisted.0, unlisted.1, 100.0 * unlisted.0 as f64 / unlisted.1 as f64, split_wrongly.join(" ")
    );
}

/// Personal calibration on synthetic users whose swipes share a habit: an aim offset, sloppy
/// corners, careful stops. Each fits on 300 swipes and is scored on 200 others, comparing the
/// defaults, the aim offset alone and the full fit. Needs `KIBO_DICT_IT`/`EN`/`ES`.
#[test]
#[ignore]
fn calibration_eval() {
    let (Some(it), Some(en), Some(es)) = (read_dict("KIBO_DICT_IT"), read_dict("KIBO_DICT_EN"), read_dict("KIBO_DICT_ES")) else {
        println!("KIBO_DICT_IT/EN/ES not set, skipping");
        return;
    };
    let engine = build_engine(&it, &en, &es, true);
    let vocab = parse_words(&it.text, 30_000);
    let s = &engine.inner;
    let letters: Vec<(char, f32, f32)> = ('a'..='z')
        .filter_map(|c| PredictorEngine::letter_index(&s.key_coords, c).and_then(|i| s.key_coords[i]).map(|(x, y)| (c, x, y)))
        .collect();
    let csv = |v: &[f32]| v.iter().map(|f| format!("{f:.4}")).collect::<Vec<_>>().join(",");
    let key_cols = format!(
        "{}\t{}\t{}",
        letters.iter().map(|l| l.0).collect::<String>(),
        csv(&letters.iter().map(|l| l.1).collect::<Vec<_>>()),
        csv(&letters.iter().map(|l| l.2).collect::<Vec<_>>())
    );
    let users: [(&str, Style, (f32, f32)); 4] = [
        ("normal", STYLES[1], (0.0, 0.0)),
        ("aims low-right", STYLES[1], (0.22, 0.32)),
        ("fast, aims high", STYLES[2], (-0.05, -0.28)),
        ("careful, aims left", STYLES[0], (-0.25, 0.1)),
    ];
    for (u, (name, style, bias)) in users.iter().enumerate() {
        let swipes = |n: usize, seed: u64| -> Vec<(String, Vec<f32>, Vec<f32>)> {
            let mut rng = Rng(seed);
            let (words, _) = sample_words(&vocab, n, 0, &mut rng);
            words
                .into_iter()
                .filter_map(|w| {
                    let (xs, ys) = synth(&engine, &w, *style, &mut rng)?;
                    let shift = |v: Vec<f32>, d: f32| v.into_iter().map(|c| (c + d).clamp(0.0, 1.0)).collect::<Vec<f32>>();
                    Some((w, shift(xs, bias.0 * s.scale_x), shift(ys, bias.1 * s.scale_y)))
                })
                .collect()
        };
        let train = swipes(300, 100 + u as u64);
        let test = swipes(200, 900 + u as u64);
        let tsv: String = train
            .iter()
            .map(|(w, xs, ys)| format!("{w}\t\t{}\t{}\t{key_cols}\n", csv(xs), csv(ys)))
            .collect();
        let t0 = Instant::now();
        let Some(cal) = engine.calibrate_glide(&tsv) else {
            println!("{name}: too few usable swipes");
            continue;
        };
        let fit_ms = t0.elapsed().as_secs_f64() * 1000.0;
        let (params, offset) = parse_spec(&cal.spec);
        let accuracy = |p: &GlideParams, off: (f32, f32)| {
            let hits = test
                .iter()
                .filter(|(w, xs, ys)| {
                    engine.decode_glide_with(xs, ys, "", 3, p, off).first().is_some_and(|r| gesture_form(r) == gesture_form(w))
                })
                .count();
            100.0 * hits as f32 / test.len() as f32
        };
        println!(
            "{name:<20} defaults {:.1}%  aim only {:.1}%  full fit {:.1}%  (held-out {:.0}% -> {:.0}%, fit {fit_ms:.0} ms)\n  {}",
            accuracy(&GlideParams::default(), (0.0, 0.0)),
            accuracy(&GlideParams::default(), offset),
            accuracy(&params, offset),
            cal.before * 100.0,
            cal.after * 100.0,
            cal.spec
        );
    }
}

/// How often the word after a swipe puts its reading right, by how much better another one must be.
/// `KIBO_DICT_IT`, `KIBO_TEXT_IT` and `KIBO_PAIRS_IT` (and `_EN`) are those of `typing_eval`: the pairs have
/// to come from other sentences than the text.
#[test]
#[ignore]
fn glide_revision_eval() {
    let sentences: usize = std::env::var("KIBO_EVAL_SENTENCES").ok().and_then(|n| n.parse().ok()).unwrap_or(3000);
    for (lang, mask) in [("IT", LANG_IT), ("EN", LANG_EN)] {
        let read = |what: &str| std::fs::read_to_string(std::env::var(format!("KIBO_{what}_{lang}")).ok()?).ok();
        let (Some(dict), Some(text), Some(pairs)) = (read_dict(&format!("KIBO_DICT_{lang}")), read("TEXT"), read("PAIRS")) else {
            println!("KIBO_DICT_{lang}, KIBO_TEXT_{lang} or KIBO_PAIRS_{lang} not set, skipping");
            continue;
        };
        let mut engine = PredictorEngine::new();
        match &dict.aosp {
            Some(bytes) => {
                engine.merge_aosp_dictionary(bytes, mask).expect("readable AOSP dictionary");
            }
            None => engine.merge_dictionary(&dict.text, mask),
        }
        engine.merge_pairs(&pairs, mask);
        engine.set_active_language_mask(mask);
        let lines: Vec<&str> = text.lines().take(sentences).collect();
        let threads = std::thread::available_parallelism().map_or(4, |n| n.get());
        for style in STYLES {
            let (mut words, mut wrong) = (0, 0);
            let mut weighed: Vec<Weighed> = Vec::new();
            std::thread::scope(|scope| {
                let workers: Vec<_> = lines
                    .chunks(lines.len().div_ceil(threads).max(1))
                    .enumerate()
                    .map(|(i, chunk)| {
                        let engine = &engine;
                        scope.spawn(move || revisions(engine, chunk, style, 0xAB1E + i as u64))
                    })
                    .collect();
                for worker in workers {
                    let (swiped, misread, revisions) = worker.join().expect("eval thread");
                    words += swiped;
                    wrong += misread;
                    weighed.extend(revisions);
                }
            });
            println!("{lang} {:<8} words {words}, read wrong {wrong}", style.name);
            for margin in [0.0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0] {
                let made = || weighed.iter().filter(|w| w.margin >= margin);
                let fixed = made().filter(|w| w.fixes).count();
                let broken = made().filter(|w| w.breaks).count();
                println!("  from {margin:.1}: fixed {fixed:>4}  broken {broken:>4}  wrong either way {:>4}", made().count() - fixed - broken);
            }
            let broken = weighed.iter().filter(|w| w.breaks && w.margin >= REVISION_MARGIN);
            let broken: Vec<&str> = broken.take(8).map(|w| w.example.as_str()).collect();
            println!("  broken: {}", broken.join(" | "));
        }
    }
}

/// Another reading of a swipe, once the word after it is known.
struct Weighed {
    margin: f32,
    /// Whether the word written was the one meant, which a revision would spoil.
    breaks: bool,
    fixes: bool,
    example: String,
}

/// The words of `sentences` swiped, how many were read wrong, and what the word after each made of it.
fn revisions(engine: &PredictorEngine, sentences: &[&str], style: Style, seed: u64) -> (usize, usize, Vec<Weighed>) {
    struct Swiped {
        meant: String,
        readings: Vec<String>,
        prev: String,
        xs: Vec<f32>,
        ys: Vec<f32>,
    }
    let mut rng = Rng(seed);
    let (mut words, mut wrong, mut weighed) = (0, 0, Vec::new());
    for sentence in sentences {
        let mut last: Option<Swiped> = None;
        let mut prev = String::new();
        for token in sentence.split_whitespace() {
            let token: String = token.chars().map(normalize_apostrophe).collect();
            let word = token.trim_matches(|c: char| !c.is_alphabetic()).to_lowercase();
            let stroke = if word.chars().all(char::is_alphabetic) { synth(engine, &word, style, &mut rng) } else { None };
            let Some((xs, ys)) = stroke else {
                (last, prev) = (None, word);
                continue;
            };
            let readings = engine.decode_glide(&xs, &ys, &prev, 3);
            let Some(next) = readings.first().cloned() else {
                (last, prev) = (None, word);
                continue;
            };
            words += 1;
            wrong += (next != word) as usize;
            if let Some(before) = &last {
                let others: Vec<&str> = before.readings[1..].iter().map(String::as_str).collect();
                let written = &before.readings[0];
                if let Some((margin, other)) = engine.weigh_revision(&before.xs, &before.ys, &before.prev, written, &others, &next) {
                    let example = format!("{} {written}->{other} {next}", before.prev);
                    weighed.push(Weighed { margin, breaks: *written == before.meant, fixes: other == before.meant, example });
                }
            }
            // Past a comma or a full stop the words no longer go together.
            let goes_on = token.ends_with(char::is_alphabetic);
            last = goes_on.then(|| Swiped { meant: word, readings, prev: std::mem::take(&mut prev), xs, ys });
            prev = if goes_on { next } else { String::new() };
        }
    }
    (words, wrong, weighed)
}
