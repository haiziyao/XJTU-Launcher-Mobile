//! Read-only elective batch. The bearer token and student number never leave this module.
use super::{academic::PAGE, common::*};
use regex::Regex;
use serde_json::{Value, json};
use std::sync::LazyLock;
use url::Url;
use xjtu_login_core::{
    AccountContext, Requester, redirect_target,
    service::{Error, Result},
};
use zeroize::Zeroizing;

const HOST: &str = "https://xkfw.xjtu.edu.cn";
const BASE: &str = "https://xkfw.xjtu.edu.cn/xsxkapp/sys/xsxkapp/";
const START: &str = "https://xkfw.xjtu.edu.cn/xsxkapp/sys/xsxkapp/*default/index.do";
const REFER: &str = "https://xkfw.xjtu.edu.cn/xsxkapp/sys/xsxkapp/*default/curriculavariable.do";

pub(super) struct Batch {
    token: Zeroizing<String>,
    person: String,
    campus: Value,
    batch: String,
    pub term: String,
    pub active: bool,
    pub confirm: bool,
    recommended: bool,
}

fn allowed(url: &Url) -> bool {
    if !url.username().is_empty() || url.password().is_some() || url.fragment().is_some() {
        return false;
    }
    match url.origin().ascii_serialization().as_str() {
        "https://login.xjtu.edu.cn" => {
            url.path() == "/cas/login"
                && url
                    .query_pairs()
                    .any(|(k, v)| k == "service" && v.starts_with("https://xkfw.xjtu.edu.cn/"))
        }
        HOST => url.path().starts_with("/xsxkapp/") && !url.path().contains("elective/"),
        _ => false,
    }
}
async fn landing(r: &Requester) -> Result<String> {
    static USER: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r#"var\s+uid\s*=\s*["']([a-zA-Z0-9_-]{1,100})["']"#).unwrap());
    let mut url = Url::parse(START).unwrap();
    for _ in 0..9 {
        if !allowed(&url) {
            return Err(BAD);
        }
        let res = r.get(&url).send().await?;
        if res.status().is_redirection() {
            url = redirect_target(&res)?;
            continue;
        }
        if url.origin().ascii_serialization() != HOST {
            return Err(Error::Authorization("选课"));
        }
        let html = body(res, 2_000_000).await?;
        let s = String::from_utf8_lossy(&html);
        return USER
            .captures(&s)
            .map(|c| c[1].to_owned())
            .ok_or(Error::Authorization("选课"));
    }
    Err(BAD)
}
fn accepted(v: &Value) -> Result<()> {
    if string(&v["code"]) == "1" {
        Ok(())
    } else {
        Err(Error::Authorization("选课"))
    }
}
impl Batch {
    pub fn same_as(&self, other: &Self) -> bool {
        self.batch == other.batch
            && self.term == other.term
            && self.person == other.person
            && self.active == other.active
    }

