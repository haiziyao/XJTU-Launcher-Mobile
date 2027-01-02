//! The same operation list drives both native clients. Public requests never receive an AccountContext.
use chrono::NaiveDate;
use serde_json::{Value, json};
use xjtu_login_core::service::{
    self, DateRange, Error, FitnessClass, FitnessSlot, LeaveKind, PublicServices, Result, Services,
    SportsOrder,
};

mod directory;
mod notices;

// An address is optional. Never infer a campus from the sport, row number, or
// the user's home campus. Keep ambiguous addresses visible in the full list.
fn venue_area(address: Option<&str>) -> Option<&'static str> {
    let address = address?;
    let mut matches = ["兴庆校区", "雁塔校区", "曲江校区", "创新港"]
        .into_iter()
        .filter(|area| address.contains(area));
    let area = matches.next()?;
    matches.next().is_none().then_some(area)
}

#[test]
fn venue_areas_require_one_explicit_site() {
    assert_eq!(venue_area(Some("兴庆校区 · 体育馆")), Some("兴庆校区"));
    assert_eq!(venue_area(Some("创新港西区")), Some("创新港"));
    assert_eq!(venue_area(Some("兴庆校区、雁塔校区")), None);
    assert_eq!(venue_area(Some("体育场南门")), None);
    assert_eq!(venue_area(None), None);
}

pub(super) fn string<'a>(p: &'a Value, k: &'static str) -> Result<&'a str> {
    p[k].as_str()
        .map(str::trim)
        .filter(|s| !s.is_empty() && s.len() <= 4096 && !s.contains('\0'))
        .ok_or(Error::Input(k))
}
pub(super) fn number(p: &Value, k: &'static str) -> Result<u64> {
    p[k].as_u64().filter(|&n| n > 0).ok_or(Error::Input(k))
}
fn page(p: &Value) -> Result<u32> {
    let Some(value) = p.get("page") else {
        return Ok(1);
    };
    let raw = value
        .as_u64()
        .or_else(|| value.as_str().and_then(|s| s.trim().parse::<u64>().ok()))
        .filter(|&n| n > 0)
        .ok_or(Error::Input("page"))?;
    u32::try_from(raw)
        .ok()
        .filter(|&n| n <= 10000)
        .ok_or(Error::Input("page"))
}
pub(super) fn date(p: &Value, k: &'static str) -> Result<NaiveDate> {
    string(p, k)?.parse().map_err(|_| Error::Input(k))
}
fn range(p: &Value) -> Result<DateRange> {
    DateRange::new(date(p, "from")?, date(p, "to")?)
}
pub(super) fn leave_kind(p: &Value) -> Result<LeaveKind> {
    match string(p, "type")? {
        "sick" => Ok(LeaveKind::Sick),
        "personal" => Ok(LeaveKind::Personal),
        _ => Err(Error::Input("type")),
    }
}
pub(super) fn slot(p: &Value) -> Result<FitnessSlot<'_>> {
    Ok(FitnessSlot {
        class_id: string(p, "class")?,
        class_time: string(p, "time")?,
        location_id: string(p, "location")?,
    })
}

// Only explicitly named display fields of untyped school responses cross the FFI boundary.
// A changed schema must not silently turn into an empty record or an empty list.
pub(super) fn display(value: Value) -> Result<Value> {
    display_fields(value, false)
}

fn submission_rows(rows: Vec<Value>) -> Result<Value> {
    display_fields(Value::Array(rows), true)
}

