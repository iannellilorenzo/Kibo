use super::typing::one_slip_apart;
use super::*;
use std::time::Instant;

fn build_synthetic_dict(words_per_lang: usize) -> (String, String, String) {
    let prefixes = [
        "ca", "co", "pa", "pe", "se", "so", "ta", "te", "ma", "me", "ri", "re", "in", "di",
        "la", "le",
    ];
    let middles = [
        "n", "r", "l", "t", "s", "m", "p", "c", "v", "g", "nt", "rt", "st", "ll", "ss", "tr",
    ];
    let suffixes = [
        "o", "a", "e", "i", "are", "ere", "ire", "ato", "ito", "one", "ente", "ing", "ed",
        "er", "es", "os",
    ];

    let make_lang = |salt: usize| -> String {
        let mut out = String::with_capacity(words_per_lang * 12);
        for i in 0..words_per_lang {
            let p = prefixes[(i + salt) % prefixes.len()];
            let m1 = middles[(i * 7 + salt) % middles.len()];
            let m2 = middles[(i * 13 + salt * 3) % middles.len()];
            let suf = suffixes[(i * 11 + salt * 5) % suffixes.len()];
            let freq = 50_000u32.saturating_sub((i as u32) * 7).max(20);
            out.push_str(p);
            out.push_str(m1);
            if i % 3 != 0 {
                out.push_str(m2);
            }
            out.push_str(suf);
            out.push('\t');
            out.push_str(&freq.to_string());
            out.push('\n');
        }
        out
    };

    (make_lang(1), make_lang(5), make_lang(9))
}

#[test]
#[ignore]
fn bench_decode_glide_p50_p95() {
    let mut engine = PredictorEngine::new();
    let (it_tsv, en_tsv, es_tsv) = build_synthetic_dict(6_000);
    let t_load = Instant::now();
    engine.merge_dictionary(&it_tsv, LANG_IT);
    engine.merge_dictionary(&en_tsv, LANG_EN);
    engine.merge_dictionary(&es_tsv, LANG_ES);
    engine.set_active_language_mask(LANG_IT);
    let load_ms = t_load.elapsed().as_secs_f64() * 1000.0;

    let sample_words = [
        "canone",
        "percorso",
        "tastiera",
        "messaggio",
        "risolvere",
        "informatica",
        "collega",
        "parlare",
        "sentire",
        "tempo",
        "mano",
        "casa",
        "porta",
        "rete",
    ];
    let mut paths: Vec<(Vec<f32>, Vec<f32>)> = Vec::with_capacity(200);
    for i in 0..200 {
        let w = sample_words[i % sample_words.len()];
        let mut xs = Vec::with_capacity(w.len() * 6);
        let mut ys = Vec::with_capacity(w.len() * 6);
        let coords: Vec<(f32, f32)> = w
            .chars()
            .filter_map(|c| {
                PredictorEngine::letter_index(&engine.inner.key_coords, c).and_then(|idx| engine.inner.key_coords[idx])
            })
            .collect();
        for seg in coords.windows(2) {
            for step in 0..6 {
                let t = step as f32 / 6.0;
                let jitter_x = (((i + step) % 5) as f32 - 2.0) * 0.004;
                let jitter_y = (((i * 3 + step) % 5) as f32 - 2.0) * 0.006;
                xs.push((seg[0].0 + (seg[1].0 - seg[0].0) * t + jitter_x).clamp(0.0, 1.0));
                ys.push((seg[0].1 + (seg[1].1 - seg[0].1) * t + jitter_y).clamp(0.0, 1.0));
            }
        }
        paths.push((xs, ys));
    }

    for (xs, ys) in paths.iter().take(20) {
        let _ = engine.decode_glide(xs, ys, "", 3);
    }

    let mut latencies_us = Vec::with_capacity(paths.len());
    for (xs, ys) in &paths {
        let t0 = Instant::now();
        let res = engine.decode_glide(xs, ys, "", 3);
        std::hint::black_box(res);
        latencies_us.push(t0.elapsed().as_nanos() as f64 / 1_000.0);
    }
    latencies_us.sort_by(|a, b| a.partial_cmp(b).unwrap_or(Ordering::Equal));
    let p50 = latencies_us[latencies_us.len() / 2];
    let p95 = latencies_us[(latencies_us.len() * 95) / 100];
    let max = *latencies_us.last().unwrap();
    println!(
        "Indexed={} | Load={:.2} ms | decode_glide (N=200): p50={:.1} us, p95={:.1} us, max={:.1} us",
        engine.get_indexed_word_count(),
        load_ms,
        p50,
        p95,
        max
    );
}

const IT_DICT: &str = "che\t9800\nnon\t9500\nper\t9200\ncon\t8700\ncome\t8300\ncosa\t5200\ncose\t4100\n\
casa\t4000\nchi\t3900\ncerto\t2600\ncarne\t900\ncane\t1100\nchiede\t700\ncapire\t1300\ncomune\t1500\n\
comunque\t1400\nquello\t3200\nquella\t3100\nquelli\t1500\nquesto\t3500\nquesta\t3400\nquesti\t1800\n\
quanto\t2400\nquando\t4300\nqui\t3000\nmio\t3300\nmodo\t2900\nmondo\t2500\nmolto\t4200\nmeglio\t2100\n\
messaggio\t900\nmessaggi\t700\nmassaggio\t300\nmaggio\t800\nmese\t1200\ntra\t6100\ntanta\t1200\n\
testa\t1500\nterra\t1700\ntastiera\t250\ntastiere\t120\ntutta\t2300\nperché\t6000\npare\t1400\n\
parte\t3000\npesce\t800\npreme\t200\nprende\t1100\npersone\t1900\npotere\t1300\nanno\t3600\n\
altro\t3700\nattraverso\t700\nadesso\t2000\nanche\t7000\nora\t3800\n";

const EN_DICT: &str = "the\t9900\nthat\t8800\nthis\t8600\nthey\t7000\nthen\t6500\nthrough\t1400\n\
though\t1300\nthought\t1200\ntough\t400\nthorough\t300\ntrough\t60\nthrow\t500\ntruth\t700\n\
teeth\t300\nmessage\t1100\nmessages\t600\nmassage\t300\nmanage\t600\nmenage\t20\nmore\t7200\n\
make\t6000\nme\t8000\nmine\t1200\n";

fn decode_test_engine() -> PredictorEngine {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary(IT_DICT, LANG_IT);
    engine.merge_dictionary(EN_DICT, LANG_EN);
    engine.set_active_language_mask(LANG_IT | LANG_EN);
    engine
}

#[derive(Clone, Copy, Debug)]
struct SwipeStyle {
    name: &'static str,
    samples_per_key: f32,
    offset: (f32, f32),
    scale: f32,
    smooth: usize,
    jitter: f32,
    seed: u32,
}

const STYLES: [SwipeStyle; 4] = [
    SwipeStyle { name: "precise", samples_per_key: 8.0, offset: (0.0, 0.0), scale: 1.0, smooth: 1, jitter: 0.004, seed: 11 },
    SwipeStyle { name: "fast-narrow", samples_per_key: 3.0, offset: (0.006, -0.02), scale: 0.86, smooth: 2, jitter: 0.006, seed: 23 },
    SwipeStyle { name: "shifted", samples_per_key: 6.0, offset: (0.028, 0.06), scale: 1.0, smooth: 2, jitter: 0.005, seed: 37 },
    SwipeStyle { name: "sloppy-wide", samples_per_key: 5.0, offset: (-0.02, 0.04), scale: 1.1, smooth: 3, jitter: 0.008, seed: 51 },
];

fn synth_swipe(engine: &PredictorEngine, word: &str, style: SwipeStyle) -> (Vec<f32>, Vec<f32>) {
    let s = &engine.inner;
    let mut centers: Vec<(f32, f32)> = word
        .chars()
        .filter_map(|c| PredictorEngine::letter_index(&s.key_coords, c).and_then(|i| s.key_coords[i]))
        .collect();
    centers.dedup();
    let n = centers.len() as f32;
    let cx = centers.iter().map(|p| p.0).sum::<f32>() / n;
    let cy = centers.iter().map(|p| p.1).sum::<f32>() / n;
    for p in centers.iter_mut() {
        p.0 = cx + (p.0 - cx) * style.scale + style.offset.0;
        p.1 = cy + (p.1 - cy) * style.scale + style.offset.1;
    }

    let mut dense: Vec<(f32, f32)> = Vec::new();
    for seg in centers.windows(2) {
        let kx = (seg[1].0 - seg[0].0) / s.scale_x;
        let ky = (seg[1].1 - seg[0].1) / s.scale_y;
        let steps = (((kx * kx + ky * ky).sqrt() * style.samples_per_key).ceil() as usize).max(2);
        for k in 0..steps {
            let t = k as f32 / steps as f32;
            dense.push((seg[0].0 + (seg[1].0 - seg[0].0) * t, seg[0].1 + (seg[1].1 - seg[0].1) * t));
        }
    }
    dense.push(*centers.last().unwrap());

    // Moving average cuts corners like a hurried finger; endpoints stay put.
    let w = style.smooth;
    let smoothed: Vec<(f32, f32)> = (0..dense.len())
        .map(|i| {
            if i == 0 || i + 1 == dense.len() {
                return dense[i];
            }
            let lo = i.saturating_sub(w);
            let hi = (i + w + 1).min(dense.len());
            let k = (hi - lo) as f32;
            let sx: f32 = dense[lo..hi].iter().map(|p| p.0).sum();
            let sy: f32 = dense[lo..hi].iter().map(|p| p.1).sum();
            (sx / k, sy / k)
        })
        .collect();

    let mut rng = style.seed.wrapping_mul(2_654_435_761).wrapping_add(word.len() as u32);
    let mut jitter = || {
        rng = rng.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
        ((rng >> 8) as f32 / (1u32 << 24) as f32 * 2.0 - 1.0) * style.jitter
    };
    let xs = smoothed.iter().map(|p| (p.0 + jitter()).clamp(0.0, 1.0)).collect();
    let ys = smoothed.iter().map(|p| (p.1 + jitter() * 1.5).clamp(0.0, 1.0)).collect();
    (xs, ys)
}

