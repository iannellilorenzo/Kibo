//! Typed-word predictions, next words, the user's history, and the key geometry taps are
//! measured against.

use jni::objects::{JObject, JString};
use jni::sys::{jboolean, jint, jstring, JNI_FALSE};
use jni::JNIEnv;

use super::to_java_strings;
use crate::predictor;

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