fn display_fields(value: Value, submissions: bool) -> Result<Value> {
    fn project(v: Value, depth: usize, submissions: bool) -> Result<Value> {
        if depth > 8 {
            return Err(Error::Schema("层级"));
        }
        Ok(match v {
            Value::Object(map) => {
                let mut out = serde_json::Map::new();
                for (k, v) in map {
                    // Only a top-level submission may supply the draft flag. A draft
                    // can also carry a timestamp, so do not silently discard it.
                    if submissions && depth == 1 && k == "is_draft" && !v.is_null() {
                        if !v.is_boolean() {
                            return Err(Error::Schema("作业草稿状态"));
                        }
                        out.insert(k, v);
                        continue;
                    }
                    if matches!(
                        k.as_str(),
                        "id" | "name"
                            | "title"
                            | "type"
                            | "status"
                            | "state"
                            | "time"
                            | "date"
                            | "week"
                            | "day"
                            | "count"
                            | "total"
                            | "totalnum"
                            | "number"
                            | "page"
                            | "pageSize"
                            | "current"
                            | "nameEn"
                            | "teacherName"
                            | "teachername"
                            | "teacherData"
                            | "departmentName"
                            | "department"
                            | "collegeName"
                            | "college"
                            | "academy"
                            | "unitName"
                            | "office"
                            | "position"
                            | "school"
                            | "professionalTitle"
                            | "course"
                            | "courseName"
                            | "courseId"
                            | "course_id"
                            | "KCMC"
                            | "JSMC"
                            | "XNXQDM"
                            | "PJZT"
                            | "activityId"
                            | "activity_id"
                            | "activity_type"
                            | "upload_id"
                            | "lesson_id"
                            | "filename"
                            | "file_name"
                            | "size"
                            | "used"
                            | "quota"
                            | "used_size"
                            | "total_size"
                            | "end_time"
                            | "start_time"
                            | "created_at"
                            | "updated_at"
                            | "submitted_at"
                            | "start"
                            | "end"
                            | "beginTime"
                            | "startTime"
                            | "endTime"
                            | "startDate"
                            | "endDate"
                            | "createTime"
                            | "publishTime"
                            | "sendTime"
                            | "updateTime"
                            | "deadline"
                            | "place"
                            | "address"
                            | "location"
                            | "locationName"
                            | "locationId"
                            | "messageId"
                            | "msgId"
                            | "msgTitle"
                            | "msgType"
                            | "read"
                            | "isRead"
                            | "appName"
                            | "serviceName"
                            | "categoryName"
                            | "taskName"
                            | "subject"
                            | "summary"
                            | "description"
                            | "content"
                            | "text"
                            | "label"
                            | "remark"
                            | "lineName"
                            | "lineId"
                            | "routeName"
                            | "stationName"
                            | "startStation"
                            | "endStation"
                            | "departureTime"
                            | "departTime"
                            | "arrivalTime"
                            | "busTime"
                            | "from"
                            | "to"
                            | "seats"
                            | "remain"
                            | "capacity"
                            | "bookName"
                            | "author"
                            | "publisher"
                            | "isbn"
                            | "price"
                            | "amount"
                            | "balance"
                            | "couponName"
                            | "validTime"
                            | "validStartTime"
                            | "validEndTime"
                            | "leaveId"
                            | "leaveType"
                            | "leaveStatus"
                            | "projectId"
                            | "projectName"
                            | "stockId"
                            | "stock"
                            | "area"
                            | "areaName"
                            | "venueName"
                            | "available"
                            | "locked"
                            | "orderId"
                            | "orderNum"
                            | "order_id"
                            | "details_id"
                            | "plan_id"
                            | "plan_name"
                            | "planId"
                            | "planName"
                            | "location_id"
                            | "location_name"
                            | "class_id"
                            | "class_time"
                            | "class_name"
                            | "test_time"
                            | "appointment_id"
                            | "score"
                            | "grade"
                            | "year"
                            | "distance"
                            | "original_distance"
                            | "duration"
                            | "used_time"
                            | "record_status"
                            | "match_id"
                            | "match_name"
                            | "run_time"
                            | "storage_used"
                            | "overdueEnabled"
                            | "overdueTime"
                            | "restrictions"
                            | "info"
                            | "plan_class"
                            | "plan_class_id"
                            | "plan_class_name"
                            | "plan_desc"
                            | "appoint_date"
                            | "appoint_time"
                            | "appoint_num"
                            | "departureStation"
                            | "arrivalStation"
                            | "runTime"
                            | "seatCount"
                            | "usedSeatCount"
                            | "wayStation"
                            | "runPlanName"
                            | "addTime"
                            | "taskSummary"
                            | "nodeName"
                            | "taskStatus"
                            | "readed"
                            | "editTime"
                            | "messageTypeName"
                            | "left"
                            | "right"
                            | "left_eye"
                            | "right_eye"
                            | "l_eye"
                            | "r_eye"
                            | "bmi"
                            | "height"
                            | "weight"
                            | "result_score"
                            | "is_closed"
                            | "published"
                            | "submit_times"
                            | "uploadId"
                            | "file_size"
                            | "sname"
                            | "stockid"
                            | "time_no"
                            | "dataList"
                            | "categories"
                            | "data"
                            | "result"
                            | "items"
                            | "list"
                            | "records"
                            | "rows"
                            | "children"
                            | "details"
                            | "activities"
                            | "uploads"
                            | "attachments"
                            | "files"
                            | "resources"
                            | "locations"
                            | "plans"
                            | "slots"
                            | "times"
                            | "areas"
                            | "stocks"
                            | "lines"
                            | "stations"
                            | "departments"
                            | "books"
                            | "services"
                    ) {
                        match project(v, depth + 1, submissions) {
                            Ok(value) => {
                                out.insert(k, value);
                            }
                            Err(_)
                                if matches!(
                                    k.as_str(),
                                    "data" | "files" | "uploads" | "attachments" | "resources"
                                ) && depth > 0 => {}
                            Err(error) => return Err(error),
                        }
                    }
                }
                if out.is_empty() {
                    return Err(Error::Schema("服务字段"));
                }
                Value::Object(out)
            }
            Value::Array(a) => Value::Array(
                a.into_iter()
                    .map(|v| project(v, depth + 1, submissions))
                    .collect::<Result<_>>()?,
            ),
            Value::String(s) if s.len() > 16384 || s.contains("://") || s.contains("<") => {
                Value::String(
                    scraper::Html::parse_fragment(&s)
                        .root_element()
                        .text()
                        .flat_map(str::split_whitespace)
                        .filter(|t| !t.contains("://"))
                        .collect::<Vec<_>>()
                        .join(" ")
                        .chars()
                        .take(4096)
                        .collect(),
                )
            }
            other => other,
        })
    }
    if value.is_null() {
        return Err(Error::Schema("服务响应"));
    }
    project(value, 0, submissions)
}

#[test]
fn draft_flag_is_scoped_to_submission_rows() {
    let row = json!({
        "id":7,"submitted_at":"2026-12-08T16:15:00Z","is_draft":true,
        "details":{"id":8,"is_draft":false},"secret":"ignored"
    });
    let ordinary = display(json!([row])).unwrap();
    assert!(ordinary[0].get("is_draft").is_none());
    let rows = submission_rows(vec![row, json!({"is_draft":false})]).unwrap();
    assert_eq!(rows[0]["is_draft"], true);
    assert_eq!(rows[1]["is_draft"], false);
    assert!(rows[0]["details"].get("is_draft").is_none());
    assert!(rows[0].get("secret").is_none());
    assert!(submission_rows(vec![json!({"id":7,"is_draft":"false"})]).is_err());
}

