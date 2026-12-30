//! Offline autocorrect benchmark: a simulated user types real sentences with imprecise taps.
//!
//! `KIBO_DICT_IT` / `KIBO_DICT_EN` point at the dictionaries imported on device, `KIBO_TEXT_IT` /
//! `KIBO_TEXT_EN` at text with one sentence per line (Tatoeba exports work well). Run with:
//! `cargo test --release --lib typing_eval -- --ignored --nocapture`
//! `KIBO_PAIRS_IT` / `KIBO_PAIRS_EN` add word pairs, as made by `tools/build_pairs.py` from other sentences.
//! `KIBO_ASSETS` is the folder to read `kibo_*.tsv` from, instead of the app's assets.
//! `KIBO_EVAL_TOGETHER=1` types each text with both languages in use, as when they are written together.
//! `KIBO_EVAL_INACTIVE=1` loads both but types in one, as with languages that are not in use.
//! `KIBO_EVAL_MIX=1` also drops a few words of the other language into every third sentence or so
//! ("ho un meeting domani") and counts them apart.
//! `KIBO_EVAL_BIAS=0.15` has the typist miss every key by about as much of a key, each its own way, and
//! `KIBO_EVAL_HABITS=1` has the engine learn it as they type.
//!
//! Each tap lands around its key with Gaussian noise, now and then a letter is left out, doubled
//! or swapped, and accents are never typed. A word then ends with Space, which writes the first
//! suggestion. Words typed right but changed ("broken") cost the user most: they go unnoticed.

use super::glide_eval::{read_dict, Rng};
use super::*;

#[derive(Clone, Copy)]
struct Typist {
    name: &'static str,
    /// Tap spread in key units.
    sigma: (f32, f32),
    /// Chance per letter of each slip of the fingers: left out, doubled, swapped with the next.
    slip: f32,
}

/// How far from the center of each key a typist lands on average, in key units.
type Habit = [Point; KEY_SLOTS];

/// A shift down and to the right for all the keys, as of a right thumb, and a smaller one of each.
fn habit_of(bias: f32) -> Habit {
    let mut rng = Rng(0xF1A9E5);
    std::array::from_fn(|_| (bias * (1.0 + 0.6 * rng.gauss()), bias * (0.7 + 0.6 * rng.gauss())))
}

const TYPISTS: [Typist; 2] = [
    Typist { name: "careful", sigma: (0.24, 0.17), slip: 0.002 },
    Typist { name: "hasty", sigma: (0.34, 0.24), slip: 0.006 },
];

#[derive(Default)]
struct Tally {
    words: usize,
    /// Typed exactly as meant, and changed into something else.
    right: usize,
    broken: usize,
    /// Words no dictionary lists, typed right and changed.
    unlisted: usize,
    unlisted_broken: usize,
    /// Typed wrong: put right, left alone, changed into another wrong word, meant word in the bar.
    wrong: usize,
    fixed: usize,
    kept: usize,
    in_bar: usize,
    /// Unfinished words, two letters short, and those whose ending the bar offers.
    prefixes: usize,
    completed: usize,
    broken_examples: Vec<String>,
    missed_examples: Vec<String>,
}

impl Tally {
    fn add(&mut self, other: Tally) {
        self.words += other.words;
        self.right += other.right;
        self.broken += other.broken;
        self.unlisted += other.unlisted;
        self.unlisted_broken += other.unlisted_broken;
        self.wrong += other.wrong;
        self.fixed += other.fixed;
        self.kept += other.kept;
        self.in_bar += other.in_bar;
        self.prefixes += other.prefixes;
        self.completed += other.completed;
        self.broken_examples.extend(other.broken_examples);
        self.missed_examples.extend(other.missed_examples);
    }
}

struct Typed {
    text: String,
    xs: Vec<f32>,
    ys: Vec<f32>,
}

