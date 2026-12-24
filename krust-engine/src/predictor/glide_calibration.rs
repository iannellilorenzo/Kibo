//! Fits the glide decoder to one user's recorded swipes: where their finger lands relative to the
//! keys, then the likelihood weights, one at a time, kept only while more swipes decode right.
//! Swipes held out of the fit decide whether the result beats the defaults at all.
//!
//! Runs on a clone of the engine, which shares the dictionaries and writes nothing, so typing
//! goes on meanwhile. Swipes drawn on another key geometry (landscape, a different layout) are
//! skipped: the fit is for the keyboard as it is now.

use super::*;

pub(super) struct RecordedSwipe {
    pub(super) word: String,
    pub(super) prev: String,
    pub(super) xs: Vec<f32>,
    pub(super) ys: Vec<f32>,
    pub(super) key_chars: String,
    pub(super) key_xs: Vec<f32>,
    pub(super) key_ys: Vec<f32>,
}

/// One line of `GlideSampleRecorder`: `word prev xs ys key_chars key_xs key_ys`, tab-separated,
/// then the keyboard's aspect ratio since 0.29.2, which decoding has no use for.
pub(super) fn parse_recorded(line: &str) -> Option<RecordedSwipe> {
    let cols: Vec<&str> = line.trim_end_matches(['\r', '\n']).split('\t').collect();
    let ([word, prev, xs, ys, key_chars, key_xs, key_ys] | [word, prev, xs, ys, key_chars, key_xs, key_ys, _]) = cols[..] else {
        return None;
    };
    let floats = |s: &str| s.split(',').map(|v| v.trim().parse::<f32>().ok()).collect::<Option<Vec<f32>>>();
    let swipe = RecordedSwipe {
        word: word.to_string(),
        prev: prev.to_string(),
        xs: floats(xs)?,
        ys: floats(ys)?,
        key_chars: key_chars.to_string(),
        key_xs: floats(key_xs)?,
        key_ys: floats(key_ys)?,
    };
    (!swipe.word.is_empty() && swipe.xs.len() == swipe.ys.len() && swipe.xs.len() >= 2).then_some(swipe)
}

pub struct Calibration {
    /// The best of the defaults, the tuning in use and the new fit on the held-out swipes, for
    /// [`PredictorEngine::set_glide_calibration`]: "" for the defaults.
    pub spec: String,
    /// Whether [`Self::spec`] differs from the tuning in use.
    pub changed: bool,
    /// Share of the held-out swipes decoded right at the first guess: with the defaults, with the
    /// tuning in use, and with [`Self::spec`].
    pub before: f32,
    pub current: f32,
    pub after: f32,
    pub swipes: usize,
}

/// Fewer swipes fit noise: a held-out quarter of 10 cannot tell a real gain from luck.
pub const MIN_CALIBRATION_SWIPES: usize = 40;
/// The most recent ones only: habits drift, and each candidate decodes all of them.
const MAX_CALIBRATION_SWIPES: usize = 400;
/// In key units: past about half a key, the finger would be on a neighbouring key.
const MAX_AIM_OFFSET: f32 = 0.6;
/// A word in second or third place is nearer than a miss, which keeps the search from stalling
/// on weights that move no first guess yet.
const RUNNER_UP_CREDIT: f32 = 0.3;

type Knob = fn(&mut GlideParams) -> &mut f32;
const KNOBS: [(&str, Knob); 10] = [
    ("hit", |p| &mut p.hit_w),
    ("path", |p| &mut p.path_w),
    ("dir", |p| &mut p.dir_w),
    ("start", |p| &mut p.start_w),
    ("end", |p| &mut p.end_w),
    ("pause", |p| &mut p.pause_w),
    ("stop", |p| &mut p.stop_w),
    ("lm", |p| &mut p.lm_w),
    ("bigram", |p| &mut p.bigram_w),
    ("near", |p| &mut p.near_radius),
];

/// Until 0.45.0 tunings listed every weight, the ones they had not moved too: this was the default
/// for word pairs, and is read as the one there is now.
const OLD_BIGRAM_DEFAULT: &str = "0.850";

/// `hit=1.5,path=5,…,dx=0.1,dy=0.2`, with only the weights that were moved: the others follow the
/// defaults as these change.
pub(super) fn format_spec(params: &GlideParams, offset: (f32, f32)) -> String {
    let (mut p, mut defaults) = (*params, GlideParams::default());
    let mut parts: Vec<String> = KNOBS
        .iter()
        .filter_map(|(name, knob)| {
            let weight = *knob(&mut p);
            (weight != *knob(&mut defaults)).then(|| format!("{name}={weight:.3}"))
        })
        .collect();
    parts.push(format!("dx={:.3}", offset.0));
    parts.push(format!("dy={:.3}", offset.1));
    parts.join(",")
}

