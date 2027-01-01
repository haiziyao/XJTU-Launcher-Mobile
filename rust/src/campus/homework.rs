use crate::timetable::campus_time;
use chrono::{DateTime, NaiveDate, NaiveDateTime, TimeDelta, Utc};
use serde_json::{Value, json};
use xjtu_login_core::service::Todo;

#[derive(Eq, Ord, PartialEq, PartialOrd)]
enum Deadline {
    At(NaiveDateTime),
    Unknown,
}

// A date-only value can be sorted by day, but is not an exact instant.
fn exact_time(raw: &str) -> Option<NaiveDateTime> {
    let raw = raw.trim();
    if let Ok(at) = DateTime::parse_from_rfc3339(raw) {
        return campus_time(at.with_timezone(&Utc)).ok();
    }
    let local = raw.replace('T', " ").replace('/', "-");
    ["%Y-%m-%d %H:%M:%S%.f", "%Y-%m-%d %H:%M"]
        .into_iter()
        .find_map(|format| NaiveDateTime::parse_from_str(&local, format).ok())
}

fn deadline(raw: Option<&str>) -> Deadline {
    let raw = raw.unwrap_or("").trim();
    if let Some(at) = exact_time(raw) {
        return Deadline::At(at);
    }
    raw.replace('/', "-")
        .parse::<NaiveDate>()
        .ok()
        .and_then(|d| d.and_hms_nano_opt(23, 59, 59, 999_999_999))
        .map_or(Deadline::Unknown, Deadline::At)
}

pub(super) fn ordered(mut items: Vec<Todo>) -> Vec<Todo> {
    items.sort_by_cached_key(|t| deadline(t.end_time.as_deref()));
    items
}

pub(super) fn homework(t: Todo) -> Value {
    // Publish instants, not a flag that would go stale in either client's cache.
    let end = t
        .end_time
        .as_deref()
        .and_then(exact_time)
        .and_then(|local| local.checked_sub_signed(TimeDelta::hours(8)))
        .map(|utc| utc.and_utc().timestamp_millis());
    json!({
        "id": t.id, "title": t.title, "course": t.course_name,
        "endTime": t.end_time, "kind": t.kind,
        "endAtMs": end, "dueSoonAtMs": end.map(|ms| ms - TimeDelta::hours(48).num_milliseconds())
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn item(id: u64, course: &str, end_time: &str) -> Todo {
        Todo {
            id,
            title: "练习一".into(),
            course_name: Some(course.into()),
            end_time: (!end_time.is_empty()).then(|| end_time.into()),
            course_id: None,
            kind: None,
        }
    }

    #[test]
    fn orders_by_instant_not_text_and_keeps_ties_and_missing_rows() {
        let list = ordered(vec![
            item(1, "物理", "2027-01-03 12:00"),
            item(2, "数学", ""),
            item(3, "数学", "2027-01-01T16:05:00.000Z"),
            item(4, "数学", "2027-01-02T00:05:00+08:00"),
            item(5, "物理", "2027-01-02 00:01:00"),
            item(6, "英语", "2027-01-02"),
            item(7, "化学", "另行通知"),
        ]);
        assert_eq!(
            list.iter().map(|x| x.id).collect::<Vec<_>>(),
            [5, 3, 4, 6, 1, 2, 7]
        );
        let rows: Vec<_> = list.into_iter().map(homework).collect();
        assert_eq!(rows[0]["course"], "物理");
        assert_eq!(rows[1]["course"], "数学");
        assert_eq!(rows[1]["endTime"], "2027-01-01T16:05:00.000Z");
        assert_eq!(rows[1]["endAtMs"], rows[2]["endAtMs"]);
        for i in [3, 5, 6] {
            assert!(rows[i]["endAtMs"].is_null() && rows[i]["dueSoonAtMs"].is_null());
        }
    }

    #[test]
    fn exactly_48_hours_even_over_year_boundary() {
        let row = homework(item(8, "物理", "2027-01-02T00:05:00"));
        let instant = |s: &str| s.parse::<DateTime<Utc>>().unwrap().timestamp_millis();
        assert_eq!(row["dueSoonAtMs"], instant("2026-12-30T16:05:00Z"));
        assert_eq!(row["endAtMs"], instant("2027-01-01T16:05:00Z"));
    }
}
