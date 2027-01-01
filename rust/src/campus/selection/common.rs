//! Shape checks for the small set of fields used by course search.
//! No account records, tokens or raw HTML are sent to either WebView.
use chrono::{FixedOffset, Utc};
use regex::Regex;
use serde_json::{Value, json};
use std::{collections::HashSet, sync::LazyLock};
use xjtu_login_core::{
    Error as Network, RequestBuilder, Response,
    service::{Error, Result},
};

pub(super) const BAD: Error = Error::Schema("选课数据");
pub(super) const INPUT: Error = Error::Input("选课参数");

pub(super) fn now() -> String {
    Utc::now()
        .with_timezone(&FixedOffset::east_opt(8 * 3600).unwrap())
        .format("%Y-%m-%dT%H:%M:%S+08:00")
        .to_string()
}

pub(super) fn string(v: &Value) -> String {
    match v {
        Value::String(s) => s.trim().to_owned(),
        Value::Number(n) => n.to_string(),
        _ => String::new(),
    }
}
pub(super) fn text(v: &Value, max: usize) -> Result<&str> {
    v.as_str()
        .map(str::trim)
        .filter(|s| !s.is_empty() && s.len() <= max && !s.chars().any(char::is_control))
        .ok_or(BAD)
}
pub(super) fn code(v: &Value) -> Result<&str> {
    text(v, 64)
        .ok()
        .filter(|s| {
            s.bytes()
                .all(|c| c.is_ascii_alphanumeric() || b"._-".contains(&c))
        })
        .ok_or(INPUT)
}
pub(super) fn term(v: &Value) -> Result<&str> {
    static FORMAT: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"^[0-9]{4}-[0-9]{4}-[0-9]{1,2}$").unwrap());
    text(v, 12).ok().filter(|s| FORMAT.is_match(s)).ok_or(INPUT)
}
pub(super) fn number(v: &Value) -> Option<u32> {
    let n = string(v).parse::<u32>().ok()?;
    (n <= 1_000_000).then_some(n)
}
pub(super) fn decimal(v: &Value) -> Option<f64> {
    string(v)
        .parse::<f64>()
        .ok()
        .filter(|n| (0.0..=100_000.0).contains(n))
}
pub(super) fn assign(out: &mut Value, r: &Value, fields: &[(&str, &str)]) {
    for (name, alias) in fields {
        if let Some(s) = r[name]
            .as_str()
            .map(str::trim)
            .filter(|s| !s.is_empty() && s.len() <= 4096)
        {
            out[*alias] = json!(s);
        }
    }
}
pub(super) fn unique(rows: &[Value], key: &str) -> Result<()> {
    let mut seen = HashSet::new();
    for row in rows {
        if !seen.insert(text(&row[key], 128)?) {
            return Err(BAD);
        }
    }
    Ok(())
}
pub(super) async fn body(mut res: Response, limit: usize) -> Result<Vec<u8>> {
    if !res.status().is_success() {
        return Err(Network::Http("选课读取", res.status()).into());
    }
    if res.content_length().is_some_and(|n| n > limit as u64) {
        return Err(BAD);
    }
    let mut data = Vec::new();
    while let Some(part) = res.chunk().await.map_err(|_| Network::Transport)? {
        if part.len() > limit - data.len() {
            return Err(BAD);
        }
        data.extend_from_slice(&part);
    }
    Ok(data)
}
pub(super) async fn read(req: RequestBuilder, limit: usize) -> Result<Value> {
    let data = body(req.send().await?, limit).await?;
    serde_json::from_slice(&data).map_err(|_| BAD)
}

