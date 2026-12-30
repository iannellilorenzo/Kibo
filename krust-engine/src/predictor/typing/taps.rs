//! What the taps say about the letters meant: how far each landed from the keys around it.

use super::*;

/// A tap read as a neighbouring key costs how much farther (squared, in key units) it landed from
/// that key than from the one it hit. A tap on the border between two keys is then free to read
/// either way, one in the middle of a key is not. Measured with `typing_eval`, like the constants
/// around it.
const NEIGHBOUR_TAP_W: f32 = 0.9;
/// A finger strays less from the row it aims at than along it: a key is taller than it is wide.
const ROW_W: f32 = 1.5;
/// Farthest a key can be, in key units, from the tap and still read as the one meant: the ring
/// of neighbours around a key, diagonals included.
const NEIGHBOUR_KEY_DIST: f32 = 1.6;
/// How much nearer (squared, in key units) a tap must be to the key it hit than to any other to leave
/// no doubt about it. With less, a word typed exactly is less protected from corrections.
const CLEAR_TAP_GAP: f32 = 0.4;

/// Where each letter of a word was tapped, in 0..1 of the keyboard: negative for one that no tap on
/// its key wrote, and empty when nothing is known.
#[derive(Clone, Copy, Default)]
pub(super) struct Taps<'a> {
    pub(super) xs: &'a [f32],
    pub(super) ys: &'a [f32],
}

impl<'a> Taps<'a> {
    pub(super) fn at(&self, letter: usize) -> Option<Point> {
        let (&x, &y) = (self.xs.get(letter)?, self.ys.get(letter)?);
        (x >= 0.0).then_some((x, y))
    }

    /// Those of the letters from `letter` on.
    pub(super) fn from(&self, letter: usize) -> Taps<'a> {
        Taps { xs: self.xs.get(letter..).unwrap_or(&[]), ys: self.ys.get(letter..).unwrap_or(&[]) }
    }
}

impl PredictorEngine {
    /// What it costs to take the letter typed, with its tap if known, for `target`.
    pub(in crate::predictor) fn spatial_cost(&self, tap: Option<Point>, typed: char, target: char) -> f32 {
        if base_char(typed) == base_char(target) {
            return 0.0;
        }
        let s = &self.inner;
        if let Some(tap) = tap.map(|tap| s.in_keys(tap)) {
            let Some(meant) = self.aimed_at(target) else { return 1.85 };
            let hit = self.aimed_at(typed);
            let dist = dist_sq(tap, meant).sqrt();
            if dist > NEIGHBOUR_KEY_DIST {
                return 1.35 + dist * 0.4;
            }
            let strayed = |key: Point| (tap.0 - key.0).powi(2) + ROW_W * (tap.1 - key.1).powi(2);
            return NEIGHBOUR_TAP_W * (strayed(meant) - hit.map_or(0.0, strayed)).max(0.0);
        }
        let center = |letter: char| s.key_of(letter).map(|key| s.in_keys(key));
        let (Some(meant), Some(hit)) = (center(target), center(typed)) else { return 1.85 };
        let dist = dist_sq(hit, meant).sqrt();
        if dist > NEIGHBOUR_KEY_DIST { 1.40 + dist * 0.4 } else { dist * 0.55 }
    }

    /// Where the user's finger lands for `letter`, in key units.
    fn aimed_at(&self, letter: char) -> Option<Point> {
        let s = &self.inner;
        let key = Self::letter_index(&s.key_coords, letter)?;
        let center = s.in_keys(s.key_coords[key]?);
        let aim = self.tap_habits.aim(key);
        Some((center.0 + aim.0, center.1 + aim.1))
    }

    /// How little the taps tell which keys were meant: 0 when each is clearly on its own, 1 when one is on
    /// the border with another.
    pub(super) fn tap_doubt(&self, letters: &[char], taps: Taps) -> f32 {
        let s = &self.inner;
        let mut smallest_gap = CLEAR_TAP_GAP;
        for (i, &letter) in letters.iter().enumerate() {
            let Some(tap) = taps.at(i).map(|tap| s.in_keys(tap)) else { continue };
            let Some(hit) = Self::letter_index(&s.key_coords, letter) else { continue };
            let dist_to = |key: usize| {
                let center = s.in_keys(s.key_coords[key]?);
                let aim = self.tap_habits.aim(key);
                Some(dist_sq((center.0 + aim.0, center.1 + aim.1), tap))
            };
            let Some(own) = dist_to(hit) else { continue };
            let nearest_other =
                (0..KEY_SLOTS).filter(|&key| key != hit).filter_map(dist_to).fold(f32::INFINITY, f32::min);
            smallest_gap = smallest_gap.min(nearest_other - own);
        }
        1.0 - smallest_gap.max(0.0) / CLEAR_TAP_GAP
    }
}
