//! The keyboard's touch state machine: layouts, Shift, hit testing and the packed command each
//! pointer event answers with. Plain Rust, so it is tested without a JVM; `bridge::keyboard`
//! hands it the touches.

use std::sync::{Mutex, OnceLock};

const LAYOUT_LETTERS: i32 = 0;
const LAYOUT_SYMBOLS: i32 = 1;
const LAYOUT_SYMBOLS_ALT: i32 = 2;
const LAYOUT_NUMPAD: i32 = 3;

const SHIFT_OFF: i32 = 0;
const SHIFT_ONCE: i32 = 1;
const SHIFT_CAPS: i32 = 2;

const KEY_SHIFT: i32 = -1;
const KEY_BACKSPACE: i32 = -2;
const KEY_TO_SYMBOLS: i32 = -3;
const KEY_TO_LETTERS: i32 = -4;
const KEY_TO_SYMBOLS_ALT: i32 = -5;
const KEY_ENTER: i32 = -6;

const ACTION_NONE: u64 = 0;
const ACTION_COMMIT_CHAR: u64 = 1;
const ACTION_BACKSPACE: u64 = 2;
const ACTION_ENTER: u64 = 3;
const ACTION_MOVE_CURSOR: u64 = 4;
const ACTION_DELETE_WORD: u64 = 5;

const FLAG_REFRESH_UI: u64 = 1 << 40;
const FLAG_CANCEL_LONG_PRESS: u64 = 1 << 41;
const FLAG_FLUSH_CHAR: u64 = 1 << 42;
const FLAG_REFRESH_SHIFT: u64 = 1 << 43;

const GESTURE_NONE: i32 = 0;
const GESTURE_TRACKPAD: i32 = 1;
const GESTURE_BACKSPACE_SWIPE: i32 = 2;

const DOUBLE_TAP_SHIFT_WINDOW_MS: i64 = 350;

#[derive(Clone, Copy)]
struct KeyHitbox {
    id: i32,
    code: i32,
    x0: f32,
    y0: f32,
    x1: f32,
    y1: f32,
}

pub(crate) struct KeyboardState {
    pub(crate) layout_mode: i32,
    pub(crate) shift_state: i32,
    pub(crate) ime_action: i32,
    auto_caps: bool,
    backspace_by_word: bool,
    density: f32,
    is_password: bool,
    last_char: Option<char>,
    last_shift_tap_ms: i64,
    keys: Vec<KeyHitbox>,
    gesture_pointer_id: i32,
    gesture_mode: i32,
    gesture_key_code: i32,
    gesture_origin_x: f32,
    gesture_origin_y: f32,
    gesture_last_step_x: f32,
    pending: Option<PendingKey>,
}

/// A character key that types when its finger lifts, unless a gesture or a long press takes over.
#[derive(Clone, Copy)]
struct PendingKey {
    pointer_id: i32,
    code: i32,
}

impl Default for KeyboardState {
    fn default() -> Self {
        Self {
            layout_mode: LAYOUT_LETTERS,
            shift_state: SHIFT_OFF,
            ime_action: 0,
            auto_caps: false,
            backspace_by_word: false,
            density: 2.75,
            is_password: false,
            last_char: None,
            last_shift_tap_ms: 0,
            keys: Vec::with_capacity(50),
            gesture_pointer_id: -1,
            gesture_mode: GESTURE_NONE,
            gesture_key_code: 0,
            gesture_origin_x: 0.0,
            gesture_origin_y: 0.0,
            gesture_last_step_x: 0.0,
            pending: None,
        }
    }
}

/// The one keyboard the IME shows; a poisoned lock still holds a usable state.
pub(crate) fn state() -> std::sync::MutexGuard<'static, KeyboardState> {
    static STATE: OnceLock<Mutex<KeyboardState>> = OnceLock::new();
    STATE
        .get_or_init(|| Mutex::new(KeyboardState::default()))
        .lock()
        .unwrap_or_else(|e| e.into_inner())
}

#[inline]
fn dp_to_px(density: f32, dp: f32) -> f32 {
    dp * density
}

