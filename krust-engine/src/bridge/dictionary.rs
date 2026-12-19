//! Loading, merging and inspecting the dictionaries, and the words the user blocks or adds.

use jni::objects::{JByteArray, JObject, JString};
use jni::sys::{jint, jstring};
use jni::JNIEnv;

use crate::predictor;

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
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeUnlearnWord<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    word: JString<'local>,
    boost: jint,
) {
    let text: String = match env.get_string(&word) {
        Ok(s) => s.into(),
        Err(_) => return,
    };
    if let Ok(mut engine) = predictor::global_predictor().write() {
        engine.unlearn_word(&text, boost.max(0) as u32);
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
