//! Offline glide accuracy benchmark on real frequency dictionaries.
//!
//! `KIBO_DICT_IT`, `KIBO_DICT_EN`, `KIBO_DICT_ES` point at `word freq` lists (the ones imported
//! on device). Run with:
//! `cargo test --release --lib glide_eval -- --ignored --nocapture`
//!
//! Swipes are synthesized in key units: every letter target gets Gaussian aim noise, the
//! finger follows a blended constant-velocity/minimum-jerk profile between targets, a temporal
//! moving average rounds the corners and the trace is sampled at the touch frame rate.

use super::*;
use std::time::Instant;

struct Rng(u64);

impl Rng {
    fn next_u32(&mut self) -> u32 {
        self.0 ^= self.0 << 13;
        self.0 ^= self.0 >> 7;
        self.0 ^= self.0 << 17;
        (self.0 >> 16) as u32
    }

    fn uniform(&mut self) -> f32 {
        (self.next_u32() as f32 + 0.5) / 4_294_967_296.0
    }

    fn gauss(&mut self) -> f32 {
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
        let p = s.key_coords[PredictorEngine::letter_index(c)?]?;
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

fn read_dict(var: &str) -> Option<String> {
    std::fs::read_to_string(std::env::var(var).ok()?).ok()
}

fn parse_words(text: &str, limit: usize) -> Vec<(String, u64)> {
    text.lines()
        .filter_map(|l| {
            let mut it = l.split_whitespace();
            let w = it.next()?.to_lowercase();
            let f = it.next()?.parse::<u64>().ok()?;
            let letters = w.chars().filter(|c| PredictorEngine::letter_index(*c).is_some()).count();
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
    w.chars().filter(|&c| c != '\'').map(PredictorEngine::base_char).collect()
}

fn evaluate(engine: &PredictorEngine, words: &[String], style: Style, seed: u64, misses: &mut Vec<String>) -> Score {
    let mut rng = Rng(seed);
    let mut sc = Score { top1: 0, top3: 0, n: 0 };
    for w in words {
        let Some((xs, ys)) = synth(engine, w, style, &mut rng) else { continue };
        let res = engine.decode_glide(&xs, &ys, "", 3);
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

fn build_engine(it: &str, en: &str, es: &str, split_langs: bool) -> PredictorEngine {
    let mut engine = PredictorEngine::new();
    let (mi, me, ms) = if split_langs { (LANG_IT, LANG_EN, LANG_ES) } else { (LANG_ALL, LANG_ALL, LANG_ALL) };
    engine.merge_dictionary(es, ms);
    engine.merge_dictionary(en, me);
    engine.merge_dictionary(it, mi);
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
                    "lm" => p.lm_w = v,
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
    let it_vocab = parse_words(&it, 30_000);
    let en_vocab = parse_words(&en, 30_000);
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
        println!("
=== langs {} ===", if split { "IT|EN active, ES separate" } else { "all dicts tagged IT+EN+ES (device config)" });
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