fn assert_glide_top1(words: &[&str]) {
    let engine = decode_test_engine();
    let mut failures = Vec::new();
    for &word in words {
        for style in STYLES {
            let (xs, ys) = synth_swipe(&engine, word, style);
            let res = engine.decode_glide(&xs, &ys, "", 5);
            if res.first().map(String::as_str) != Some(word) {
                failures.push(format!("{word} [{}] -> {:?}", style.name, res));
            }
        }
    }
    assert!(failures.is_empty(), "glide top-1 misses:\n{}", failures.join("\n"));
}

/// Recorder lines for a user whose finger lands [shift] (normalized) off the keys.
fn recorded_lines(engine: &PredictorEngine, shift: (f32, f32)) -> String {
    let s = &engine.inner;
    let letters: Vec<(char, f32, f32)> = ('a'..='z')
        .filter_map(|c| PredictorEngine::letter_index(&s.key_coords, c).and_then(|i| s.key_coords[i]).map(|(x, y)| (c, x, y)))
        .collect();
    let csv = |v: &mut dyn Iterator<Item = f32>| v.map(|f| format!("{f:.4}")).collect::<Vec<_>>().join(",");
    let keys = format!(
        "{}\t{}\t{}",
        letters.iter().map(|l| l.0).collect::<String>(),
        csv(&mut letters.iter().map(|l| l.1)),
        csv(&mut letters.iter().map(|l| l.2))
    );
    let words: Vec<&str> = IT_DICT
        .lines()
        .filter_map(|l| l.split('\t').next())
        .filter(|w| w.len() >= 4 && w.chars().all(|c| c.is_ascii_lowercase()))
        .take(12)
        .collect();
    let mut out = String::new();
    for style in STYLES {
        for &word in &words {
            let (xs, ys) = synth_swipe(engine, word, style);
            let xs = &mut xs.into_iter().map(|v| (v + shift.0).clamp(0.0, 1.0));
            let ys = &mut ys.into_iter().map(|v| (v + shift.1).clamp(0.0, 1.0));
            out.push_str(&format!("{word}\t\t{}\t{}\t{keys}\n", csv(xs), csv(ys)));
        }
    }
    out
}

#[test]
fn glide_calibration_fits_a_shifted_aim_then_keeps_it() {
    let mut engine = decode_test_engine();
    let lines = recorded_lines(&engine, (0.05, 0.1));
    let first = engine.calibrate_glide(&lines).expect("enough swipes on the current keys");
    assert!(first.changed && first.after > first.before, "{} -> {}", first.before, first.after);

    engine.set_glide_calibration(&first.spec);
    let again = engine.calibrate_glide(&lines).expect("enough swipes on the current keys");
    assert!(!again.changed, "a retune on the same swipes must keep the tuning in use");
    assert!(again.current >= first.after - 1e-6);

    let line = lines.lines().next().unwrap_or_default();
    assert!(engine.read_recorded(line).is_some_and(|(right, _)| right), "{line}");
    let mut cols: Vec<String> = line.split('\t').map(str::to_string).collect();
    cols[5] = cols[5].split(',').map(|x| format!("{:.4}", x.parse::<f32>().unwrap_or(0.0) * 0.8)).collect::<Vec<_>>().join(",");
    assert!(engine.read_recorded(&cols.join("\t")).is_none(), "a swipe drawn on other keys cannot be replayed");
}

#[test]
fn glide_italian_long_words_beat_frequent_short_words() {
    assert_glide_top1(&["comunque", "messaggio", "tastiera", "attraverso"]);
}

#[test]
fn glide_italian_q_words() {
    assert_glide_top1(&["quello", "questo"]);
}

#[test]
fn glide_italian_accented_word() {
    assert_glide_top1(&["perché"]);
}

#[test]
fn glide_english_confusable_words() {
    assert_glide_top1(&["through", "message"]);
}

#[test]
fn glide_takes_the_letter_the_finger_stops_on() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("top\t2000\ntip\t700\ntrip\t700\n", LANG_EN);
    engine.set_active_language_mask(LANG_EN);
    let key = |c: char| engine.inner.key_coords[PredictorEngine::letter_index(&engine.inner.key_coords, c).unwrap()].unwrap();
    // From t straight to p, along a row where both words are; `stop` holds the finger on its way.
    let swipe = |stop: Option<char>| {
        let (from, to) = (key('t'), key('p'));
        let (mut xs, mut ys) = (Vec::new(), Vec::new());
        for i in 0..=30 {
            let x = from.0 + (to.0 - from.0) * i as f32 / 30.0;
            let rests = stop.is_some_and(|c| (x - key(c).0).abs() <= (to.0 - from.0) / 60.0);
            for _ in 0..if rests { 30 } else { 1 } {
                xs.push(x);
                ys.push(from.1);
            }
        }
        engine.decode_glide(&xs, &ys, "", 1).remove(0)
    };
    assert_eq!(swipe(None), "top");
    assert_eq!(swipe(Some('i')), "tip");
    assert_eq!(swipe(Some('o')), "top");
}

#[test]
fn the_word_before_tells_apart_words_swiped_alike() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary(include_str!("../../../app/src/main/assets/common_it.tsv"), LANG_IT);
    engine.merge_pairs(include_str!("../../../app/src/main/assets/pairs_it.tsv"), LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    for (prev, word) in [("ho", "preso"), ("ho", "sete"), ("alle", "sette"), ("un", "cappello"), ("i", "capelli")] {
        let (xs, ys) = synth_swipe(&engine, word, STYLES[0]);
        assert_eq!(engine.decode_glide(&xs, &ys, prev, 1), [word], "after {prev}");
    }
}

#[test]
fn word_pairs_that_make_no_sense_are_skipped() {
    let mut engine = PredictorEngine::new();
    engine.merge_pairs("# note\nho\tpreso 40 visto x\nsolo\n\nho\tpreso 20 fatto 15\n", LANG_IT);
    let lifts: Vec<f32> = engine.inner.corpus_bigrams["ho"].iter().map(|b| b.lift).collect();
    assert_eq!(engine.inner.corpus_bigrams.len(), 1);
    assert_eq!(lifts.len(), 2, "{lifts:?}");
    assert!(lifts.contains(&4.0) && lifts.contains(&1.5), "{lifts:?}");
}

#[test]
fn glide_frequent_short_words_still_win_on_their_own_paths() {
    assert_glide_top1(&["che", "come", "per", "the"]);
}

/// A swipe for "tutto" whose last point sits halfway between `o` and `i`.
fn ambiguous_tutto_tutti() -> (PredictorEngine, Vec<f32>, Vec<f32>) {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("tutto\t1000\ntutti\t1000\nche\t900000\nnon\t800000\n", LANG_IT);
    let (mut xs, ys) = synth_swipe(&engine, "tutto", STYLES[0]);
    let (o, i) = (engine.inner.key_coords[14].unwrap(), engine.inner.key_coords[8].unwrap());
    if let Some(last) = xs.last_mut() {
        *last = (o.0 + i.0) * 0.5;
    }
    (engine, xs, ys)
}

#[test]
fn the_word_after_puts_a_swipe_right_only_when_it_leaves_no_doubt() {
    let (mut engine, xs, ys) = ambiguous_tutto_tutti();
    engine.merge_pairs("tutti\ti 30 quanti 5\ntutto\tquesto 30\n", LANG_IT);
    let revised = |engine: &PredictorEngine, next: &str| engine.revise_glide(&xs, &ys, "", "Tutto", &["Tutti"], next);
    assert_eq!(revised(&engine, "i").as_deref(), Some("tutti"));
    assert_eq!(revised(&engine, "quanti"), None, "a little likelier is not enough");
    assert_eq!(revised(&engine, "questo"), None);
    assert_eq!(revised(&engine, "che"), None, "nothing tells the two apart");
    assert_eq!(engine.revise_glide(&xs, &ys, "", "tutto", &[], "i"), None);
    for _ in 0..20 {
        engine.record_history("tutto", "i", 1);
    }
    assert_eq!(revised(&engine, "i"), None, "the user does write it so");
}

#[test]
fn glide_uses_word_pairs_from_binary_dictionaries() {
    let (plain, xs, ys) = ambiguous_tutto_tutti();
    let without_context = plain.decode_glide(&xs, &ys, "", 3);
    let runner_up = without_context[1].clone();

    let mut engine = PredictorEngine::new();
    let dict = aosp_dict::tests::encode(
        &[("tutto", 120), ("tutti", 120), ("siamo", 200), ("che", 230)],
        &[("siamo", runner_up.as_str(), 12)],
    );
    assert_eq!(engine.merge_aosp_dictionary(&dict, LANG_IT), Ok(4));
    assert_eq!(engine.decode_glide(&xs, &ys, "", 3).first(), without_context.first());
    assert_eq!(engine.decode_glide(&xs, &ys, "Siamo", 3).first(), Some(&runner_up));
    engine.set_active_language_mask(LANG_IT);
    assert_eq!(engine.predict_next("siamo", 3, true), vec![runner_up.clone()]);

    engine.set_active_language_mask(LANG_EN);
    engine.merge_dictionary("tutto\t1000\ntutti\t1000\n", LANG_EN);
    assert_eq!(engine.decode_glide(&xs, &ys, "siamo", 3).first(), without_context.first());
}