// Keep service-specific aliases local. A text field must never promote a nested
// response object into an otherwise permitted display key.
fn catalog_text(row: &Value, keys: &[&str]) -> Option<String> {
    keys.iter().find_map(|key| {
        let raw = match &row[*key] {
            Value::String(text) => text.trim().to_owned(),
            Value::Array(names) if matches!(*key, "author" | "authors") => names
                .iter()
                .filter_map(Value::as_str)
                .map(str::trim)
                .filter(|name| !name.is_empty())
                .collect::<Vec<_>>()
                .join("、"),
            _ => return None,
        };
        let Value::String(clean) = display(Value::String(raw)).ok()? else {
            return None;
        };
        (!clean.trim().is_empty()).then_some(clean)
    })
}

fn textbook_rows(reply: Value) -> Result<Value> {
    let rows = reply["data"]["dataList"]
        .as_array()
        .ok_or(Error::Schema("教材列表"))?;
    let mut books = Vec::with_capacity(rows.len());
    for row in rows {
        let title =
            catalog_text(row, &["title", "name", "bookName"]).ok_or(Error::Schema("教材名称"))?;
        let mut book = json!({"title": title});
        for (key, aliases) in [
            ("author", &["author", "authors"][..]),
            ("publisher", &["publisher"]),
            ("content", &["content", "summary", "description"]),
            ("id", &["id", "bookId", "docId"]),
            ("isbn", &["isbn"]),
            ("price", &["price"]),
            ("year", &["year"]),
            ("date", &["date"]),
            ("type", &["type"]),
        ] {
            if let Some(text) = catalog_text(row, aliases) {
                book[key] = Value::String(text);
            } else if matches!(key, "id" | "isbn" | "price" | "year")
                && let Some(number) = aliases.iter().map(|&k| &row[k]).find(|v| v.is_number())
            {
                book[key] = number.clone();
            }
        }
        books.push(book);
    }
    Ok(Value::Array(books))
}

fn event_detail(mut data: Value) -> Result<Value> {
    // The service accepts a detail containing only match_info. Project its
    // plain text before the generic filter can discard the entire response.
    let description = catalog_text(&data, &["match_info"]);
    let title = catalog_text(&data, &["match_name"]);
    let fields = data.as_object_mut().ok_or(Error::Schema("赛事详情"))?;
    fields.remove("match_name");
    if let Some(title) = title {
        fields.insert("title".into(), Value::String(title));
    }
    if let Some(text) = description {
        let key = if fields.get("description").is_some_and(|v| !v.is_null()) {
            "info"
        } else {
            "description"
        };
        fields.insert(key.into(), Value::String(text));
    }
    let mut event = display(data)?;
    if let Some(id) = event.as_object_mut().and_then(|row| row.remove("match_id")) {
        event["match"] = id;
    }
    Ok(event)
}

// Login Core has already checked the envelope, identity and requested class.
// These markers describe a read-only eligibility check. They are not a receipt
// and must never determine whether to offer a cancellation or retry a write.
fn fitness_booking(data: Value) -> Result<Value> {
    let mut markers = serde_json::Map::new();
    for key in [
        "can_appoint",
        "canAppoint",
        "is_appoint",
        "appoint_status",
        "check",
        "appoint",
        "is_black",
        "check_status",
    ] {
        // A marker can be false or zero. Reject arbitrary prose, identifying
        // numbers and nested objects rather than passing them through to a card.
        let value = match &data[key] {
            Value::Bool(value) => Value::Bool(*value),
            Value::Number(n) if n.as_i64().is_some_and(|v| (-9999..=9999).contains(&v)) => {
                Value::Number(n.clone())
            }
            Value::String(value) => {
                let code = value.trim();
                let digits = code.strip_prefix('-').unwrap_or(code);
                let short_code =
                    (1..=4).contains(&digits.len()) && digits.bytes().all(|v| v.is_ascii_digit());
                if !short_code
                    && !code.eq_ignore_ascii_case("true")
                    && !code.eq_ignore_ascii_case("false")
                {
                    continue;
                }
                Value::String(code.to_owned())
            }
            _ => continue,
        };
        markers.insert(key.to_owned(), value);
    }
    if markers.is_empty() {
        return Err(Error::Schema("体测预约资格"));
    }
    Ok(Value::Object(markers))
}

#[test]
fn fitness_booking_preserves_negative_flags_without_exposing_personal_fields() {
    let denied = json!({"can_appoint":false});
    assert!(display(denied.clone()).is_err());
    assert_eq!(fitness_booking(denied.clone()).unwrap(), denied);
    let states = json!({
        "is_appoint":0, "appoint_status":"01", "check_status":-1, "is_black":"false",
        "canAppoint":true, "check":"0", "appoint":1
    });
    assert_eq!(fitness_booking(states.clone()).unwrap(), states);
    let mixed = json!({
        "can_appoint":false, "status":1, "student_num":"ignored", "name":"ignored",
        "phone":"ignored", "check":{"name":"ignored"}, "is_appoint":"hidden",
        "appoint":123456789, "appoint_status":"123456789"
    });
    assert_eq!(fitness_booking(mixed).unwrap(), denied);
    for unknown in [
        json!({"status":1,"class_id":7}),
        json!({"is_appoint":null,"check":[]}),
        json!({"appoint":"https://example.invalid"}),
        json!({"can_appoint":"   ","check_status":"-"}),
    ] {
        assert!(fitness_booking(unknown).is_err());
    }
}

