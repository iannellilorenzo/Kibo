//! Where the keys are: which one types a letter, how far apart they lie, and the path a word draws.

use super::*;

/// Letters that may have a key of their own after a-z (Spanish ñ, German umlauts, ...). A word's
/// letter only uses that slot when the layout has the key; otherwise it falls back to its base
/// letter's key (ñ -> n), as accented letters always do. Each needs an a-z base letter, since glide
/// buckets are keyed by base letters.
pub(super) const EXTRA_KEYS: [char; 5] = ['ñ', 'ä', 'ö', 'ü', 'ç'];
pub(super) const KEY_SLOTS: usize = 26 + EXTRA_KEYS.len();
/// Longer words (after collapsing double letters) are left out of glide decoding.
const GLIDE_MAX_KEYS: usize = 30;
/// Key spacing taken for a layout with too few keys to measure it.
const DEFAULT_SCALES: (f32, f32) = (0.105, 0.215);
/// Keys whose centers are no farther apart than this, in heights of the keyboard, share a row.
const SAME_ROW: f32 = 0.035;

pub(super) type Point = (f32, f32);
/// The center of each tracked key, in 0..1 of the keyboard; None when the layout lacks it.
pub(super) type KeyCoords = [Option<Point>; KEY_SLOTS];

/// A word's key sequence stored inline: the decode loop checks it for tens of thousands of
/// candidates per gesture, and a separate heap allocation per word made each check a cache miss.
#[derive(Clone, Copy, Debug, Default)]
pub(super) struct GlideKeys {
    len: u8,
    buf: [u8; GLIDE_MAX_KEYS],
}

impl std::ops::Deref for GlideKeys {
    type Target = [u8];

    fn deref(&self) -> &[u8] {
        &self.buf[..self.len as usize]
    }
}

#[inline]
pub(super) fn dist_sq(a: Point, b: Point) -> f32 {
    let (dx, dy) = (a.0 - b.0, a.1 - b.1);
    dx * dx + dy * dy
}

fn median(mut values: Vec<f32>) -> Option<f32> {
    values.sort_unstable_by(f32::total_cmp);
    values.get(values.len() / 2).copied()
}

/// The slot of a key labeled `ch` (lowercase), if it is one the engine tracks.
#[inline]
pub(super) fn key_slot(ch: char) -> Option<usize> {
    if ch.is_ascii_lowercase() {
        return Some((ch as u8 - b'a') as usize);
    }
    EXTRA_KEYS.iter().position(|&e| e == ch).map(|i| 26 + i)
}

/// The label [`key_slot`] finds `slot` by.
pub(super) fn slot_char(slot: usize) -> char {
    slot.checked_sub(26).map_or((b'a' + slot as u8) as char, |extra| EXTRA_KEYS[extra])
}

/// Glide buckets are keyed by base letters, so a ñ key opens the same bucket as n.
#[inline]
pub(super) fn slot_bucket_char(slot: u8) -> char {
    base_char(slot_char(slot as usize))
}

impl PredictorState {
    /// Until the keyboard says where its keys are.
    pub(super) fn install_default_qwerty_geometry(&mut self) {
        for (chars, y, x_offset) in [("qwertyuiop", 0.16, 0.05), ("asdfghjkl", 0.50, 0.10), ("zxcvbnm", 0.84, 0.20)] {
            for (i, ch) in chars.chars().enumerate() {
                if let Some(slot) = key_slot(ch) {
                    self.key_coords[slot] = Some((x_offset + i as f32 * 0.10, y));
                }
            }
        }
        self.recompute_scales();
    }

    /// Measures the unit of every distance: how far a key is from the next one, and a row from another.
    fn recompute_scales(&mut self) {
        let mut keys: Vec<Point> = self.key_coords.iter().flatten().copied().collect();
        if keys.len() < 4 {
            (self.scale_x, self.scale_y) = DEFAULT_SCALES;
            return;
        }
        keys.sort_by(|a, b| a.1.total_cmp(&b.1));
        // Each row's average height, and how many keys it averages.
        let mut rows: Vec<(f32, f32)> = Vec::with_capacity(4);
        for &(_, y) in &keys {
            match rows.last_mut() {
                Some((row_y, count)) if (y - *row_y).abs() <= SAME_ROW => {
                    *row_y = (*row_y * *count + y) / (*count + 1.0);
                    *count += 1.0;
                }
                _ => rows.push((y, 1.0)),
            }
        }
        let row_gaps = rows.windows(2).map(|w| w[1].0 - w[0].0).filter(|&gap| gap > 0.02).collect();
        if let Some(gap) = median(row_gaps) {
            self.scale_y = (gap * 1.02).clamp(0.08, 0.50);
        }

        let mut key_gaps: Vec<f32> = Vec::with_capacity(24);
        for &(row_y, _) in &rows {
            let mut xs: Vec<f32> = keys.iter().filter(|(_, y)| (y - row_y).abs() <= SAME_ROW).map(|&(x, _)| x).collect();
            xs.sort_unstable_by(f32::total_cmp);
            key_gaps.extend(xs.windows(2).map(|w| w[1] - w[0]).filter(|&gap| gap > 0.015));
        }
        if let Some(gap) = median(key_gaps) {
            self.scale_x = (gap * 1.05).clamp(0.04, 0.25);
        }
    }

