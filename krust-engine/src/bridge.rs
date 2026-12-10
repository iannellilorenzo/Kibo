//! JNI entry points for KrustBridge, one module per area.

use jni::objects::JObject;
use jni::JNIEnv;

mod dictionary;
mod glide;
mod keyboard;
mod prediction;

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
