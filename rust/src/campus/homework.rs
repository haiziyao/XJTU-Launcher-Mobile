use serde_json::{Value, json};
use xjtu_login_core::service::Todo;

pub(super) fn homework(t: Todo) -> Value {
    json!({
        "id": t.id, "title": t.title, "course": t.course_name,
        "endTime": t.end_time, "kind": t.kind
    })
}
