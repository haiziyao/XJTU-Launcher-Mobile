//! Shared offline timetable for native bridge checks.
use crate::timetable::{Error, Lesson, Week, normalize};
use chrono::{Days, NaiveDate};
use xjtu_login_core::service::{Class, DateRange};

pub fn demo_week(epoch_day: i64) -> Result<Vec<Lesson>, Error> {
    let monday = i32::try_from(epoch_day)
        .ok()
        .and_then(NaiveDate::from_epoch_days)
        .ok_or(Error::InvalidDate)?;
    let week = Week::containing(monday)?;
    if monday != week.monday {
        return Err(Error::InvalidDate);
    }
    let first = NaiveDate::from_ymd_opt(2026, 9, 7).unwrap();
    let number = (monday - first).num_weeks() + 1;
    if !(1..=20).contains(&number) {
        return Ok(vec![]);
    }

    let mut rows = vec![];
    let mut add = |day, start, course: &str, room: &str| {
        rows.push(Class {
            date: monday + Days::new(day),
            start,
            end: start + 1,
            course: course.into(),
            room: Some(room.into()),
            teacher: None,
        });
    };
    add(0, 1, "数据结构", "东三 302");
    add(0, 5, "线性代数", "西一 405");
    add(1, 3, "大学物理", "东二 102");
    add(1, 7, "体育", "南区 操场");
    add(2, 3, "高等数学", "东二 201");
    add(2, 5, "计算机网络", "中二 3201");
    add(3, 1, "线性代数", "西一 405");
    add(3, 7, "数据结构", "东三 302");
    add(4, 3, "高等数学", "东二 201");
    if number % 2 == 0 {
        add(2, 9, "大学英语", "主楼 C205");
        add(3, 3, "大学英语", "主楼 C205");
        add(4, 5, "大学物理", "东二 102");
    } else {
        add(1, 1, "计算机网络", "中二 3201");
        add(5, 5, "大学英语", "主楼 C205");
    }
    let range = DateRange::new(monday, week.sunday).map_err(|_| Error::InvalidDate)?;
    normalize(rows, range)
}
