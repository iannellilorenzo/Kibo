//! JNI entry points for KrustBridge, one module per area.

use std::panic::{catch_unwind, AssertUnwindSafe};

use jni::objects::{JFloatArray, JObject, JString};
use jni::sys::{jobjectArray, jstring};
use jni::JNIEnv;

mod dictionary;
mod glide;
mod key_sounds;
mod keyboard;
mod prediction;

/// Runs the body of an entry point into the word engine. A panic that left it would end the app,
/// and a dictionary file that causes one would do so at every start: the call answers `fallback`.
fn guarded<T>(fallback: T, body: impl FnOnce() -> T) -> T {
    catch_unwind(AssertUnwindSafe(body)).unwrap_or(fallback)
}

fn from_java(env: &mut JNIEnv, text: &JString) -> Option<String> {
    env.get_string(text).ok().map(String::from)
}

fn to_java(env: &JNIEnv, text: impl AsRef<str>) -> jstring {
    env.new_string(text).map_or(std::ptr::null_mut(), |s| s.into_raw())
}

/// The points of two parallel arrays; empty when they cannot be read.
fn points_from_java(env: &JNIEnv, xs: &JFloatArray, ys: &JFloatArray) -> (Vec<f32>, Vec<f32>) {
    let len = |array| env.get_array_length(array).unwrap_or(0).max(0) as usize;
    let count = len(xs).min(len(ys));
    let (mut x_buf, mut y_buf) = (vec![0.0; count], vec![0.0; count]);
    if env.get_float_array_region(xs, 0, &mut x_buf).is_err() || env.get_float_array_region(ys, 0, &mut y_buf).is_err() {
        return (Vec::new(), Vec::new());
    }
    (x_buf, y_buf)
}

fn to_java_strings(env: &mut JNIEnv, items: &[String]) -> jobjectArray {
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

#[cfg(test)]
mod tests {
    use super::guarded;

    #[test]
    fn a_panic_answers_the_fallback() {
        assert_eq!(guarded(-1, || 3), 3);
        assert_eq!(guarded(-1, || panic!("bad dictionary")), -1);
    }
}