// Retain the original line when a future timetable format can't be parsed.
// A missing or malformed week must never be treated as an empty, conflict-free week.
pub(super) fn times(raw: &str) -> Option<Vec<Value>> {
    static MEETING: LazyLock<Regex> = LazyLock::new(|| {
        Regex::new(
        r"(?:^|[,;])\s*(?:([0-9]{1,2}(?:-[0-9]{1,2})?周(?:\([单双]\))?(?:,[0-9]{1,2}(?:-[0-9]{1,2})?周(?:\([单双]\))?)*)\s+)?星期([一二三四五六日天1-7])\s+第?([0-9]+)节?(?:\s*[-–—~～至]\s*第?([0-9]+)节?)?"
    ).unwrap()
    });
    if raw.trim().is_empty() {
        return Some(Vec::new());
    }
    let norm = raw
        .trim()
        .replace('，', ",")
        .replace('；', ";")
        .replace('（', "(")
        .replace('）', ")")
        .replace('－', "-");
    let hits = MEETING.captures_iter(&norm).collect::<Vec<_>>();
    if hits.first()?.get(0)?.start() != 0 || hits.len() != norm.matches("星期").count() {
        return None;
    }
    let mut out = vec![];
    for (i, c) in hits.iter().enumerate() {
        let d = match &c[2] {
            "一" => 1,
            "二" => 2,
            "三" => 3,
            "四" => 4,
            "五" => 5,
            "六" => 6,
            "日" | "天" => 7,
            v => v.parse::<u8>().ok()?,
        };
        let lo = c[3].parse::<u8>().ok()?;
        let hi = match c.get(4) {
            Some(v) => v.as_str().parse::<u8>().ok()?,
            None => lo,
        };
        if lo == 0 || lo > hi || hi > 32 {
            return None;
        }
        let end = hits
            .get(i + 1)
            .and_then(|h| h.get(0))
            .map_or(norm.len(), |m| m.start());
        // A dangling range or another period is not a classroom name. Keep
        // the full original line as unknown instead of declaring a free slot.
        static MORE_PERIODS: LazyLock<Regex> =
            LazyLock::new(|| Regex::new(r"^([-–—~～至、]|[,;]?\s*第?[0-9]+节)").unwrap());
        let tail = norm[c.get(0)?.end()..end].trim_start();
        if MORE_PERIODS.is_match(tail) {
            return None;
        }
        let place = tail.trim_matches([' ', '\t', ',', ';']);
        let week = c.get(1).map_or("", |v| v.as_str());
        out.push(json!([d, lo, hi, week, place]))
    }
    Some(out)
}

pub(super) fn meeting(item: &mut Value, raw: &Value) {
    let value = string(raw);
    if !value.is_empty() {
        item["raw"] = json!(value)
    }
    if let Some(slots) = times(&value) {
        item["times"] = Value::Array(slots)
    } else {
        item["times"] = json!([]);
        item["unparsed"] = json!(true)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn weeks_and_unknowns_are_not_lost() {
        let a = times("1－9周（单），12周 星期二 第1-2节 一号楼；星期天 第9节 乙").unwrap();
        assert_eq!(a[0], json!([2, 1, 2, "1-9周(单),12周", "一号楼"]));
        assert_eq!(a[1], json!([7, 9, 9, "", "乙"]));
        assert_eq!(times(""), Some(vec![]));
        for raw in [
            "周日第八节",
            "1周 星期三 第9-2节",
            "1周 星期三 第3-4节 A 星期一 未定",
        ] {
            let mut s = json!({});
            meeting(&mut s, &json!(raw));
            assert_eq!(s["unparsed"], true);
            assert_eq!(s["raw"], raw);
        }
    }
    #[test]
    fn period_ranges_are_never_truncated_to_the_first_period() {
        for range in ["第1 - 2节", "第1节 至 第2节", "1～2节", "1—2节", "1-2节"] {
            let raw = format!("1-16周 星期一 {range} 教一-101");
            assert_eq!(
                times(&raw).unwrap()[0],
                json!([1, 1, 2, "1-16周", "教一-101"])
            );
        }
        for range in ["第1-待定", "第3、5节", "第1-2-4节", "第2 - 1节", "第1,3节"] {
            let raw = format!("1-16周 星期一 {range} 教一-101");
            assert_eq!(times(&raw), None, "{raw}");
        }
    }

    #[test]
    fn no_implied_zero_or_duplicate_keys() {
        assert_eq!(number(&json!("0")), Some(0));
        assert_eq!(number(&Value::Null), None);
        assert_eq!(number(&json!("-3")), None);
        assert!(unique(&[json!({"id":"X"}), json!({"id":"X"})], "id").is_err());
        assert!(code(&json!("001-XY")).is_ok());
        assert!(code(&json!("anything?else=1")).is_err());
        assert!(term(&json!("2026-2027-2")).is_ok());
        assert!(term(&json!("2026-2027-2&extra")).is_err());
    }
}
