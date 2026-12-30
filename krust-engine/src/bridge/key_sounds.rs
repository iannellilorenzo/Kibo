//! The sounds of the keys.

use jni::objects::{JIntArray, JObject, JShortArray};
use jni::sys::{jboolean, jfloat, jint, JNI_FALSE};
use jni::JNIEnv;

use super::guarded;
use crate::key_sounds;

/// The samples of all the sounds one after the other, each as long as `lengths` says.
fn samples_from_java(env: &JNIEnv, samples: &JShortArray, lengths: &JIntArray) -> Option<Vec<Vec<i16>>> {
    let mut all = vec![0i16; env.get_array_length(samples).ok()?.max(0) as usize];
    env.get_short_array_region(samples, 0, &mut all).ok()?;
    let mut each = vec![0i32; env.get_array_length(lengths).ok()?.max(0) as usize];
    env.get_int_array_region(lengths, 0, &mut each).ok()?;
    let mut all = all.into_iter();
    Some(each.into_iter().map(|length| all.by_ref().take(length.max(0) as usize).collect()).collect())
}

/// None at all lets go of the audio hardware.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeLoadKeySounds<'local>(
    env: JNIEnv<'local>,
    _class: JObject<'local>,
    samples: JShortArray<'local>,
    lengths: JIntArray<'local>,
) {
    guarded((), || key_sounds::load(samples_from_java(&env, &samples, &lengths).unwrap_or_default()))
}

/// False if this phone can not play them so.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeWakeKeySounds<'local>(
    _env: JNIEnv<'local>,
    _class: JObject<'local>,
) -> jboolean {
    guarded(JNI_FALSE, || key_sounds::wake().into())
}

#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativeRestKeySounds<'local>(_env: JNIEnv<'local>, _class: JObject<'local>) {
    guarded((), key_sounds::rest)
}

/// False when they have to be woken for it to be heard.
#[no_mangle]
pub extern "system" fn Java_com_iannox_kibo_KrustBridge_nativePlayKeySound<'local>(
    _env: JNIEnv<'local>,
    _class: JObject<'local>,
    sound: jint,
    volume: jfloat,
) -> jboolean {
    guarded(JNI_FALSE, || key_sounds::play(sound.max(0) as u32, volume).into())
}
