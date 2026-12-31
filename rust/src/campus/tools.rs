//! Read-only campus tools. Only fixed school endpoints and display fields cross this boundary.
use crate::timetable::{Error, campus_date};
use chrono::{DateTime, Datelike, NaiveDate, Utc};
use serde_json::{Value, json};
use std::time::SystemTime;
use xjtu_login_core::{
    Requester,
    service::{self, DateRange, FreeRoom, RoomWindow, Services},
};

pub(crate) async fn query(
    s: &Services,
    client: &Requester,
    kind: &str,
    p: &Value,
) -> Result<Value, Error> {
    response(kind, read(s, client, kind, p).await)
}

pub(crate) fn response(kind: &str, result: service::Result<Value>) -> Result<Value, Error> {
    match result {
        Err(service::Error::OutcomeUnknown(_)) => {
            Ok(json!({"status":"error","code":"OutcomeUnknown"}))
        }
        Err(service::Error::DraftExpired(_)) => Ok(json!({"status":"error","code":"DraftExpired"})),
        Err(service::Error::Business { code, .. }) => {
            Ok(json!({"status":"error","code":"Business","businessCode":code}))
        }
        Ok(data) => Ok(json!({"status":"ok","data":data})),
        Err(service::Error::Unsupported("大附件")) => {
            Ok(json!({"status":"error","code":"AttachmentSize"}))
        }
        Err(service::Error::Unsupported(_)) => Ok(json!({"status":"error","code":"Unsupported"})),
        Err(service::Error::UnsupportedRoute) => {
            Ok(json!({"status":"error","code":"UnsupportedRoute"}))
        }
        Err(service::Error::Authorization("图书馆")) => {
            Ok(json!({"status":"error","code":"LibraryLogin"}))
        }
        Err(service::Error::Request(xjtu_login_core::Error::Http(_, status)))
            if matches!(kind, "areas" | "seats")
                && matches!(status.as_u16(), 301..=303 | 307 | 308 | 401 | 403) =>
        {
            let code = if status.as_u16() == 403 {
                "LibraryDenied"
            } else {
                "LibraryLogin"
            };
            Ok(json!({"status":"error","code":code}))
        }
        Err(service::Error::Schema("教室选项")) => {
            Ok(json!({"status":"error","code":"RoomOptions"}))
        }
        Err(service::Error::Input(_)) => Err(Error::Rejected),
        Err(e) => Err(Error::from_classes(e)),
    }
}

fn field(v: &Value) -> String {
    match v {
        Value::String(text) => text.trim().to_owned(),
        Value::Number(n) => n.to_string(),
        _ => String::new(),
    }
}

fn code(v: &Value) -> service::Result<&str> {
    v.as_str()
        .filter(|s| {
            !s.is_empty()
                && s.len() <= 64
                && s.bytes()
                    .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_'))
        })
        .ok_or(service::Error::Input("区域代码"))
}

async fn options(client: &Requester, table: &str) -> service::Result<Vec<Value>> {
    let reply = client
        .post(format!("https://jwxt.xjtu.edu.cn/jwapp/code/{table}.do"))
        .header(
            "Referer",
            "https://jwxt.xjtu.edu.cn/jwapp/sys/kxjas/*default/index.do",
        )
        .header("X-Requested-With", "XMLHttpRequest")
        .header("Accept", "application/json, text/javascript, */*; q=0.01")
        .form(&[] as &[(&str, &str)])
        .send_json()
        .await?;
    parse_options(&reply)
}

fn parse_options(reply: &Value) -> service::Result<Vec<Value>> {
    if reply.get("code").is_some_and(|value| field(value) != "0") {
        return Err(service::Error::Schema("教室选项"));
    }
    let rows = reply["datas"]["code"]["rows"]
        .as_array()
        .ok_or(service::Error::Schema("教室选项"))?;
    let items: Vec<_> = rows
        .iter()
        .filter_map(|r| {
            let first = |keys: &[&str]| keys.iter().map(|k| field(&r[*k])).find(|s| !s.is_empty());
            let id = first(&["id", "ID", "value", "code", "DM"])?;
            let name = first(&["name", "NAME", "text", "label", "MC", "DM_DISPLAY"])?;
            if code(&json!(id)).is_err() {
                return None;
            }
            let mut option = json!({"id":id,"name":name});
            // Do not infer a campus from a building prefix or dictionary position.
            if let Some(campus) =
                first(&["XXXQDM", "campusId"]).filter(|id| code(&json!(id)).is_ok())
            {
                option["campus"] = json!(campus);
            }
            Some(option)
        })
        .collect();
    if items.is_empty() {
        return Err(service::Error::Schema("教室选项"));
    }
    Ok(items)
}

fn room_rows(rows: Vec<FreeRoom>) -> Value {
    Value::Array(
        rows.into_iter()
            .map(|room| {
                json!({
                    "name": room.name, "building": room.building.unwrap_or_default(),
                    "category": room.category.unwrap_or_default(),
                    "capacity": room.capacity.map(|n| n.to_string()).unwrap_or_default()
                })
            })
            .collect(),
    )
}