fn type_word(s: &PredictorState, word: &str, typist: Typist, habit: &Habit, rng: &mut Rng) -> Typed {
    let mut letters: Vec<char> = word.chars().collect();
    let mut i = 0;
    while i < letters.len() {
        let r = rng.uniform();
        if letters[i].is_alphabetic() && letters.len() > 2 {
            if r < typist.slip {
                letters.remove(i);
                continue;
            } else if r < 2.0 * typist.slip {
                letters.insert(i, letters[i]);
                i += 1;
            } else if r < 3.0 * typist.slip && i + 1 < letters.len() {
                letters.swap(i, i + 1);
                i += 1;
            }
        }
        i += 1;
    }
    let mut out = Typed { text: String::new(), xs: Vec::new(), ys: Vec::new() };
    for ch in letters {
        let key = PredictorEngine::letter_index(&s.key_coords, ch);
        let Some((k, (kx, ky))) = key.and_then(|k| Some((k, s.key_coords[k]?))) else {
            out.text.push(ch);
            out.xs.push(-1.0);
            out.ys.push(-1.0);
            continue;
        };
        let x = kx + (habit[k].0 + rng.gauss() * typist.sigma.0) * s.scale_x;
        let y = ky + (habit[k].1 + rng.gauss() * typist.sigma.1) * s.scale_y;
        let hit = (0..26)
            .filter_map(|k| s.key_coords[k].map(|(cx, cy)| (k, ((cx - x) / s.scale_x).powi(2) + ((cy - y) / s.scale_y).powi(2))))
            .min_by(|a, b| a.1.total_cmp(&b.1))
            .map_or(ch, |(k, _)| (b'a' + k as u8) as char);
        out.text.push(if ch.is_uppercase() { hit.to_ascii_uppercase() } else { hit });
        out.xs.push(x.clamp(0.0, 1.0));
        out.ys.push(y.clamp(0.0, 1.0));
    }
    out
}

/// The words of `sentence`, now and then with one or two of `other` put in, marked as guests.
fn with_guests<'a>(sentence: &'a str, other: Option<&'a str>, rng: &mut Rng) -> Vec<(&'a str, bool)> {
    let mut words: Vec<_> = sentence.split_whitespace().map(|w| (w, false)).collect();
    if let Some(other) = other.filter(|_| words.len() >= 4 && rng.uniform() < 0.35) {
        let plain: Vec<&str> = other.split_whitespace().skip(1).filter(|w| w.chars().all(char::is_lowercase)).collect();
        let first = (rng.uniform() * plain.len() as f32) as usize;
        let count = 1 + (rng.uniform() < 0.4) as usize;
        let at = 1 + (rng.uniform() * (words.len() - 2) as f32) as usize;
        let guests = plain.into_iter().skip(first).take(count).map(|w| (w, true));
        words.splice(at..at, guests);
    }
    words
}