#[test]
fn blocked_words_are_never_suggested() {
    let (mut engine, xs, ys) = ambiguous_tutto_tutti();
    let before = engine.decode_glide(&xs, &ys, "", 3);
    let top = before[0].clone();
    engine.set_blocked_words(["  TUTTO ", top.as_str()].into_iter());
    let after = engine.decode_glide(&xs, &ys, "", 3);
    assert!(!after.contains(&top), "{after:?}");
    assert_eq!(after.first(), before.get(1));
    assert!(!engine.predict("tutt", &[], &[], "", 5).contains(&top));
    engine.set_blocked_words(std::iter::empty());
    assert_eq!(engine.decode_glide(&xs, &ys, "", 3), before);
}

#[test]
fn names_give_way_to_far_more_common_words_a_slip_away() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("di\t9000000\nciao\t237000\nXiao\t500\nsono\t237000\nsino\t5000\nfino\t200000\nGino\t20000\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    let top = |typed: &str, prev: &str| engine.predict(typed, &[], &[], prev, 3).into_iter().next();
    assert_eq!(top("xiao", "di").as_deref(), Some("ciao"));
    assert_eq!(top("Xiao", "").as_deref(), Some("Ciao"));
    // Capitalized mid-sentence, it is the name the user means.
    assert_eq!(top("Xiao", "con").as_deref(), Some("Xiao"));
    // A common word typed correctly stays, however much likelier its neighbour.
    assert_eq!(top("sino", "di").as_deref(), Some("sino"));
    // A name holds against a neighbour only ten times as common.
    assert_eq!(top("Gino", "").as_deref(), Some("Gino"));
}

#[test]
fn removed_words_typed_in_full_stay_only_if_a_dictionary_lists_them() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("di\t9000000\nsono\t50000\nsonno\t3000\nciao\t400\n", LANG_IT);
    engine.merge_learned_words("cjao\t900\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    engine.set_blocked_words(["sono", "cjao"].into_iter());
    // Removing "sono" from the bar must not make autocorrect rewrite it when typed out...
    assert_eq!(engine.predict("sono", &[], &[], "", 3).first().map(String::as_str), Some("sono"));
    // ...but it is no longer offered for the letters on the way to it.
    assert!(!engine.predict("son", &[], &[], "", 3).iter().any(|w| w == "sono"));
    // A removed word only the user ever wrote is a slip again, and gets fixed.
    assert_eq!(engine.predict("cjao", &[], &[], "", 3).first().map(String::as_str), Some("ciao"));
}

#[test]
fn glide_history_promotes_the_word_the_user_keeps_choosing() {
    let (mut engine, xs, ys) = ambiguous_tutto_tutti();
    let before = engine.decode_glide(&xs, &ys, "", 3);
    assert!(before.len() >= 2, "{before:?}");
    let runner_up = before[1].clone();
    engine.record_history("", &runner_up, 3);
    assert_eq!(engine.decode_glide(&xs, &ys, "", 3).first(), Some(&runner_up));
    engine.record_history("", &runner_up, -3);
    assert_eq!(engine.decode_glide(&xs, &ys, "", 3), before);
}

#[test]
fn glide_history_context_applies_only_after_its_previous_word() {
    let (mut engine, xs, ys) = ambiguous_tutto_tutti();
    let runner_up = engine.decode_glide(&xs, &ys, "", 3)[1].clone();
    engine.load_history(&format!("sono\t{runner_up}\t1\n"));
    let h = &engine.history;
    let p_corpus = 1000.0 / engine.inner.active_total();
    let after_sono = h.bonus(&h.context("sono", LANG_IT), &runner_up, p_corpus);
    let elsewhere = h.bonus(&h.context("era", LANG_IT), &runner_up, p_corpus);
    assert!(after_sono > elsewhere && elsewhere > 0.0);
    assert!(after_sono <= h.context("sono", LANG_IT).max_bonus);
}

#[test]
fn glide_history_does_not_boost_common_words_used_at_their_usual_rate() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("che\t500000\nchi\t500000\n", LANG_IT);
    engine.load_history("\tche\t50\n\tchi\t50\n");
    let h = &engine.history;
    assert_eq!(h.bonus(&h.context("", LANG_IT), "che", 0.5), 0.0);
}

fn top1_for(engine: &PredictorEngine, word: &str) -> Option<String> {
    let (xs, ys) = synth_swipe(engine, word, STYLES[0]);
    engine.decode_glide(&xs, &ys, "", 3).into_iter().next()
}

#[test]
fn glide_prefers_italian_accented_spelling_over_unaccented_duplicate() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary(
        "perche\t489341\nperché\t417508\nperchè\t71521\npiu\t394239\npiù\t424219\n\
piu'\t29996\nla\t3887197\nlà\t43774\n",
        LANG_IT,
    );
    engine.merge_dictionary("esta\t1051900\nestá\t2433246\n", LANG_ES);
    engine.set_active_language_mask(LANG_ALL);
    assert_eq!(top1_for(&engine, "perche").as_deref(), Some("perché"));
    assert_eq!(top1_for(&engine, "piu").as_deref(), Some("più"));
    assert_eq!(top1_for(&engine, "la").as_deref(), Some("la"));
    let (xs, ys) = synth_swipe(&engine, "esta", STYLES[0]);
    let res = engine.decode_glide(&xs, &ys, "", 3);
    assert!(res.iter().any(|w| w == "esta") && res.iter().any(|w| w == "está"), "{res:?}");
}

#[test]
fn glide_tells_an_enye_key_apart_from_n() {
    let mut engine = PredictorEngine::new();
    // Spanish Gboard rows: ñ closes the middle row, as KeyboardView lays it out.
    let mut chars = String::new();
    let (mut xs, mut ys) = (Vec::new(), Vec::new());
    for (row, y, x0) in [("qwertyuiop", 0.16f32, 0.05f32), ("asdfghjklñ", 0.50, 0.05), ("zxcvbnm", 0.84, 0.20)] {
        for (i, c) in row.chars().enumerate() {
            chars.push(c);
            xs.push(x0 + i as f32 * 0.10);
            ys.push(y);
        }
    }
    engine.update_key_geometry(&chars, &xs, &ys);
    engine.merge_dictionary("año\t3000\nano\t9000\nsueño\t2000\n", LANG_ES);
    engine.set_active_language_mask(LANG_ES);
    for word in ["año", "ano", "sueño"] {
        let (xs, ys) = synth_swipe(&engine, word, STYLES[0]);
        let res = engine.decode_glide(&xs, &ys, "", 3);
        assert_eq!(res.first().map(String::as_str), Some(word), "{word}: {res:?}");
    }
}

#[test]
fn extra_keys_share_an_a_to_z_bucket() {
    for ch in EXTRA_KEYS {
        assert!(base_char(ch).is_ascii_lowercase(), "{ch}");
    }
}

fn typed_top(engine: &PredictorEngine, typed: &str) -> Option<String> {
    engine.predict(typed, &[], &[], "", 3).into_iter().next()
}

#[test]
fn the_previous_word_ranks_typed_completions() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("pane\t1000\npace\t1000\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    engine.record_history("la", "pace", 5);
    engine.record_history("il", "pane", 5);
    assert_eq!(engine.predict("pa", &[], &[], "la", 3).first().map(String::as_str), Some("pace"));
    assert_eq!(engine.predict("pa", &[], &[], "il", 3).first().map(String::as_str), Some("pane"));
}

#[test]
fn context_never_overrides_a_word_typed_correctly() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("pane\t1000\npace\t1000\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    engine.record_history("la", "pace", 500);
    assert_eq!(engine.predict("pane", &[], &[], "la", 3).first().map(String::as_str), Some("pane"));
}

#[test]
fn next_words_come_from_the_user_and_the_dictionary_pairs() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("notte\t1000\nsera\t2000\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    engine.record_history("buona", "notte", 3);
    engine.record_history("buona", "sera", 1);
    assert_eq!(engine.predict_next("buona", 3, true), vec!["notte", "sera"]);
    assert!(engine.predict_next("ciao", 3, true).is_empty());
    engine.set_blocked_words(["notte"].into_iter());
    assert_eq!(engine.predict_next("buona", 3, true), vec!["sera"]);
}

#[test]
fn everyones_next_words_come_after_the_users_and_fill_the_bar() {
    let mut engine = PredictorEngine::new();
    engine.merge_next_words("# next\n\tnon 27 la 34\n*\tdi 35 a 39 la 39\nbuona\tnotte 18 sera 30\n", LANG_IT);
    engine.merge_next_words("*\tthe 30\ngood\tI 8 and 20\n", LANG_EN);
    engine.set_active_language_mask(LANG_IT);
    engine.record_history("buona", "fortuna", 1);
    assert_eq!(engine.predict_next("buona", 3, true), vec!["fortuna", "notte", "sera"]);
    assert_eq!(engine.predict_next("buona", 3, false), vec!["fortuna"]);
    assert_eq!(engine.predict_next("", 1, true), vec!["non"]);
    // No list of its own: what follows any word does, but never the word itself.
    assert_eq!(engine.predict_next("zaino", 2, true), vec!["di", "a"]);
    assert_eq!(engine.predict_next("di", 2, true), vec!["a", "la"]);
    assert_eq!(engine.predict_next("dell'buona", 4, true)[0], "notte");
    engine.set_blocked_words(["di"].into_iter());
    assert_eq!(engine.predict_next("zaino", 1, true), vec!["a"]);
    // The user's words are all in lowercase.
    engine.set_active_language_mask(LANG_EN);
    engine.record_history("good", "i", 1);
    assert_eq!(engine.predict_next("good", 3, true), vec!["I", "and", "the"]);
}