/// What one pointer event asks the Kotlin side to do, packed into 64 bits by [`Command::pack`].
#[derive(Clone, Copy)]
struct Command {
    action: u64,
    /// A Unicode scalar, the flushed codepoint, or a signed cursor step.
    payload: u32,
    /// Rebuilds the whole keyboard; it covers what `refresh_shift` would redraw.
    refresh_ui: bool,
    /// Redraws only the Shift key and the letter case.
    refresh_shift: bool,
    cancel_long_press: bool,
    /// The payload is a character another finger left waiting, typed before the action.
    flush_char: bool,
    key_idx: i32,
}

impl Command {
    const NONE: Command = Command::new(ACTION_NONE);

    const fn new(action: u64) -> Self {
        Self {
            action,
            payload: 0,
            refresh_ui: false,
            refresh_shift: false,
            cancel_long_press: false,
            flush_char: false,
            key_idx: -1,
        }
    }

    /// The cursor moves or a word goes: whatever a long press on the key was about to do stops.
    const fn cancelling(action: u64) -> Self {
        Self {
            cancel_long_press: true,
            ..Self::new(action)
        }
    }

    // [0..31] payload, [32..39] action, [40] refresh UI, [41] cancel long press, [42] flush char,
    // [43] refresh Shift, [48..55] hit key index (0xFF = none).
    fn pack(self) -> i64 {
        let mut bits = (self.action << 32) | (self.payload as u64);
        if self.refresh_ui {
            bits |= FLAG_REFRESH_UI;
        }
        if self.refresh_shift {
            bits |= FLAG_REFRESH_SHIFT;
        }
        if self.cancel_long_press {
            bits |= FLAG_CANCEL_LONG_PRESS;
        }
        if self.flush_char {
            bits |= FLAG_FLUSH_CHAR;
        }
        let idx_byte = if (0..255).contains(&self.key_idx) {
            self.key_idx as u64
        } else {
            0xFF
        };
        (bits | idx_byte << 48) as i64
    }
}

fn is_browser_package(pkg: &str) -> bool {
    matches!(
        pkg,
        "com.android.chrome"
            | "com.chrome.beta"
            | "com.chrome.dev"
            | "org.mozilla.firefox"
            | "org.mozilla.firefox_beta"
            | "org.mozilla.fenix"
            | "org.mozilla.focus"
            | "com.brave.browser"
            | "com.duckduckgo.mobile.android"
            | "com.opera.browser"
            | "com.microsoft.emmx"
            | "org.cromite.cromite"
            | "app.vanadium.browser"
    )
}

fn is_recognized_action_app(pkg: &str) -> bool {
    is_browser_package(pkg)
        || matches!(
            pkg,
            "com.google.android.googlequicksearchbox"
                | "com.google.android.apps.nexuslauncher"
                | "com.android.vending"
                | "com.google.android.youtube"
                | "com.whatsapp"
                | "com.whatsapp.w4b"
                | "org.telegram.messenger"
                | "org.telegram.messenger.web"
                | "org.thoughtcrime.securesms"
                | "com.discord"
                | "com.google.android.apps.messaging"
                | "com.instagram.android"
                | "com.google.android.gm"
                | "com.android.settings"
                | "com.iannox.kibo"
        )
}

fn hit_test_internal(keys: &[KeyHitbox], density: f32, x: f32, y: f32) -> i32 {
    for k in keys {
        if x >= k.x0 && x <= k.x1 && y >= k.y0 && y <= k.y1 {
            return k.id;
        }
    }

    let max_slop = dp_to_px(density, 14.0);
    let mut best_id = -1;
    let mut best_dist_sq = max_slop * max_slop;
    for k in keys {
        let cx = x.clamp(k.x0, k.x1);
        let cy = y.clamp(k.y0, k.y1);
        let dx = x - cx;
        let dy = y - cy;
        let d2 = dx * dx + dy * dy;
        if d2 < best_dist_sq {
            best_dist_sq = d2;
            best_id = k.id;
        }
    }
    best_id
}

