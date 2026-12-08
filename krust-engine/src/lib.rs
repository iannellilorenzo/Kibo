use jni::objects::{JByteArray, JClass, JFloatArray, JIntArray, JString};
use jni::sys::{jboolean, jfloat, jint, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use jni::objects::JObject;
use std::sync::{Mutex, OnceLock};

mod predictor;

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

struct KeyboardState {
    layout_mode: i32,
    shift_state: i32,
    ime_action: i32,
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
    pending_pointer_id: i32,
    pending_code: i32,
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
            pending_pointer_id: -1,
            pending_code: 0,
        }
    }
}

fn state() -> &'static Mutex<KeyboardState> {
    static STATE: OnceLock<Mutex<KeyboardState>> = OnceLock::new();
    STATE.get_or_init(|| Mutex::new(KeyboardState::default()))
}

#[inline]
fn dp_to_px(density: f32, dp: f32) -> f32 {
    dp * density
}

// 64-bit packed command:
// [0..31]  payload (Unicode scalar, flushed codepoint, or signed cursor step delta)
// [32..39] action code
// [40]     full UI rebuild flag
// [41]     cancel long-press / repeat timer flag
// [42]     flush deferred character in payload before executing action
// [43]     lightweight in-place Shift label/style refresh flag
// [48..55] hit key index (0xFF = none)
fn pack_command(
    action: u64,
    refresh_ui: bool,
    refresh_shift: bool,
    cancel_lp: bool,
    flush_char: bool,
    key_idx: i32,
    payload: u32,
) -> jlong {
    let mut bits = (action << 32) | (payload as u64);
    if refresh_ui {
        bits |= FLAG_REFRESH_UI;
    }
    if refresh_shift {
        bits |= FLAG_REFRESH_SHIFT;
    }
    if cancel_lp {
        bits |= FLAG_CANCEL_LONG_PRESS;
    }
    if flush_char {
        bits |= FLAG_FLUSH_CHAR;
    }
    let idx_byte = if (0..255).contains(&key_idx) {
        key_idx as u64
    } else {
        0xFF
    };
    bits |= idx_byte << 48;
    bits as jlong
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

fn process_char_commit(
    s: &mut KeyboardState,
    raw_ch: char,
    apply_case: bool,
) -> (char, bool, bool) {
    let mut ch = raw_ch;
    let mut refresh_ui = false;
    let mut refresh_shift = false;

    if s.layout_mode == LAYOUT_LETTERS && s.shift_state > SHIFT_OFF {
        if apply_case {
            ch = ch.to_uppercase().next().unwrap_or(ch);
        }
        if s.shift_state == SHIFT_ONCE {
            s.shift_state = SHIFT_OFF;
            refresh_shift = true;
        }
    } else if (s.layout_mode == LAYOUT_SYMBOLS || s.layout_mode == LAYOUT_SYMBOLS_ALT)
        && matches!(ch, '\'' | ' ')
    {
        s.layout_mode = LAYOUT_LETTERS;
        refresh_ui = true;
    }

    if s.auto_caps
        && !s.is_password
        && s.layout_mode == LAYOUT_LETTERS
        && ch == ' '
        && matches!(s.last_char, Some('.' | '!' | '?'))
    {
        s.shift_state = SHIFT_ONCE;
        refresh_shift = true;
    }

    s.last_char = Some(ch);
    (ch, refresh_ui, refresh_shift)
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_updateConfig(
    _env: JNIEnv,
    _class: JClass,
    auto_caps: jboolean,
    backspace_by_word: jboolean,
    density: jfloat,
) {
    let mut s = state().lock().unwrap_or_else(|e| e.into_inner());
    s.auto_caps = auto_caps == JNI_TRUE;
    s.backspace_by_word = backspace_by_word == JNI_TRUE;
    if density >= 1.0 {
        s.density = density;
    }
    if !s.auto_caps && s.shift_state == SHIFT_ONCE {
        s.shift_state = SHIFT_OFF;
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_syncEditorInfo(
    mut env: JNIEnv,
    _class: JClass,
    package_name: JString,
    input_type: jint,
    ime_options: jint,
) {
    let pkg: String = if package_name.is_null() {
        String::new()
    } else {
        env.get_string(&package_name)
            .map(|s| s.into())
            .unwrap_or_default()
    };

    let mut s = state().lock().unwrap_or_else(|e| e.into_inner());
    let class_mask = input_type & 0x0000000f;
    let variation_mask = input_type & 0x00000ff0;
    let is_multiline = (input_type & 0x00020000) != 0;
    let raw_action = ime_options & 0x000000ff;

    s.ime_action = if !is_recognized_action_app(&pkg) || is_multiline {
        0
    } else if raw_action > 1 {
        raw_action
    } else if is_browser_package(&pkg) && matches!(variation_mask, 0x10 | 0xa0) {
        2 // IME_ACTION_GO
    } else {
        0
    };

    s.is_password = matches!(variation_mask, 0x80 | 0x90 | 0xe0);
    s.last_char = None;
    s.last_shift_tap_ms = 0;
    s.gesture_pointer_id = -1;
    s.gesture_mode = GESTURE_NONE;
    s.pending_pointer_id = -1;
    s.pending_code = 0;

    if class_mask == 2 || class_mask == 3 {
        s.layout_mode = LAYOUT_NUMPAD;
        s.shift_state = SHIFT_OFF;
    } else {
        s.layout_mode = LAYOUT_LETTERS;
        s.shift_state = if s.auto_caps && !s.is_password {
            SHIFT_ONCE
        } else {
            SHIFT_OFF
        };
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_updateKeyMap(
    env: JNIEnv,
    _class: JClass,
    ids: JIntArray,
    codes: JIntArray,
    bounds: JFloatArray,
) {
    let Ok(len) = env.get_array_length(&ids) else { return };
    let count = len as usize;
    let mut id_buf = vec![0i32; count];
    let mut code_buf = vec![0i32; count];
    let mut bound_buf = vec![0f32; count * 4];

    if env.get_int_array_region(&ids, 0, &mut id_buf).is_err()
        || env.get_int_array_region(&codes, 0, &mut code_buf).is_err()
        || env.get_float_array_region(&bounds, 0, &mut bound_buf).is_err()
    {
        return;
    }

    let mut s = state().lock().unwrap_or_else(|e| e.into_inner());
    s.keys.clear();
    for i in 0..count {
        let b = i * 4;
        s.keys.push(KeyHitbox {
            id: id_buf[i],
            code: code_buf[i],
            x0: bound_buf[b],
            y0: bound_buf[b + 1],
            x1: bound_buf[b + 2],
            y1: bound_buf[b + 3],
        });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_onPointerDown(
    _env: JNIEnv,
    _class: JClass,
    pointer_id: jint,
    x: jfloat,
    y: jfloat,
    event_time_ms: jlong,
) -> jlong {
    let mut s = state().lock().unwrap_or_else(|e| e.into_inner());
    let key_idx = hit_test_internal(&s.keys, s.density, x, y);
    if key_idx < 0 {
        return pack_command(ACTION_NONE, false, false, false, false, -1, 0);
    }

    let code = s.keys[key_idx as usize].code;
    let mut flushed_cp: u32 = 0;
    let mut flushed_ui = false;
    let mut flushed_shift = false;

    if s.pending_pointer_id != -1 {
        let prev_code = s.pending_code;
        s.pending_pointer_id = -1;
        s.pending_code = 0;
        if let Some(raw_ch) = char::from_u32(prev_code as u32) {
            let (ch, ref_ui, ref_shift) = process_char_commit(&mut s, raw_ch, true);
            flushed_cp = ch as u32;
            flushed_ui = ref_ui;
            flushed_shift = ref_shift;
        }
    }

    // Hand over gesture tracking immediately if no active drag gesture is in progress,
    // ensuring fast two-thumb rollover onto spacebar/backspace works seamlessly.
    if s.gesture_pointer_id == -1 || s.gesture_mode == GESTURE_NONE {
        s.gesture_pointer_id = pointer_id;
        s.gesture_mode = GESTURE_NONE;
        s.gesture_key_code = code;
        s.gesture_origin_x = x;
        s.gesture_origin_y = y;
        s.gesture_last_step_x = x;
    }

    if code > 0 {
        s.pending_pointer_id = pointer_id;
        s.pending_code = code;
        return pack_command(
            ACTION_NONE,
            flushed_ui,
            flushed_shift,
            false,
            flushed_cp != 0,
            key_idx,
            flushed_cp,
        );
    }

    match code {
        KEY_SHIFT => {
            s.shift_state = match s.shift_state {
                SHIFT_OFF => {
                    s.last_shift_tap_ms = event_time_ms;
                    SHIFT_ONCE
                }
                SHIFT_ONCE => {
                    if event_time_ms - s.last_shift_tap_ms <= DOUBLE_TAP_SHIFT_WINDOW_MS {
                        s.last_shift_tap_ms = 0;
                        SHIFT_CAPS
                    } else {
                        s.last_shift_tap_ms = 0;
                        SHIFT_OFF
                    }
                }
                _ => {
                    s.last_shift_tap_ms = 0;
                    SHIFT_OFF
                }
            };
            pack_command(
                ACTION_NONE,
                flushed_ui,
                true,
                false,
                flushed_cp != 0,
                key_idx,
                flushed_cp,
            )
        }
        KEY_BACKSPACE => {
            s.last_char = None;
            pack_command(
                ACTION_BACKSPACE,
                flushed_ui,
                flushed_shift,
                false,
                flushed_cp != 0,
                key_idx,
                flushed_cp,
            )
        }
        KEY_TO_SYMBOLS => {
            s.layout_mode = LAYOUT_SYMBOLS;
            s.shift_state = SHIFT_OFF;
            pack_command(ACTION_NONE, true, false, false, flushed_cp != 0, key_idx, flushed_cp)
        }
        KEY_TO_LETTERS => {
            s.layout_mode = LAYOUT_LETTERS;
            pack_command(ACTION_NONE, true, false, false, flushed_cp != 0, key_idx, flushed_cp)
        }
        KEY_TO_SYMBOLS_ALT => {
            s.layout_mode = LAYOUT_SYMBOLS_ALT;
            pack_command(ACTION_NONE, true, false, false, flushed_cp != 0, key_idx, flushed_cp)
        }
        KEY_ENTER => {
            s.last_char = None;
            let mut ref_shift = flushed_shift;
            if s.auto_caps && !s.is_password && s.layout_mode == LAYOUT_LETTERS {
                s.shift_state = SHIFT_ONCE;
                ref_shift = true;
            }
            pack_command(
                ACTION_ENTER,
                flushed_ui,
                ref_shift,
                false,
                flushed_cp != 0,
                key_idx,
                flushed_cp,
            )
        }
        _ => pack_command(
            ACTION_NONE,
            flushed_ui,
            flushed_shift,
            false,
            flushed_cp != 0,
            key_idx,
            flushed_cp,
        ),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_onPointerMove(
    _env: JNIEnv,
    _class: JClass,
    pointer_id: jint,
    x: jfloat,
    y: jfloat,
) -> jlong {
    let mut s = state().lock().unwrap_or_else(|e| e.into_inner());
    if pointer_id != s.gesture_pointer_id {
        return pack_command(ACTION_NONE, false, false, false, false, -1, 0);
    }

    let density = s.density;

    if s.gesture_key_code == ' ' as i32 {
        let dx = x - s.gesture_origin_x;
        let deadzone = dp_to_px(density, 10.0);
        if s.gesture_mode == GESTURE_NONE && dx.abs() > deadzone {
            s.gesture_mode = GESTURE_TRACKPAD;
            if s.pending_pointer_id == pointer_id {
                s.pending_pointer_id = -1;
                s.pending_code = 0;
            }
            s.gesture_last_step_x = x;
            return pack_command(ACTION_NONE, false, false, true, false, -1, 0);
        }
        if s.gesture_mode == GESTURE_TRACKPAD {
            let step_px = dp_to_px(density, 9.0);
            let delta = x - s.gesture_last_step_x;
            let steps = (delta / step_px) as i32;
            if steps != 0 {
                s.gesture_last_step_x += (steps as f32) * step_px;
                return pack_command(
                    ACTION_MOVE_CURSOR,
                    false,
                    false,
                    true,
                    false,
                    -1,
                    steps as u32,
                );
            }
        }
    } else if s.gesture_key_code == KEY_BACKSPACE {
        if !s.backspace_by_word {
            return pack_command(ACTION_NONE, false, false, false, false, -1, 0);
        }
        let dx = x - s.gesture_origin_x;
        let deadzone = dp_to_px(density, 12.0);
        if s.gesture_mode == GESTURE_NONE && dx < -deadzone {
            s.gesture_mode = GESTURE_BACKSPACE_SWIPE;
            s.gesture_last_step_x = x;
            return pack_command(ACTION_DELETE_WORD, false, false, true, false, -1, 0);
        }
        if s.gesture_mode == GESTURE_BACKSPACE_SWIPE {
            let step_px = dp_to_px(density, 16.0);
            let delta = x - s.gesture_last_step_x;
            if delta < -step_px {
                s.gesture_last_step_x -= step_px;
                return pack_command(ACTION_DELETE_WORD, false, false, true, false, -1, 0);
            }
        }
    } else if s.gesture_key_code > 0 {
        let slop = dp_to_px(density, 18.0);
        let dx = (x - s.gesture_origin_x).abs();
        let dy = (y - s.gesture_origin_y).abs();
        if dx > slop || dy > slop {
            return pack_command(ACTION_NONE, false, false, true, false, -1, 0);
        }
    }

    pack_command(ACTION_NONE, false, false, false, false, -1, 0)
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_onLongPressActivated(
    _env: JNIEnv,
    _class: JClass,
    pointer_id: jint,
) {
    let mut s = state().lock().unwrap_or_else(|e| e.into_inner());
    if s.pending_pointer_id == pointer_id {
        s.pending_pointer_id = -1;
        s.pending_code = 0;
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_onPointerUp(
    _env: JNIEnv,
    _class: JClass,
    pointer_id: jint,
) -> jlong {
    let mut s = state().lock().unwrap_or_else(|e| e.into_inner());
    if pointer_id == s.gesture_pointer_id {
        s.gesture_pointer_id = -1;
        s.gesture_mode = GESTURE_NONE;
    }

    if pointer_id == s.pending_pointer_id {
        let code = s.pending_code;
        s.pending_pointer_id = -1;
        s.pending_code = 0;
        if let Some(raw_ch) = char::from_u32(code as u32) {
            let (ch, ref_ui, ref_shift) = process_char_commit(&mut s, raw_ch, true);
            return pack_command(
                ACTION_COMMIT_CHAR,
                ref_ui,
                ref_shift,
                false,
                false,
                -1,
                ch as u32,
            );
        }
    }

    pack_command(ACTION_NONE, false, false, false, false, -1, 0)
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_onPointerCancel(
    _env: JNIEnv,
    _class: JClass,
) {
    let mut s = state().lock().unwrap_or_else(|e| e.into_inner());
    s.gesture_pointer_id = -1;
    s.gesture_mode = GESTURE_NONE;
    s.pending_pointer_id = -1;
    s.pending_code = 0;
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_onDirectChar(
    _env: JNIEnv,
    _class: JClass,
    codepoint: jint,
) -> jlong {
    let mut s = state().lock().unwrap_or_else(|e| e.into_inner());
    let Some(raw_ch) = char::from_u32(codepoint as u32) else {
        return pack_command(ACTION_NONE, false, false, false, false, -1, 0);
    };
    let (ch, ref_ui, ref_shift) = process_char_commit(&mut s, raw_ch, false);
    pack_command(
        ACTION_COMMIT_CHAR,
        ref_ui,
        ref_shift,
        false,
        false,
        -1,
        ch as u32,
    )
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_getAlternates(
    env: JNIEnv,
    _class: JClass,
    code: jint,
) -> jstring {
    // Letters get per-language lists from KeyboardLayouts on the Kotlin side; these are symbols.
    let alts = match char::from_u32(code as u32) {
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
    };

    env.new_string(alts)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_getLayoutMode(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    state().lock().unwrap_or_else(|e| e.into_inner()).layout_mode
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_getShiftState(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    state().lock().unwrap_or_else(|e| e.into_inner()).shift_state
}

/// Applies the editor's caps mode to the one-shot shift. Caps lock is the user's choice and is
/// never overridden. Returns whether the shift state changed.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_setAutoShift(
    _env: JNIEnv,
    _class: JClass,
    capitalize: jboolean,
) -> jboolean {
    let mut s = state().lock().unwrap_or_else(|e| e.into_inner());
    if !s.auto_caps || s.is_password || s.layout_mode != LAYOUT_LETTERS || s.shift_state == SHIFT_CAPS {
        return JNI_FALSE;
    }
    let next = if capitalize == JNI_TRUE { SHIFT_ONCE } else { SHIFT_OFF };
    if s.shift_state == next {
        return JNI_FALSE;
    }
    s.shift_state = next;
    JNI_TRUE
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_getImeAction(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    state().lock().unwrap_or_else(|e| e.into_inner()).ime_action
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeLoadDictionary<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    dict_tsv: JString<'local>,
) {
    let text: String = match env.get_string(&dict_tsv) {
        Ok(s) => s.into(),
        Err(_) => return,
    };
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.load_dictionary(&text);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeUpdateKeyGeometry<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    chars: JString<'local>,
    xs: jni::objects::JFloatArray<'local>,
    ys: jni::objects::JFloatArray<'local>,
) {
    let key_chars: String = match env.get_string(&chars) {
        Ok(s) => s.into(),
        Err(_) => return,
    };
    let len_x = env.get_array_length(&xs).unwrap_or(0) as usize;
    let len_y = env.get_array_length(&ys).unwrap_or(0) as usize;
    let count = len_x.min(len_y);
    if count == 0 {
        return;
    }
    let mut x_buf = vec![0.0f32; count];
    let mut y_buf = vec![0.0f32; count];
    if env.get_float_array_region(&xs, 0, &mut x_buf).is_err()
        || env.get_float_array_region(&ys, 0, &mut y_buf).is_err()
    {
        return;
    }
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.update_key_geometry(&key_chars, &x_buf, &y_buf);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativePredictWord<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    typed_word: JString<'local>,
    tap_xs: jni::objects::JFloatArray<'local>,
    tap_ys: jni::objects::JFloatArray<'local>,
    prev_word: JString<'local>,
    max_results: jni::sys::jint,
) -> jni::sys::jobjectArray {
    let word: String = match env.get_string(&typed_word) {
        Ok(s) => s.into(),
        Err(_) => String::new(),
    };
    let prev: String = env.get_string(&prev_word).map(String::from).unwrap_or_default();
    let len_x = env.get_array_length(&tap_xs).unwrap_or(0).max(0) as usize;
    let len_y = env.get_array_length(&tap_ys).unwrap_or(0).max(0) as usize;
    let count = len_x.min(len_y);

    let mut x_buf = vec![0.0f32; count];
    let mut y_buf = vec![0.0f32; count];
    if count > 0 {
        let _ = env.get_float_array_region(&tap_xs, 0, &mut x_buf);
        let _ = env.get_float_array_region(&tap_ys, 0, &mut y_buf);
    }

    let results = if let Ok(engine) = predictor::global_predictor().read() {
        engine.predict(&word, &x_buf, &y_buf, &prev, max_results.max(0) as usize)
    } else {
        Vec::new()
    };
    to_java_strings(&mut env, &results)
}

fn to_java_strings(env: &mut JNIEnv, items: &[String]) -> jni::sys::jobjectArray {
    let str_cls = match env.find_class("java/lang/String") {
        Ok(c) => c,
        Err(_) => return std::ptr::null_mut(),
    };
    let out_arr = match env.new_object_array(items.len() as i32, &str_cls, JObject::null()) {
        Ok(a) => a,
        Err(_) => return std::ptr::null_mut(),
    };
    for (idx, item) in items.iter().enumerate() {
        if let Ok(jstr) = env.new_string(item) {
            let _ = env.set_object_array_element(&out_arr, idx as i32, jstr);
        }
    }
    out_arr.into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativePredictNextWords<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    prev_word: JString<'local>,
    max_results: jni::sys::jint,
) -> jni::sys::jobjectArray {
    let prev: String = env.get_string(&prev_word).map(String::from).unwrap_or_default();
    let results = match predictor::global_predictor().read() {
        Ok(engine) => engine.predict_next(&prev, max_results.max(0) as usize),
        Err(_) => Vec::new(),
    };
    to_java_strings(&mut env, &results)
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeLearnWord<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    word: JString<'local>,
    boost: jni::sys::jint,
) {
    let text: String = match env.get_string(&word) {
        Ok(s) => s.into(),
        Err(_) => return,
    };
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.insert_word(&text, boost.max(1) as u32);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeRecordWordHistory<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    prev_word: JString<'local>,
    word: JString<'local>,
    delta: jint,
) {
    let (Ok(prev), Ok(word)) = (env.get_string(&prev_word), env.get_string(&word)) else {
        return;
    };
    let (prev, word): (String, String) = (prev.into(), word.into());
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.record_history(&prev, &word, delta);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeLoadWordHistory<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    history_tsv: JString<'local>,
) {
    let Ok(text) = env.get_string(&history_tsv) else {
        return;
    };
    let text: String = text.into();
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.load_history(&text);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeClearDictionary<'local>(
    _env: JNIEnv<'local>,
    _class: JObject<'local>,
) {
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.clear_dictionary();
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeMergeDictionary<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    dict_text: JString<'local>,
    lang_mask: jint,
) {
    let text: String = match env.get_string(&dict_text) {
        Ok(s) => s.into(),
        Err(_) => return,
    };
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.merge_dictionary(&text, lang_mask.max(0) as u8);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeMergeLearnedWords<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    words_text: JString<'local>,
    lang_mask: jint,
) {
    let text: String = match env.get_string(&words_text) {
        Ok(s) => s.into(),
        Err(_) => return,
    };
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.merge_learned_words(&text, lang_mask.max(0) as u8);
    }
}

/// Returns the number of words read, or -1 if the file is not a readable AOSP dictionary.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeMergeBinaryDictionary<'local>(
    env: JNIEnv<'local>,
    _class: JObject<'local>,
    dict_bytes: JByteArray<'local>,
    lang_mask: jint,
) -> jint {
    let Ok(bytes) = env.convert_byte_array(&dict_bytes) else {
        return -1;
    };
    let Ok(mut engine) = predictor::global_predictor().write() else {
        return -1;
    };
    match engine.merge_aosp_dictionary(&bytes, lang_mask.max(0) as u8) {
        Ok(words) => words.min(jint::MAX as usize) as jint,
        Err(_) => -1,
    }
}

/// Validates an AOSP dictionary without loading it: its word count, or -1 if unreadable.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeCountBinaryDictionary<'local>(
    env: JNIEnv<'local>,
    _class: JObject<'local>,
    dict_bytes: JByteArray<'local>,
) -> jint {
    let Ok(bytes) = env.convert_byte_array(&dict_bytes) else {
        return -1;
    };
    predictor::aosp_dictionary_word_count(&bytes).map_or(-1, |n| n.min(jint::MAX as usize) as jint)
}

/// The locale an AOSP dictionary declares in its header, or null.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeBinaryDictionaryLocale<'local>(
    env: JNIEnv<'local>,
    _class: JObject<'local>,
    dict_bytes: JByteArray<'local>,
) -> jstring {
    env.convert_byte_array(&dict_bytes)
        .ok()
        .and_then(|bytes| predictor::aosp_dictionary_locale(&bytes))
        .and_then(|locale| env.new_string(locale).ok())
        .map_or(std::ptr::null_mut(), |s| s.into_raw())
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeLearnableWord<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    word: JString<'local>,
) -> jstring {
    let Ok(text) = env.get_string(&word).map(String::from) else {
        return std::ptr::null_mut();
    };
    let Ok(engine) = predictor::global_predictor().read() else {
        return std::ptr::null_mut();
    };
    env.new_string(engine.learnable_form(&text))
        .map_or(std::ptr::null_mut(), |s| s.into_raw())
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeSetActiveLanguageMask<'local>(
    _env: JNIEnv<'local>,
    _class: JObject<'local>,
    lang_mask: jint,
) {
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.set_active_language_mask(lang_mask.max(0) as u8);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeGetIndexedWordCount<'local>(
    _env: JNIEnv<'local>,
    _class: JObject<'local>,
) -> jint {
    if let Ok(engine) = predictor::global_predictor().read() {
        engine.get_indexed_word_count().min(i32::MAX as usize) as jint
    } else {
        0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeDecodeGlide<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    xs: jni::objects::JFloatArray<'local>,
    ys: jni::objects::JFloatArray<'local>,
    prev_word: JString<'local>,
    max_results: jni::sys::jint,
) -> jni::sys::jobjectArray {
    let prev: String = env.get_string(&prev_word).map(Into::into).unwrap_or_default();
    let len_x = env.get_array_length(&xs).unwrap_or(0).max(0) as usize;
    let len_y = env.get_array_length(&ys).unwrap_or(0).max(0) as usize;
    let count = len_x.min(len_y);

    let mut x_buf = vec![0.0f32; count];
    let mut y_buf = vec![0.0f32; count];
    if count > 0 {
        let _ = env.get_float_array_region(&xs, 0, &mut x_buf);
        let _ = env.get_float_array_region(&ys, 0, &mut y_buf);
    }

    let results = if let Ok(engine) = predictor::global_predictor().read() {
        engine.decode_glide(&x_buf, &y_buf, &prev, max_results.max(0) as usize)
    } else {
        Vec::new()
    };
    to_java_strings(&mut env, &results)
}

/// Replaces the words never suggested, one per line.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeSetBlockedWords<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    words: JString<'local>,
) {
    let Ok(words) = env.get_string(&words) else {
        return;
    };
    let words: String = words.into();
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.set_blocked_words(words.lines());
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeSetSplitWords<'local>(
    _env: JNIEnv<'local>,
    _class: JObject<'local>,
    enabled: jboolean,
) {
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.set_split_words(enabled != JNI_FALSE);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeClearPersonalWords<'local>(
    _env: JNIEnv<'local>,
    _class: JObject<'local>,
) {
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.clear_personal_words();
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeAddPersonalWord<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    word: JString<'local>,
    lang_mask: jint,
) {
    let text: String = match env.get_string(&word) {
        Ok(s) => s.into(),
        Err(_) => return,
    };
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.add_personal_word(&text, lang_mask.max(0) as u8);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeExplainPrediction<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    typed_word: JString<'local>,
    prev_word: JString<'local>,
) -> jstring {
    let typed = env.get_string(&typed_word).map(String::from).unwrap_or_default();
    let prev = env.get_string(&prev_word).map(String::from).unwrap_or_default();
    let Ok(engine) = predictor::global_predictor().read() else {
        return std::ptr::null_mut();
    };
    env.new_string(engine.explain(&typed, &prev))
        .map_or(std::ptr::null_mut(), |s| s.into_raw())
}

/// Fits glide decoding to the recorded swipes: "changed\tbefore\tcurrent\tafter\tswipes\tspec"
/// (changed is 1 or 0), or null when too few were drawn on the current keys. Takes a minute on a
/// phone, so it works on a clone of the engine, which shares the dictionaries: the lock is held
/// only while cloning, and typing goes on.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeCalibrateGlide<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    samples: JString<'local>,
) -> jstring {
    let samples = env.get_string(&samples).map(String::from).unwrap_or_default();
    let Some(engine) = predictor::global_predictor().read().ok().map(|e| e.clone()) else {
        return std::ptr::null_mut();
    };
    let Some(cal) = engine.calibrate_glide(&samples) else {
        return std::ptr::null_mut();
    };
    let result = format!(
        "{}\t{}\t{}\t{}\t{}\t{}",
        u8::from(cal.changed),
        cal.before,
        cal.current,
        cal.after,
        cal.swipes,
        cal.spec
    );
    env.new_string(result).map_or(std::ptr::null_mut(), |s| s.into_raw())
}

/// Replays recorded swipe lines with the current tuning: one result line per input line, "" for a
/// swipe drawn on other keys, else "1\tguess" when read right and "0\tguess" when misread. The
/// lock is taken per swipe, so learning a word never waits for a whole batch.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeReadRecordedSwipes<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    lines: JString<'local>,
) -> jstring {
    let lines = env.get_string(&lines).map(String::from).unwrap_or_default();
    let mut out = String::with_capacity(lines.lines().count() * 16);
    for line in lines.lines() {
        let read = predictor::global_predictor().read().ok().and_then(|e| e.read_recorded(line));
        if let Some((right, guess)) = read {
            out.push_str(if right { "1\t" } else { "0\t" });
            out.push_str(&guess);
        }
        out.push('\n');
    }
    env.new_string(out).map_or(std::ptr::null_mut(), |s| s.into_raw())
}

/// Applies a fit from nativeCalibrateGlide; "" restores the default weights.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeSetGlideCalibration<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    spec: JString<'local>,
) {
    let spec = env.get_string(&spec).map(String::from).unwrap_or_default();
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.set_glide_calibration(&spec);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeLikelyTypos<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    words: JString<'local>,
) -> jni::sys::jobjectArray {
    let words: String = env.get_string(&words).map(String::from).unwrap_or_default();
    let found = match predictor::global_predictor().read() {
        Ok(engine) => engine.likely_typos(&words),
        Err(_) => Vec::new(),
    };
    to_java_strings(&mut env, &found)
}