#[test]
fn words_typed_without_a_space_are_split() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("ciao\t5000\ncome\t6000\nstai\t3000\ncosa\t4000\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    assert_eq!(typed_top(&engine, "ciaocome").as_deref(), Some("ciao come"));
    assert_eq!(typed_top(&engine, "Ciaocome").as_deref(), Some("Ciao come"));
    // "b" sits above the space bar: hit instead of Space.
    assert_eq!(typed_top(&engine, "ciaobcome").as_deref(), Some("ciao come"));
    assert_eq!(typed_top(&engine, "come").as_deref(), Some("come"));
}

#[test]
fn unlisted_words_running_along_known_ones_are_not_split() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("di\t9000000\naccende\t5000\nva\t40000\naccendevano\t800\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    // "accendev" leads on to "accendevano": a word the dictionary lacks, kept as typed.
    let bar = engine.predict("accendeva", &[], &[], "", 3);
    assert_ne!(bar.first().map(String::as_str), Some("accende va"), "{bar:?}");
}

#[test]
fn removed_splits_are_not_offered_again() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("lombard\t300\nia\t1000\nlombardo\t2000\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    assert_eq!(typed_top(&engine, "Lombardia").as_deref(), Some("Lombard ia"));
    engine.set_blocked_words(["lombard ia"].into_iter());
    let after = engine.predict("Lombardia", &[], &[], "", 3);
    assert!(!after.iter().any(|w| w.eq_ignore_ascii_case("lombard ia")), "{after:?}");
}

#[test]
fn splits_can_be_turned_off() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("ciao\t5000\ncome\t6000\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    engine.set_split_words(false);
    assert!(!engine.predict("ciaocome", &[], &[], "", 3).iter().any(|w| w.contains(' ')));
    engine.set_split_words(true);
    assert_eq!(typed_top(&engine, "ciaocome").as_deref(), Some("ciao come"));
}

#[test]
fn learned_slips_of_dictionary_words_are_flagged() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("di\t9000000\nciao\t400\nkilo\t20\nquando\t5000\ncome\t3000\n", LANG_IT);
    engine.merge_learned_words("cjao\t560\nkibo\t900\ncome\t600\nqundo\t560\nxyzzy\t560\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    let typos = engine.likely_typos("cjao\nkibo\ncome\nqundo\nxyzzy\nxiao\n");
    // "come" is a dictionary word, "kibo" too far from a common one, "xyzzy" near nothing;
    // "xiao" was only typed once, so the engine never learned it, and is a slip all the same.
    assert_eq!(typos, ["cjao\tciao", "qundo\tquando", "xiao\tciao"]);
}

#[test]
fn one_slip_covers_each_kind_of_typo() {
    assert!(one_slip_apart("cjao", "ciao"));
    assert!(one_slip_apart("qundo", "quando"));
    assert!(one_slip_apart("ciaoo", "ciao"));
    assert!(one_slip_apart("caio", "ciao"));
    assert!(!one_slip_apart("ciao", "ciao"));
    assert!(!one_slip_apart("cjso", "ciao"));
    assert!(!one_slip_apart("ciaone", "ciao"));
}

#[test]
fn left_out_letters_are_put_back() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("di\t9000000\nciao\t4000\ncome\t60000\nquando\t50000\nsono\t80000\ncane\t3000\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    assert_eq!(typed_top(&engine, "qundo").as_deref(), Some("quando"));
    assert_eq!(typed_top(&engine, "cme").as_deref(), Some("come"));
    assert_eq!(typed_top(&engine, "iao").as_deref(), Some("ciao"));
    assert_eq!(typed_top(&engine, "cane").as_deref(), Some("cane"));
}

#[test]
fn unknown_words_are_kept_unless_a_correction_is_confident() {
    let mut engine = PredictorEngine::new();
    // Shares as in an AOSP dictionary: "ciao" ~2e-5 of all words, "kilo" ~1e-6.
    engine.merge_dictionary(
        "di\t9000000\ne\t9000000\nciao\t400\nkilo\t20\nquando\t5000\n",
        LANG_IT,
    );
    engine.set_active_language_mask(LANG_IT);
    // "j" for "i" is a diagonal neighbour, as near as "x" for "c" on the same row.
    assert_eq!(typed_top(&engine, "cjao").as_deref(), Some("ciao"));
    assert_eq!(typed_top(&engine, "xiao").as_deref(), Some("ciao"));
    // At a sentence start the slip comes capitalized, and so does the correction.
    assert_eq!(engine.predict("Xiao", &[], &[], "", 1).first().map(String::as_str), Some("Ciao"));
    assert_eq!(typed_top(&engine, "quabdo").as_deref(), Some("quando"));
    // A name one far key away from a rare word stays, with the word offered beside it.
    let kibo = engine.predict("Kibo", &[], &[], "", 3);
    assert_eq!(kibo.first().map(String::as_str), Some("Kibo"));
    assert!(kibo.iter().any(|w| w == "Kilo"));
}

#[test]
fn typing_writes_accents_and_apostrophes_the_letters_leave_out() {
    let mut engine = PredictorEngine::new();
    // AOSP-like ratios: "lo" is ~270 times "l'ho", yet "lho" spells only "l'ho".
    engine.merge_dictionary("però\t300000\npero\t900\nl'ho\t300\nlo\t80000\nperché\t250000\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    assert_eq!(typed_top(&engine, "pero").as_deref(), Some("però"));
    assert_eq!(typed_top(&engine, "perche").as_deref(), Some("perché"));
    assert_eq!(typed_top(&engine, "lho").as_deref(), Some("l'ho"));
    assert_eq!(typed_top(&engine, "lo").as_deref(), Some("lo"));
}

#[test]
fn a_word_in_capitals_is_suggested_once_whatever_its_language() {
    let mut engine = engine_with("lo\t80000\n", LANG_EN);
    engine.merge_dictionary("l'ho\t300\n", LANG_IT);
    engine.set_active_language_mask(LANG_EN);
    let words = engine.predict("L'HO", &[-1.0; 4], &[-1.0; 4], "", 3);
    assert_eq!(words.iter().filter(|w| *w == "L'HO").count(), 1, "{words:?}");
}

#[test]
fn typed_words_keep_their_spelling_unless_a_variant_is_far_more_common() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("esta\t1051900\nestá\t2433246\n", LANG_ES);
    engine.merge_dictionary("its\t300000\nit's\t900000\ncant\t500\ncan't\t90000\n", LANG_EN);
    engine.set_active_language_mask(LANG_ES);
    let esta = engine.predict("esta", &[], &[], "", 3);
    assert_eq!(esta.first().map(String::as_str), Some("esta"));
    assert!(esta.iter().any(|w| w == "está"), "{esta:?}");
    engine.set_active_language_mask(LANG_EN);
    assert_eq!(typed_top(&engine, "its").as_deref(), Some("its"));
    assert_eq!(typed_top(&engine, "cant").as_deref(), Some("can't"));
}

#[test]
fn a_word_counts_only_in_the_languages_whose_dictionaries_hold_it() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("però\t40149\npero\t28057\n", LANG_IT);
    engine.merge_dictionary("pero\t2369484\n", LANG_ES);
    engine.set_active_language_mask(LANG_IT);
    assert_eq!(typed_top(&engine, "pero").as_deref(), Some("però"));
    assert_eq!(top1_for(&engine, "però").as_deref(), Some("però"));
    engine.set_active_language_mask(LANG_ES);
    assert_eq!(typed_top(&engine, "pero").as_deref(), Some("pero"));
}

#[test]
fn habits_stay_in_the_language_they_were_written_in() {
    let mut engine = PredictorEngine::new();
    engine.load_history("\tpero\t50\t4\n");
    engine.set_active_language_mask(LANG_ES);
    engine.record_history("", "pero", 5);
    let h = &engine.history;
    assert!(h.bonus(&h.context("", LANG_ES), "pero", 1e-4) > 0.0);
    assert_eq!(h.bonus(&h.context("", LANG_IT), "pero", 1e-4), 0.0);
}

#[test]
fn word_lists_lose_tokenizer_fragments_and_odd_apostrophes() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("don`t\t500\nit’s\t700\n's\t9000\ndon.t\t40\n'perche\t30\n", LANG_EN);
    assert!(engine.lexicon_freqs("don't").is_some());
    assert!(engine.lexicon_freqs("it's").is_some());
    for fragment in ["'s", "s", "don.t", "'perche", "perche"] {
        assert!(engine.lexicon_freqs(fragment).is_none(), "{fragment}");
    }
}

#[test]
fn glide_ignores_frequency_from_inactive_languages() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("messa\t9000\nmesa\t300\n", LANG_IT);
    engine.merge_dictionary("mesa\t900000\n", LANG_ES);
    engine.set_active_language_mask(LANG_IT);
    assert_eq!(top1_for(&engine, "messa").as_deref(), Some("messa"));
}

#[test]
fn glide_decodes_rare_words_buried_deep_in_a_bucket() {
    let mut dict = String::new();
    for i in 0..800 {
        dict.push_str(&format!("t{}a\t{}\n", ["e", "r", "y", "u"][i % 4].repeat(1 + i / 4 % 3), 90_000 - i));
    }
    dict.push_str("tastiera\t40\n");
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary(&dict, LANG_IT);
    assert_eq!(top1_for(&engine, "tastiera").as_deref(), Some("tastiera"));
}