/// The symbols a long press on `code` offers. Letters get per-language lists from
/// KeyboardLayouts on the Kotlin side.
pub(crate) fn alternates(code: i32) -> &'static str {
    match char::from_u32(code as u32) {
        Some('.') => "?!/\\-_:;@",
        Some(',') => "'\"()&",
        Some('-') => "_–—",
        Some('=') => "≠≈≤≥",
        Some('+') => "±",
        Some('*') => "×•",
        Some('/') => "\\",
        Some('(') => "[{<",
        Some(')') => "]}>",
        Some('"') => "«»„“”",
        Some('\'') => "‘’",
        Some('?') => "¿",
        Some('!') => "¡",
        Some('€') => "$£¥",
        _ => "",
    }
}

impl KeyboardState {
    fn process_char_commit(&mut self, raw_ch: char, apply_case: bool) -> (char, bool, bool) {
        let mut ch = raw_ch;
        let mut refresh_ui = false;
        let mut refresh_shift = false;

        if self.layout_mode == LAYOUT_LETTERS && self.shift_state > SHIFT_OFF {
            if apply_case {
                ch = ch.to_uppercase().next().unwrap_or(ch);
            }
            if self.shift_state == SHIFT_ONCE {
                self.shift_state = SHIFT_OFF;
                refresh_shift = true;
            }
        } else if (self.layout_mode == LAYOUT_SYMBOLS || self.layout_mode == LAYOUT_SYMBOLS_ALT)
            && matches!(ch, '\'' | ' ')
        {
            self.layout_mode = LAYOUT_LETTERS;
            refresh_ui = true;
        }

        if self.auto_caps
            && !self.is_password
            && self.layout_mode == LAYOUT_LETTERS
            && ch == ' '
            && matches!(self.last_char, Some('.' | '!' | '?'))
        {
            self.shift_state = SHIFT_ONCE;
            refresh_shift = true;
        }

        self.last_char = Some(ch);
        (ch, refresh_ui, refresh_shift)
    }

    pub(crate) fn configure(&mut self, auto_caps: bool, backspace_by_word: bool, density: f32) {
        self.auto_caps = auto_caps;
        self.backspace_by_word = backspace_by_word;
        if density >= 1.0 {
            self.density = density;
        }
        if !self.auto_caps && self.shift_state == SHIFT_ONCE {
            self.shift_state = SHIFT_OFF;
        }
    }

    /// A new field: its kind picks the layout and Enter's action, and every gesture restarts.
    pub(crate) fn start_editing(&mut self, pkg: &str, input_type: i32, ime_options: i32) {
        let class_mask = input_type & 0x0000000f;
        let variation_mask = input_type & 0x00000ff0;
        let is_multiline = (input_type & 0x00020000) != 0;
        let raw_action = ime_options & 0x000000ff;

        self.ime_action = if !is_recognized_action_app(pkg) || is_multiline {
            0
        } else if raw_action > 1 {
            raw_action
        } else if is_browser_package(pkg) && matches!(variation_mask, 0x10 | 0xa0) {
            2 // IME_ACTION_GO
        } else {
            0
        };

        self.is_password = matches!(variation_mask, 0x80 | 0x90 | 0xe0);
        self.last_char = None;
        self.last_shift_tap_ms = 0;
        self.gesture_pointer_id = -1;
        self.gesture_mode = GESTURE_NONE;
        self.pending = None;

        if class_mask == 2 || class_mask == 3 {
            self.layout_mode = LAYOUT_NUMPAD;
            self.shift_state = SHIFT_OFF;
        } else {
            self.layout_mode = LAYOUT_LETTERS;
            self.shift_state = if self.auto_caps && !self.is_password {
                SHIFT_ONCE
            } else {
                SHIFT_OFF
            };
        }
    }

