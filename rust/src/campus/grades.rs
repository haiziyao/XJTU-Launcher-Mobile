use serde_json::{Value, json};
use xjtu_login_core::service::Grade;

pub(super) fn grade(g: Grade) -> Value {
    json!({
        "course": g.course, "code": g.code, "term": g.term, "credits": g.credits,
        "score": g.score, "gpa": g.gpa, "passed": g.passed
    })
}