#[test]
fn elisions_keep_their_article_and_french_accents_stay_apart() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("acqua	40000
amico	50000
l'ho	300
della	90000
ce	70000
c'è	50000
", LANG_IT);
    engine.merge_dictionary("ou	300000
où	250000
homme	5000
ho	10
", LANG_FR);
    engine.set_active_language_mask(LANG_IT);
    assert_eq!(typed_top(&engine, "dell'acqua").as_deref(), Some("dell'acqua"));
    assert_eq!(typed_top(&engine, "l'acqua").as_deref(), Some("l'acqua"));
    assert_eq!(typed_top(&engine, "L'amcio").as_deref(), Some("L'amico"));
    assert_eq!(typed_top(&engine, "ce").as_deref(), Some("ce"));
    engine.set_active_language_mask(LANG_FR);
    assert_eq!(typed_top(&engine, "l'homme").as_deref(), Some("l'homme"));
    assert_eq!(typed_top(&engine, "ou").as_deref(), Some("ou"));
}

#[test]
fn a_stray_letter_is_no_slip() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("caso\t50000\nciao\t5000\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    // "s" sits next to "a", "i" next to neither "c" nor "a".
    assert_eq!(typed_top(&engine, "ciaso").as_deref(), Some("ciao"));
    assert_eq!(typed_top(&engine, "cciao").as_deref(), Some("ciao"));
}

#[test]
fn vouched_spellings_outrank_word_list_debris() {
    let mut engine = PredictorEngine::new();
    // Subtitle counts: the tokenizer split "l'ho" and left "lho" behind.
    engine.merge_dictionary("lo\t1507340\nho\t1823350\nlho\t170\ncera\t1793\n", LANG_IT);
    engine.merge_learned_words("l'ho\t296\nlo\t81978\ncera\t922\nc'era\t2700\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    assert_eq!(typed_top(&engine, "lho").as_deref(), Some("l'ho"));
    // Both spellings are vouched for: the typed one stays.
    assert_eq!(typed_top(&engine, "cera").as_deref(), Some("cera"));
}

#[test]
fn only_words_of_a_dictionary_are_in_one() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary("acqua\t40000\n", LANG_IT);
    engine.merge_dictionary("lho\t170\n", LANG_IT);
    engine.merge_learned_words("krustino\t300\n", LANG_IT);
    engine.add_personal_word("Kibo", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    assert!(engine.is_in_dictionary("Acqua") && engine.is_in_dictionary("kibo"));
    assert!(!engine.is_in_dictionary("krustino"), "learned, not added");
    assert!(!engine.is_in_dictionary("lho"), "a list of texts vouches for nothing");
    assert!(!engine.is_in_dictionary("qzx"));
}

#[test]
fn elisions_are_learned_as_the_word_after_the_article() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("l'ho\t300\nacqua\t40000\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    assert_eq!(engine.learnable_form("dell\u{2019}Acqua"), "acqua");
    assert_eq!(engine.learnable_form("l'ho"), "l'ho");
    assert_eq!(engine.learnable_form("po'"), "po'");
    assert_eq!(engine.learnable_form("casa"), "casa");
}

/// The word Space would write for `typed`.
fn written(engine: &PredictorEngine, typed: &str, prev: &str) -> String {
    engine.predict(typed, &[], &[], prev, 3).first().cloned().unwrap_or_default()
}

fn engine_with(words: &str, mask: u8) -> PredictorEngine {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary(words, mask);
    engine.set_active_language_mask(mask);
    engine
}

#[test]
fn regular_italian_forms_no_dictionary_lists_are_kept() {
    let engine = engine_with(
        "provare\t9000\nprovano\t9000\naiutare\t9000\naiutati\t9000\ngiocare\t9000\n\
        giocherai\t9000\nveloce\t9000\nche\t900000\n",
        LANG_IT,
    );
    for word in ["provavi", "aiutarvi", "giocheremo", "velocemente", "provandoci", "Provavi"] {
        assert_eq!(written(&engine, word, ""), word);
    }
    assert_eq!(written(&engine, "provero", ""), "proverò");
    assert_eq!(written(&engine, "Provera", ""), "Proverà");
    assert_eq!(written(&engine, "darebbero", ""), "darebbero");
}

#[test]
fn the_italian_present_is_not_taken_for_an_unaccented_past() {
    let engine = engine_with("penso\t400\npensò\t1500\npensare\t3000\nperò\t9000\npero\t300\n", LANG_IT);
    assert_eq!(written(&engine, "penso", ""), "penso");
    assert_eq!(written(&engine, "pero", ""), "però");
}

#[test]
fn an_apostrophe_typed_for_an_accent_becomes_one() {
    let engine = engine_with("perché\t9000\nè\t90000\ne\t90000\npo'\t9000\ndì\t900\npuò\t9000\n", LANG_IT);
    assert_eq!(written(&engine, "perche'", ""), "perché");
    assert_eq!(written(&engine, "e'", ""), "è");
    assert_eq!(written(&engine, "E'", ""), "È");
    assert_eq!(written(&engine, "PUO'", ""), "PUÒ");
    assert_eq!(written(&engine, "po'", ""), "po'");
    assert_eq!(written(&engine, "di'", ""), "di'");
}

#[test]
fn slips_before_an_italian_apostrophe_are_put_right() {
    let engine = engine_with("acqua\t9000\nanno\t9000\n", LANG_IT);
    assert_eq!(written(&engine, "dwll'acqua", ""), "dell'acqua");
    assert_eq!(written(&engine, "quest'anni", ""), "quest'anno");
}

#[test]
fn languages_written_together_keep_their_own_words_and_apostrophes() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("casa\t9000\nsono\t90000\nacqua\t9000\nsi\t90000\n", LANG_IT);
    engine.merge_dictionary("house\t9000\nmeeting\t9000\ncouldn't\t9000\ndon't\t90000\nsome\t90000\n", LANG_EN);
    engine.set_active_language_mask(LANG_IT | LANG_EN);
    for word in ["casa", "sono", "house", "meeting"] {
        assert_eq!(written(&engine, word, ""), word);
    }
    assert_eq!(written(&engine, "Ken's", ""), "", "no \"ken'si\"");
    assert_eq!(written(&engine, "meetimg", ""), "meeting");
    assert_eq!(written(&engine, "coyldn't", ""), "couldn't");
    assert_eq!(written(&engine, "dob't", ""), "don't", "no \"dov'\" before a \"t\"");
    assert_eq!(written(&engine, "dom't", ""), "don't");
    assert_eq!(written(&engine, "dwll'acqus", ""), "dell'acqua");
    assert_eq!(written(&engine, "L'acqus", ""), "L'acqua");
}

#[test]
fn the_sentence_tells_which_language_a_slip_is_in() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("ho\t9000\nvisto\t9000\nche\t9000\ntanto\t9000\nsale\t800\n", LANG_IT);
    engine.merge_dictionary("i\t9000\nhave\t9000\nseen\t9000\nthat\t9000\nsame\t2000\n", LANG_EN);
    engine.set_active_language_mask(LANG_IT | LANG_EN);
    let (xs, ys) = synth_swipe(&engine, "sale", STYLES[0]);
    let glided = |engine: &PredictorEngine| engine.decode_glide(&xs, &ys, "", 3).first().cloned();

    assert_eq!(written(&engine, "sake", ""), "same");
    engine.follow_sentence("Ho visto che ");
    assert_eq!(written(&engine, "sake", ""), "sale");
    assert_eq!(glided(&engine).as_deref(), Some("sale"));
    assert_eq!(written(&engine, "same", ""), "same", "a guest typed right stays");
    engine.follow_sentence("Ho visto che. I have seen that ");
    assert_eq!(written(&engine, "sake", ""), "same", "the last words count most");

    engine.set_active_language_mask(LANG_IT);
    assert_eq!(engine.lang_weights, [1.0; LANG_COUNT]);
}

#[test]
fn a_language_with_hardly_any_words_says_nothing_of_the_sentence() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("ho\t9000\nvisto\t9000\nche\t9000\nsale\t800\n", LANG_IT);
    engine.merge_dictionary("have\t9000\nseen\t9000\nthat\t9000\nsame\t2000\n", LANG_EN);
    engine.merge_learned_words("servus\t300\n", LANG_FR);
    engine.set_active_language_mask(LANG_IT | LANG_EN | LANG_DE | LANG_FR);
    engine.follow_sentence("Ho visto che ");
    assert_eq!(written(&engine, "sake", ""), "sale");
}

#[test]
fn names_of_contacts_are_suggested_with_their_capital_and_stay_as_typed() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary("rosa\t3700\nrose\t2000\nluglio\t90000\nivana\t9\nMarco\t3400\n", LANG_IT);
    engine.merge_vocabulary("will\t90000\nwell\t90000\n", LANG_EN);
    engine.merge_contact_names("Zhuri\nGuglio\nRosa\nMarco\nMcKay\nWill\n");
    engine.set_active_language_mask(LANG_IT);
    assert_eq!(written(&engine, "zhur", ""), "Zhuri");
    assert_eq!(written(&engine, "zhuru", ""), "Zhuri");
    assert_eq!(written(&engine, "guglio", ""), "Guglio", "no slip for a more common word");
    assert_eq!(written(&engine, "marc", ""), "Marco");
    assert_eq!(written(&engine, "mckay", ""), "McKay");
    assert_eq!(written(&engine, "rosa", ""), "rosa", "a word first");
    assert_eq!(written(&engine, "will", ""), "Will");
    engine.set_active_language_mask(LANG_IT | LANG_EN);
    assert_eq!(written(&engine, "will", ""), "will", "a word where English is written");

    let (xs, ys) = synth_swipe(&engine, "zhuri", STYLES[0]);
    assert_eq!(engine.decode_glide(&xs, &ys, "", 3).first().map(String::as_str), Some("Zhuri"));

    // Learned in lowercase, it is still the contact's.
    engine.merge_learned_words("zhuri\t600\n", LANG_IT);
    assert_eq!(written(&engine, "zhuri", ""), "Zhuri");
}

