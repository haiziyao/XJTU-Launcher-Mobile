//! Keep the Java entry point stable across Kotlin source reorganizations.
#[cfg(not(target_os = "android"))]
mod demo;

use crate::dispatch::{RUNTIME, request};
use crate::{session::failure, timetable::Error};
use jni::{
    JNIEnv,
    objects::{JObject, JString},
    sys::jstring,
};
use zeroize::Zeroizing;
#[unsafe(no_mangle)]
extern "system" fn Java_cn_xjtu_launcher_LiveBridge_request(
    mut env: JNIEnv,
    _receiver: JObject,
    input: JString,
) -> jstring {
    let Ok(raw) = env.get_string(&input) else {
        return std::ptr::null_mut();
    };
    let body = Zeroizing::new(String::from(raw));
    let result = std::panic::catch_unwind(|| {
        let value = serde_json::from_str(&body).map_err(|_| Error::Rejected)?;
        drop(body);
        RUNTIME
            .as_ref()
            .map_err(|_| Error::Unavailable)?
            .block_on(request(value))
    })
    .unwrap_or(Err(Error::Unavailable))
    .unwrap_or_else(failure);
    env.new_string(result.to_string())
        .map(JString::into_raw)
        .unwrap_or(std::ptr::null_mut())
}
