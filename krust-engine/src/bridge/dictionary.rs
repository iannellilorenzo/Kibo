//! Loading and inspecting the dictionaries, and the words the user writes, blocks or adds.

use jni::objects::{JByteArray, JObject, JString};
use jni::sys::{jint, jstring};
use jni::JNIEnv;

use super::{from_java, guarded, to_java};
use crate::predictor::{self, shared};

/// Starts a load: what is merged next reaches the suggestions with nativeCommitLoad, all at once.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeBeginLoad<'local>(
    _env: JNIEnv<'local>,
    _class: JObject<'local>,
) {
    guarded((), shared::begin_load);
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeCommitLoad<'local>(
    _env: JNIEnv<'local>,
    _class: JObject<'local>,
) {
    guarded((), shared::commit_load);
}

/// Follows every nativeBeginLoad, whether or not the load was committed.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeEndLoad<'local>(
    _env: JNIEnv<'local>,
    _class: JObject<'local>,
) {
    guarded((), shared::end_load);
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeMergeDictionary<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    dict_text: JString<'local>,
    lang_mask: jint,
) {
    guarded((), || {
        let Some(text) = from_java(&mut env, &dict_text) else { return };
        if let Some(engine) = shared::loading().as_mut() {
            engine.merge_dictionary(&text, lang_mask.max(0) as u8);
        }
    });
}

/// Returns the number of words read, or -1 if the file is not a readable AOSP dictionary.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeMergeBinaryDictionary<'local>(
    env: JNIEnv<'local>,
    _class: JObject<'local>,
    dict_bytes: JByteArray<'local>,
    lang_mask: jint,
) -> jint {
    guarded(-1, || {
        let Ok(bytes) = env.convert_byte_array(&dict_bytes) else { return -1 };
        shared::loading()
            .as_mut()
            .and_then(|engine| engine.merge_aosp_dictionary(&bytes, lang_mask.max(0) as u8).ok())
            .map_or(-1, |words| words.min(jint::MAX as usize) as jint)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeMergeLearnedWords<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    words_text: JString<'local>,
    lang_mask: jint,
) {
    guarded((), || {
        let Some(text) = from_java(&mut env, &words_text) else { return };
        if let Some(engine) = shared::loading().as_mut() {
            engine.merge_learned_words(&text, lang_mask.max(0) as u8);
        }
    });
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeAddPersonalWord<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    word: JString<'local>,
    lang_mask: jint,
) {
    guarded((), || {
        let Some(word) = from_java(&mut env, &word) else { return };
        if let Some(engine) = shared::loading().as_mut() {
            engine.add_personal_word(&word, lang_mask.max(0) as u8);
        }
    });
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeLoadWordHistory<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    history_tsv: JString<'local>,
) {
    guarded((), || {
        let Some(text) = from_java(&mut env, &history_tsv) else { return };
        if let Some(engine) = shared::loading().as_mut() {
            engine.load_history(&text);
        }
    });
}

/// Validates an AOSP dictionary without loading it: its word count, or -1 if unreadable.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeCountBinaryDictionary<'local>(
    env: JNIEnv<'local>,
    _class: JObject<'local>,
    dict_bytes: JByteArray<'local>,
) -> jint {
    guarded(-1, || {
        let Ok(bytes) = env.convert_byte_array(&dict_bytes) else { return -1 };
        predictor::aosp_dictionary_word_count(&bytes).map_or(-1, |n| n.min(jint::MAX as usize) as jint)
    })
}

/// The locale an AOSP dictionary declares in its header, or null.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeBinaryDictionaryLocale<'local>(
    env: JNIEnv<'local>,
    _class: JObject<'local>,
    dict_bytes: JByteArray<'local>,
) -> jstring {
    guarded(std::ptr::null_mut(), || {
        env.convert_byte_array(&dict_bytes)
            .ok()
            .and_then(|bytes| predictor::aosp_dictionary_locale(&bytes))
            .map_or(std::ptr::null_mut(), |locale| to_java(&env, locale))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeLearnWord<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    word: JString<'local>,
    boost: jint,
) {
    guarded((), || {
        let Some(word) = from_java(&mut env, &word) else { return };
        shared::write().insert_word(&word, boost.max(1) as u32);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeUnlearnWord<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    word: JString<'local>,
    boost: jint,
) {
    guarded((), || {
        let Some(word) = from_java(&mut env, &word) else { return };
        shared::write().unlearn_word(&word, boost.max(0) as u32);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeLearnableWord<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    word: JString<'local>,
) -> jstring {
    guarded(std::ptr::null_mut(), || {
        let Some(word) = from_java(&mut env, &word) else { return std::ptr::null_mut() };
        let learnable = shared::read().learnable_form(&word);
        to_java(&env, learnable)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeSetActiveLanguageMask<'local>(
    _env: JNIEnv<'local>,
    _class: JObject<'local>,
    lang_mask: jint,
) {
    guarded((), || {
        shared::write().set_active_language_mask(lang_mask.max(0) as u8);
    });
}

/// Replaces the words never suggested, one per line.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeSetBlockedWords<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    words: JString<'local>,
) {
    guarded((), || {
        let Some(words) = from_java(&mut env, &words) else { return };
        shared::write().set_blocked_words(words.lines());
    });
}
