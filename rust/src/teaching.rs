//! Local bell schedule shared by the two mobile bridges. No server or session involved.
//! https://jwc.xjtu.edu.cn/xxfw/zxsj.htm
use crate::timetable::Error;
use chrono::{Datelike, NaiveDate, NaiveDateTime, Timelike};
use serde_json::{Value, json};

// Beijing minutes since midnight. Periods 11–16 can be stored, but have no published bells.
fn periods(date: NaiveDate) -> [[u32; 2]; 10] {
    let summer = (5..=9).contains(&date.month());
    [480, 540, 610, 670, 840, 900, 970, 1030, 1150, 1210].map(|winter| {
        let start = winter + if summer && winter >= 840 { 30 } else { 0 };
        [start, start + 50]
    })
}

/// Input courses are [first, last] period pairs **for this date**, after local edits.
/// Output indices refer to that list, including ties. Never send course names or locations.
pub(crate) fn day(request: &Value, now: NaiveDateTime) -> Result<Value, Error> {
    let date = request["date"]
        .as_str()
        .and_then(|s| s.parse::<NaiveDate>().ok())
        .ok_or(Error::InvalidDate)?;
    let courses = request["courses"].as_array().ok_or(Error::Rejected)?;
    let bells = periods(date);
    let minute = now.time().num_seconds_from_midnight() / 60;
    let today = date == now.date();
    let mut active = Vec::new();
    let mut next = Vec::new();
    let mut first = None;
    for (index, span) in courses.iter().enumerate() {
        let pair = span
            .as_array()
            .filter(|p| p.len() == 2)
            .ok_or(Error::Rejected)?;
        let start = pair[0].as_u64().ok_or(Error::Rejected)?;
        let end = pair[1].as_u64().ok_or(Error::Rejected)?;
        if start == 0 || end < start || end > 16 {
            return Err(Error::Rejected);
        }
        if !today || start > bells.len() as u64 {
            continue;
        }
        // A 9–11 lesson has bells for 9 and 10. Keep its full span for the finished check.
        let known_end = (end as usize).min(bells.len());
        // A double-period class is "next", not in progress, during its short break.
        for &[from, to] in &bells[start as usize - 1..known_end] {
            if minute >= to {
                continue;
            }
            if minute >= from {
                active.push(index);
            } else if first.is_none_or(|t| from <= t) {
                if first != Some(from) {
                    next.clear();
                    first = Some(from);
                }
                next.push(index);
            }
            break;
        }
    }
    if !active.is_empty() {
        next.clear();
    }
    let focus_period = if !active.is_empty() {
        bells
            .iter()
            .position(|&[from, to]| (from..to).contains(&minute))
    } else {
        bells.iter().position(|&[from, _]| Some(from) == first)
    }
    .map(|i| i + 1);
    let finished = today
        && !courses.is_empty()
        && focus_period.is_none()
        && courses
            .iter()
            .all(|span| span[1].as_u64().is_some_and(|n| n <= bells.len() as u64));
    let room_start = match date.cmp(&now.date()) {
        std::cmp::Ordering::Less => None,
        std::cmp::Ordering::Greater => Some(1),
        std::cmp::Ordering::Equal => bells
            .iter()
            .skip(1)
            .step_by(2)
            .position(|second| minute < second[1])
            .map(|i| 2 * i + 1),
    };
    Ok(json!({
        "status": "ok", "date": date.to_string(), "periods": bells,
        "active": active, "next": next, "roomStart": room_start,
        "focusPeriod": focus_period, "finished": finished
    }))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn plan(at: &str, spans: Value) -> Value {
        day(
            &json!({"date":"2026-12-24","courses":spans}),
            format!("2026-12-24T{at}").parse().unwrap(),
        )
        .unwrap()
    }

    #[test]
    fn break_and_unknown_periods_do_not_claim_the_day_has_ended() {
        let pair = json!([[5, 6]]);
        assert_eq!(plan("14:00:00", pair.clone())["focusPeriod"], 5);
        let pause = plan("14:50:00", pair.clone());
        assert_eq!(pause["focusPeriod"], 6);
        assert_eq!(pause["finished"], false);
        assert_eq!(plan("15:50:00", pair)["finished"], true);
        assert_eq!(plan("21:08:00", json!([[11, 12]]))["finished"], false);
        assert_eq!(plan("21:08:00", json!([]))["finished"], false);
    }

    #[test]
    fn a_lesson_ending_at_eleven_keeps_its_known_periods_only() {
        let spans = json!([[11, 11], [9, 11]]);
        let check = |at, active: &[u64], next: &[u64], period| {
            let p = plan(at, spans.clone());
            assert_eq!(p["active"], json!(active), "{at}");
            assert_eq!(p["next"], json!(next), "{at}");
            assert_eq!(p["focusPeriod"], period, "{at}");
            assert_eq!(p["finished"], false, "{at}");
        };
        check("19:09:59", &[], &[1], json!(9));
        check("19:10:00", &[1], &[], json!(9));
        check("20:00:00", &[], &[1], json!(10));
        check("20:10:00", &[1], &[], json!(10));
        check("21:00:00", &[], &[], Value::Null);
        let late = plan("21:08:00", json!([[9, 11]]));
        assert_eq!(late["finished"], false);
        assert_eq!(late["roomStart"], Value::Null);
    }

    #[test]
    fn uses_current_or_next_course_not_first_or_source_order() {
        let spans = json!([[1, 2], [7, 8], [5, 6], [5, 5], [11, 12]]);
        let check = |at, active: &[u64], next: &[u64], room| {
            let p = plan(at, spans.clone());
            assert_eq!(p["active"], json!(active), "{at}");
            assert_eq!(p["next"], json!(next), "{at}");
            assert_eq!(p["roomStart"], room, "{at}");
        };
        check("07:59:59", &[], &[0], json!(1));
        check("08:00:00", &[0], &[], json!(1));
        check("08:50:00", &[], &[0], json!(1));
        check("09:50:00", &[], &[2, 3], json!(3));
        check("12:30:00", &[], &[2, 3], json!(5));
        check("14:38:00", &[2, 3], &[], json!(5));
        check("14:50:00", &[], &[2], json!(5));
        check("15:50:00", &[], &[1], json!(7));
        check("18:00:00", &[], &[], json!(9));
        check("21:00:00", &[], &[], Value::Null);
        let sports = plan("14:38:00", json!([[1, 2], [7, 8]]));
        assert_eq!(sports["next"], json!([1]));
        assert_eq!(sports["active"], json!([]));
    }

    #[test]
    fn seasonal_boundaries_use_local_dates_and_bells() {
        for (date, shift) in [
            ("2026-04-30", 0),
            ("2026-05-01", 30),
            ("2026-09-30", 30),
            ("2026-10-01", 0),
        ] {
            let p = day(
                &json!({"date":date,"courses":[[5,6]]}),
                format!("{date}T14:00:00").parse().unwrap(),
            )
            .unwrap();
            assert_eq!(p["periods"][0], json!([480, 530]));
            assert_eq!(p["periods"][4], json!([840 + shift, 890 + shift]));
            assert_eq!(p["periods"][9], json!([1210 + shift, 1260 + shift]));
            assert_eq!(p["active"] == json!([0]), shift == 0);
            assert_eq!(p["next"] == json!([0]), shift != 0);
        }
    }

    #[test]
    fn browsing_other_days_is_not_live_and_midnight_is_beijing() {
        let now = crate::timetable::campus_time("2026-12-31T16:00:00Z".parse().unwrap()).unwrap();
        for (date, next, room) in [
            ("2026-12-31", json!([]), Value::Null),
            ("2027-01-01", json!([0]), json!(1)),
            ("2027-01-02", json!([]), json!(1)),
        ] {
            let p = day(&json!({"date":date,"courses":[[1,2]]}), now).unwrap();
            assert_eq!(p["active"], json!([]));
            assert_eq!(p["next"], next);
            assert_eq!(p["roomStart"], room);
        }
    }

    #[test]
    fn malformed_ranges_are_rejected_without_reindexing() {
        let now = "2026-12-24T09:10:00".parse().unwrap();
        for span in [
            json!([0, 1]),
            json!([2, 1]),
            json!([16, 17]),
            json!([1]),
            json!([-1, 2]),
        ] {
            assert_eq!(
                day(&json!({"date":"2026-12-24","courses":[span]}), now),
                Err(Error::Rejected)
            );
        }
        let p = plan("09:10:00", json!([[11, 16], [1, 2]]));
        assert_eq!(p["active"], json!([1]));
        assert_eq!(p["next"], json!([]));
    }
}