/// What was typed as it was meant to be, and as a guest of the other language.
fn run(engine: &PredictorEngine, sentences: &[&str], others: &[&str], typist: Typist, seed: u64) -> [Tally; 2] {
    let mut rng = Rng(seed);
    let mut guest_rng = Rng(seed ^ 0xD1CE);
    let mut tallies = [Tally::default(), Tally::default()];
    let mut engine = engine.clone();
    let habit = habit_of(std::env::var("KIBO_EVAL_BIAS").ok().and_then(|b| b.parse().ok()).unwrap_or(0.0));
    let learns = std::env::var("KIBO_EVAL_HABITS").is_ok();
    let mut text = String::new();
    for (i, sentence) in sentences.iter().enumerate() {
        let mut prev = String::new();
        for (token, guest) in with_guests(sentence, others.get(i).copied(), &mut guest_rng) {
            let t = &mut tallies[guest as usize];
            // The app reads the 64 characters before the cursor.
            let recent = text.char_indices().rev().nth(63).map_or(0, |(i, _)| i);
            engine.follow_sentence(&text[recent..]);
            text.push_str(token);
            text.push(' ');
            let token: String = token.chars().map(normalize_apostrophe).collect();
            let word = token.trim_matches(|c: char| !c.is_alphabetic() && c != '\'').trim_start_matches('\'');
            let ends_sentence = token.ends_with(['.', '!', '?']);
            if word.chars().count() < 2 || !word.chars().all(|c| c.is_alphabetic() || c == '\'') {
                prev = if ends_sentence { String::new() } else { word.to_lowercase() };
                continue;
            }
            let typed = type_word(&engine.inner, word, typist, &habit, &mut rng);
            let bar = engine.predict(&typed.text, &typed.xs, &typed.ys, &prev, 3);
            // What the app writes: a word ending in an apostrophe is never touched.
            let top = bar.first().filter(|top| !typed.text.ends_with('\'') && top.to_lowercase() != typed.text.to_lowercase());
            let written = top.map_or(typed.text.clone(), Clone::clone).to_lowercase();
            let meant = word.to_lowercase();
            if learns {
                // What was written, right or not: the app knows no better.
                engine.learn_taps(&typed.text, &written, &typed.xs, &typed.ys);
            }
            let letters = typed.text.chars().count();
            if letters >= 5 && typed.text.to_lowercase() == meant {
                let prefix: String = typed.text.chars().take(letters - 2).collect();
                let bar = engine.predict(&prefix, &typed.xs[..letters - 2], &typed.ys[..letters - 2], &prev, 3);
                t.prefixes += 1;
                t.completed += bar.iter().any(|w| w.to_lowercase() == meant) as usize;
            }
            t.words += 1;
            // Accents left out on purpose spell the word right only if it has none.
            if typed.text.to_lowercase() == meant {
                t.right += 1;
                let listed = engine.lexicon_freqs(&meant).is_some()
                    || meant.rsplit_once('\'').is_some_and(|(_, tail)| engine.lexicon_freqs(tail).is_some());
                t.unlisted += !listed as usize;
                if written != meant {
                    t.broken += 1;
                    t.unlisted_broken += !listed as usize;
                    t.broken_examples.push(format!("{prev} {word}->{written}"));
                }
            } else {
                t.wrong += 1;
                t.in_bar += bar.iter().any(|w| w.to_lowercase() == meant) as usize;
                if written == meant {
                    t.fixed += 1;
                } else {
                    t.kept += top.is_none() as usize;
                    t.missed_examples.push(format!("{prev} {}->{written} ({word})", typed.text));
                }
            }
            prev = if ends_sentence { String::new() } else { meant };
        }
    }
    tallies
}

