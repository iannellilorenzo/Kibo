//! Glide decoding and the calibration recorded from the user's own swipes.

use jni::objects::{JFloatArray, JObject, JString};
use jni::sys::{jint, jobjectArray, jstring};
use jni::JNIEnv;

use super::{from_java, guarded, points_from_java, to_java, to_java_strings};
use crate::predictor::shared;

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeDecodeGlide<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    xs: JFloatArray<'local>,
    ys: JFloatArray<'local>,
    prev_word: JString<'local>,
    max_results: jint,
) -> jobjectArray {
    guarded(std::ptr::null_mut(), || {
        let prev = from_java(&mut env, &prev_word).unwrap_or_default();
        let (xs, ys) = points_from_java(&env, &xs, &ys);
        let words = shared::read().decode_glide(&xs, &ys, &prev, max_results.max(0) as usize);
        to_java_strings(&mut env, &words)
    })
}

/// The word a swipe read as `written` should have been, now that `next` follows it: one of its other
/// readings, a line each, or null to leave it.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeReviseGlide<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    xs: JFloatArray<'local>,
    ys: JFloatArray<'local>,
    prev_word: JString<'local>,
    written: JString<'local>,
    others: JString<'local>,
    next: JString<'local>,
) -> jstring {
    guarded(std::ptr::null_mut(), || {
        let mut text = |s: &JString| from_java(&mut env, s).unwrap_or_default();
        let (prev, written, others, next) = (text(&prev_word), text(&written), text(&others), text(&next));
        let others: Vec<&str> = others.lines().collect();
        let (xs, ys) = points_from_java(&env, &xs, &ys);
        let revised = shared::read().revise_glide(&xs, &ys, &prev, &written, &others, &next);
        revised.map_or(std::ptr::null_mut(), |word| to_java(&env, word))
    })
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
    guarded(std::ptr::null_mut(), || {
        let samples = from_java(&mut env, &samples).unwrap_or_default();
        let engine = shared::read().clone();
        let Some(cal) = engine.calibrate_glide(&samples) else { return std::ptr::null_mut() };
        to_java(&env, format!(
            "{}\t{}\t{}\t{}\t{}\t{}",
            u8::from(cal.changed),
            cal.before,
            cal.current,
            cal.after,
            cal.swipes,
            cal.spec
        ))
    })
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
    guarded(std::ptr::null_mut(), || {
        let lines = from_java(&mut env, &lines).unwrap_or_default();
        let mut out = String::with_capacity(lines.lines().count() * 16);
        for line in lines.lines() {
            let read = shared::read().read_recorded(line);
            if let Some((right, guess)) = read {
                out.push_str(if right { "1\t" } else { "0\t" });
                out.push_str(&guess);
            }
            out.push('\n');
        }
        to_java(&env, out)
    })
}

/// Applies a fit from nativeCalibrateGlide; "" restores the default weights.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeSetGlideCalibration<'local>(
    mut env: JNIEnv<'local>,
    _class: JObject<'local>,
    spec: JString<'local>,
) {
    guarded((), || {
        let spec = from_java(&mut env, &spec).unwrap_or_default();
        shared::write().set_glide_calibration(&spec);
    });
}
