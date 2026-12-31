//! Published timetable, course directory and the signed-in student's requirements.
use super::common::*;
use regex::Regex;
use serde_json::{Value, json};
use std::{
    collections::HashSet,
    sync::{Arc, LazyLock},
};
use tokio::sync::{Mutex, OnceCell};
use xjtu_login_core::{AccountContext, Requester, endpoints, service::Result};

const BASE: &str = "https://jwxt.xjtu.edu.cn/jwapp/sys/";
const TABLE: &str = "kcbcx";
const DIRECTORY: &str = "kccx";
const PROFILE: &str = "xywccx";
pub(super) const PAGE: usize = 999;
pub(super) const BOOKS: usize = 180;

fn referer(app: &str) -> String {
    format!("{BASE}{app}/*default/index.do")
}

#[derive(Default)]
pub(super) struct Academic {
    table: OnceCell<()>,
    books: OnceCell<()>,
    profile: OnceCell<()>,
    terms: Mutex<Option<Arc<[Value]>>>,
}
impl Academic {
    async fn open(&self, r: &Requester, app: &'static str) -> Result<()> {
        let cell = match app {
            TABLE => &self.table,
            DIRECTORY => &self.books,
            PROFILE => &self.profile,
            _ => return Err(INPUT),
        };
        cell.get_or_try_init(|| async {
            let page = r
                .get(referer(app))
                .header("Referer", format!("{BASE}homeapp/index.do"))
                .send()
                .await?;
            let page = body(page, 2_000_000).await?;
            if !String::from_utf8_lossy(&page).contains("_JW_INIT_CONFIG") {
                return Err(BAD);
            }
            Ok(())
        })
        .await
        .copied()
    }
    async fn api(
        &self,
        r: &Requester,
        app: &'static str,
        route: &'static str,
        form: Value,
    ) -> Result<Value> {
        self.open(r, app).await?;
        read(
            r.post(format!("{BASE}{app}/{route}"))
                .header("Referer", referer(app))
                .header("X-Requested-With", "XMLHttpRequest")
                .form(&form),
            16 * 1024 * 1024,
        )
        .await
    }
    // A new term may be published while the same account stays signed in.
    // Do not discard a usable list when a refresh fails or gets cancelled.
    async fn load_terms(
        &self,
        force: bool,
        fetch: impl Future<Output = Result<Value>>,
    ) -> Result<Arc<[Value]>> {
        let mut cached = self.terms.lock().await;
        if !force && let Some(terms) = cached.as_ref() {
            return Ok(terms.clone());
        }
        let data = fetch.await?;
        let (rows, _) = page_rows(&data, "xnxqcx", 1, 0)?;
        if rows.is_empty() || rows.len() > 200 {
            return Err(BAD);
        }
        unique(rows, "DM")?;
        let terms: Arc<[Value]> = rows
            .iter()
            .map(|e| Ok(json!({"term":term(&e["DM"])?,"name":text(&e["MC"],240)?})))
            .collect::<Result<_>>()?;
        *cached = Some(terms.clone());
        Ok(terms)
    }

    pub async fn terms(&self, r: &Requester, force: bool) -> Result<Arc<[Value]>> {
        self.load_terms(
            force,
            self.api(r, TABLE, "modules/bjkcb/xnxqcx.do", json!({"*order":"-DM"})),
        )
        .await
    }

    pub async fn published(&self, r: &Requester, t: &str, page: usize) -> Result<Value> {
        if !self
            .terms(r, false)
            .await?
            .iter()
            .any(|row| row["term"] == t)
        {
            return Err(INPUT);
        }
        let filters = json!([condition("XNXQDM", t), published_filter()]);
        let data = self
            .api(
                r,
                TABLE,
                "modules/qxkcb/qxfbkccx.do",
                page_form(filters, page, PAGE),
            )
            .await?;
        let (rows, total) = page_rows(&data, "qxfbkccx", page, PAGE)?;
        unique(rows, "JXBID")?;
        let list = rows
            .iter()
            .map(|row| class(row, t))
            .collect::<Result<Vec<_>>>()?;
        Ok(json!({"items":list,"total":total,"term":t,"page":page,"at":now()}))
    }

