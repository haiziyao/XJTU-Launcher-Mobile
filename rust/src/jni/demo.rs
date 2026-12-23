use crate::timetable::Error;
#[cfg(test)]
use chrono::NaiveDate;
use jni::{
    JNIEnv,
    objects::JObject,
    sys::{jlong, jstring},
};
use serde_json::{Value, json};

fn demo_week(epoch_day: i64) -> Result<Value, Error> {
    Ok(crate::demo::demo_week(epoch_day)?
        .into_iter()
        .map(|l| {
            json!({
                "title": l.name, "room": l.room.unwrap_or_default(), "date": l.date.to_string(),
                "start": l.start, "end": l.end,
            })
        })
        .collect())
}

#[unsafe(no_mangle)]
extern "system" fn Java_cn_xjtu_launcher_Bridge_demoWeek(
    mut env: JNIEnv,
    _receiver: JObject,
    epoch_day: jlong,
) -> jstring {
    let result = std::panic::catch_unwind(|| demo_week(epoch_day).map(|v| v.to_string()));
    match result {
        Ok(Ok(data)) => match env.new_string(data) {
            Ok(s) => return s.into_raw(),
            Err(_) => return std::ptr::null_mut(), // JVM allocation exception pending.
        },
        Ok(Err(Error::InvalidDate)) => {
            let _ = env.throw_new("java/lang/IllegalArgumentException", "Invalid Monday");
        }
        _ => {
            let _ = env.throw_new("java/lang/IllegalStateException", "Timetable unavailable");
        }
    }
    std::ptr::null_mut()
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn demo_dates_and_order() {
        let day = i64::from(NaiveDate::from_ymd_opt(2026, 9, 7).unwrap().to_epoch_days());
        assert_eq!(demo_week(day - 7), Ok(json!([])));
        assert_eq!(demo_week(day + 140), Ok(json!([])));
        assert_eq!(demo_week(day + 1), Err(Error::InvalidDate));
        assert_eq!(demo_week(i64::MAX), Err(Error::InvalidDate));
        assert_eq!(
            demo_week(day).unwrap()[2],
            json!({
                "date":"2026-09-08","start":1,"end":2,"room":"中二 3201","title":"计算机网络"
            })
        );
        assert_eq!(demo_week(day + 7).unwrap()[2]["start"], 3);
    }
}