pub(super) fn parse_spec(spec: &str) -> (GlideParams, (f32, f32)) {
    let mut params = GlideParams::default();
    let mut offset = (0.0, 0.0);
    for (key, value) in spec.split(',').filter_map(|kv| kv.split_once('=')) {
        if (key, value) == ("bigram", OLD_BIGRAM_DEFAULT) {
            continue;
        }
        let Ok(value) = value.trim().parse::<f32>() else { continue };
        if !value.is_finite() {
            continue;
        }
        match key.trim() {
            "dx" => offset.0 = value.clamp(-MAX_AIM_OFFSET, MAX_AIM_OFFSET),
            "dy" => offset.1 = value.clamp(-MAX_AIM_OFFSET, MAX_AIM_OFFSET),
            name => {
                if let Some((_, knob)) = KNOBS.iter().find(|(n, _)| *n == name) {
                    *knob(&mut params) = value.max(0.01);
                }
            }
        }
    }
    (params, offset)
}

impl PredictorEngine {
    /// Applies a fit from [`Self::calibrate_glide`]; "" restores the defaults.
    pub fn set_glide_calibration(&mut self, spec: &str) {
        let (params, offset) = parse_spec(spec);
        // While a calibration holds a clone, any write copies the whole state: skip no-op ones.
        if self.inner.glide_params == params && self.inner.glide_offset == offset {
            return;
        }
        let s = Arc::make_mut(&mut self.inner);
        s.glide_params = params;
        s.glide_offset = offset;
    }

    /// None when fewer than [`MIN_CALIBRATION_SWIPES`] swipes were drawn on the current keys.
    pub fn calibrate_glide(&self, samples_tsv: &str) -> Option<Calibration> {
        let all: Vec<RecordedSwipe> = samples_tsv
            .lines()
            .filter_map(parse_recorded)
            .filter(|s| self.drawn_on_current_keys(s))
            .collect();
        let recent = &all[all.len().saturating_sub(MAX_CALIBRATION_SWIPES)..];
        if recent.len() < MIN_CALIBRATION_SWIPES {
            return None;
        }
        let held_out: Vec<&RecordedSwipe> = recent.iter().skip(3).step_by(4).collect();
        let fit: Vec<&RecordedSwipe> = recent.iter().enumerate().filter(|(i, _)| i % 4 != 3).map(|(_, s)| s).collect();

        let defaults = (GlideParams::default(), (0.0, 0.0));
        let in_use = (self.inner.glide_params, self.inner.glide_offset);
        let default_score = self.fit_score(&fit, &defaults.0, defaults.1).1;
        let in_use_score = self.fit_score(&fit, &in_use.0, in_use.1).1;
        // A retune starts from the tuning in use, so it refines it instead of starting over.
        let (mut best, mut best_score) =
            if in_use_score > default_score { (in_use, in_use_score) } else { (defaults, default_score) };
        let mut try_candidate = |params: GlideParams, offset: (f32, f32), best: &mut (GlideParams, (f32, f32))| {
            let score = self.fit_score(&fit, &params, offset).1;
            if score > best_score + 1e-3 {
                best_score = score;
                *best = (params, offset);
            }
        };

        // Smoothing pulls a fast swipe's ends toward the next letter, so the median can fall short.
        let aim = self.aim_offset(&fit);
        let base = best.0;
        for share in [1.0, 0.5, 1.5] {
            try_candidate(base, (aim.0 * share, aim.1 * share), &mut best);
        }
        for factors in [[0.6, 1.6], [0.8, 1.25]] {
            for (_, knob) in KNOBS {
                for f in factors {
                    let mut params = best.0;
                    *knob(&mut params) *= f;
                    try_candidate(params, best.1, &mut best);
                }
            }
        }
        for step in [0.1, 0.05] {
            for _ in 0..3 {
                let start = best.1;
                for (dx, dy) in [(step, 0.0), (-step, 0.0), (0.0, step), (0.0, -step)] {
                    try_candidate(best.0, (start.0 + dx, start.1 + dy), &mut best);
                }
                if best.1 == start {
                    break;
                }
            }
        }

        // Held-out swipes pick the winner; ties keep what is in use, then the defaults, so a
        // retune changes nothing unless the change shows on swipes it never saw.
        let hits = |c: &(GlideParams, (f32, f32))| self.fit_score(&held_out, &c.0, c.1).0;
        let (default_hits, in_use_hits, fit_hits) = (hits(&defaults), hits(&in_use), hits(&best));
        let winner = if in_use_hits >= default_hits && in_use_hits >= fit_hits {
            in_use
        } else if default_hits >= fit_hits {
            defaults
        } else {
            best
        };
        let share = |hits: usize| hits as f32 / held_out.len() as f32;
        Some(Calibration {
            spec: if winner == defaults { String::new() } else { format_spec(&winner.0, winner.1) },
            changed: winner != in_use,
            before: share(default_hits),
            current: share(in_use_hits),
            after: share(default_hits.max(in_use_hits).max(fit_hits)),
            swipes: recent.len(),
        })
    }