    /// The center of the key `ch` is typed on.
    #[inline]
    pub(super) fn key_of(&self, ch: char) -> Option<Point> {
        self.key_coords[PredictorEngine::letter_index(&self.key_coords, ch)?]
    }

    /// `point` in key units: in the 0..1 coordinates a row is far taller than a key is wide, which
    /// would price "j" for "i" (diagonal neighbours) like a key three columns away.
    #[inline]
    pub(super) fn in_keys(&self, (x, y): Point) -> Point {
        (x / self.scale_x, y / self.scale_y)
    }
}

/// The keys a swipe of `word` goes through and how long the way is, in key units.
pub(super) fn swipe_of(word: &str, key_coords: &KeyCoords, scale_x: f32, scale_y: f32) -> (GlideKeys, f32) {
    let (inv_sx, inv_sy) = (1.0 / scale_x, 1.0 / scale_y);
    let mut keys = GlideKeys::default();
    let mut len = 0.0;
    let mut last: Option<Point> = None;
    for ch in word.chars() {
        let Some(slot) = PredictorEngine::letter_index(key_coords, ch) else { continue };
        let Some(pos) = key_coords[slot] else { continue };
        if keys.last() == Some(&(slot as u8)) {
            continue;
        }
        if keys.len() == GLIDE_MAX_KEYS {
            return (GlideKeys::default(), 0.0);
        }
        if let Some(last) = last {
            let (dx, dy) = ((last.0 - pos.0) * inv_sx, (last.1 - pos.1) * inv_sy);
            len += (dx * dx + dy * dy).sqrt();
        }
        keys.buf[keys.len as usize] = slot as u8;
        keys.len += 1;
        last = Some(pos);
    }
    (keys, len)
}

impl PredictorEngine {
    /// The key a word's letter is typed on: its own key when the layout has one, else its base letter's.
    #[inline]
    pub(super) fn letter_index(key_coords: &KeyCoords, ch: char) -> Option<usize> {
        let lower = ch.to_lowercase().next().unwrap_or(ch);
        match key_slot(lower) {
            Some(slot) if slot < 26 || key_coords[slot].is_some() => Some(slot),
            _ => key_slot(base_char(lower)),
        }
    }

    pub fn update_key_geometry(&mut self, chars: &str, xs: &[f32], ys: &[f32]) {
        if chars.is_empty() || xs.is_empty() || ys.is_empty() {
            return;
        }
        let mut coords: KeyCoords = [None; KEY_SLOTS];
        for ((ch, &x), &y) in chars.chars().zip(xs).zip(ys) {
            let lower = ch.to_lowercase().next().unwrap_or(ch);
            // An untracked accented key (say "é") only stands in for its base letter if that is missing.
            let slot = key_slot(lower).or_else(|| key_slot(base_char(lower)).filter(|&base| coords[base].is_none()));
            if let Some(slot) = slot {
                coords[slot] = Some((x, y));
            }
        }
        self.set_key_coords(coords);
    }

    pub(super) fn set_key_coords(&mut self, coords: KeyCoords) {
        let same = |a: Option<Point>, b: Option<Point>| match (a, b) {
            (Some(a), Some(b)) => (a.0 - b.0).abs() < 1e-5 && (a.1 - b.1).abs() < 1e-5,
            _ => a.is_none() && b.is_none(),
        };
        if self.inner.key_coords.iter().zip(coords).all(|(&a, b)| same(a, b)) {
            return;
        }
        let s = Arc::make_mut(&mut self.inner);
        s.key_coords = coords;
        s.recompute_scales();
        for entry in s.glide_buckets.values_mut().flatten() {
            (entry.keys, entry.ideal_len) = swipe_of(s.words.spelling(entry.word), &s.key_coords, s.scale_x, s.scale_y);
        }
    }
}
