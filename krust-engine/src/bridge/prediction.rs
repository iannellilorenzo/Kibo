//! Typed-word predictions, next words, the user's history, and the key geometry taps are
//! measured against.

use jni::objects::{JFloatArray, JObject, JString};
use jni::sys::{jboolean, jint, jobjectArray, jstring, JNI_FALSE};
use jni::JNIEnv;

use super::{from_java, guarded, points_from_java, to_java, to_java_strings};
use crate::predictor::shared;

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeUpdateKeyGeometry<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    chars: JString<'local>,
    xs: JFloatArray<'local>,
    ys: JFloatArray<'local>,
) {
    guarded((), || {
        let Some(chars) = from_java(&mut env, &chars) else { return };
        let (xs, ys) = points_from_java(&env, &xs, &ys);
        shared::write().update_key_geometry(&chars, &xs, &ys);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativePredictWord<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    typed_word: JString<'local>,
    tap_xs: JFloatArray<'local>,
    tap_ys: JFloatArray<'local>,
    prev_word: JString<'local>,
    max_results: jint,
) -> jobjectArray {
    guarded(std::ptr::null_mut(), || {
        let word = from_java(&mut env, &typed_word).unwrap_or_default();
        let prev = from_java(&mut env, &prev_word).unwrap_or_default();
        let (xs, ys) = points_from_java(&env, &tap_xs, &tap_ys);
        let words = shared::read().predict(&word, &xs, &ys, &prev, max_results.max(0) as usize);
        to_java_strings(&mut env, &words)
    })
}

/// Better spellings of a word already written, or an empty array when it may well be right.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeMisspelled<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    word: JString<'local>,
    prev_word: JString<'local>,
    max_results: jint,
) -> jobjectArray {
    guarded(std::ptr::null_mut(), || {
        let word = from_java(&mut env, &word).unwrap_or_default();
        let prev = from_java(&mut env, &prev_word).unwrap_or_default();
        let better = shared::read().misspelled(&word, &prev, max_results.max(0) as usize);
        to_java_strings(&mut env, &better)
    })
}

/// Weighs the languages written together by the text before the word at the cursor.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeFollowSentence<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    recent: JString<'local>,
) {
    guarded((), || {
        let recent = from_java(&mut env, &recent).unwrap_or_default();
        shared::write().follow_sentence(&recent);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativePredictNextWords<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    prev_word: JString<'local>,
    max_results: jint,
    everyones: jboolean,
) -> jobjectArray {
    guarded(std::ptr::null_mut(), || {
        let prev = from_java(&mut env, &prev_word).unwrap_or_default();
        let words = shared::read().predict_next(&prev, max_results.max(0) as usize, everyones != JNI_FALSE);
        to_java_strings(&mut env, &words)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeRecordWordHistory<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    prev_word: JString<'local>,
    word: JString<'local>,
    delta: jint,
) {
    guarded((), || {
        let (Some(prev), Some(word)) = (from_java(&mut env, &prev_word), from_java(&mut env, &word)) else { return };
        shared::write().record_history(&prev, &word, delta);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeSetSplitWords<'local>(
    _env: JNIEnv<'local>,
    _class: JObject<'local>,
    enabled: jboolean,
) {
    guarded((), || {
        shared::write().set_split_words(enabled != JNI_FALSE);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeExplainPrediction<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    typed_word: JString<'local>,
    prev_word: JString<'local>,
) -> jstring {
    guarded(std::ptr::null_mut(), || {
        let typed = from_java(&mut env, &typed_word).unwrap_or_default();
        let prev = from_java(&mut env, &prev_word).unwrap_or_default();
        let explained = shared::read().explain(&typed, &prev);
        to_java(&env, explained)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeLikelyTypos<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    words: JString<'local>,
) -> jobjectArray {
    guarded(std::ptr::null_mut(), || {
        let words = from_java(&mut env, &words).unwrap_or_default();
        let found = shared::read().likely_typos(&words);
        to_java_strings(&mut env, &found)
    })
}

/// Learns where the keys of `meant` are aimed at from the taps that wrote `typed`.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeLearnTaps<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    typed: JString<'local>,
    meant: JString<'local>,
    tap_xs: JFloatArray<'local>,
    tap_ys: JFloatArray<'local>,
) {
    guarded((), || {
        let (Some(typed), Some(meant)) = (from_java(&mut env, &typed), from_java(&mut env, &meant)) else { return };
        let (xs, ys) = points_from_java(&env, &tap_xs, &tap_ys);
        shared::write().learn_taps(&typed, &meant, &xs, &ys);
    });
}

/// What was learned from the taps, for nativeSetTapHabits.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeTapHabits<'local>(
    env: JNIEnv<'local>,
    _class: JObject<'local>,
) -> jstring {
    guarded(std::ptr::null_mut(), || {
        let habits = shared::read().tap_habits();
        to_java(&env, habits)
    })
}

/// "" forgets them.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeSetTapHabits<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    habits: JString<'local>,
) {
    guarded((), || {
        let habits = from_java(&mut env, &habits).unwrap_or_default();
        shared::write().set_tap_habits(&habits);
    });
}