    /// For a recorded line: whether the first guess is its word, and that guess ("" for none).
    /// None for a swipe drawn on other keys, which the current geometry cannot replay.
    pub fn read_recorded(&self, line: &str) -> Option<(bool, String)> {
        let swipe = parse_recorded(line).filter(|s| self.drawn_on_current_keys(s))?;
        let guess = self.decode_glide(&swipe.xs, &swipe.ys, &swipe.prev, 1).into_iter().next().unwrap_or_default();
        Some((skeleton(&guess).eq(skeleton(&swipe.word)), guess))
    }

    /// First guesses that were right, and the search's score (runner-ups earn partial credit).
    fn fit_score(&self, swipes: &[&RecordedSwipe], params: &GlideParams, offset: (f32, f32)) -> (usize, f32) {
        let mut hits = 0;
        let mut score = 0.0;
        for s in swipes {
            let decoded = self.decode_glide_with(&s.xs, &s.ys, &s.prev, 3, params, offset);
            match decoded.iter().position(|w| skeleton(w).eq(skeleton(&s.word))) {
                Some(0) => {
                    hits += 1;
                    score += 1.0;
                }
                Some(_) => score += RUNNER_UP_CREDIT,
                None => {}
            }
        }
        (hits, score)
    }

    /// The median gap, in key units, between where swipes start and end and the keys of the
    /// first and last letter: where the finger is aimed, before any corner is cut.
    fn aim_offset(&self, swipes: &[&RecordedSwipe]) -> (f32, f32) {
        let s = &self.inner;
        let key_of = |c: Option<char>| {
            let c = c?;
            s.key_coords[Self::letter_index(&s.key_coords, c)?]
        };
        let mut dxs = Vec::new();
        let mut dys = Vec::new();
        for sw in swipes {
            let ends = [
                (key_of(sw.word.chars().next()), sw.xs[0], sw.ys[0]),
                (key_of(sw.word.chars().last()), sw.xs[sw.xs.len() - 1], sw.ys[sw.ys.len() - 1]),
            ];
            for (key, x, y) in ends {
                if let Some((kx, ky)) = key {
                    dxs.push((x - kx) / s.scale_x);
                    dys.push((y - ky) / s.scale_y);
                }
            }
        }
        let median = |v: &mut Vec<f32>| {
            if v.is_empty() {
                return 0.0;
            }
            v.sort_unstable_by(f32::total_cmp);
            v[v.len() / 2].clamp(-MAX_AIM_OFFSET, MAX_AIM_OFFSET)
        };
        (median(&mut dxs), median(&mut dys))
    }

    fn drawn_on_current_keys(&self, swipe: &RecordedSwipe) -> bool {
        let s = &self.inner;
        let mut letters = 0;
        let mut same = 0;
        for ((c, &x), &y) in swipe.key_chars.chars().zip(&swipe.key_xs).zip(&swipe.key_ys) {
            if !c.is_ascii_lowercase() {
                continue;
            }
            letters += 1;
            let current = Self::letter_index(&s.key_coords, c).and_then(|i| s.key_coords[i]);
            if current.is_some_and(|(kx, ky)| (kx - x).abs() < 0.02 && (ky - y).abs() < 0.02) {
                same += 1;
            }
        }
        letters >= 20 && same * 10 >= letters * 9
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn calibration_specs_round_trip_and_ignore_junk() {
        let mut params = GlideParams::default();
        params.hit_w = 2.4;
        params.stop_w = 3.2;
        let (read, offset) = parse_spec(&format_spec(&params, (0.2, -0.1)));
        assert!((read.hit_w - 2.4).abs() < 1e-3 && (read.stop_w - 3.2).abs() < 1e-3, "{read:?}");
        assert!((offset.0 - 0.2).abs() < 1e-3 && (offset.1 + 0.1).abs() < 1e-3, "{offset:?}");

        assert_eq!(format_spec(&params, (0.2, -0.1)), "hit=2.400,stop=3.200,dx=0.200,dy=-0.100");
        assert_eq!(parse_spec("bigram=0.850").0, GlideParams::default());
        assert_eq!(parse_spec("bigram=0.680").0.bigram_w, 0.68);

        let (read, offset) = parse_spec("hit=NaN,dx=9,bogus=1,path=");
        assert_eq!(read.hit_w, GlideParams::default().hit_w);
        assert_eq!(read.path_w, GlideParams::default().path_w);
        assert_eq!(offset, (0.6, 0.0));
    }

    #[test]
    fn calibration_needs_enough_swipes_on_the_current_keys() {
        assert!(PredictorEngine::new().calibrate_glide("").is_none());
    }

    #[test]
    fn recorded_lines_parse_with_and_without_the_aspect_column() {
        let old = "ciao\t\t0.1,0.2\t0.5,0.5\tab\t0.1,0.2\t0.5,0.5";
        assert!(parse_recorded(old).is_some());
        assert!(parse_recorded(&format!("{old}\t0.6250")).is_some());
        assert!(parse_recorded(&format!("{old}\t0.6250\textra")).is_none());
    }
}