#[test]
fn textbooks_distinguish_empty_results_from_broken_rows_and_strip_unrelated_fields() {
    let page = |items| textbook_rows(json!({"data":{"dataList":items}}));
    assert_eq!(page(json!([])).unwrap(), json!([]));
    assert!(textbook_rows(json!({"data":{}})).is_err());
    for invalid in [
        json!(null),
        json!({}),
        json!([null]),
        json!([{"title":"<b></b>","id":9}]),
    ] {
        assert!(page(invalid).is_err());
    }
    let books = page(json!([
        {"bookName":" <em>线性代数</em> ", "authors":["甲","乙"], "publisher":"示例出版社",
         "isbn":"0123456789", "price":28.5, "bookId":42, "summary":"<p>向量</p>",
         "url":"https://example.invalid", "office":"ignored", "token":"ignored"},
        {"title":" ", "name":"分析", "author":{"name":"ignored"}, "publisher":"https://example.invalid"}
    ])).unwrap();
    assert_eq!(
        books,
        json!([
            {"title":"线性代数","author":"甲、乙","publisher":"示例出版社","isbn":"0123456789",
             "price":28.5,"id":42,"content":"向量"},
            {"title":"分析"}
        ])
    );
}

#[test]
fn sports_details_keep_only_sanitized_event_information() {
    let info = json!({"match_info":"<b>分组检录</b> https://example.invalid"});
    assert!(display(info.clone()).is_err());
    assert_eq!(
        event_detail(info).unwrap(),
        json!({"description":"分组检录"})
    );
    let full = event_detail(json!({
        "match_name":"田径赛","match_id":"0012","match_info":"操场集合",
        "date":"2026-12-24","token":"ignored","url":"https://example.invalid"
    }))
    .unwrap();
    assert_eq!(
        full,
        json!({
            "title":"田径赛","match":"0012","description":"操场集合","date":"2026-12-24"
        })
    );
    assert!(event_detail(json!({"match_info":{"id":"ignored"}})).is_err());
}

// The public bus service returns its ordered stops under a service-specific key.
// Reuse the existing display schema and sanitization without widening the allowlist.
fn bus_lines(mut rows: Vec<Value>) -> Result<Value> {
    for row in &mut rows {
        let Some(stops) = row["wayStationTimes"].as_array() else {
            continue;
        };
        let stations: Vec<_> = stops
            .iter()
            .filter_map(|stop| {
                let name = stop["wayStation"].as_str()?.trim();
                (!name.is_empty()).then(|| {
                    json!({
                        "wayStation": name,
                        "time": stop["wayStationTime"].as_str(),
                        "remark": stop["remark"].as_str(),
                    })
                })
            })
            .collect();
        if !stations.is_empty() && row["stations"].is_null() {
            row["stations"] = Value::Array(stations);
        }
    }
    display(Value::Array(rows))
}

#[test]
fn public_bus_stops_keep_order_and_only_display_fields() {
    let lines = bus_lines(vec![json!({
        "departureStation":"甲","arrivalStation":"丁","runTime":"08:00",
        "wayStationTimes":[
            {"wayStation":"乙","wayStationTime":"08:10","remark":"<b>东门</b>","private":"skip"},
            {"wayStationTime":"08:15"},
            {"wayStation":"丙"}
        ]
    })])
    .unwrap();
    assert_eq!(
        lines[0]["stations"],
        json!([
            {"wayStation":"乙","time":"08:10","remark":"东门"},
            {"wayStation":"丙","time":null,"remark":null}
        ])
    );
    assert_eq!(lines[0]["runTime"], "08:00");
    assert!(lines[0].get("wayStationTimes").is_none());
}

// Construct only the selected Core future, in its own stack frame. Some domain
// builders contain large HTTP state machines, particularly in debug builds.
#[inline(never)]
fn deferred<'a, F>(
    create: impl FnOnce() -> F,
) -> std::pin::Pin<Box<dyn Future<Output = Result<Value>> + Send + 'a>>
where
    F: Future<Output = Result<Value>> + Send + 'a,
{
    Box::pin(create())
}

// Never bridge a signed URL or forward application cookies. The Core checks the
// attachment origin, and the isolated client must not follow a second redirect.
async fn attachment(s: &Services, id: u64) -> Result<Value> {
    use base64::{Engine, engine::general_purpose::STANDARD};
    const LIMIT: usize = 6 * 1024 * 1024;
    let target = s.learning().attachment(id).await?;
    let transport = |_: reqwest::Error| Error::Request(xjtu_login_core::Error::Transport);
    let client = reqwest::Client::builder()
        .redirect(reqwest::redirect::Policy::none())
        .https_only(true)
        .timeout(std::time::Duration::from_secs(45))
        .build()
        .map_err(transport)?;
    let mut response = client
        .get(target.temporary_url().clone())
        .send()
        .await
        .map_err(transport)?;
    if response.status() != reqwest::StatusCode::OK {
        return Err(Error::Request(xjtu_login_core::Error::Http(
            "学堂附件",
            response.status(),
        )));
    }
    if response
        .headers()
        .get("content-type")
        .and_then(|h| h.to_str().ok())
        .is_some_and(|s| s.starts_with("text/html"))
    {
        return Err(Error::Authorization("学堂附件"));
    }
    let mut buf = Vec::new();
    while let Some(chunk) = response.chunk().await.map_err(transport)? {
        if chunk.len() > LIMIT - buf.len() {
            return Err(Error::Unsupported("大附件"));
        }
        buf.extend_from_slice(&chunk);
    }
    if buf.is_empty() {
        return Err(Error::Schema("附件"));
    }
    Ok(json!({"size":buf.len(),"download":STANDARD.encode(buf)}))
}