#[test]
fn german_nouns_are_suggested_with_their_capital() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary("Haus\t90000\nessen\t5000\nEssen\t9000\ngehen\t90000\nBand\t40000\n", LANG_DE);
    engine.merge_vocabulary("band\t40000\n", LANG_EN);
    engine.set_active_language_mask(LANG_DE);
    assert_eq!(written(&engine, "haus", ""), "Haus");
    assert_eq!(written(&engine, "hsus", ""), "Haus");
    assert_eq!(written(&engine, "HAUS", ""), "HAUS");
    assert_eq!(written(&engine, "essen", ""), "essen", "a verb too");
    assert_eq!(written(&engine, "gehen", ""), "gehen");
    assert_eq!(written(&engine, "band", ""), "Band");
    let (xs, ys) = synth_swipe(&engine, "haus", STYLES[0]);
    assert_eq!(engine.decode_glide(&xs, &ys, "", 3).first().map(String::as_str), Some("Haus"));

    engine.merge_learned_words("haus\t600\n", LANG_DE);
    assert_eq!(written(&engine, "haus", ""), "Haus", "learned in lowercase, as every word");
    engine.set_active_language_mask(LANG_DE | LANG_EN);
    assert_eq!(written(&engine, "band", ""), "band", "a word where English is written");
    engine.set_active_language_mask(LANG_EN);
    assert_ne!(written(&engine, "haus", ""), "Haus");
}

#[test]
fn german_initials_are_no_nouns() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary("SMS\t9000\nAS\t500\nAs\t500\n", LANG_DE);
    engine.set_active_language_mask(LANG_DE);
    assert_eq!(written(&engine, "sms", ""), "sms");
    assert_eq!(written(&engine, "as", ""), "As");
}

#[test]
fn german_nouns_the_user_wrote_follow_with_their_capital() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary("Nacht\t9000\nHaus\t9000\n", LANG_DE);
    engine.merge_next_words("*\tNacht 30 Haus 40\n", LANG_DE);
    engine.set_active_language_mask(LANG_DE);
    engine.record_history("eine", "nacht", 1);
    assert_eq!(engine.predict_next("eine", 3, true), ["Nacht", "Haus"]);
    engine.set_blocked_words(["haus"].into_iter());
    assert_eq!(engine.predict_next("eine", 3, true), ["Nacht"]);
}

#[test]
fn a_german_word_made_of_two_is_offered_apart_but_left_as_written() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary("winter\t90000\nnebel\t90000\n", LANG_DE | LANG_EN);
    engine.set_active_language_mask(LANG_EN);
    assert_eq!(written(&engine, "winternebel", ""), "winter nebel");
    engine.set_active_language_mask(LANG_DE);
    let bar = engine.predict("winternebel", &[], &[], "", 3);
    assert_eq!(bar[0], "winternebel");
    assert!(bar.iter().any(|w| w == "winter nebel"), "{bar:?}");
}

#[test]
fn a_vocabulary_is_trusted_as_the_dictionary_it_comes_from() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary("# comment\nqui\t9000\nquindi\t9500\nXiao\t9000\nciao\t9000\n", LANG_IT);
    assert_eq!(written(&engine, "qui", ""), "qui");
    assert!(engine.lexicon_freqs("xiao").is_some_and(|f| f.is_name_in(LANG_IT) && f.vouched & LANG_IT != 0));
}

#[test]
fn english_apostrophes_are_letters_or_possessives() {
    let engine = engine_with("didn't\t90000\nrun\t900\nit's\t90000\nthe\t9000000\n", LANG_EN);
    assert_eq!(written(&engine, "didn'r", ""), "didn't");
    assert_eq!(written(&engine, "ot's", ""), "it's");
    assert_eq!(written(&engine, "Yumi's", "with"), "Yumi's");
}

#[test]
fn two_letter_slips_are_fixed_and_not_completed() {
    let engine = engine_with("il\t900000\nulivi\t9000\n", LANG_IT);
    assert_eq!(written(&engine, "ul", "vede"), "il");
}

#[test]
fn where_the_tap_landed_decides_between_neighbouring_keys() {
    let engine = engine_with("casa\t50000\n", LANG_IT);
    let key = |c: char| engine.inner.key_of(c).unwrap();
    let taps = |last: (f32, f32)| {
        let mut all: Vec<(f32, f32)> = "cas".chars().map(key).collect();
        all.push(last);
        all.into_iter().unzip::<f32, f32, Vec<f32>, Vec<f32>>()
    };
    let cost = |last: (f32, f32)| engine.spatial_cost(Some(last), 's', 'a');
    let ((ax, y), (sx, _)) = (key('a'), key('s'));
    assert!(cost((ax + (sx - ax) * 0.55, y)) < cost((sx, y)) * 0.4);
    let (xs, ys) = taps((ax + (sx - ax) * 0.55, y));
    assert_eq!(engine.predict("cass", &xs, &ys, "", 3)[0], "casa");
}

#[test]
fn a_tap_between_two_keys_leaves_the_likelier_word_a_chance() {
    let engine = engine_with("un\t900000\nin\t9000\n", LANG_IT);
    let key = |c: char| engine.inner.key_of(c).unwrap();
    let ((ix, y), (ux, _), (nx, ny)) = (key('i'), key('u'), key('n'));
    let written = |x: f32| engine.predict("in", &[x, nx], &[y, ny], "", 3).swap_remove(0);
    assert_eq!(written(ix), "in");
    assert_eq!(written(ix + (ux - ix) * 0.49), "un");
}

/// The taps of someone who lands `off` keys to the right of each letter of `word`.
fn taps_off(engine: &PredictorEngine, word: &str, off: f32) -> (Vec<f32>, Vec<f32>) {
    word.chars().map(|c| engine.inner.key_of(c).unwrap()).map(|(x, y)| (x + off * engine.inner.scale_x, y)).unzip()
}

#[test]
fn taps_teach_where_the_keys_are_aimed_at() {
    let mut engine = engine_with("casa\t50000\n", LANG_IT);
    // Two thirds of the way from "a" to "s": nearer to "s", unless the finger always lands to the right.
    let tap = |engine: &PredictorEngine| {
        let ((ax, y), (sx, _)) = (engine.inner.key_of('a').unwrap(), engine.inner.key_of('s').unwrap());
        engine.spatial_cost(Some((ax + (sx - ax) * 0.66, y)), 's', 'a')
    };
    let before = tap(&engine);
    let (xs, ys) = taps_off(&engine, "casa", 0.3);
    for _ in 0..20 {
        engine.learn_taps("casa", "casa", &xs, &ys);
    }
    assert_eq!(tap(&engine), before, "too few taps to tell");
    for _ in 0..200 {
        engine.learn_taps("casa", "casa", &xs, &ys);
    }
    assert!(tap(&engine) < before * 0.5, "{} from {before}", tap(&engine));

    let mut again = engine_with("casa\t50000\n", LANG_IT);
    again.set_tap_habits(&engine.tap_habits());
    assert!((tap(&again) - tap(&engine)).abs() < 0.01);
    again.set_tap_habits("");
    assert_eq!(tap(&again), before);
}

#[test]
fn only_words_surely_meant_teach_where_the_keys_are() {
    let mut engine = engine_with("casa\t50000\nstanza\t40000\n", LANG_IT);
    let (xs, ys) = taps_off(&engine, "xasa", 0.1);
    engine.learn_taps("xasa", "xasa", &xs, &ys);
    engine.learn_taps("xasa", "stanza", &xs, &ys);
    engine.learn_taps("xasa", "casa", &xs[1..], &ys[1..]);
    engine.learn_taps("casa", "casa", &[-1.0; 4], &[-1.0; 4]);
    assert_eq!(engine.tap_habits(), "", "unknown words, others than those tapped, or no taps");
    engine.learn_taps("xasa", "casa", &xs, &ys);
    assert!(engine.tap_habits().contains("c:1:") && !engine.tap_habits().contains("x:"), "the key meant learns");

    let far: Vec<f32> = xs.iter().map(|x| x + 0.4).collect();
    let learned = engine.tap_habits();
    engine.learn_taps("casa", "casa", &far, &ys);
    assert_eq!(engine.tap_habits(), learned, "no finger lands four keys away");
}

#[test]
fn broken_tap_habits_are_left_out() {
    let mut engine = engine_with("casa\t50000\n", LANG_IT);
    engine.set_tap_habits("a:NaN:0:0,?:3:1:1,,b:5,c:9999:99:-0.1");
    assert_eq!(engine.tap_habits(), "c:400:1.2000:-0.1000");
}

#[test]
fn a_tap_is_likelier_off_to_the_side_than_onto_another_row() {
    let engine = engine_with("casa\t50000\n", LANG_IT);
    let key = |c: char| engine.inner.key_of(c).unwrap();
    let on = |typed: char, meant: char| engine.spatial_cost(Some(key(typed)), typed, meant);
    assert!(on('s', 'a') < on('s', 'w'));
}

#[test]
fn a_capital_mid_sentence_protects_an_unknown_name() {
    let engine = engine_with("roman\t30\nthe\t9000000\n", LANG_EN);
    assert_eq!(written(&engine, "Romsn", ""), "Roman");
    assert_eq!(written(&engine, "Romsn", "with"), "Romsn");
}

#[test]
fn unlearning_a_word_takes_back_its_boost_everywhere() {
    let mut engine = engine_with("casa\t900\ncosa\t400\nche\t90000\n", LANG_IT);
    let glide_freq = |e: &PredictorEngine| {
        e.inner.glide_buckets[&('c', 'a')].iter().map(|w| (e.inner.words.spelling(w.word).to_string(), w.freq)).collect::<Vec<_>>()
    };
    let before = glide_freq(&engine);
    engine.insert_word("cosa", 700);
    assert_eq!(glide_freq(&engine)[0].0, "cosa");
    engine.unlearn_word("Cosa", 700);
    assert_eq!(engine.lexicon_freqs("cosa").map(|f| f.max_in(LANG_IT)), Some(400));
    assert_eq!(glide_freq(&engine), before);
    // More than it has, or a word nobody knows: nothing to take.
    engine.unlearn_word("cosa", 5000);
    engine.unlearn_word("cos", 10);
    engine.unlearn_word("xyzzy", 10);
    assert_eq!(engine.lexicon_freqs("cosa").map(|f| f.max_in(LANG_IT)), Some(0));
}