    /// The keys on screen: `bounds` holds left, top, right, bottom for each, in pixels.
    pub(crate) fn set_keys(&mut self, ids: &[i32], codes: &[i32], bounds: &[f32]) {
        self.keys.clear();
        for i in 0..ids.len() {
            let b = i * 4;
            self.keys.push(KeyHitbox {
                id: ids[i],
                code: codes[i],
                x0: bounds[b],
                y0: bounds[b + 1],
                x1: bounds[b + 2],
                y1: bounds[b + 3],
            });
        }
    }

    pub(crate) fn pointer_down(&mut self, pointer_id: i32, x: f32, y: f32, event_time_ms: i64) -> i64 {
        let key_idx = hit_test_internal(&self.keys, self.density, x, y);
        if key_idx < 0 {
            return Command::NONE.pack();
        }
        let code = self.keys[key_idx as usize].code;

        // Another finger's letter is still down: it types first, ahead of this key.
        let mut cmd = Command { key_idx, ..Command::NONE };
        if let Some(raw_ch) = self.pending.take().and_then(|p| char::from_u32(p.code as u32)) {
            let (ch, refresh_ui, refresh_shift) = self.process_char_commit(raw_ch, true);
            cmd = Command { payload: ch as u32, refresh_ui, refresh_shift, flush_char: true, ..cmd };
        }

        // Hand over gesture tracking immediately if no active drag gesture is in progress,
        // ensuring fast two-thumb rollover onto spacebar/backspace works seamlessly.
        if self.gesture_pointer_id == -1 || self.gesture_mode == GESTURE_NONE {
            self.gesture_pointer_id = pointer_id;
            self.gesture_mode = GESTURE_NONE;
            self.gesture_key_code = code;
            self.gesture_origin_x = x;
            self.gesture_origin_y = y;
            self.gesture_last_step_x = x;
        }

        if code > 0 {
            self.pending = Some(PendingKey { pointer_id, code });
            return cmd.pack();
        }

        match code {
            KEY_SHIFT => {
                self.shift_state = match self.shift_state {
                    SHIFT_OFF => {
                        self.last_shift_tap_ms = event_time_ms;
                        SHIFT_ONCE
                    }
                    SHIFT_ONCE if event_time_ms - self.last_shift_tap_ms <= DOUBLE_TAP_SHIFT_WINDOW_MS => {
                        self.last_shift_tap_ms = 0;
                        SHIFT_CAPS
                    }
                    _ => {
                        self.last_shift_tap_ms = 0;
                        SHIFT_OFF
                    }
                };
                cmd.refresh_shift = true;
            }
            KEY_BACKSPACE => {
                self.last_char = None;
                cmd.action = ACTION_BACKSPACE;
            }
            KEY_TO_SYMBOLS => {
                self.layout_mode = LAYOUT_SYMBOLS;
                self.shift_state = SHIFT_OFF;
                cmd.refresh_ui = true;
            }
            KEY_TO_LETTERS => {
                self.layout_mode = LAYOUT_LETTERS;
                cmd.refresh_ui = true;
            }
            KEY_TO_SYMBOLS_ALT => {
                self.layout_mode = LAYOUT_SYMBOLS_ALT;
                cmd.refresh_ui = true;
            }
            KEY_ENTER => {
                self.last_char = None;
                if self.auto_caps && !self.is_password && self.layout_mode == LAYOUT_LETTERS {
                    self.shift_state = SHIFT_ONCE;
                    cmd.refresh_shift = true;
                }
                cmd.action = ACTION_ENTER;
            }
            _ => {}
        }
        cmd.pack()
    }

