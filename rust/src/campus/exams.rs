use serde_json::{Value, json};
use xjtu_login_core::service::Exam;

pub(super) fn exam(e: Exam) -> Value {
    json!({
        "course": e.course, "date": e.date, "time": e.time,
        "location": e.location, "seat": e.seat
    })
}
