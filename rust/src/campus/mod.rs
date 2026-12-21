//! Campus queries. Explicit library writes use a separate confirmation path. Return only the fields the UI renders.
use crate::timetable::Error;
use serde_json::{Value, json};
use xjtu_login_core::service::{self, Services};

mod grades;
pub(crate) mod tools;
use grades::grade;
mod exams;
use exams::exam;
mod homework;
use homework::homework;
pub(crate) async fn fetch(services: &Services, kind: &str) -> Result<Value, Error> {
    let rows = match kind {
        "grades" => services
            .academic()
            .grades()
            .await
            .map(|v| v.into_iter().map(grade).collect::<Vec<_>>()),
        "exams" => services
            .academic()
            .exams()
            .await
            .map(|v| v.into_iter().map(exam).collect()),
        "homework" => services
            .learning()
            .todos()
            .await
            .map(|v| v.into_iter().map(homework).collect()),
        _ => return Err(Error::Rejected),
    };
    match rows {
        Ok(items) => Ok(json!({"status":"ok","items":items})),
        Err(service::Error::Unsupported(_)) => Ok(json!({"status":"error","code":"Unsupported"})),
        Err(service::Error::UnsupportedRoute) => {
            Ok(json!({"status":"error","code":"UnsupportedRoute"}))
        }
        // Only attendance.classes() can interpret Input as a missing semester.
        Err(service::Error::Input(_)) => Err(Error::Rejected),
        Err(error) => Err(Error::from_classes(error)),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use xjtu_login_core::service::{Exam, Grade, Todo};
    use xjtu_login_core::{Account, AccountContext};

    #[test]
    fn campus_rows_preserve_nullable_fields_and_text_scores() {
        let g = grade(Grade {
            course: "课程".into(),
            code: None,
            term: "2026-2027-1".into(),
            credits: Some(1.5),
            score: Some("通过".into()),
            gpa: None,
            passed: Some(true),
        });
        assert_eq!(g["score"], "通过");
        assert_eq!(g["credits"], 1.5);
        assert!(g["gpa"].is_null());
        let e = exam(Exam {
            course: "课程".into(),
            date: "2026-12-10".into(),
            time: None,
            location: None,
            seat: Some("001".into()),
        });
        assert_eq!(e["seat"], "001");
        let t = homework(Todo {
            id: 8,
            title: "练习".into(),
            course_id: None,
            course_name: Some("课程".into()),
            end_time: Some("2026-12-10T16:00:00Z".into()),
            kind: None,
        });
        assert_eq!(t["course"], "课程");
        assert_eq!(t["endTime"], "2026-12-10T16:00:00Z");
    }

    #[tokio::test]
    async fn unsupported_academic_identity_never_falls_back_to_undergraduate() {
        let ctx = AccountContext::builder(Account::new("synthetic", "example".into()).unwrap())
            .device_name("mock")
            .build()
            .unwrap();
        let graduate = ctx.services().postgraduate();
        for kind in ["grades", "exams"] {
            assert_eq!(
                fetch(&graduate, kind).await.unwrap(),
                json!({"status":"error","code":"Unsupported"})
            );
        }
        assert_eq!(fetch(&graduate, "unknown").await, Err(Error::Rejected));
    }
}