    pub async fn history(&self, r: &Requester, c: &str, end: &str, page: usize) -> Result<Value> {
        // The published timetable API returns zero rows for every term when its
        // first filter is a future, unpublished holiday. Anchor the query at
        // the latest known semester. Earlier summers and holidays remain included.
        let terms = self.terms(r, false).await?;
        let start = terms
            .iter()
            .position(|row| row["term"] == end)
            .ok_or(INPUT)?;
        let terms = &terms[start..];
        let options = history_filter(terms);
        let filters = json!([options, published_filter(), condition("KCH", c)]);
        let data = self
            .api(
                r,
                TABLE,
                "modules/qxkcb/qxfbkccx.do",
                page_form(filters, page, PAGE),
            )
            .await?;
        let (rows, total) = page_rows(&data, "qxfbkccx", page, PAGE)?;
        let mut ids = HashSet::new();
        let mut items = Vec::with_capacity(rows.len());
        for row in rows {
            let t = term(&row["XNXQDM"])?;
            let id = text(&row["JXBID"], 128)?;
            if row["KCH"] != c || !terms.iter().any(|x| x["term"] == t) || !ids.insert((t, id)) {
                return Err(BAD);
            }
            items.push(json!([t, id]));
        }
        Ok(json!({"items":items,"total":total,"page":page}))
    }

    pub async fn directory(
        &self,
        r: &Requester,
        q: &str,
        page: usize,
        detail: bool,
    ) -> Result<Value> {
        let filters = if detail {
            json!([condition("KCH", q)])
        } else if q.is_empty() {
            json!([])
        } else {
            let parts=q.split_whitespace().take(6).map(|part| {
                Value::Array(["KCH","KCM","YWKCM","KKDWDM_DISPLAY"].into_iter().enumerate().map(|(i,key)|json!({
                    "name":key,"linkOpt":if i==0 {"AND"}else{"or"},"value":part,"builder":"include"
                })).collect())
            }).collect::<Vec<_>>();
            Value::Array(parts)
        };
        let size = if detail { 5 } else { BOOKS };
        let data = self
            .api(
                r,
                DIRECTORY,
                "modules/kccx/kcxxcx.do",
                page_form(filters, page, size),
            )
            .await?;
        let (rows, total) = page_rows(&data, "kcxxcx", page, size)?;
        unique(rows, "KCH")?;
        if detail {
            if total > 1 || rows.first().is_some_and(|row| row["KCH"] != q) {
                return Err(BAD);
            }
            if let Some(v) = rows.first() {
                let body: Vec<_> = [
                    "ZWNRJJ", "KCJXDG", "YWNRJJ", "JXMD", "ZWJC", "WWJC", "ZWCKS", "WWCKS",
                ]
                .iter()
                .map(|k| plain(&v[*k]))
                .collect();
                return Ok(json!({"record":book(v)?,"body":body}));
            }
            return Ok(json!({"record":null,"body":[]}));
        }
        let items = rows.iter().map(book).collect::<Result<Vec<_>>>()?;
        Ok(json!({"items":items,"total":total,"page":page}))
    }

    pub async fn progress(&self, r: &Requester, ctx: &AccountContext) -> Result<Value> {
        // Only this identity endpoint binds NetID aliases to the student's own number.
        let me = r.get(endpoints::JWXT_USER).send_json().await?;
        let student = string(&me["datas"]["userId"]);
        ctx.check_student_number(&student)?;
        let conditions = json!([
            {"name":"PYFADM","value":"","linkOpt":"and","builder":"notEqual"},
            condition("SFZX","1"),condition("XJZTDM","0")
        ]);
        let data=self.api(r,PROFILE,"modules/xsxywcck/xsfacx.do",
            json!({"querySetting":conditions.to_string(),"*order":"+XH,+YXDM,+ZYDM","pageSize":10,"pageNumber":1})).await?;
        let rows = data["datas"]["xsfacx"]["rows"].as_array().ok_or(BAD)?;
        let mut matches = rows.iter().filter(|row| string(&row["XH"]) == student);
        let row = matches.next().ok_or(BAD)?;
        if matches.next().is_some() {
            return Err(BAD);
        }
        let params = json!({"XH":student,"PYFADM":text(&row["PYFADM"],256)?,"BYNJDM":"-","SCLBDM":"04","fromPage":"grxyjcbg"});
        let data = self
            .api(
                r,
                PROFILE,
                "api/grbg/queryXyzhbx.do",
                json!({"requestParamStr":params.to_string()}),
            )
            .await?;
        let groups = data["data"]["fanbx"]["children"].as_array().ok_or(BAD)?;
        let groups = groups
            .iter()
            .map(|g| group(g, 0))
            .collect::<Result<Vec<_>>>()?;
        Ok(json!({"groups":groups,"at":now()}))
    }
}