#[test]
#[ignore]
fn typing_eval() {
    let per_run: usize = std::env::var("KIBO_EVAL_SENTENCES").ok().and_then(|n| n.parse().ok()).unwrap_or(3000);
    // Tune on the first half of the text, confirm on the other.
    let skip: usize = std::env::var("KIBO_EVAL_SKIP").ok().and_then(|n| n.parse().ok()).unwrap_or(0);
    let examples: usize = std::env::var("KIBO_EVAL_EXAMPLES").ok().and_then(|n| n.parse().ok()).unwrap_or(0);
    let together = std::env::var("KIBO_EVAL_TOGETHER").is_ok();
    let inactive = std::env::var("KIBO_EVAL_INACTIVE").is_ok();
    let languages = [("IT", LANG_IT), ("EN", LANG_EN), ("ES", LANG_ES), ("DE", LANG_DE), ("FR", LANG_FR)];
    for (lang, mask) in languages {
        let Ok(path) = std::env::var(format!("KIBO_TEXT_{lang}")) else {
            println!("KIBO_TEXT_{lang} not set, skipping");
            continue;
        };
        let text = std::fs::read_to_string(path).expect("readable sentences");
        let sentences: Vec<&str> = text.lines().skip(skip).take(per_run).collect();
        let other_lang = if lang == "IT" { "EN" } else { "IT" };
        let other_text = std::env::var("KIBO_EVAL_MIX")
            .map(|_| {
                let path = std::env::var(format!("KIBO_TEXT_{other_lang}")).expect("both texts");
                std::fs::read_to_string(path).expect("readable sentences")
            })
            .unwrap_or_default();
        let others: Vec<&str> = other_text.lines().skip(skip + per_run).take(per_run).collect();
        let mut engine = PredictorEngine::new();
        let in_use = languages.into_iter().filter(|&(_, m)| together || inactive || m == mask);
        let mut active = 0;
        for (lang, bit) in in_use {
            let Some(dict) = read_dict(&format!("KIBO_DICT_{lang}")) else { continue };
            match &dict.aosp {
                Some(bytes) => {
                    engine.merge_aosp_dictionary(bytes, bit).expect("readable AOSP dictionary");
                }
                // As the app does with the words it comes with.
                None if dict.text.starts_with("# Words of the AOSP dictionary") => engine.merge_vocabulary(&dict.text, bit),
                None => engine.merge_dictionary(&dict.text, bit),
            }
            let assets = std::env::var("KIBO_ASSETS")
                .unwrap_or_else(|_| format!("{}/../app/src/main/assets", env!("CARGO_MANIFEST_DIR")));
            let bundled = format!("{assets}/kibo_{}.tsv", lang.to_lowercase());
            // Only the languages the app comes with have them.
            if let Ok(words) = std::fs::read_to_string(bundled) {
                engine.merge_vocabulary(&words, bit);
            }
            if let Ok(path) = std::env::var(format!("KIBO_PAIRS_{lang}")) {
                engine.merge_pairs(&std::fs::read_to_string(path).expect("readable word pairs"), bit);
            }
            active |= if together { bit } else { mask };
        }
        engine.set_active_language_mask(active);
        let threads = std::thread::available_parallelism().map_or(4, |n| n.get());
        for typist in TYPISTS {
            let mut tallies = [Tally::default(), Tally::default()];
            std::thread::scope(|scope| {
                let engine = &engine;
                let size = sentences.len().div_ceil(threads).max(1);
                let workers: Vec<_> = sentences
                    .chunks(size)
                    .enumerate()
                    .map(|(i, chunk)| {
                        let others = others.get(i * size..).unwrap_or_default();
                        scope.spawn(move || run(engine, chunk, others, typist, 0x5EED + i as u64))
                    })
                    .collect();
                for worker in workers {
                    for (sum, part) in tallies.iter_mut().zip(worker.join().expect("eval thread")) {
                        sum.add(part);
                    }
                }
            });
            for (t, whose) in tallies.iter().zip(["", "+"]).filter(|(t, _)| t.words > 0) {
                let pct = |a: usize, b: usize| 100.0 * a as f64 / b.max(1) as f64;
                println!(
                    "{lang}{whose:<1} {:<8} words {:>6}  typed wrong {:>5.2}%  fixed {:>5.1}%  in bar {:>5.1}%  kept {:>5.1}%  | broken {:>5.2}% (unlisted {:>4.1}% of {})  | completed {:>4.1}%  | wrong after {:>5.2}%",
                    typist.name,
                    t.words,
                    pct(t.wrong, t.words),
                    pct(t.fixed, t.wrong),
                    pct(t.in_bar, t.wrong),
                    pct(t.kept, t.wrong),
                    pct(t.broken, t.right),
                    pct(t.unlisted_broken, t.unlisted),
                    t.unlisted,
                    pct(t.completed, t.prefixes),
                    pct(t.wrong - t.fixed + t.broken, t.words),
                );
                let show = |name: &str, list: &[String]| {
                    if let Some(step) = list.len().checked_div(examples) {
                        let step = step.max(1);
                        println!("  {name}: {}", list.iter().step_by(step).take(examples).cloned().collect::<Vec<_>>().join(" | "));
                    }
                };
                show("broken", &t.broken_examples);
                show("missed", &t.missed_examples);
            }
        }
    }
}

/// Prints how single words are read: `KIBO_EXPLAIN="prev word,word"`, in `KIBO_EXPLAIN_LANG`.
#[test]
#[ignore]
fn typing_explain() {
    let lang = std::env::var("KIBO_EXPLAIN_LANG").unwrap_or_else(|_| "IT".into());
    let (Some(dict), Ok(words)) = (read_dict(&format!("KIBO_DICT_{lang}")), std::env::var("KIBO_EXPLAIN")) else {
        return;
    };
    let mask = if lang == "IT" { LANG_IT } else { LANG_EN };
    let mut engine = PredictorEngine::new();
    match &dict.aosp {
        Some(bytes) => {
            engine.merge_aosp_dictionary(bytes, mask).expect("readable AOSP dictionary");
        }
        None => engine.merge_dictionary(&dict.text, mask),
    }
    engine.set_active_language_mask(mask);
    for pair in words.split(',') {
        let (prev, word) = pair.rsplit_once(' ').unwrap_or(("", pair));
        println!("--- {pair}\n{}", engine.explain(word, prev));
    }
}