fn window(p: &Value) -> service::Result<RoomWindow> {
    let date = field(&p["date"])
        .parse::<NaiveDate>()
        .map_err(|_| service::Error::Input("日期"))?;
    let start = p["start"]
        .as_u64()
        .filter(|n| (1..=15).contains(n))
        .ok_or(service::Error::Input("节次"))? as u8;
    Ok(RoomWindow {
        date,
        campus: code(&p["campus"])?.to_owned(),
        building: code(&p["building"])?.to_owned(),
        start,
        end: start + 1,
    })
}

// The range and today's subtotal must refer to the same clock reading, even at midnight.
fn wallet_month(today: NaiveDate) -> service::Result<DateRange> {
    let first = today.with_day(1).ok_or(service::Error::Input("日期"))?;
    DateRange::new(first, today)
}

async fn read(s: &Services, client: &Requester, kind: &str, p: &Value) -> service::Result<Value> {
    match kind {
        "wallet" => {
            let as_of = DateTime::<Utc>::from(SystemTime::now());
            let today = campus_date(as_of).map_err(|_| service::Error::Input("日期"))?;
            let w = s
                .finance()
                .summary(wallet_month(today)?)
                .balance()
                .transactions()
                .spent()
                .daily()
                .await?;
            if let (Some(error), Some(_)) = (w.balance.error(), w.transactions.error()) {
                return Err(error.clone());
            }
            let transactions = w.transactions.value().map(|rows| {
                rows.iter().map(|r| json!({
                    "time": r.time, "merchant": r.merchant, "kind": r.kind, "cents": r.cents,
                    "income": r.is_income()
                })).collect::<Vec<_>>()
            });
            Ok(json!({
                "asOfMs": as_of.timestamp_millis(), "balance": w.balance.value(), "spent": w.spent.value(),
                "today": w.daily.value().map(|d| d.get(&today).copied().unwrap_or_default()),
                "transactions": transactions
            }))
        }
        "roomOptions" => {
            s.academic().current_term().await?;
            let campuses = options(client, "83a986fc-e677-400e-99a4-c7bb39c2ca35").await?;
            let buildings = options(client, "551fbcc3-cf07-4566-af1e-fc7ce272ddc1").await?;
            Ok(json!({"campuses":campuses,"buildings":buildings}))
        }
        "rooms" => Ok(room_rows(s.academic().free_rooms(window(p)?).await?)),
        "areas" => s.library().areas(code(&p["floor"])?).await,
        "seats" => Ok(json!(s.library().free_seats(code(&p["area"])?).await?)),
        _ => super::catalog::read(s, kind, p).await,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn room_options_require_valid_rows_not_a_specific_success_envelope() {
        let mut response = json!({"datas":{"code":{"rows":[{"DM":"01","MC":"校区"}]}}});
        assert_eq!(
            parse_options(&response).unwrap(),
            vec![json!({"id":"01","name":"校区"})]
        );
        response["code"] = json!(403);
        assert!(parse_options(&response).is_err());
        assert!(parse_options(&json!({})).is_err());
    }

    #[test]
    fn only_explicit_campus_codes_link_a_building() {
        let result = parse_options(&json!({"datas":{"code":{"rows":[
            {"DM":"11", "MC":"主楼", "XXXQDM":"05"}, {"DM":"13", "MC":"西楼", "XNXQDM":"2026-1"}
        ]}}}))
        .unwrap();
        assert_eq!(result[0]["campus"], "05");
        assert!(result[1].get("campus").is_none());
    }

    #[test]
    fn wallet_month_rolls_over_at_beijing_midnight() {
        let day = |instant: &str| campus_date(instant.parse().unwrap()).unwrap();
        let dec = day("2026-12-31T15:59:59Z");
        let jan = day("2026-12-31T16:00:00Z");
        let previous = wallet_month(dec).unwrap();
        let current = wallet_month(jan).unwrap();
        assert!(previous.contains(dec) && !previous.contains(jan));
        assert!(current.contains(jan) && !current.contains(dec));
        assert!(!current.contains(jan.succ_opt().unwrap()));
    }

    #[test]
    fn room_contract_and_bounds() {
        let mut p = json!({"campus":"01","building":"A-2","date":"2026-12-21","start":5});
        assert_eq!(window(&p).unwrap().end, 6);
        p["start"] = json!(257);
        assert!(window(&p).is_err());
        assert!(code(&json!("a&b")).is_err());
        let items = room_rows(vec![FreeRoom {
            name: "东二 101".into(),
            campus: Some("unused".into()),
            building: None,
            category: None,
            capacity: Some(60),
        }]);
        assert_eq!(
            items,
            json!([{"name":"东二 101","building":"","category":"","capacity":"60"}])
        );
        assert_eq!(room_rows(vec![]), json!([]));
    }
}
