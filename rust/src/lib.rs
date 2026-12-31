//! Mobile bindings for XJTU Launcher.

#[cfg(feature = "live-services")]
mod campus;
#[cfg(feature = "live-services")]
mod charon;
#[cfg(feature = "live-services")]
pub mod dispatch;
#[cfg(feature = "android-bridge")]
mod jni;
#[cfg(feature = "live-services")]
mod session;
#[cfg(feature = "live-services")]
mod teaching;
pub mod timetable;

#[cfg(any(
    feature = "offline-demo",
    all(feature = "android-bridge", not(target_os = "android"))
))]
pub mod demo;
