//! Where the user's finger lands on each key: averages of the taps of words written as they were
//! meant, and nothing of the words themselves. Autocorrect measures slips from there instead of from
//! the middle of the keys.

use super::*;

/// Fewer taps than these say more of the last few words than of the hand.
const MIN_TAPS: f32 = 300.0;
/// Taps a key counts at most, so that a new way to hold the phone takes over in a few days.
const MEMORY: f32 = 400.0;
/// How many taps of its own a key needs to weigh as much as the shift all the keys share, and how many
/// all of them need to weigh as much as no shift.
const KEY_PRIOR: f32 = 25.0;
const SHARED_PRIOR: f32 = 100.0;
/// A tap farther than this from the key meant, in key units, is a slip of the mind rather than of the finger.
const MAX_STRAY: f32 = 1.2;
/// Past this, in key units, a habit would take over the key beside.
const MAX_AIM: f32 = 0.4;

/// The average gap between the taps of a key and its center, in key units.
#[derive(Clone, Copy, Debug, Default)]
struct KeyTaps {
    count: f32,
    mean: Point,
}

#[derive(Clone, Debug, Default)]
pub(super) struct TapHabits {
    keys: [KeyTaps; KEY_SLOTS],
    /// Where each key is aimed at, from its center: worked out as taps are learned, read at every key press.
    aims: [Point; KEY_SLOTS],
}

impl TapHabits {
    #[inline]
    pub(super) fn aim(&self, key: usize) -> Point {
        self.aims[key]
    }

    fn add(&mut self, key: usize, stray: Point) {
        let taps = &mut self.keys[key];
        taps.count = (taps.count + 1.0).min(MEMORY);
        taps.mean.0 += (stray.0 - taps.mean.0) / taps.count;
        taps.mean.1 += (stray.1 - taps.mean.1) / taps.count;
    }

    fn work_out_aims(&mut self) {
        let count: f32 = self.keys.iter().map(|k| k.count).sum();
        if count < MIN_TAPS {
            self.aims = Default::default();
            return;
        }
        let average = |of: fn(&Point) -> f32| {
            self.keys.iter().map(|k| k.count * of(&k.mean)).sum::<f32>() / (count + SHARED_PRIOR)
        };
        let shared = (average(|p| p.0), average(|p| p.1));
        for (aim, key) in self.aims.iter_mut().zip(&self.keys) {
            let blend = |own: f32, shared: f32| {
                ((key.count * own + KEY_PRIOR * shared) / (key.count + KEY_PRIOR)).clamp(-MAX_AIM, MAX_AIM)
            };
            *aim = (blend(key.mean.0, shared.0), blend(key.mean.1, shared.1));
        }
    }

    /// `letter:count:x:y` for each key with taps, separated by commas.
    fn to_spec(&self) -> String {
        let keys = self.keys.iter().enumerate().filter(|(_, taps)| taps.count > 0.0);
        keys.map(|(slot, taps)| format!("{}:{}:{:.4}:{:.4}", slot_char(slot), taps.count, taps.mean.0, taps.mean.1))
            .collect::<Vec<_>>()
            .join(",")
    }

    /// Leaves out what it can not read.
    fn from_spec(spec: &str) -> Self {
        let mut habits = Self::default();
        for key in spec.split(',') {
            let mut parts = key.split(':');
            let slot = parts.next().and_then(|letter| key_slot(letter.chars().next()?));
            let mut number = || parts.next()?.parse::<f32>().ok().filter(|n| n.is_finite());
            if let (Some(slot), Some(count), Some(x), Some(y)) = (slot, number(), number(), number()) {
                let mean = (x.clamp(-MAX_STRAY, MAX_STRAY), y.clamp(-MAX_STRAY, MAX_STRAY));
                habits.keys[slot] = KeyTaps { count: count.clamp(0.0, MEMORY), mean };
            }
        }
        habits.work_out_aims();
        habits
    }
}

impl PredictorEngine {
    /// Learns from the taps that wrote `typed` where the keys of `meant`, the same word or what it was
    /// corrected to, are aimed at. Words no dictionary knows may be slips, and teach nothing.
    pub fn learn_taps(&mut self, typed: &str, meant: &str, xs: &[f32], ys: &[f32]) {
        let letters = meant.chars().count();
        if letters != typed.chars().count() || letters != xs.len() || letters != ys.len() {
            return;
        }
        if self.lexicon_freqs(&self.learnable_form(meant)).is_none() {
            return;
        }
        let s = &self.inner;
        for (letter, (&x, &y)) in meant.chars().zip(xs.iter().zip(ys)) {
            // Negative where no tap wrote the letter.
            if x < 0.0 {
                continue;
            }
            let Some(key) = Self::letter_index(&s.key_coords, letter) else { continue };
            let Some(center) = s.key_coords[key].map(|center| s.in_keys(center)) else { continue };
            let tap = s.in_keys((x, y));
            if dist_sq(tap, center) <= MAX_STRAY * MAX_STRAY {
                self.tap_habits.add(key, (tap.0 - center.0, tap.1 - center.1));
            }
        }
        self.tap_habits.work_out_aims();
    }

    /// What [`Self::learn_taps`] learned, for [`Self::set_tap_habits`]; "" for nothing.
    pub fn tap_habits(&self) -> String {
        self.tap_habits.to_spec()
    }

    pub fn set_tap_habits(&mut self, spec: &str) {
        self.tap_habits = TapHabits::from_spec(spec);
    }
}
