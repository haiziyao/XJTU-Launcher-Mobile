use crate::timetable::campus_time;
use chrono::{NaiveDate, NaiveDateTime, NaiveTime, TimeDelta, Utc};
use serde_json::{Value, json};
use std::cmp::Reverse;
use xjtu_login_core::service::Exam;

#[derive(PartialEq, Eq, PartialOrd, Ord)]
enum Order {
    Active(NaiveTime),
    Upcoming(NaiveDate, TimeOfDay),
    Undated,
    Finished(Reverse<(NaiveDate, Option<NaiveTime>)>),
}

#[derive(PartialEq, Eq, PartialOrd, Ord)]
enum TimeOfDay {
    Known(NaiveTime),
    Unconfirmed,
}

fn date_prefix(raw: &str) -> Option<NaiveDate> {
    raw.trim().get(..10)?.replace('/', "-").parse().ok()
}

fn clock(raw: &str) -> Option<NaiveTime> {
    let raw = raw.trim();
    NaiveTime::parse_from_str(raw, "%H:%M")
        .or_else(|_| NaiveTime::parse_from_str(raw, "%H:%M:%S"))
        .ok()
}

fn times(e: &Exam, day: NaiveDate) -> (Option<NaiveTime>, Option<NaiveTime>) {
    let raw = e.time.as_deref().unwrap_or("").trim();
    let raw = if date_prefix(raw) == Some(day) {
        &raw[10..]
    } else {
        raw
    };
    let time = raw
        .split(['(', '（'])
        .next()
        .unwrap_or("")
        .replace('：', ":");
    let mut times = time.splitn(2, ['-', '–', '—', '~', '～', '至', '－']);
    let start = times.next().and_then(clock);
    let end = times
        .next()
        .and_then(clock)
        .filter(|&t| start.is_some_and(|s| s < t));
    (start, end)
}

fn order(e: &Exam, now: NaiveDateTime) -> Order {
    let Some(day) = date_prefix(&e.date) else {
        return Order::Undated;
    };
    let (start, end) = times(e, day);
    if day < now.date() || (day == now.date() && end.is_some_and(|t| t <= now.time())) {
        return Order::Finished(Reverse((day, end.or(start))));
    }
    if let (Some(s), Some(t)) = (start, end)
        && day == now.date()
        && (s..t).contains(&now.time())
    {
        return Order::Active(s);
    }
    // No end time means we cannot safely hide a same-day exam.
    Order::Upcoming(day, start.map_or(TimeOfDay::Unconfirmed, TimeOfDay::Known))
}

pub(super) fn rows(items: Vec<Exam>) -> Vec<Value> {
    rows_at(items, campus_time(Utc::now()).ok())
}

// Term queries and the agenda use the same time boundaries. Only presentation
// cards suppress the machine timestamps, never the records used by the clients.
fn rows_at(mut items: Vec<Exam>, now: Option<NaiveDateTime>) -> Vec<Value> {
    if let Some(now) = now {
        items.sort_by_cached_key(|e| order(e, now));
    }
    items
        .into_iter()
        .map(|e| {
            let mut row = json!({
                "course": e.course, "date": e.date, "time": e.time,
                "location": e.location, "seat": e.seat
            });
            if let Some(day) = date_prefix(&e.date) {
                let millis = |time: Option<NaiveTime>| {
                    time.and_then(|t| day.and_time(t).checked_sub_signed(TimeDelta::hours(8)))
                        .map(|utc| utc.and_utc().timestamp_millis())
                };
                let (start, end) = times(&e, day);
                row["startAtMs"] = json!(millis(start));
                row["endAtMs"] = json!(millis(end));
            }
            row
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn item(name: &str, date: &str, time: &str) -> Exam {
        Exam {
            course: name.into(),
            date: date.into(),
            time: (!time.is_empty()).then(|| time.into()),
            location: None,
            seat: Some("012".into()),
        }
    }

    #[test]
    fn closest_first_across_years_and_finished_last() {
        let now = "2026-12-24T14:38:00".parse().unwrap();
        let items = vec![
            item("远", "2027-01-15", "8:00-10:00"),
            item("早", "2026-12-24", "09:00–11:00（第 1 场）"),
            item("未知", "另行通知", ""),
            item("时间待定", "2027-01-04", ""),
            item("近", "2027/01/04 00:00:00", "9:00-11:00"),
            item("历史", "2026-12-23", ""),
            item("下午", "2026-12-24", "2026-12-24 15:00 至 17:00"),
            item("当前", "2026-12-24", "2026/12/24 14：00～16：00"),
        ];
        let list = rows_at(items, Some(now));
        assert_eq!(
            list.iter()
                .map(|e| e["course"].as_str().unwrap())
                .collect::<Vec<_>>(),
            ["当前", "下午", "近", "时间待定", "远", "未知", "早", "历史"]
        );
        assert_eq!(list[0]["seat"], "012");
        assert_eq!(list[0]["time"], "2026/12/24 14：00～16：00");
        assert!(list[3]["time"].is_null());
        assert!(list[3]["endAtMs"].is_null());
        assert_eq!(
            list[0]["startAtMs"],
            "2026-12-24T06:00:00Z"
                .parse::<chrono::DateTime<Utc>>()
                .unwrap()
                .timestamp_millis()
        );
        assert_eq!(
            list[0]["endAtMs"],
            "2026-12-24T08:00:00Z"
                .parse::<chrono::DateTime<Utc>>()
                .unwrap()
                .timestamp_millis()
        );
    }

    #[test]
    fn shared_exam_records_preserve_known_times_and_leave_unknown_ends_unset() {
        let exam = |time| rows(vec![item("考试", "2026-12-24", time)]).remove(0);
        let day = NaiveDate::from_ymd_opt(2026, 12, 24).unwrap();
        let utc = |hour| {
            day.and_hms_opt(hour, 0, 0)
                .unwrap()
                .and_utc()
                .timestamp_millis()
        };
        let scheduled = exam("09:00-11:00");
        assert_eq!(scheduled["startAtMs"], utc(1));
        assert_eq!(scheduled["endAtMs"], utc(3));
        let open_end = exam("09:00");
        assert_eq!(open_end["startAtMs"], utc(1));
        assert!(open_end["endAtMs"].is_null());
        assert!(exam("时间待定")["startAtMs"].is_null());
    }

    #[test]
    fn start_inclusive_end_exclusive_and_uncertain_times_preserved() {
        let at = |time| format!("2026-12-24T{time}:00").parse().unwrap();
        let check = |span| item("考试", "2026-12-24", span);
        let e = check("09:00:00-11:00:00(星期四)");
        assert!(matches!(order(&e, at("09:00")), Order::Active(_)));
        assert!(matches!(order(&e, at("11:00")), Order::Finished(_)));
        for raw in ["", "09:00", "09:00-08:00", "另行通知", "99:00-11:00"] {
            assert!(matches!(
                order(&check(raw), at("12:00")),
                Order::Upcoming(..)
            ));
        }
    }
}