fn history_filter(terms: &[Value]) -> Vec<Value> {
    terms
        .iter()
        .enumerate()
        .map(|(i, row)| {
            let link = if i == 0 { "AND" } else { "or" };
            json!({"name":"XNXQDM","linkOpt":link,"value":row["term"],"builder":"equal"})
        })
        .collect()
}
fn condition(name: &str, v: &str) -> Value {
    json!({"name":name,"value":v,"builder":"equal","linkOpt":"AND"})
}
fn published_filter() -> Value {
    json!([condition("RWZTDM","1"),{"name":"RWZTDM","builder":"isNull","linkOpt":"or"}])
}
fn page_form(filters: Value, page: usize, size: usize) -> Value {
    let mut result = json!({"pageNumber":page,"pageSize":size});
    if filters.as_array().is_some_and(|a| !a.is_empty()) {
        result["querySetting"] = json!(filters.to_string())
    }
    result
}
fn page_rows<'a>(
    reply: &'a Value,
    key: &str,
    page: usize,
    size: usize,
) -> Result<(&'a [Value], usize)> {
    if string(&reply["code"]) != "0" {
        return Err(BAD);
    }
    let obj = &reply["datas"][key];
    let rows = obj["rows"].as_array().ok_or(BAD)?;
    let total = number(&obj["totalSize"]).ok_or(BAD)? as usize;
    if size == 0 {
        if total != rows.len() {
            return Err(BAD);
        }
    } else if total > 150_000
        || (total > 0 && number(&obj["pageNumber"]) != Some(page as u32))
        || (total > 0 && number(&obj["pageSize"]) != Some(size as u32))
        || total.saturating_sub((page - 1) * size).min(size) != rows.len()
    {
        return Err(BAD);
    }
    Ok((rows, total))
}
fn class(r: &Value, t: &str) -> Result<Value> {
    if r["XNXQDM"] != t {
        return Err(BAD);
    }
    let mut out = json!({"id":text(&r["JXBID"],128)?,"code":code(&r["KCH"])?,
        "name":text(&r["KCM"],1024)?,"credit":decimal(&r["XF"]),"hours":decimal(&r["XS"]),
        "cap":number(&r["KRL"]),"chosen":number(&r["XKZRS"])});
    assign(
        &mut out,
        r,
        &[
            ("KXH", "no"),
            ("SKJS", "teacher"),
            ("KKDWDM_DISPLAY", "dept"),
            ("XXXQDM_DISPLAY", "campus"),
            ("XGXKLBDM_DISPLAY", "general"),
            ("XKWZSM", "note"),
        ],
    );
    if r["SFXGXK"] == "1" && out["general"].is_null() {
        out["general"] = json!("通识")
    }
    meeting(&mut out, &r["YPSJDD"]);
    Ok(out)
}
fn plain(v: &Value) -> Option<String> {
    let s = v.as_str()?.trim();
    if s.is_empty() {
        return None;
    }
    let t = if s.contains('<') {
        let doc = scraper::Html::parse_fragment(s);
        doc.root_element()
            .descendants()
            .filter_map(|node| {
                let text = node.value().as_text()?;
                if node.ancestors().any(|p| {
                    p.value()
                        .as_element()
                        .is_some_and(|e| matches!(e.name(), "script" | "style" | "noscript"))
                }) {
                    None
                } else {
                    Some(text.trim().to_string())
                }
            })
            .filter(|s| !s.is_empty())
            .collect::<Vec<_>>()
            .join("\n")
    } else {
        s.to_owned()
    };
    let text: String = t.chars().take(60_000).collect();
    (!text.is_empty()).then_some(text)
}
fn book(r: &Value) -> Result<Value> {
    let has = r["KCJXDG"].as_str().is_some_and(|s| !s.trim().is_empty());
    let more = has
        || ["ZWNRJJ", "YWNRJJ", "JXMD", "ZWJC", "WWJC", "ZWCKS", "WWCKS"]
            .iter()
            .any(|k| r[k].as_str().is_some_and(|s| !s.trim().is_empty()));
    Ok(json!([
        code(&r["KCH"])?,
        text(&r["KCM"], 1024)?,
        string(&r["KKDWDM_DISPLAY"]),
        decimal(&r["XF"]),
        decimal(&r["XS"]),
        string(&r["YWKCM"]),
        string(&r["SKYZDM_DISPLAY"]),
        string(&r["KSLXDM_DISPLAY"]),
        string(&r["BQMC"]),
        string(&r["XXKMC"]),
        string(&r["KCZTDM"]),
        has,
        string(&r["JXFSDM_DISPLAY"]),
        more
    ]))
}
fn group(g: &Value, depth: u8) -> Result<Value> {
    static PRIVATE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\d{4}级|\d{7,}").unwrap());
    if depth > 12 {
        return Err(BAD);
    }
    let label = string(&g["courseCategoryName"]);
    let title = string(&g["name"]);
    let title = if depth == 0 || PRIVATE.is_match(&title) {
        "培养方案分组"
    } else {
        &title
    };
    let mut items = Vec::new();
    for row in g["data"].as_array().into_iter().flatten() {
        let Ok(k) = code(&row["KCH"]) else { continue };
        let status = if row["SFJG_DISPLAY"] == "是" || row["ZT_DISPLAY"] == "通过" {
            "earned"
        } else {
            match row["ZT_DISPLAY"].as_str() {
                Some("已选课") => "taking",
                Some("未修读" | "不通过") => "pending",
                _ => "unknown",
            }
        };
        items.push(
            json!({"code":k,"name":string(&row["KCM"]),"state":status,"credit":decimal(&row["XF"]),
            "suggest":string(&row["JHXNXQDM"]),"nature":string(&row["KCXZDM_DISPLAY"])}),
        );
    }
    let children = g["children"]
        .as_array()
        .into_iter()
        .flatten()
        .map(|e| group(e, depth + 1))
        .collect::<Result<Vec<_>>>()?;
    Ok(
        json!({"title":title,"category":label,"required":decimal(&g["creditsRequired"]),"earned":decimal(&g["creditsEarned"]),
        "taking":decimal(&g["creditsSelection"]),"met":string(&g["sftg"])=="1","courses":items,"children":children}),
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    #[tokio::test]
    async fn term_refresh_replaces_only_after_validation() {
        let desk = Academic::default();
        let page = |term: &str| {
            let response = json!({"code":0,"datas":{"xnxqcx":{"totalSize":1,
                "rows":[{"DM":term,"MC":"示例"}]}}});
            async move { Ok(response) }
        };
        let old = desk.load_terms(false, page("2026-2027-1")).await.unwrap();
        assert!(desk.load_terms(true, page("bad")).await.is_err());
        let hit = desk
            .load_terms(false, async { panic!("unexpected read") })
            .await
            .unwrap();
        assert!(Arc::ptr_eq(&old, &hit));
        let new = desk.load_terms(true, page("2026-2027-2")).await.unwrap();
        assert_eq!(old[0]["term"], "2026-2027-1");
        assert_eq!(new[0]["term"], "2026-2027-2");
        let hit = desk
            .load_terms(false, async { panic!("unexpected read") })
            .await
            .unwrap();
        assert!(Arc::ptr_eq(&new, &hit));
    }

    #[test]
    fn strips_personal_fields_and_does_not_count_in_progress() {
        let g = json!({"name":"姓名","courseCategoryName":"专业选修课程","creditsRequired":8,"creditsEarned":5,"data":[
            {"KCH":"00123","KCM":"课程","ZT_DISPLAY":"已选课","CJ":"private","XH":"private"},
            {"KCH":"00124","KCM":"另一门","ZT_DISPLAY":"不通过","score":"private"}]});
        let x = group(&g, 0).unwrap();
        assert_eq!(x["courses"][0]["state"], "taking");
        assert_eq!(x["courses"][1]["state"], "pending");
        assert_eq!(x["courses"][0]["code"], "00123");
        assert!(!x.to_string().contains("private"));
        assert!(!x.to_string().contains("姓名"));
    }
    #[test]
    fn includes_previous_holidays_and_summer_after_anchor() {
        let rows = [
            json!({"term":"2026-2027-3"}),
            json!({"term":"2026-2027-2"}),
            json!({"term":"2025-2026-4"}),
        ];
        let f = history_filter(&rows[1..]);
        assert_eq!(f[0]["value"], "2026-2027-2");
        assert_eq!(f[0]["linkOpt"], "AND");
        assert_eq!(f[1]["linkOpt"], "or");
        assert_eq!(f[1]["value"], "2025-2026-4");
    }
    #[test]
    fn mismatched_and_short_pages_fail() {
        let mut r = json!({"code":"0","datas":{"k":{"pageNumber":1,"pageSize":999,"totalSize":2,"rows":[{}]}}});
        assert!(page_rows(&r, "k", 1, 999).is_err());
        r["datas"]["k"]["totalSize"] = json!(1);
        assert!(page_rows(&r, "k", 1, 999).is_ok());
        assert!(page_rows(&r, "k", 2, 999).is_err());
        assert!(class(&json!({"XNXQDM":"2026-2027-1"}), "2026-2027-2").is_err());
    }
    #[test]
    fn plain_text_and_course_fields_only() {
        assert_eq!(
            plain(&json!("<p>简介</p><script>token</script><div>大纲</div>")).as_deref(),
            Some("简介\n大纲")
        );
        let r = json!({"KCH":"0012","KCM":"校验","XH":"private","KCJXDG":"有大纲","KCZTDM":"1"});
        assert_eq!(book(&r).unwrap()[11], true);
        assert!(!book(&r).unwrap().to_string().contains("private"));
    }
}