macro_rules! routes {
    ($list:ident,$run:ident,$accept:ident, $svc:ident : $ty:ty, $p:ident, $( $id:literal, $group:literal, $title:literal, $args:literal => $body:expr; )*)=>{
        pub(crate) fn $accept(kind:&str)->bool{matches!(kind,$($id)|*)}
        pub(crate) fn $list()->Vec<Value>{
            vec![$(json!({"kind":$id,"group":$group,"title":$title,"params":$args,"public":stringify!($list)=="anonymous"})),*]
        }
        pub(crate) async fn $run($svc:$ty,kind:&str,$p:&Value)->Result<Value>{
            if !$p.is_object(){return Err(Error::Input("params"))}
            match kind{$($id=> deferred(||async {$body}).await,)* _=>Err(Error::Input("kind"))}
        }
    }
}

routes!(anonymous, public, is_public, s: PublicServices, p,
    "busLines", "生活", "校车班次", "date" => bus_lines(s.bus().lines(date(p, "date")?).await?);
    "teachers", "生活", "教师查询", "keyword page?" => {
        directory::faculty(
            s.directory()
                .teachers(string(p, "keyword")?, page(p)? - 1)
                .await?,
        )
    };
    "departments", "生活", "院系部门", "" => {
        let d = s.directory().departments().await?;
        let rows = d["departments"].as_array().ok_or(Error::Schema("院系"))?;
        Ok(Value::Array(
            rows.iter()
                .map(|r| json!({"name":r["name"],"phone":r["phone"]}))
                .collect(),
        ))
    };
    "textbooks", "学堂", "教材检索", "keyword page?" => {
        textbook_rows(s.library().textbooks(string(p, "keyword")?, page(p)?).await?)
    };
    "runningRules", "体育", "校园跑规则", "" => Ok(json!(s.sports().running().rules().await?));
    "venueProjects", "体育", "场馆项目", "page?" => {
        Ok(Value::Array(
            s.venues()
                .projects(page(p)?)
                .await?
                .into_iter()
                .map(|r| json!({"id":r.id,"name":r.name,"address":r.address,"area":venue_area(r.address.as_deref())}))
                .collect(),
        ))
    };
    "venueAvailability", "体育", "场馆余量", "project date" => {
        let a = s
            .venues()
            .availability(number(p, "project")?, date(p, "date")?)
            .await?;
        if let (Some(e), Some(_)) = (a.available.error(), a.locked.error()) {
            return Err(e.clone());
        }
        Ok(
            json!({"available":a.available.value().map(|v|display(json!(v))).transpose()?,"locked":a.locked.value().map(|v|display(json!(v))).transpose()?}),
        )
    };
    "notices", "生活", "校园公告", "channel page?" => {
        use service::Channel::*;
        let channel = match string(p, "channel")? {
            "dean" => Dean,
            "graduate" => Graduate,
            "student" => Student,
            "network" => Network,
            "exam" => DeanExam,
            "course" => DeanCourse,
            "competition" => DeanCompetition,
            _ => return Err(Error::Input("channel")),
        };
        if p.get("url").is_some() {
            return notices::article(channel, string(p, "url")?).await;
        }
        if p.get("page").is_some() {
            let pg_num = page(p)?;
            let page_data = s
                .notices()
                .page(channel, if pg_num <= 1 { None } else { Some(pg_num) })
                .await?;
            return Ok(json!({
                "items": page_data.items.into_iter().map(|n| json!({
                    "title": n.title,
                    "url": n.url,
                    "date": n.date,
                    "category": n.category
                })).collect::<Vec<_>>(),
                "nextPage": page_data.next_page
            }));
        }
        Ok(Value::Array(
            s.notices()
                .latest(channel)
                .await?
                .into_iter()
                .map(|n| json!({"title":n.title,"url":n.url,"date":n.date,"category":n.category}))
                .collect(),
        ))
    };
);

