//! Read-only campus tools. Only fixed school endpoints and display fields cross this boundary.
use crate::timetable::{Error, campus_date};
use chrono::{DateTime, NaiveDate, Utc};
use serde_json::{Value, json};
use std::time::SystemTime;
use xjtu_login_core::{
    Requester,
    service::{self, Channel, DateRange, Services, SpaceWindow},
};

pub(crate) async fn query(
    s: &Services,
    client: &Requester,
    kind: &str,
    p: &Value,
) -> Result<Value, Error> {
    match read(s, client, kind, p).await {
        Ok(data) => Ok(json!({"status":"ok","data":data})),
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
            (!name.is_empty() && code(&json!(id)).is_ok()).then(|| json!({"id":id,"name":name}))
        })
        .collect();
    if items.is_empty() {
        return Err(service::Error::Schema("教室选项"));
    }
    Ok(items)
}

fn room_rows(rows: Vec<Value>) -> service::Result<Value> {
    let mut items = vec![];
    for row in rows {
        let name = field(&row["JASMC"]);
        if name.is_empty() {
            return Err(service::Error::Schema("教室名称"));
        }
        if name.contains("测试专用") || field(&row["JASLXDM"]).is_empty() {
            continue;
        }
        items.push(json!({
            "name": name, "building": field(&row["JXLDM_DISPLAY"]),
            "category": field(&row["JASLXDM_DISPLAY"]), "capacity": field(&row["SKZWS"])
        }));
    }
    Ok(Value::Array(items))
}

fn window(p: &Value) -> service::Result<SpaceWindow> {
    let date = field(&p["date"])
        .parse::<NaiveDate>()
        .map_err(|_| service::Error::Input("日期"))?;
    let start = p["start"]
        .as_u64()
        .filter(|n| (1..=15).contains(n))
        .ok_or(service::Error::Input("节次"))? as u8;
    Ok(SpaceWindow {
        date,
        campus: code(&p["campus"])?.to_owned(),
        building: code(&p["building"])?.to_owned(),
        start,
        end: start + 1,
        library_area: String::new(),
    })
}

async fn read(s: &Services, client: &Requester, kind: &str, p: &Value) -> service::Result<Value> {
    match kind {
        "wallet" => {
            let today = campus_date(DateTime::<Utc>::from(SystemTime::now()))
                .map_err(|_| service::Error::Input("日期"))?;
            let w = s
                .composite()
                .wallet(DateRange::month_to_date())
                .balance()
                .transactions()
                .spent()
                .daily()
                .await?;
            if let (Some(error), Some(_)) = (w.balance.error(), w.transactions.error()) {
                return Err(error.clone());
            }
            let transactions =
                w.transactions.value().map(|rows| {
                    rows.iter().map(|r| json!({
                    "time": r.time, "merchant": r.merchant, "kind": r.kind, "cents": r.cents
                })).collect::<Vec<_>>()
                });
            Ok(json!({
                "balance": w.balance.value(), "spent": w.spent.value(),
                "today": w.daily.value().map(|d| d.get(&today).copied().unwrap_or_default()),
                "transactions": transactions
            }))
        }
        "roomOptions" => {
            s.academic().term().await?;
            let campuses = options(client, "83a986fc-e677-400e-99a4-c7bb39c2ca35").await?;
            let buildings = options(client, "551fbcc3-cf07-4566-af1e-fc7ce272ddc1").await?;
            Ok(json!({"campuses":campuses,"buildings":buildings}))
        }
        "rooms" => room_rows(
            s.composite()
                .spaces(window(p)?)
                .rooms()
                .await?
                .rooms
                .require()?,
        ),
        "areas" => s.site().library().areas(code(&p["floor"])?).await,
        "seats" => Ok(json!(
            s.site().library().free_seats(code(&p["area"])?).await?
        )),
        "notices" => {
            let channel = match p["channel"].as_str() {
                Some("dean") => Channel::Dean,
                Some("graduate") => Channel::Graduate,
                Some("student") => Channel::Student,
                Some("network") => Channel::Network,
                _ => return Err(service::Error::Input("公告频道")),
            };
            Ok(Value::Array(
                s.notices()
                    .latest(channel)
                    .await?
                    .into_iter()
                    .map(|n| json!({"title":n.title,"url":n.url}))
                    .collect(),
            ))
        }
        _ => Err(service::Error::Input("未知服务")),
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
    fn room_contract_and_bounds() {
        let mut p = json!({"campus":"01","building":"A-2","date":"2026-12-21","start":5});
        assert_eq!(window(&p).unwrap().end, 6);
        p["start"] = json!(257);
        assert!(window(&p).is_err());
        assert!(code(&json!("a&b")).is_err());
        let items = room_rows(vec![
            json!({"JASMC":"东二 101","JASLXDM":1,"SKZWS":60,"private":"unused"}),
            json!({"JASMC":"测试专用","JASLXDM":"1"}),
        ])
        .unwrap();
        assert_eq!(
            items,
            json!([{"name":"东二 101","building":"","category":"","capacity":"60"}])
        );
        assert!(room_rows(vec![json!({})]).is_err());
    }
}