    pub(crate) fn pointer_move(&mut self, pointer_id: i32, x: f32, y: f32) -> i64 {
        if pointer_id != self.gesture_pointer_id {
            return Command::NONE.pack();
        }

        if self.gesture_key_code == ' ' as i32 {
            let dx = x - self.gesture_origin_x;
            if self.gesture_mode == GESTURE_NONE && dx.abs() > dp_to_px(self.density, 10.0) {
                self.gesture_mode = GESTURE_TRACKPAD;
                self.drop_pending(pointer_id);
                self.gesture_last_step_x = x;
                return Command::cancelling(ACTION_NONE).pack();
            }
            if self.gesture_mode == GESTURE_TRACKPAD {
                let step_px = dp_to_px(self.density, 9.0);
                let steps = ((x - self.gesture_last_step_x) / step_px) as i32;
                if steps != 0 {
                    self.gesture_last_step_x += (steps as f32) * step_px;
                    return Command {
                        payload: steps as u32,
                        ..Command::cancelling(ACTION_MOVE_CURSOR)
                    }
                    .pack();
                }
            }
        } else if self.gesture_key_code == KEY_BACKSPACE {
            if !self.backspace_by_word {
                return Command::NONE.pack();
            }
            let dx = x - self.gesture_origin_x;
            if self.gesture_mode == GESTURE_NONE && dx < -dp_to_px(self.density, 12.0) {
                self.gesture_mode = GESTURE_BACKSPACE_SWIPE;
                self.gesture_last_step_x = x;
                return Command::cancelling(ACTION_DELETE_WORD).pack();
            }
            if self.gesture_mode == GESTURE_BACKSPACE_SWIPE {
                let step_px = dp_to_px(self.density, 16.0);
                if x - self.gesture_last_step_x < -step_px {
                    self.gesture_last_step_x -= step_px;
                    return Command::cancelling(ACTION_DELETE_WORD).pack();
                }
            }
        } else if self.gesture_key_code > 0 {
            let slop = dp_to_px(self.density, 18.0);
            let dx = (x - self.gesture_origin_x).abs();
            let dy = (y - self.gesture_origin_y).abs();
            if dx > slop || dy > slop {
                return Command::cancelling(ACTION_NONE).pack();
            }
        }

        Command::NONE.pack()
    }

    /// The popup took the touch over: the letter waiting for this finger to lift is dropped.
    pub(crate) fn long_press_activated(&mut self, pointer_id: i32) {
        self.drop_pending(pointer_id);
    }

    pub(crate) fn pointer_up(&mut self, pointer_id: i32) -> i64 {
        if pointer_id == self.gesture_pointer_id {
            self.gesture_pointer_id = -1;
            self.gesture_mode = GESTURE_NONE;
        }

        let lifted = self.pending.take_if(|p| p.pointer_id == pointer_id);
        match lifted.and_then(|p| char::from_u32(p.code as u32)) {
            Some(raw_ch) => self.commit_char(raw_ch, true),
            None => Command::NONE.pack(),
        }
    }

    pub(crate) fn pointer_cancel(&mut self) {
        self.gesture_pointer_id = -1;
        self.gesture_mode = GESTURE_NONE;
        self.pending = None;
    }

    /// A character typed from outside the keys (an accent from the popup, a swipe-up), as is.
    pub(crate) fn direct_char(&mut self, codepoint: i32) -> i64 {
        match char::from_u32(codepoint as u32) {
            Some(raw_ch) => self.commit_char(raw_ch, false),
            None => Command::NONE.pack(),
        }
    }

    fn commit_char(&mut self, raw_ch: char, apply_case: bool) -> i64 {
        let (ch, refresh_ui, refresh_shift) = self.process_char_commit(raw_ch, apply_case);
        Command {
            payload: ch as u32,
            refresh_ui,
            refresh_shift,
            ..Command::new(ACTION_COMMIT_CHAR)
        }
        .pack()
    }

    fn drop_pending(&mut self, pointer_id: i32) {
        self.pending.take_if(|p| p.pointer_id == pointer_id);
    }

    /// Applies the editor's caps mode to the one-shot shift. Caps lock is the user's choice and is
    /// never overridden. Returns whether the shift state changed.
    pub(crate) fn set_auto_shift(&mut self, capitalize: bool) -> bool {
        if !self.auto_caps || self.is_password || self.layout_mode != LAYOUT_LETTERS || self.shift_state == SHIFT_CAPS {
            return false;
        }
        let next = if capitalize { SHIFT_ONCE } else { SHIFT_OFF };
        if self.shift_state == next {
            return false;
        }
        self.shift_state = next;
        true
    }
}

#[cfg(test)]
mod tests;