    pub async fn open(ctx: &AccountContext, r: &Requester) -> Result<Self> {
        let client = r.clone().auto_login(false);
        let uid = landing(&client).await?;
        let mut url = Url::parse(&format!("{BASE}student/register.do")).unwrap();
        url.query_pairs_mut().append_pair("number", &uid);
        let mut reg = read(client.get(url).header("Referer", START), 500_000).await?;
        accepted(&reg)?;
        let token = Zeroizing::new(text(&reg["data"]["token"], 8192)?.to_owned());
        reg["data"]["token"] = Value::Null;
        let person = string(&reg["data"]["number"]);
        if person.len() > 64
            || person.is_empty()
            || !person
                .bytes()
                .all(|c| c.is_ascii_alphanumeric() || b"-_".contains(&c))
        {
            return Err(BAD);
        }
        ctx.check_student_number(&person)?;
        let info = read(
            client
                .get(format!("{BASE}student/{person}.do"))
                .header("token", token.as_str())
                .header("Referer", START),
            2_000_000,
        )
        .await?;
        accepted(&info)?;
        if string(&info["data"]["code"]) != person {
            return Err(Error::Identity);
        }
        let list = info["data"]["electiveBatchList"]
            .as_array()
            .map_or(&[][..], Vec::as_slice);
        let mut opts = list.iter().filter(|b| {
            string(&b["active"]) == "1"
                && string(&b["canSelect"]) == "1"
                && string(&b["typeCode"]) == "01"
                && string(&b["displayALLKC"]) == "1"
        });
        let current = opts.next().filter(|_| opts.next().is_none());
        let b = current.unwrap_or(&Value::Null);
        let confirm = string(&b["needConfirm"]) == "1" && string(&b["isConfirmed"]) != "1";
        let active = current.is_some() && !confirm;
        let term = if current.is_some() {
            term(&b["schoolTerm"])?.to_owned()
        } else {
            String::new()
        };
        Ok(Self {
            token,
            person,
            campus: info["data"]["campus"].clone(),
            batch: if active {
                text(&b["code"], 256)?.to_owned()
            } else {
                String::new()
            },
            term,
            active,
            confirm,
            recommended: active && string(&b["displayTJKC"]) == "1",
        })
    }
    pub fn summary(&self) -> Value {
        json!({"active":self.active,"needsConfirmation":self.confirm,"term":self.term,"at":now()})
    }
    async fn query(&self, r: &Requester, rec: bool, page: usize) -> Result<Value> {
        if !self.active || rec && !self.recommended {
            return Err(INPUT);
        }
        let (endpoint, kind) = if rec {
            ("recommendedCourse", "TJKC")
        } else {
            ("queryCourse", "QXKC")
        };
        let mut data = json!({"studentCode":self.person,"campus":self.campus,"electiveBatchCode":self.batch,
            "isMajor":"1","teachingClassType":kind,"queryContent":""});
        if rec {
            data["checkConflict"] = json!("0")
        }
        let mut form = json!({"querySetting":json!({"data":data,"pageSize":PAGE.to_string(),"pageNumber":(page-1).to_string(),"order":""}).to_string()});
        if !rec {
            form["electiveBatchCode"] = json!(self.batch)
        }
        let result = read(
            r.clone()
                .auto_login(false)
                .post(format!("{BASE}elective/{endpoint}.do"))
                .header("token", self.token.as_str())
                .header("Referer", REFER)
                .header("X-Requested-With", "XMLHttpRequest")
                .form(&form),
            12 * 1024 * 1024,
        )
        .await?;
        accepted(&result)?;
        Ok(result)
    }
    pub async fn page(&self, r: &Requester, page: usize) -> Result<Value> {
        let result = self.query(r, false, page).await?;
        let rows = result["dataList"].as_array().ok_or(BAD)?;
        let total = number(&result["totalCount"]).ok_or(BAD)? as usize;
        if total == 0
            || total > 100_000
            || total.saturating_sub((page - 1) * PAGE).min(PAGE) != rows.len()
        {
            return Err(BAD);
        }
        unique(rows, "teachingClassID")?;
        let items = rows
            .iter()
            .map(|row| offering(row, &self.term))
            .collect::<Result<Vec<_>>>()?;
        Ok(json!({"items":items,"total":total,"term":self.term,"page":page,"at":now()}))
    }
    pub async fn recommendations(&self, r: &Requester) -> Result<Value> {
        if !self.recommended {
            return Ok(json!({"ids":[]}));
        }
        let result = self.query(r, true, 1).await?;
        let groups = result["dataList"].as_array().map_or(&[][..], Vec::as_slice);
        if number(&result["totalCount"]) != Some(groups.len() as u32) {
            return Err(BAD);
        }
        let ids: Vec<_> = groups
            .iter()
            .flat_map(|x| x["tcList"].as_array().into_iter().flatten())
            .filter(|x| x["schoolTerm"].is_null() || x["schoolTerm"] == self.term)
            .filter_map(|x| text(&x["teachingClassID"], 128).ok())
            .collect();
        Ok(json!({"ids":ids}))
    }
    pub async fn counts(&self, r: &Requester, id: &str) -> Result<Value> {
        if !self.active {
            return Err(INPUT);
        }
        let mut url = Url::parse(&format!("{BASE}elective/teachingclass/capacity.do")).unwrap();
        url.query_pairs_mut()
            .append_pair("teachingClassId", id)
            .append_pair("capacitySuffix", "");
        let result = read(
            r.clone()
                .auto_login(false)
                .get(url)
                .header("token", self.token.as_str())
                .header("Referer", REFER)
                .timeout(std::time::Duration::from_secs(12)),
            128_000,
        )
        .await?;
        accepted(&result)?;
        counts(&result["data"], id)
    }
}
fn counts(data: &Value, id: &str) -> Result<Value> {
    let values = [
        "numberOfFirstVolunteer",
        "numberOfSelected",
        "classCapacity",
    ]
    .map(|k| number(&data[k]));
    if values.iter().all(Option::is_none) {
        return Err(BAD);
    }
    Ok(json!({"id":id,"values":[values[0],values[1],values[2],now()]}))
}
fn offering(r: &Value, t: &str) -> Result<Value> {
    if r["schoolTerm"] != t {
        return Err(BAD);
    }
    let mut out = json!({"id":text(&r["teachingClassID"],128)?,"code":code(&r["courseNumber"])?,
        "name":text(&r["courseName"],1024)?,"credit":decimal(&r["credit"]),"hours":decimal(&r["hours"]),
        "cap":number(&r["classCapacity"])});
    assign(
        &mut out,
        r,
        &[
            ("courseIndex", "no"),
            ("teacherName", "teacher"),
            ("departmentName", "dept"),
            ("campusName", "campus"),
            ("courseTypeName", "category"),
            ("courseNatureName", "nature"),
            ("tagname", "tag"),
            ("publicCourseTypeName", "general"),
            ("examTypeName", "exam"),
            ("courselanguage", "lang"),
            ("preCourseName", "pre"),
            ("courseSection", "area"),
        ],
    );
    meeting(&mut out, &r["teachingPlace"]);
    let limits: Vec<Value> = r["limitKindList"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|entry| {
            let mut limit = json!({});
            assign(
                &mut limit,
                entry,
                &[
                    ("name", "name"),
                    ("limitDesc", "limitDesc"),
                    ("limitType", "limitType"),
                ],
            );
            limit
                .get("name")
                .or_else(|| limit.get("limitDesc"))
                .map(|_| ())?;
            Some(limit)
        })
        .take(200)
        .collect();
    if !limits.is_empty() {
        out["restrictions"] = Value::Array(limits)
    }
    Ok(out)
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn landing_redirects_stay_at_school_and_do_not_reach_actions() {
        for target in [
            "https://example.edu/path",
            "http://xkfw.xjtu.edu.cn/xsxkapp/",
            "https://xkfw.xjtu.edu.cn/xsxkapp/sys/xsxkapp/elective/operate.do",
            "https://login.xjtu.edu.cn/cas/login?service=https://example.edu",
        ] {
            assert!(!allowed(&Url::parse(target).unwrap()));
        }
        assert!(allowed(&Url::parse(START).unwrap()));
    }
    #[test]
    fn class_and_counts_have_an_explicit_allowlist() {
        let row = json!({"schoolTerm":"2026-2027-2","teachingClassID":"a","courseNumber":"001","courseName":"例",
            "token":"never","studentCode":"never","limitKindList":[{"name":"区域","limitType":"1","private":"never"}]});
        let result = offering(&row, "2026-2027-2").unwrap();
        assert!(!result.to_string().contains("never"));
        assert!(offering(&row, "2026-2027-1").is_err());
        let x = counts(
            &json!({"numberOfFirstVolunteer":"0","classCapacity":20}),
            "a",
        )
        .unwrap();
        assert_eq!(x["values"][0], 0);
        assert!(x["values"][1].is_null());
        assert!(counts(&json!({}), "a").is_err());
    }
}
