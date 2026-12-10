//! Glide decoding and the calibration recorded from the user's own swipes.

use jni::objects::{JObject, JString};
use jni::sys::jstring;
use jni::JNIEnv;

use super::to_java_strings;
use crate::predictor;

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
