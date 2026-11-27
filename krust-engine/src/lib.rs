use jni::objects::JClass;
use jni::sys::{jboolean, jint, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

// JNI symbol name must strictly mirror `com.iannox.kibo.KrustBridge`.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_shouldReturnToMainLayout(
    _env: JNIEnv,
    _class: JClass,
    codepoint: jint,
) -> jboolean {
    match char::from_u32(codepoint as u32) {
        Some('\'' | ' ') => JNI_TRUE,
        _ => JNI_FALSE,
    }
}