#[test]
fn only_words_autocorrect_would_replace_are_misspelled() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary(include_str!("../../../app/src/main/assets/common_it.tsv"), LANG_IT);
    engine.merge_vocabulary(include_str!("../../../app/src/main/assets/common_en.tsv"), LANG_EN);
    engine.set_active_language_mask(LANG_IT);
    let best = |word: &str| engine.misspelled(word, "", 5).into_iter().next();

    assert_eq!(best("qundo").as_deref(), Some("quando"));
    assert_eq!(best("Qundo").as_deref(), Some("Quando"));
    assert_eq!(best("perche").as_deref(), Some("perché"));
    for right in ["quando", "Perché", "dell'acqua", "l’ho", "zxqwk", "ciaooooo", "people", "onesta", "vengo", "stasera"] {
        assert_eq!(best(right), None, "{right}");
    }
    assert!(!engine.misspelled("qundo", "", 5).iter().any(|w| w == "qundo"), "the word itself is no correction");
    engine.set_active_language_mask(LANG_EN);
    assert_eq!(engine.misspelled("tomorow", "", 5), ["tomorrow", "tomorrow's"], "only English corrections");
}

#[test]
fn a_language_without_a_dictionary_is_not_checked() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("cane\t900000\nhaus\t800000\n", LANG_IT);
    engine.insert_word_with_lang("haus", 250, LANG_DE);
    engine.set_active_language_mask(LANG_DE);
    assert!(engine.misspelled("maus", "", 5).is_empty());
    engine.set_active_language_mask(LANG_IT);
    assert_eq!(engine.misspelled("caje", "", 5), ["cane"]);
}

#[test]
fn a_word_the_user_writes_is_right_until_removed() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("quando\t900000\n", LANG_IT);
    assert_eq!(engine.misspelled("quanfo", "", 5), ["quando"]);
    engine.insert_word("quanfo", 250);
    assert!(engine.misspelled("quanfo", "", 5).is_empty());
    engine.set_blocked_words(["quanfo"].into_iter());
    assert_eq!(engine.misspelled("quanfo", "", 5), ["quando"]);
}

#[test]
fn rare_words_are_left_alone_and_never_suggested() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary(include_str!("../../../app/src/main/assets/common_it.tsv"), LANG_IT);
    let best = |word: &str| engine.predict(word, &[], &[], "", 3).into_iter().next();
    for rare in ["abbaiavano", "Abbaiavano", "mah"] {
        assert!(engine.lexicon_freqs(&rare.to_lowercase()).is_none(), "{rare} is in the trie");
        assert_eq!(best(rare).as_deref(), Some(rare));
        assert!(engine.misspelled(rare, "", 3).is_empty(), "{rare}");
    }
    assert_eq!(best("perche").as_deref(), Some("perché"), "written without its accent, not a rare word");
    // "Ozia" is only a name there.
    assert!(engine.is_rare_word("Ozia", LANG_IT) && !engine.is_rare_word("ozia", LANG_IT));
    assert!(!engine.is_rare_word("mah", LANG_EN));
}

