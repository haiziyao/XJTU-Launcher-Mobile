//! Apple bindings for live services and offline timetable checks.
use std::sync::{
    Arc,
    atomic::{AtomicUsize, Ordering},
};
use tokio_util::sync::CancellationToken;
use xjtu_launcher_mobile::{demo, timetable::Error};

uniffi::setup_scaffolding!();

#[derive(uniffi::Record)]
pub struct DemoLesson {
    pub date: String,
    pub title: String,
    pub room: Option<String>,
    pub start: u8,
    pub end: u8,
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum WeekError {
    #[error("Expected a valid Monday")]
    InvalidMonday,
    #[error("Cancelled")]
    Cancelled,
    #[error("Timetable unavailable")]
    Unavailable,
}

#[derive(uniffi::Object, Default)]
pub struct WeekRequest {
    cancel: CancellationToken,
    active: AtomicUsize,
}

struct InFlight<'a>(&'a AtomicUsize);
impl Drop for InFlight<'_> {
    fn drop(&mut self) {
        self.0.fetch_sub(1, Ordering::SeqCst);
    }
}

#[uniffi::export]
impl WeekRequest {
    #[uniffi::constructor]
    pub fn new() -> Arc<Self> {
        Arc::new(Self::default())
    }

    pub fn cancel(&self) {
        self.cancel.cancel();
    }

    pub fn is_active(&self) -> bool {
        self.active.load(Ordering::SeqCst) != 0
    }

    pub async fn demo_week(
        &self,
        epoch_day: i64,
        latency_ms: u32,
    ) -> Result<Vec<DemoLesson>, WeekError> {
        self.active.fetch_add(1, Ordering::SeqCst);
        let _guard = InFlight(&self.active);
        if latency_ms != 0 {
            let wait =
                futures_timer::Delay::new(std::time::Duration::from_millis(latency_ms.into()));
            self.cancel
                .run_until_cancelled(wait)
                .await
                .ok_or(WeekError::Cancelled)?;
        }
        if self.cancel.is_cancelled() {
            return Err(WeekError::Cancelled);
        }
        let lessons = demo::demo_week(epoch_day).map_err(|e| match e {
            Error::InvalidDate => WeekError::InvalidMonday,
            _ => WeekError::Unavailable,
        })?;
        Ok(lessons
            .into_iter()
            .map(|l| DemoLesson {
                date: l.date.to_string(),
                title: l.name,
                room: l.room,
                start: l.start,
                end: l.end,
            })
            .collect())
    }
}

/// Service errors travel inside the same envelope as Android.
#[uniffi::export]
pub async fn mobile_request(json: String) -> Result<String, WeekError> {
    Ok(xjtu_launcher_mobile::dispatch::request_json(json).await)
}