routes!(personal, read, is_personal, s: &Services, p,
    "identity", "教务", "个人信息", "" => Ok(json!({"name":s.profile().identity().await?.name}));
    "enrollment", "教务", "学籍信息", "" => {
        let e = s.profile().enrollment().await?;
        Ok(
            json!({"grade":e.grade,"campus":e.campus,"academy":e.academy,"department":e.department,"major":e.major,"class":e.class}),
        )
    };
    "term", "教务", "当前学期", "" => Ok(json!(s.academic().current_term().await?));
    "mobileGrades", "教务", "移动教务成绩", "term?" => {
        let mut q = s.academic().mobile_grades();
        if p.get("term").is_some() {
            q = q.term(string(p, "term")?)
        }
        Ok(Value::Array(
            q.await?.into_iter().map(super::grade).collect(),
        ))
    };
    "termGrades", "教务", "学期成绩", "term" => {
        Ok(Value::Array(
            s.academic()
                .grades()
                .term(string(p, "term")?)
                .await?
                .into_iter()
                .map(super::grade)
                .collect(),
        ))
    };
    "termExams", "教务", "学期考试", "term" => {
        let rows = s.academic().exams().term(string(p, "term")?).await?;
        Ok(Value::Array(super::exams::rows(rows)))
    };
    "credits", "教务", "学分与绩点", "" => {
        let a = s.academic().summary().await?;
        Ok(
            json!({"earned":a.earned_credits,"gpa":a.gpa,"mean":a.mean,"gpaCredits":a.gpa_credits,"gradedCredits":a.graded_credits,"incomplete":a.incomplete}),
        )
    };
    "evaluations", "教务", "评教任务", "term" => display(json!(s.academic().evaluations(string(p, "term")?).await?));
    "attendance", "教务", "课程考勤", "from to page?" => {
        Ok(json!(
            s.attendance().records(range(p)?).page(page(p)?).await?
        ))
    };
    "punches", "教务", "打卡明细", "from to page?" => {
        Ok(json!(
            s.attendance()
                .events()
                .range(range(p)?)
                .page(page(p)?)
                .await?
        ))
    };
    "courses", "学堂", "我的课程", "" => Ok(json!(s.learning().courses().await?));
    "activities", "学堂", "课程活动", "id" => {
        let rows = s.learning().activities(number(p, "id")?).await?;
        Ok(Value::Array(rows.into_iter().map(|mut r|{
            let id=r["id"].as_u64().ok_or(Error::Schema("活动编号"))?;
            let title=r["title"].as_str().or(r["name"].as_str()).ok_or(Error::Schema("活动名称"))?.to_owned();
            Ok(json!({"id":id,"title":title,"type":r["type"].take(),"end_time":r["end_time"].take(),"is_closed":r["is_closed"].take()}))
        }).collect::<Result<_>>()?))
    };
    "activity", "学堂", "活动详情", "id" => {
        let mut a = s.learning().activity(number(p, "id")?).await?;
        let uploads = a["uploads"]
            .as_array()
            .into_iter()
            .flatten()
            .filter_map(|u| {
                let id = u["id"].as_u64()?;
                Some(json!({"upload_id":id,"name":u["name"],"size":u["size"]}))
            })
            .collect::<Vec<_>>();
        display(
            json!({"id":a["id"].take(),"title":a["title"].take(),"type":a["type"].take(),"description":a["description"].take(),"start_time":a["start_time"].take(),"end_time":a["end_time"].take(),"uploads":uploads}),
        )
    };
    "courseWork", "学堂", "课程作业", "id" => {
        let rows = s.learning().todos().all().course(number(p, "id")?).await?;
        Ok(json!(super::homework::ordered(rows)))
    };
    "submissions", "学堂", "提交记录", "id" => submission_rows(s.learning().submissions(number(p, "id")?).await?);
    "attachment", "学堂", "下载课程附件", "id" => attachment(s, number(p, "id")?).await;
    "replay", "学堂", "课堂回放信息", "id" => Ok(json!(s.learning().replay(number(p, "id")?).await?));
    "storage", "学堂", "学堂存储", "" => Ok(json!({"bytes":s.learning().storage().await?["storage_used"]}));
    "drive", "学堂", "思源网盘", "folder? keyword? page?" => {
        let mut q = s.extension().drive().list().page(page(p)?).page_size(30);
        if p.get("folder").is_some() {
            q = q.folder(number(p, "folder")?)
        }
        if p.get("keyword").is_some() {
            q = q.keyword(string(p, "keyword")?)
        }
        Ok(json!(q.await?))
    };
    "driveUsage", "学堂", "网盘已用空间", "" => Ok(json!({"bytes":s.extension().drive().used_storage().await?}));
    "balance", "生活", "校园卡余额", "" => Ok(json!({"cents":s.finance().balance().await?}));
    "electricityPortals", "生活", "宿舍电费入口", "" => {
        let disc = s.campus().electricity_portals_with_debug().await?;
        let portals = disc
            .portals
            .into_iter()
            .map(|p| json!({
                "name": p.name,
                "category": p.category,
                "directUrl": p.direct_url,
                "webvpnUrl": p.webvpn_url,
                "intranet": p.intranet,
                "host": p.host,
            }))
            .collect::<Vec<_>>();
        Ok(json!({
            "portals": portals,
            "debug": disc.debug,
        }))
    };
    "electricityItems", "生活", "电费项目", "" => {
        let raw = s.finance().electricity_items().await?;
        let arr = raw.as_array().cloned().unwrap_or_default();
        let items: Vec<Value> = arr.into_iter().filter_map(|row| {
            let id = match &row["feeitemid"] {
                Value::Number(n) => n.to_string(),
                Value::String(st) => st.trim().to_owned(),
                _ => return None,
            };
            if id.is_empty() { return None; }
            let name = row["name"].as_str().or_else(|| row["feeitemname"].as_str()).unwrap_or("").trim().to_owned();
            if name.is_empty() { return None; }
            let flag = row["flag"].as_str().unwrap_or("").to_owned();
            let type_name = row["feetypeBean"]["name"].as_str().unwrap_or("").to_owned();
            Some(json!({"id": id, "name": name, "flag": flag, "typeName": type_name}))
        }).collect();
        Ok(Value::Array(items))
    };
    "electricityQuery", "生活", "宿舍电费查询", "feeitemid type level params?" => {
        let feeitemid = string(p, "feeitemid")?;
        if feeitemid.len() > 20 || !feeitemid.bytes().all(|b| b.is_ascii_digit()) {
            return Err(Error::Input("feeitemid"));
        }
        let qtype = string(p, "type")?;
        if qtype != "select" && qtype != "IEC" {
            return Err(Error::Input("type"));
        }
        let level = p["level"]
            .as_u64()
            .or_else(|| p["level"].as_str().and_then(|s| s.trim().parse().ok()))
            .filter(|&n| n <= 6)
            .ok_or(Error::Input("level"))?;
        let mut form = vec![
            ("feeitemid".to_owned(), feeitemid.to_owned()),
            ("type".to_owned(), qtype.to_owned()),
            ("level".to_owned(), level.to_string()),
        ];
        if let Some(obj) = p.get("params").and_then(Value::as_object) {
            if obj.len() > 8 {
                return Err(Error::Input("params"));
            }
            for (k, v) in obj {
                if k.is_empty() || k.len() > 32 || !k.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-') {
                    return Err(Error::Input("params"));
                }
                let val_str = match v {
                    Value::String(st) => st.trim().to_owned(),
                    Value::Number(n) => n.to_string(),
                    _ => continue,
                };
                if val_str.len() > 128 || val_str.chars().any(char::is_control) {
                    return Err(Error::Input("params"));
                }
                if !val_str.is_empty() {
                    form.push((k.clone(), val_str));
                }
            }
        }
        let mut map = s.finance().electricity_query(&form).await?;
        fn strip_elec_secrets(v: &mut Value) {
            match v {
                Value::Object(m) => {
                    m.retain(|k, _| !matches!(k.to_ascii_lowercase().as_str(), "token" | "access_token" | "authorization" | "sign" | "ticket" | "cookie"));
                    for val in m.values_mut() { strip_elec_secrets(val); }
                }
                Value::Array(a) => a.iter_mut().for_each(strip_elec_secrets),
                _ => {}
            }
        }
        strip_elec_secrets(&mut map);
        Ok(json!({
            "total": map.get("total").cloned().unwrap_or(Value::Array(vec![])),
            "data": map.get("data").cloned().unwrap_or(Value::Null),
            "showData": map.get("showData").cloned().unwrap_or(Value::Null),
            "tipinfo": map.get("tipinfo").cloned().unwrap_or(Value::Null),
            "notPay": map.get("notPay").cloned().unwrap_or(Value::Bool(false)),
            "minMoney": map.get("minMoney").cloned().unwrap_or(Value::Null),
            "paidData": map.get("paidData").cloned().unwrap_or(Value::Null),
        }))
    };
    "transactions", "生活", "历史消费流水", "from to" => {
        let rows = s.finance().transactions(range(p)?).await?;
        Ok(Value::Array(rows.iter().map(|r| json!({
            "time": r.time, "merchant": r.merchant, "kind": r.kind,
            "cents": r.cents, "income": r.is_income()
        })).collect()))
    };
    "coupons", "生活", "加餐券", "" => display(json!(s.finance().coupons().await?));
    "busBookings", "生活", "乘车预约记录", "page?" => display(json!(s.bus().reservations().page(page(p)?).await?));
    "agenda", "办事", "个人日程", "" => display(json!(s.agenda().events().await?));
    "tasks", "办事", "门户待办", "page?" => display(json!(s.tasks().todos(page(p)?).await?));
    "taskCounts", "办事", "待办统计", "" => {
        let a = s.tasks().counts().await?;
        if let (Some(e), Some(_), Some(_)) = (a.todos.error(), a.by_app.error(), a.other.error()) {
            return Err(e.clone());
        }
        Ok(json!({"todos":a.todos.value(),"apps":a.by_app.value(),"other":a.other.value()}))
    };
    "overdue", "办事", "逾期提醒设置", "" => display(s.tasks().overdue_settings().await?);
    "messages", "办事", "消息中心", "page?" => display(json!(s.messages().list(page(p)?).await?));
    "unread", "办事", "未读消息数", "" => Ok(json!({"count":s.messages().unread_count().await?}));
    "history", "办事", "历史消息", "page?" => {
        let h = s.messages().history(page(p)?).await?;
        Ok(
            json!({"page":h.page_index,"pageSize":h.page_size,"total":h.total_count,"pages":h.total_pages,"records":display(json!(h.records))?}),
        )
    };
    "categories", "办事", "服务分类", "" => display(json!(s.campus().categories().await?));
    "myServices", "办事", "我的服务", "keyword?" => {
        let mut q = s.campus().my_services();
        if p.get("keyword").is_some() {
            q = q.keyword(string(p, "keyword")?)
        }
        display(json!(q.await?))
    };
    "reservations", "办事", "办事预约记录", "page?" => display(json!(s.campus().reservations().page(page(p)?).await?));
    "leaveWindow", "办事", "请假开放时间", "" => display(s.leave().window().await?);
    "leavePreview", "办事", "请假条件", "type" => display(s.leave().preview(leave_kind(p)?).await?);
    "leaveHistory", "办事", "请假记录", "page? status?" => {
        let mut q = s.leave().history().page(page(p)?);
        if p.get("status").is_some() {
            q = q.status(string(p, "status")?)
        }
        display(json!(q.await?))
    };
    "fitnessYears", "体育", "体测年度", "" => Ok(json!(s.sports().fitness().years().await?));
    "fitnessReport", "体育", "体测成绩", "year" => {
        Ok(json!(
            s.sports().fitness().result(string(p, "year")?).await?
        ))
    };
    "fitnessItem", "体育", "体测单项", "year item" => {
        display(
            s.sports()
                .fitness()
                .item(
                    string(p, "year")?,
                    number(p, "item")?
                        .try_into()
                        .map_err(|_| Error::Input("item"))?,
                )
                .await?,
        )
    };
    "vision", "体育", "视力记录", "year" => display(s.sports().fitness().vision(string(p, "year")?).await?);
    "fitnessNotices", "体育", "体测通知", "page?" => display(json!(s.sports().fitness().notices().page(page(p)?).await?));
    "fitnessPlans", "体育", "体测计划", "" => display(s.sports().fitness().plans().await?);
    "fitnessDates", "体育", "可预约日期", "plan location" => {
        Ok(json!(
            s.sports()
                .fitness()
                .available_dates(string(p, "plan")?, string(p, "location")?)
                .await?
                .iter()
                .map(ToString::to_string)
                .collect::<Vec<_>>()
        ))
    };
    "fitnessSlots", "体育", "体测场次", "plan location date" => {
        display(json!(
            s.sports()
                .fitness()
                .slots(string(p, "plan")?, string(p, "location")?, date(p, "date")?)
                .await?
        ))
    };
    "fitnessClass", "体育", "场次详情", "class time testTime" => {
        display(
            s.sports()
                .fitness()
                .class_details(FitnessClass::new(
                    string(p, "class")?,
                    string(p, "time")?,
                    string(p, "testTime")?,
                ))
                .await?,
        )
    };
    "fitnessBooking", "体育", "体测预约信息", "class time location" => fitness_booking(s.sports().fitness().booking_info(slot(p)?).await?);
    "fitnessTips", "体育", "预约须知", "" => Ok(json!(s.sports().fitness().booking_tips().await?));
    "exemptionYears", "体育", "免测年度", "" => display(s.sports().fitness().exemption_years().await?);
    "runningTerms", "体育", "校园跑学期", "" => Ok(json!(s.sports().running().terms().await?));
    "runningScore", "体育", "校园跑成绩", "term" => Ok(json!(s.sports().running().score(string(p, "term")?).await?));
    "runningRecords", "体育", "跑步记录", "term page?" => {
        let a = s
            .sports()
            .running()
            .records(string(p, "term")?, page(p)?)
            .await?;
        Ok(json!({"count":a.count,"records":display(json!(a.records))?}))
    };
    "sportsStudent", "体育", "体育课信息", "" => display(s.sports().courses().student().await?);
    "sportsMyCourses", "体育", "我的体育课", "" => {
        match s.sports().courses().my_courses().await {
            Ok(raw) => {
                let root = raw.get("data").unwrap_or(&raw);
                let mut rows = Vec::new();
                let push_course = |rows: &mut Vec<Value>, obj: &Value| {
                    let Some(m) = obj.as_object() else { return; };
                    let get = |keys: &[&str]| -> String {
                        keys.iter().find_map(|k| match m.get(*k) {
                            Some(Value::String(st)) => { let t = st.trim(); (!t.is_empty()).then(|| t.to_owned()) }
                            Some(Value::Number(n)) => Some(n.to_string()),
                            _ => None,
                        }).unwrap_or_default()
                    };
                    let id = get(&["course_id", "courseId", "id"]);
                    let name = get(&["course_name", "courseName", "name", "title"]);
                    if id.is_empty() && name.is_empty() { return; }
                    rows.push(json!({
                        "course_id": id,
                        "name": name,
                        "teacher": get(&["teacher_name", "teacherName", "teacher", "teachers"]),
                        "term": get(&["term_name", "termName", "term"]),
                        "time": get(&["course_time", "class_time", "time", "schooltime"]),
                        "place": get(&["place", "address", "location", "venue", "gym_name"]),
                        "status": get(&["course_status", "status"]),
                        "credit": get(&["credit", "credits"]),
                        "week": get(&["week", "weeks"]),
                    }));
                };
                if let Some(arr) = root.as_array() {
                    arr.iter().for_each(|item| push_course(&mut rows, item));
                } else if let Some(obj) = root.as_object() {
                    for key in ["list", "course_list", "courses"] {
                        if let Some(arr) = obj.get(key).and_then(Value::as_array) {
                            arr.iter().for_each(|item| push_course(&mut rows, item));
                        }
                    }
                    if let Some(detail) = obj.get("course_detail") {
                        push_course(&mut rows, detail);
                    }
                    if rows.is_empty() {
                        push_course(&mut rows, root);
                    }
                }
                Ok(Value::Array(rows))
            }
            Err(Error::Business { .. }) => Ok(Value::Array(vec![])),
            Err(e) => Err(e),
        }
    };
    "sportsGrades", "体育", "体育课成绩", "" => Ok(json!(s.sports().courses().grades().await?));
    "sportsWork", "体育", "体育课作业", "course" => {
        Ok(json!(
            s.sports().courses().homework(string(p, "course")?).await?
        ))
    };
    "sportsEvents", "体育", "体育赛事", "page?" => Ok(json!(s.sports().events().list().page(page(p)?).await?));
    "myEvents", "体育", "我的报名", "page?" => Ok(json!(s.sports().events().mine().page(page(p)?).await?));
    "event", "体育", "赛事详情", "match" => event_detail(s.sports().events().detail(string(p, "match")?).await?);
    "facilities", "体育", "体育设施", "" => display(json!(s.venues().facilities().await?));
    "venueRestrictions", "体育", "场馆限制", "" => display(s.venues().restrictions().await?);
    "venueOrders", "体育", "我的场馆订单", "page?" => Ok(json!(s.venues().orders().page(page(p)?).await?));
    "orderDetails", "体育", "体育订单详情", "order" => {
        display(
            s.venues()
                .order_details(SportsOrder::Id(string(p, "order")?))
                .await?,
        )
    };
    "scanPermission", "体育", "扫码权限", "" => Ok(json!({"allowed":s.venues().scan_permission().await?}));
);