#[test]
fn a_rare_word_gives_way_to_a_far_likelier_one() {
    let mut engine = PredictorEngine::new();
    let common: String = (0..60_000).map(|i| format!("{}\t1000\n", letters_of(i))).collect();
    engine.merge_vocabulary(&format!("con\t9000000\n{common}cpn\t3\nabbaiavano\t3\n"), LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    assert!(engine.is_rare_word("cpn", LANG_IT));
    assert_eq!(written(&engine, "cpn", ""), "con");
    assert_eq!(written(&engine, "abbaiavano", ""), "abbaiavano");
}

/// A word of its own for each number, far from the ones the tests type.
fn letters_of(mut n: usize) -> String {
    let mut word = String::from("zzzz");
    for _ in 0..4 {
        word.push((b'a' + (n % 26) as u8) as char);
        n /= 26;
    }
    word
}

#[test]
fn short_words_in_capitals_are_acronyms() {
    let engine = engine_with("no\t900000\nnon\t9000000\nho\t900000\n", LANG_IT);
    assert_eq!(written(&engine, "HP", ""), "HP");
    assert_eq!(written(&engine, "NONN", ""), "NONN");
    assert_eq!(written(&engine, "nin", ""), "non");
}

#[test]
fn an_apostrophe_typed_inside_a_word_is_meant() {
    let engine = engine_with("dove\t900000\ndov'è\t9000\n", LANG_IT);
    assert_eq!(written(&engine, "dov'e", ""), "dov'è");
    assert_eq!(written(&engine, "dove", ""), "dove");
}

#[test]
fn the_word_after_an_elision_may_make_another_with_it() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary(include_str!("../../../app/src/main/assets/common_it.tsv"), LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    for typed in ["l'etto", "d'ante", "l'oro", "L'una", "l'ente"] {
        assert_eq!(written(&engine, typed, ""), typed);
    }
    assert_eq!(written(&engine, "so'no", ""), "sono", "nothing is shortened to so'");
}

/// Types `meant` with every tap of `slips` just past the border of the key next to it.
fn typed_past_borders(engine: &PredictorEngine, meant: &str, slips: &[(usize, char)]) -> String {
    let key = |c: char| engine.inner.key_of(c).unwrap();
    let mut typed: Vec<char> = meant.chars().collect();
    let (mut xs, mut ys): (Vec<f32>, Vec<f32>) = typed.iter().map(|&c| key(c)).unzip();
    for &(at, hit) in slips {
        let ((mx, my), (hx, hy)) = (key(typed[at]), key(hit));
        (xs[at], ys[at]) = (mx + (hx - mx) * 0.6, my + (hy - my) * 0.6);
        typed[at] = hit;
    }
    engine.predict(&typed.iter().collect::<String>(), &xs, &ys, "", 3).first().cloned().unwrap_or_default()
}

#[test]
fn many_taps_just_past_a_border_still_spell_the_word() {
    let engine = engine_with("treno\t50000\ndomani\t90000\nsera\t60000\n", LANG_IT);
    assert_eq!(typed_past_borders(&engine, "treno", &[(0, 'y'), (2, 'r'), (4, 'i')]), "treno");
    assert_eq!(typed_past_borders(&engine, "sera", &[(0, 'd'), (1, 'w')]), "sera");
    assert_eq!(typed_past_borders(&engine, "domani", &[(0, 's'), (1, 'i'), (3, 's'), (4, 'b')]), "domani");
    // Without taps nothing tells how near they were.
    assert_eq!(written(&engine, "yrrni", ""), "yrrni");

    // The app never writes over a single letter, but the bar offers the one meant.
    let engine = engine_with("e\t580000\nera\t60000\nre\t500\n", LANG_IT);
    assert_eq!(typed_past_borders(&engine, "e", &[(0, 'r')]), "e");
}

#[test]
fn a_word_typed_on_a_border_is_as_likely_the_one_across_it() {
    let engine = engine_with("in\t3000000\non\t1500\n", LANG_IT);
    assert_eq!(typed_past_borders(&engine, "in", &[(0, 'o')]), "in");
    assert_eq!(written(&engine, "on", ""), "on");
    assert_eq!(typed_past_borders(&engine, "on", &[]), "on", "a tap in the middle of its key is meant");
}

#[test]
fn a_typo_is_one_word_rather_than_two_that_hardly_exist() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary(include_str!("../../../app/src/main/assets/common_it.tsv"), LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    for (typed, meant) in [("altenative", "alternative"), ("bennvenuto", "benvenuto"), ("bisxotto", "biscotto"), ("nonci", "non ci"), ("cicredo", "ci credo"), ("vabene", "va bene")] {
        assert_eq!(written(&engine, typed, ""), meant);
    }
}

#[test]
fn an_elision_begun_goes_on_with_the_listed_one() {
    let engine = engine_with("altri\t43000\naltra\t3000\nun'altra\t8000\n", LANG_IT);
    assert_eq!(written(&engine, "un'altr", ""), "un'altra");
}

#[test]
fn the_word_before_tells_which_accent_is_missing() {
    let engine = engine_with("e\t900000\nè\t400000\nda\t300000\ndà\t9000\npo\t5000\npo'\t60000\nte\t90000\ntè\t900\narrivo\t9000\narrivò\t900\n", LANG_IT);
    for (prev, typed, meant) in [("non", "e", "è"), ("mi", "da", "dà"), ("un", "te", "tè"), ("un", "po", "po'"), ("un", "Te", "Tè")] {
        assert_eq!(written(&engine, typed, prev), meant);
    }
    for (prev, typed) in [("", "e"), ("pane", "e"), ("lontano", "da"), ("per", "te"), ("il", "po"), ("marco", "arrivo")] {
        assert_eq!(written(&engine, typed, prev), typed);
    }
    let english = engine_with("e\t900\nda\t900\n", LANG_EN);
    assert_eq!(written(&english, "da", "mi"), "da");
}

#[test]
fn an_accent_typed_on_purpose_stays() {
    let engine = engine_with(
        "la\t450000\nlà\t3200\nsi\t210000\nsì\t4400\nqui\t90000\nsta\t90000\ncaffè\t9000\nsenno\t900\ntiro\t900\n\
        tirare\t900\n",
        LANG_IT,
    );
    for word in ["là", "sì", "Sì", "tirò", "sennò"] {
        assert_eq!(written(&engine, word, ""), word);
    }
    for (typed, meant) in [("quì", "qui"), ("stà", "sta"), ("caffé", "caffè"), ("sè", "sé")] {
        assert_eq!(written(&engine, typed, ""), meant);
    }
}

#[test]
fn everyday_words_win_over_rare_ones_on_the_same_letters() {
    let mut engine = engine_with(
        "papa\t10000\nfaro\t1100\nmassi\t550\nsveglio\t900\nsvegliare\t900\narrivo\t900\narrivare\t900\nse\t90000\n",
        LANG_IT,
    );
    engine.merge_dictionary("papà\t700\nfarò\t3900\nmassì\t900\nsvegliò\t900\narrivò\t900\nsé\t8000\n", LANG_IT);
    for (prev, typed, meant) in [
        ("", "papa", "papà"), ("il", "papa", "papa"), ("con", "papa", "papà"), ("con", "Papa", "Papa"), ("lo", "faro", "farò"), ("un", "faro", "faro"),
        ("ma", "massi", "massì"), ("", "Massi", "Massì"), ("dei", "massi", "massi"),
        ("si", "sveglio", "svegliò"), ("mi", "sveglio", "sveglio"), ("si", "arrivo", "arrivo"),
        ("con", "se", "sé"), ("anche", "se", "se"),
    ] {
        assert_eq!(written(&engine, typed, prev), meant, "{prev} {typed}");
    }
}

/// Swipes of "massì" and "mai" differ by a stop at most: what comes before tells them apart.
#[test]
fn massi_and_mai_are_told_apart_by_where_they_come() {
    let mut engine = PredictorEngine::new();
    for list in [
        include_str!("../../../app/src/main/assets/common_it.tsv"),
        include_str!("../../../app/src/main/assets/kibo_it.tsv"),
    ] {
        engine.merge_vocabulary(list, LANG_IT);
    }
    engine.merge_pairs(include_str!("../../../app/src/main/assets/pairs_it.tsv"), LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    // The finger slows down on every letter, as when one means to be read.
    let bar = |word: &str, prev: &str| {
        let keys: Vec<Point> = word
            .chars()
            .filter_map(|c| engine.inner.key_coords[PredictorEngine::letter_index(&engine.inner.key_coords, c)?])
            .collect();
        let (mut xs, mut ys) = (Vec::new(), Vec::new());
        for stroke in keys.windows(2) {
            for i in 0..24 {
                let t = (1.0 - (std::f32::consts::PI * i as f32 / 24.0).cos()) / 2.0;
                xs.push(stroke[0].0 + (stroke[1].0 - stroke[0].0) * t);
                ys.push(stroke[0].1 + (stroke[1].1 - stroke[0].1) * t);
            }
        }
        engine.decode_glide(&xs, &ys, prev, 3)
    };
    for prev in ["", "ma", "dai"] {
        assert_eq!(bar("massi", prev)[0], "massì", "after {prev:?}");
    }
    for prev in ["", "ho", "non", "è"] {
        assert_eq!(bar("mai", prev)[0], "mai", "after {prev:?}");
    }
}

#[test]
fn italian_words_made_from_listed_ones_stay_whole() {
    let engine = engine_with(
        "fratello\t9000\nne\t28000\ntesoro\t9000\ntesori\t900\nno\t90000\ngiornata\t9000\nvieni\t9000\nmi\t90000\n\
        usa\t9000\nusare\t9000\nlo\t90000\nreplicato\t900\nreplicare\t900\nre\t9000\nfuoco\t9000\nfuochi\t900\n\
        gonna\t900\nmini\t900\naccorgersi\t900\naccorge\t900\nrete\t900\nfatte\t9000\nper\t90000\nfavore\t9000\n",
        LANG_IT,
    );
    for word in [
        "fratellone", "tesorino", "vienimi", "usalo", "replicatore", "fuochino", "minigonna", "accorgerete", "fattene",
    ] {
        assert_eq!(written(&engine, word, ""), word);
    }
    assert_eq!(written(&engine, "perfavore", ""), "per favore");
}

#[test]
fn everyday_slips_are_known_by_heart_until_the_user_writes_them() {
    let mut engine = engine_with("pro\t9000\nquale\t90000\nalto\t9000\n", LANG_IT);
    assert_eq!(written(&engine, "pò", ""), "po'");
    assert_eq!(written(&engine, "Qual\u{2019}è", ""), "Qual è");
    assert_eq!(written(&engine, "alot", ""), "alto", "an English slip");
    engine.insert_word("qual'è", 250);
    assert_eq!(written(&engine, "qual'è", ""), "qual'è");
    // Large dictionaries list some of them.
    let listed = engine_with("quale\t90000\nqual'è\t20\n", LANG_IT);
    assert_eq!(written(&listed, "qual'è", ""), "qual è");
}

#[test]
fn the_english_pronoun_takes_its_capital() {
    let engine = engine_with("I'm\t60000\nin\t900000\n", LANG_EN);
    assert_eq!(written(&engine, "i'm", "and"), "I'm");
}

#[test]
fn a_name_typed_with_its_capital_is_no_accented_verb() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary("Sara\t900\nMarco\t900\n", LANG_IT);
    engine.merge_vocabulary("sarà\t12000\nmarcò\t20\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    assert_eq!(written(&engine, "Sara", "con"), "Sara");
    assert_eq!(written(&engine, "sara", "non"), "sarà");
    assert_eq!(written(&engine, "Marco", ""), "Marco");
}

#[test]
fn words_that_go_together_are_split_apart() {
    let mut engine = engine_with("non\t900000\nho\t200000\nnonno\t150000\n", LANG_IT);
    assert_eq!(written(&engine, "nonho", ""), "nonno");
    engine.merge_pairs("non\tho 60\n", LANG_EN);
    assert_eq!(written(&engine, "nonho", ""), "nonno", "a pair of a language not in use");
    engine.merge_pairs("non\tho 60\n", LANG_IT);
    assert_eq!(written(&engine, "nonho", ""), "non ho");
}

#[test]
fn pairs_reach_past_an_apostrophe() {
    let (mut engine, xs, ys) = ambiguous_tutto_tutti();
    let runner_up = engine.decode_glide(&xs, &ys, "", 3)[1].clone();
    engine.merge_pairs(&format!("acqua\t{runner_up} 60\nl'\t{runner_up} 60\n"), LANG_IT);
    for prev in ["acqua", "dell'acqua", "l'"] {
        assert_eq!(engine.decode_glide(&xs, &ys, prev, 3).first(), Some(&runner_up), "{prev}");
    }
}

#[test]
fn the_word_on_the_same_keys_is_always_in_the_bar() {
    let mut engine = PredictorEngine::new();
    engine.merge_dictionary("sette\t9000000\nsete\t400\nserre\t900000\nsere\t900000\nstette\t900000\n", LANG_IT);
    engine.set_active_language_mask(LANG_IT);
    let (xs, ys) = synth_swipe(&engine, "sette", STYLES[0]);
    let read = engine.decode_glide(&xs, &ys, "", 3);
    assert_eq!(read[0], "sette");
    assert!(read.contains(&"sete".to_string()), "{read:?}");
}

#[test]
fn letters_in_each_others_place_are_put_right() {
    let mut engine = PredictorEngine::new();
    engine.merge_vocabulary(include_str!("../../../app/src/main/assets/common_it.tsv"), LANG_IT);
    for (typed, meant) in [("qunado", "quando"), ("setimana", "settimana"), ("biblitoeca", "biblioteca"), ("perhcé", "perché"), ("grazei", "grazie")] {
        assert_eq!(engine.predict(typed, &[], &[], "", 3).first().map(String::as_str), Some(meant), "{typed}");
    }
    // The letters after "ciao" lead to no word, but they were typed.
    assert_eq!(engine.predict("ciaooooo", &[], &[], "", 3).first().map(String::as_str), Some("ciaooooo"));
}

/// Prints what would be underlined in real texts: `KIBO_SPELL_IT` and `KIBO_SPELL_EN` name them.
#[test]
#[ignore]
fn spelling_of_texts() {
    let mut engine = PredictorEngine::new();
    for (asset, bit) in [("common_it.tsv", LANG_IT), ("common_en.tsv", LANG_EN)] {
        let dir = std::env::var("KIBO_ASSETS").unwrap_or_else(|_| "../app/src/main/assets".into());
        let started = Instant::now();
        engine.merge_vocabulary(&std::fs::read_to_string(format!("{dir}/{asset}")).unwrap(), bit);
        engine.merge_vocabulary(&std::fs::read_to_string(format!("../app/src/main/assets/{}", asset.replace("common", "kibo"))).unwrap(), bit);
        println!("{asset}: {:?}, {} nodes", started.elapsed(), engine.inner.nodes.len());
    }
    for (name, mask) in [("KIBO_SPELL_IT", LANG_IT), ("KIBO_SPELL_EN", LANG_EN)] {
        let Ok(path) = std::env::var(name) else { continue };
        engine.set_active_language_mask(mask);
        let text = std::fs::read_to_string(path).unwrap();
        let started = Instant::now();
        let (mut checked, mut flagged, mut prev) = (0, Vec::new(), String::new());
        for word in text.split(|c: char| !c.is_alphabetic() && normalize_apostrophe(c) != '\'') {
            let word = word.trim_matches(|c| normalize_apostrophe(c) == '\'');
            if word.chars().count() >= 3 && !word.chars().skip(1).any(char::is_uppercase) {
                checked += 1;
                if let Some(better) = engine.misspelled(word, &prev, 5).first() {
                    flagged.push(format!("{word}>{better}"));
                }
            }
            prev = word.to_lowercase();
        }
        println!("{name}: {} of {checked} words, {:?}", flagged.len(), started.elapsed());
        flagged.sort();
        flagged.dedup();
        println!("{}", flagged.join("  "));
    }
}
