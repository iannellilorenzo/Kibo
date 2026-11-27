use jni::objects::{JClass, JFloatArray, JIntArray};
use jni::sys::{jboolean, jfloat, jint, jlong, JNI_TRUE};
use jni::JNIEnv;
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
const FLAG_REFRESH_UI: u64 = 1 << 40;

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
    auto_caps: bool,
    is_password: bool,
    last_char: Option<char>,
    keys: Vec<KeyHitbox>,
}

impl Default for KeyboardState {
    fn default() -> Self {
        Self {
            layout_mode: LAYOUT_LETTERS,
            shift_state: SHIFT_OFF,
            auto_caps: false,
            is_password: false,
            last_char: None,
            keys: Vec::with_capacity(40),
        }
    }
}

fn state() -> &'static Mutex<KeyboardState> {
    static STATE: OnceLock<Mutex<KeyboardState>> = OnceLock::new();
    STATE.get_or_init(|| Mutex::new(KeyboardState::default()))
}

// Packs action type, UI refresh flag, and Unicode scalar into a single 64-bit value
// to avoid heap allocations across JNI on every keystroke.
fn pack_command(action: u64, refresh: bool, codepoint: u32) -> jlong {
    let refresh_bit = if refresh { FLAG_REFRESH_UI } else { 0 };
    (refresh_bit | (action << 32) | (codepoint as u64)) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_updateConfig(
    _env: JNIEnv,
    _class: JClass,
    auto_caps: jboolean,
) {
    let mut s = state().lock().unwrap_or_else(|e| e.into_inner());
    s.auto_caps = auto_caps == JNI_TRUE;
    if !s.auto_caps && s.shift_state == SHIFT_ONCE {
        s.shift_state = SHIFT_OFF;
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_syncEditorInfo(
    _env: JNIEnv,
    _class: JClass,
    input_type: jint,
    _ime_options: jint,
) {
    let mut s = state().lock().unwrap_or_else(|e| e.into_inner());
    let class_mask = input_type & 0x0000000f;
    let variation_mask = input_type & 0x00000ff0;

    // Password variations: 0x80 (TEXT_PASSWORD), 0x90 (VISIBLE_PASSWORD), 0xe0 (WEB_PASSWORD)
    s.is_password = matches!(variation_mask, 0x80 | 0x90 | 0xe0);
    s.last_char = None;

    // TYPE_CLASS_NUMBER (2) or TYPE_CLASS_PHONE (3)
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
    mut env: JNIEnv,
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
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_hitTest(
    _env: JNIEnv,
    _class: JClass,
    x: jfloat,
    y: jfloat,
) -> jint {
    let s = state().lock().unwrap_or_else(|e| e.into_inner());

    for k in &s.keys {
        if x >= k.x0 && x <= k.x1 && y >= k.y0 && y <= k.y1 {
            return k.id;
        }
    }

    // Snap to nearest key within 28px so inter-key margins never act as dead zones.
    let mut best_id = -1;
    let mut best_dist_sq = 28.0_f32 * 28.0_f32;
    for k in &s.keys {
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

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_onKeyTrigger(
    _env: JNIEnv,
    _class: JClass,
    code: jint,
) -> jlong {
    let mut s = state().lock().unwrap_or_else(|e| e.into_inner());

    match code {
        KEY_SHIFT => {
            s.shift_state = match s.shift_state {
                SHIFT_OFF => SHIFT_ONCE,
                SHIFT_ONCE => SHIFT_CAPS,
                _ => SHIFT_OFF,
            };
            pack_command(ACTION_NONE, true, 0)
        }
        KEY_BACKSPACE => {
            s.last_char = None;
            pack_command(ACTION_BACKSPACE, false, 0)
        }
        KEY_TO_SYMBOLS => {
            s.layout_mode = LAYOUT_SYMBOLS;
            s.shift_state = SHIFT_OFF;
            pack_command(ACTION_NONE, true, 0)
        }
        KEY_TO_LETTERS => {
            s.layout_mode = LAYOUT_LETTERS;
            pack_command(ACTION_NONE, true, 0)
        }
        KEY_TO_SYMBOLS_ALT => {
            s.layout_mode = LAYOUT_SYMBOLS_ALT;
            pack_command(ACTION_NONE, true, 0)
        }
        KEY_ENTER => {
            s.last_char = None;
            let mut refresh = false;
            if s.auto_caps && !s.is_password && s.layout_mode == LAYOUT_LETTERS {
                s.shift_state = SHIFT_ONCE;
                refresh = true;
            }
            pack_command(ACTION_ENTER, refresh, 0)
        }
        c if c > 0 => {
            let Some(mut ch) = char::from_u32(c as u32) else {
                return pack_command(ACTION_NONE, false, 0);
            };
            let mut refresh = false;

            if s.layout_mode == LAYOUT_LETTERS && s.shift_state > SHIFT_OFF {
                ch = ch.to_uppercase().next().unwrap_or(ch);
                if s.shift_state == SHIFT_ONCE {
                    s.shift_state = SHIFT_OFF;
                    refresh = true;
                }
            } else if (s.layout_mode == LAYOUT_SYMBOLS || s.layout_mode == LAYOUT_SYMBOLS_ALT)
                && matches!(ch, '\'' | ' ')
            {
                s.layout_mode = LAYOUT_LETTERS;
                refresh = true;
            }

            if s.auto_caps
                && !s.is_password
                && s.layout_mode == LAYOUT_LETTERS
                && ch == ' '
                && matches!(s.last_char, Some('.' | '!' | '?'))
            {
                s.shift_state = SHIFT_ONCE;
                refresh = true;
            }

            s.last_char = Some(ch);
            pack_command(ACTION_COMMIT_CHAR, refresh, ch as u32)
        }
        _ => pack_command(ACTION_NONE, false, 0),
    }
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