//! Touches, field changes and settings for the keyboard's state machine in `crate::keyboard`.

use jni::objects::{JClass, JFloatArray, JIntArray, JString};
use jni::sys::{jboolean, jfloat, jint, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

use crate::keyboard::{self, state};

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_updateConfig(
    _env: JNIEnv,
    _class: JClass,
    auto_caps: jboolean,
    backspace_swipe: jint,
    density: jfloat,
) {
    state().configure(auto_caps == JNI_TRUE, backspace_swipe, density);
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
    state().start_editing(&pkg, input_type, ime_options);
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
    state().set_keys(&id_buf, &code_buf, &bound_buf);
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
    state().pointer_down(pointer_id, x, y, event_time_ms)
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_onPointerMove(
    _env: JNIEnv,
    _class: JClass,
    pointer_id: jint,
    x: jfloat,
    y: jfloat,
) -> jlong {
    state().pointer_move(pointer_id, x, y)
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_onLongPressActivated(
    _env: JNIEnv,
    _class: JClass,
    pointer_id: jint,
) {
    state().long_press_activated(pointer_id);
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_onPointerUp(
    _env: JNIEnv,
    _class: JClass,
    pointer_id: jint,
) -> jlong {
    state().pointer_up(pointer_id)
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_onPointerCancel(
    _env: JNIEnv,
    _class: JClass,
) {
    state().pointer_cancel();
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_onDirectChar(
    _env: JNIEnv,
    _class: JClass,
    codepoint: jint,
) -> jlong {
    state().direct_char(codepoint)
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_onSlidChar(
    _env: JNIEnv,
    _class: JClass,
    codepoint: jint,
) -> jlong {
    state().slid_char(codepoint)
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_getAlternates(
    env: JNIEnv,
    _class: JClass,
    code: jint,
) -> jstring {
    env.new_string(keyboard::alternates(code))
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_getLayoutMode(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    state().layout_mode
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_leaveSymbols(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    if state().leave_symbols() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_getShiftState(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    state().shift_state
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_setAutoShift(
    _env: JNIEnv,
    _class: JClass,
    capitalize: jboolean,
) -> jboolean {
    if state().set_auto_shift(capitalize == JNI_TRUE) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_getImeAction(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    state().ime_action
}
