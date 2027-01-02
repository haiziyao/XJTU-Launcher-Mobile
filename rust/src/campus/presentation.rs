//! Localized fields, result cards and navigation shared by Compose and SwiftUI.
use crate::timetable::campus_date;
use chrono::{Days, Utc};
use serde_json::{Value, json};

fn label(k: &str) -> &str {
    match k {
        "leaveType" => "假别",
        "leaveId" => "请假记录编号",
        "leaveStatus" => "审批状态",
        "msgId" | "messageId" => "消息编号",
        "msgType" => "消息类型",
        "read" => "已读",
        "startTime" | "beginTime" => "开始时间",
        "endTime" => "结束时间",
        "startDate" => "开始日期",
        "endDate" => "结束日期",
        "can_appoint" | "canAppoint" => "预约资格标记",
        "is_appoint" => "预约标记",
        "appoint_status" | "appoint" => "预约状态",
        "check" | "check_status" => "资格状态",
        "is_black" => "限制状态",
        "courseName" => "课程名称",
        "location_name" => "地点",
        "class_name" => "场次",
        "match_id" => "赛事编号",
        "match_name" => "赛事",
        "isbn" => "ISBN",
        "remark" => "备注",
        "overdueEnabled" => "已启用逾期提醒",
        "overdueTime" => "提醒时间",
        "info" => "说明",
        "restrictions" => "限制",
        "plan_class_name" => "地点",
        "plan_class_id" => "班次编号",
        "plan_name" => "计划",
        "plan_id" => "计划编号",
        "plan_desc" => "计划说明",
        "location_id" => "地点编号",
        "class_id" => "场次编号",
        "class_time" => "场次时间",
        "test_time" => "测试时间",
        "departureStation" => "始发站",
        "arrivalStation" => "到达站",
        "runTime" => "发车时间",
        "seatCount" => "总座位",
        "usedSeatCount" => "已用座位",
        "wayStation" => "途经站",
        "runPlanName" => "运行计划",
        "current" => "当前页",
        "addTime" => "添加时间",
        "taskSummary" => "待办摘要",
        "taskStatus" => "状态",
        "nodeName" => "步骤",
        "readed" => "已读",
        "editTime" => "更新时间",
        "messageTypeName" => "消息类别",
        "is_closed" => "已关闭",
        "published" => "已发布",
        "submit_times" => "提交次数",
        "filename" | "file_name" => "文件名",
        "storage_used" => "已使用",
        "left" | "left_eye" | "l_eye" => "左眼",
        "right" | "right_eye" | "r_eye" => "右眼",
        "height" => "身高",
        "weight" => "体重",
        "KCMC" => "课程名称",
        "JSMC" => "教师名称",
        "PJZT" => "评教状态",
        "file" => "选择文件（最大 6 MB）",
        "upload_id" => "附件编号",
        "id" => "编号",
        "page" => "页码",
        "page_size" | "pageSize" => "每页条数",
        "pages" => "总页数",
        "total" | "totalnum" => "总数",
        "keyword" => "关键词",
        "folder" => "文件夹编号",
        "from" => "开始日期",
        "to" => "结束日期",
        "term" => "学期",
        "year" => "年度",
        "date" => "日期",
        "project" => "场馆项目编号",
        "stock" | "stockid" => "场次编号",
        "order" | "order_id" => "订单编号",
        "detail" | "details_id" => "明细编号",
        "match" => "赛事编号",
        "message" => "消息编号",
        "activity" => "活动编号",
        "record" => "请假记录编号",
        "type" => "类型",
        "start" => "开始",
        "end" => "结束",
        "reason" => "原因",
        "destination" => "目的地",
        "phone" => "联系电话",
        "email" => "电子邮箱",
        "office" => "办公地点",
        "nameEn" => "英文名",
        "professionalTitle" => "职称",
        "position" => "职务",
        "degree" => "学位",
        "discipline" => "学科",
        "research" => "研究方向",
        "evidence" => "证明材料编号",
        "comment" => "作业正文",
        "description" => "说明",
        "photo" => "证明材料引用",
        "itemCode" => "项目代码",
        "freeType" => "免测类型",
        "subtype" => "子类型",
        "item" => "项目序号",
        "class" => "班级",
        "time" | "time_no" => "时间",
        "testTime" => "测试时间",
        "location" => "地点",
        "plan" => "计划编号",
        "status" | "state" => "状态",
        "course" => "课程",
        "channel" => "频道",
        "name" | "sname" => "名称",
        "title" => "标题",
        "course_code" => "课程代码",
        "start_date" => "起始日",
        "end_date" => "结束日",
        "earned" => "已获学分",
        "mean" => "平均分",
        "gpa" => "绩点",
        "gradedCredits" => "计分学分",
        "gpaCredits" => "绩点学分",
        "incomplete" => "待出分",
        "grade" => "等级",
        "score" => "成绩",
        "passed" => "通过",
        "credits" => "学分",
        "code" => "代码",
        "teacher" => "教师",
        "place" => "地点",
        "week" => "周次",
        "seat" => "座位",
        "valid" => "有效",
        "is_folder" => "文件夹",
        "size" | "bytes" => "大小",
        "parent_id" => "上级目录",
        "academy" => "学院",
        "department" => "院系",
        "major" => "专业",
        "campus" => "校区",
        "cents" => "金额",
        "merchant" => "商户",
        "kind" => "类别",
        "bookName" => "书名",
        "author" => "作者",
        "publisher" => "出版社",
        "count" => "数量",
        "todos" => "待办",
        "other" => "其他",
        "apps" => "按应用",
        "address" => "地址",
        "area" => "场地",
        "price" => "价格",
        "available" => "可用",
        "locked" => "锁定",
        "remain" => "余量",
        "success" => "操作成功",
        "draft" | "is_draft" => "仅保存草稿",
        "submitted_at" => "提交时间",
        "group" => "小组",
        "submission" => "提交编号",
        "distance" => "里程（公里）",
        "morning_count" => "晨跑次数",
        "morning_distance" => "晨跑里程（公里）",
        "activity_count" => "B类活动次数",
        "activity_distance" => "B类活动里程",
        "duration_sec" => "累计时长（秒）",
        "created" | "created_at" | "createTime" => "创建时间",
        "end_time" => "截止时间",
        "start_time" => "开始时间",
        "total_score" => "总分",
        "total_grade" => "总评",
        "report_status" => "报告状态",
        "number" => "序号",
        "converted" => "折算分",
        "checked" => "当前年度",
        "allowed" => "允许扫码",
        "course_id" => "课程编号",
        "course_name" => "课程名称",
        "activity_id" => "活动编号",
        "items" => "项目",
        "rows" | "records" => "记录",
        "details" => "明细",
        "slots" => "时段",
        "content" => "内容",
        "summary" => "摘要",
        "teacherName" | "teachername" => "教师",
        "collegeName" => "学院",
        "msgTitle" => "消息",
        "sendTime" => "发送时间",
        "appName" => "应用",
        "isRead" => "已读",
        "lineName" => "线路",
        "startStation" => "始发站",
        "endStation" => "终点站",
        "departTime" => "发车时间",
        "arrivalTime" => "到达时间",
        "data" | "dataList" | "list" | "teacherData" => "结果",
        "videos" => "视频",
        "label" => "清晰度",
        "best_audio" => "推荐音轨",
        "mute" => "静音",
        "categoryName" => "分类",
        "taskName" => "任务",
        "serviceName" => "服务",
        "subject" => "主题",
        "categories" => "分类",
        "departments" => "部门",
        "text" => "正文",
        "url" => "原文",
        _ => k,
    }
}
fn form_field(kind: &str, arg: &str, today: chrono::NaiveDate) -> Value {
    let k = arg.trim_end_matches('?');
    let default = match k {
        "from" => (today - Days::new(6)).to_string(),
        "to" | "date" => today.to_string(),
        "page" => "1".into(),
        "type" => "personal".into(),
        _ => String::new(),
    };
    let name = match (kind, k) {
        ("activities" | "courseWork", "id") => "课程编号",
        ("activity" | "submissions", "id") => "活动编号",
        ("attachment", "id") => "附件编号",
        ("replay", "id") => "课堂编号",
        ("sportsWork", "course") => "课程编号",
        ("applyLeave", "start") => "开始时间（年-月-日 时:分）",
        ("applyLeave", "end") => "结束时间（年-月-日 时:分）",
        ("applyLeave" | "leavePreview", "type") => "请假类型",
        ("textbooks", "keyword") => "书名",
        ("teachers", "keyword") => "教师姓名",
        ("drive", "keyword") => "搜索文件名",
        ("drive", "folder") => "文件夹编号",
        ("fitnessBooking" | "bookFitness" | "cancelFitness" | "fitnessClass", "class") => {
            "场次编号"
        }
        (
            "fitnessDates" | "fitnessSlots" | "fitnessBooking" | "bookFitness" | "cancelFitness",
            "location",
        ) => "地点编号",
        _ => label(k),
    };
    json!({"key":k,"label":name,"optional":arg.ends_with('?'),"initial":default,"numeric":matches!(k,"page"|"folder"|"activity"|"stock"|"project"|"id"|"item")})
}

// Empty deep links (search, category, related services) start at a read-only
// list. The selected record supplies identifiers. No lookup by display name.
fn origin(kind: &str) -> Option<(&'static str, &'static str)> {
    Some(match kind {
        "activities" | "courseWork" | "activity" | "submissions" | "attachment" | "replay"
        | "saveWork" | "submitWork" => ("courses", "选择课程"),
        "termGrades" | "termExams" | "evaluations" => ("term", "选择学期"),
        "venueAvailability" | "bookVenue" => ("venueProjects", "选择场馆和时段"),
        "cancelVenue" => ("venueOrders", "从我的场馆订单选择"),
        "registerEvent" | "event" => ("sportsEvents", "选择体育赛事"),
        "withdrawEvent" => ("myEvents", "从我的报名选择"),
        "runningScore" | "runningRecords" => ("runningTerms", "选择校园跑学期"),
        "sportsWork" => ("sportsGrades", "选择体育课程"),
        "fitnessReport" | "fitnessItem" | "vision" => ("fitnessYears", "选择体测年度"),
        "fitnessDates" | "fitnessSlots" | "fitnessBooking" | "fitnessClass" | "bookFitness"
        | "cancelFitness" => ("fitnessPlans", "选择体测地点和场次"),
        "openMessage" => ("messages", "从收件箱选择消息"),
        "withdrawLeave" | "cancelLeave" => ("leaveHistory", "选择对应的请假记录"),
        _ => return None,
    })
}

pub(crate) fn catalog() -> Value {
    let mut entries = super::catalog::anonymous();
    entries.extend(super::catalog::personal());
    entries.extend(super::actions::menu());
    let today = campus_date(Utc::now()).expect("today");
    for row in &mut entries {
        if row["kind"] == "enrollment" {
            row["enrollmentPreview"] = json!(true);
        }
        if let Some((source, prompt)) = origin(row["kind"].as_str().unwrap()) {
            row["source"] = json!(source);
            row["prompt"] = json!(prompt);
        }
        let fields = row["params"]
            .as_str()
            .unwrap()
            .split_whitespace()
            .map(|arg| form_field(row["kind"].as_str().unwrap(), arg, today))
            .collect::<Vec<_>>();
        row["section"] = json!(match row["kind"].as_str().unwrap() {
            "courses" | "activities" | "activity" | "courseWork" | "submissions" | "replay"
            | "storage" | "saveWork" | "submitWork" | "uploadWork" | "attachment" => "思源学堂",
            "drive" | "driveUsage" => "思源网盘",
            "attendance" | "punches" => "考勤",
            "identity" | "enrollment" => "个人资料",
            "busLines" | "busBookings" => "校车",
            "balance" | "transactions" | "coupons" | "electricityItems" | "electricityQuery" | "electricityPortals" => "校园卡",
            "messages" | "history" | "unread" | "openMessage" => "消息",
            "agenda" | "tasks" | "taskCounts" | "overdue" => "日程与待办",
            "categories" | "myServices" | "reservations" => "办事大厅",
            "sportsGrades" | "sportsWork" | "sportsStudent" | "sportsMyCourses" => "体育课",
            "registerEvent" | "withdrawEvent" | "event" | "myEvents" | "sportsEvents" => "体育赛事",
            "runningRules" | "runningTerms" | "runningScore" | "runningRecords"
            | "runningExemption" => "校园跑",
            "venueProjects" | "venueAvailability" | "venueOrders" | "bookVenue" | "cancelVenue"
            | "sportsOrder" | "orderDetails" | "scanPermission" | "venueRestrictions"
            | "facilities" => "场馆预约",
            _ => match row["group"].as_str().unwrap() {
                "体育" => "体质测试",
                "教务" => "成绩与考试",
                "生活" => "校园黄页",
                "学堂" => "图书资料",
                _ => "请假",
            },
        });
        row["fields"] = json!(fields);
    }
    Value::Array(entries)
}

fn field(v: &Value) -> String {
    match v {
        Value::Bool(true) => "是".into(),
        Value::Bool(false) => "否".into(),
        Value::String(s) => s.clone(),
        Value::Number(n) => n.to_string(),
        _ => String::new(),
    }
}
fn format(k: &str, v: &Value) -> String {
    match (k, v.as_i64()) {
        ("cents", Some(n)) => format!("¥{:.2}", n as f64 / 100.),
        ("size" | "bytes", Some(n)) if n >= 1_048_576 => format!("{:.2} MB", n as f64 / 1_048_576.),
        ("size" | "bytes", Some(n)) => format!("{n} B"),
        _ => field(v),
    }
}
fn lines(v: &Value, skip: &str, kind: &str, reference: &mut Vec<String>) -> Vec<String> {
    let mut out = vec![];
    if let Some(obj) = v.as_object() {
        for (k, value) in obj {
            if k == skip
                || value.is_null()
                || matches!(k.as_str(), "url" | "download")
                || (kind == "transactions" && k == "income")
                || (kind == "venueProjects" && k == "area")
                || (kind == "termExams" && matches!(k.as_str(), "startAtMs" | "endAtMs"))
            {
                continue;
            }
            if let Some(rows) = value.as_array() {
                for child in rows {
                    let text = if child.is_object() {
                        lines(child, "", kind, reference).join(" · ")
                    } else {
                        field(child)
                    };
                    if !text.is_empty() {
                        out.push(text)
                    }
                }
            } else if value.is_object() {
                out.extend(lines(value, "", kind, reference))
            } else {
                let t = if k == "type" && value == "personal" {
                    "事假".into()
                } else if k == "type" && value == "sick" {
                    "病假".into()
                } else if k == "type" && value == "homework" {
                    "作业".into()
                } else if k == "type" && value == "lesson" {
                    "课堂".into()
                } else {
                    format(k, value)
                };
                if !t.is_empty() {
                    let name = match (kind, k.as_str()) {
                        ("enrollment", "grade") => "年级",
                        ("activity" | "activities" | "courseWork", "id") => "活动编号",
                        ("submissions", "id") => "提交编号",
                        ("campusAction", "class") => "场次编号",
                        ("campusAction", "location") if obj.contains_key("class") => "地点编号",
                        _ => label(k),
                    };
                    let line = format!("{name}  {t}");
                    // Display a human title and timing first. Record references can
                    // still be inspected, and confirmation fields are never folded.
                    if matches!(
                        kind,
                        "activity"
                            | "activities"
                            | "courseWork"
                            | "submissions"
                            | "sportsWork"
                            | "sportsGrades"
                            | "fitnessSlots"
                            | "fitnessPlans"
                            | "available"
                            | "locked"
                            | "messages"
                            | "history"
                            | "punches"
                            | "attendance"
                            | "venueProjects"
                            | "sportsEvents"
                            | "myEvents"
                    ) && matches!(
                        k.as_str(),
                        "id" | "course_id"
                            | "activity_id"
                            | "upload_id"
                            | "stockid"
                            | "class_id"
                            | "plan_id"
                            | "location_id"
                            | "msgId"
                            | "messageId"
                    ) {
                        reference.push(line);
                    } else {
                        out.push(line);
                    }
                }
            }
        }
    }
    out
}
// The venue and sports platforms do not share order identifiers. Only bind a
// detail when this very row contains both keys and echoes the exact lookup.
fn verified_order(row: &Value, query: &Value) -> Option<Value> {
    fn key(value: &Value) -> Option<String> {
        match value {
            Value::String(s)
                if !s.is_empty()
                    && s.len() <= 128
                    && s != "0"
                    && s.chars()
                        .all(|c| c.is_ascii_alphanumeric() || matches!(c, '-' | '_')) =>
            {
                Some(s.clone())
            }
            n if n.as_u64().is_some_and(|id| id > 0) => Some(field(n)),
            _ => None,
        }
    }
    let order = key(&row["order_id"])?;
    let detail = key(&row["details_id"])?;
    (order == key(&query["order"])?).then(|| json!({"order":order,"detail":detail}))
}

fn card(kind: &str, v: &Value, p: &Value) -> Value {
    let key = [
        "title",
        "name",
        "course",
        "msgTitle",
        "taskName",
        "teacherName",
        "teachername",
        "bookName",
        "lineName",
        "sname",
        "merchant",
        "area",
        "plan_class_name",
        "year",
        "date",
        "time",
        "subject",
        "serviceName",
    ]
    .into_iter()
    .find(|k| !field(&v[*k]).is_empty())
    .unwrap_or("");
    let title = if key.is_empty() {
        field(v)
    } else {
        field(&v[key])
    };
    let mut links = vec![];
    let mut add = |kind: &str, label: &str, params: Value| {
        links.push(json!({"kind":kind,"label":label,"params":params}))
    };
    let id = &v["id"];
    match kind {
        "campusAction" if v["success"] == true && !field(&v["evidence"]).trim().is_empty() => add(
            "applyLeave",
            "填写请假申请",
            json!({"evidence":v["evidence"]}),
        ),
        "activity" => {
            if id.as_u64().is_some_and(|n| n > 0) && id == &p["id"] {
                if v["type"] == "lesson" {
                    add("replay", "回放信息", json!({"id":id}))
                } else if v["type"] == "homework" {
                    add("submissions", "提交记录", json!({"id":id}));
                    add("saveWork", "保存草稿", json!({"activity":id}));
                    add("submitWork", "提交作业", json!({"activity":id}))
                }
            }
            if let Some(files) = v["uploads"].as_array() {
                for f in files {
                    if let Some(id) = f["upload_id"].as_u64() {
                        add(
                            "attachment",
                            &format!("下载 {}", f["name"].as_str().unwrap_or("附件")),
                            json!({"id":id,"filename":f["name"]}),
                        );
                    }
                }
            }
        }
        "drive" if v["is_folder"] == true => add("drive", "打开文件夹", json!({"folder":id})),
        "courses" => {
            add("activities", "课程活动", json!({"id":id}));
            add("courseWork", "课程作业", json!({"id":id}))
        }
        "activities" | "courseWork" if id.is_number() => {
            add("activity", "查看活动", json!({"id":id}));
            if v["type"] == "homework" || v["kind"] == "homework" {
                add("submissions", "提交记录", json!({"id":id}));
                add("saveWork", "保存草稿", json!({"activity":id}));
                add("submitWork", "提交作业", json!({"activity":id}))
            }
        }
        "leaveHistory" => {
            let record = match &v["leaveId"] {
                Value::String(s) => s.trim().to_owned(),
                n if n.as_u64().is_some_and(|id| id > 0) => field(n),
                _ => String::new(),
            };
            if !record.is_empty() && !record.chars().any(char::is_control) {
                match v["leaveStatus"].as_str() {
                    Some("待审批" | "待审核" | "审批中") => {
                        add("withdrawLeave", "核对撤回申请", json!({"record": record}))
                    }
                    Some("待销假") => add("cancelLeave", "核对销假", json!({"record": record})),
                    _ => {}
                }
            }
        }
        "messages" | "history" => {
            if let Some(id) = ["id", "msgId", "messageId"]
                .iter()
                .map(|key| &v[*key])
                .find(|v| {
                    v.as_u64().is_some_and(|n| n > 0)
                        || v.as_str().is_some_and(|s| {
                            !s.trim().is_empty() && !s.chars().any(char::is_control)
                        })
                })
            {
                add("openMessage", "查看详情", json!({"message":id}))
            }
        }
        "venueProjects" => add("venueAvailability", "查看余量", json!({"project":id})),
        "venueOrders" => add("cancelVenue", "核对取消", json!({"order":id})),
        "orderDetails" => {
            if let Some(params) = verified_order(v, p) {
                add("sportsOrder", "核对这条体育订单明细", params)
            }
        }
        "fitnessYears" => {
            add("fitnessReport", "成绩报告", json!({"year":v["year"]}));
            add("vision", "视力记录", json!({"year":v["year"]}))
        }
        "runningTerms" => {
            add("runningScore", "查看成绩", json!({"term":id}));
            add("runningRecords", "跑步记录", json!({"term":id}))
        }
        "sportsEvents" | "myEvents" => {
            add("event", "赛事详情", json!({"match":id}));
            if kind == "sportsEvents" {
                add("registerEvent", "报名", json!({"match":id}))
            } else {
                add("withdrawEvent", "撤销报名", json!({"match":id}))
            }
        }
        "fitnessPlans" if !v["location_id"].is_null() && !p["plan"].is_null() => add(
            "fitnessDates",
            "查可预约日期",
            json!({"plan":p["plan"],"location":v["location_id"]}),
        ),
        "fitnessSlots" if !v["class_id"].is_null() && !v["class_time"].is_null() => {
            let params =
                json!({"class":v["class_id"],"time":v["class_time"],"location":p["location"]});
            if !field(&v["test_time"]).trim().is_empty() {
                add(
                    "fitnessClass",
                    "查看场次详情",
                    json!({
                        "class":v["class_id"], "time":v["class_time"], "testTime":v["test_time"]
                    }),
                );
            }
            add("fitnessBooking", "查预约信息", params.clone());
            add("bookFitness", "核对场次", params)
        }
        "term" => {
            add("termGrades", "学期成绩", json!({"term":v}));
            add("termExams", "学期考试", json!({"term":v}));
            add("evaluations", "评教任务", json!({"term":v}))
        }
        "fitnessReport"
            if !p["year"].is_null()
                && v["number"].as_u64().is_some_and(|n| (1..=7).contains(&n)) =>
        {
            add(
                "fitnessItem",
                "查看单项详情",
                json!({"year":p["year"], "item":v["number"]}),
            )
        }
        "fitnessDates" => add(
            "fitnessSlots",
            "查看场次",
            json!({"plan":p["plan"],"location":p["location"],"date":v}),
        ),
        "sportsGrades" if !v["course_id"].is_null() => {
            add("sportsWork", "体育作业", json!({"course":v["course_id"]}))
        }
        _ => {}
    }
    let mut reference = Vec::new();
    let mut body = lines(v, key, kind, &mut reference);
    if title.is_empty() && body.is_empty() {
        body.append(&mut reference);
    }
    let mut result = json!({"title":title, "text":body.join("\n"), "links":links});
    if !reference.is_empty() {
        result["reference"] = json!(reference.join("\n"));
    }
    result
}

fn venue_cards(data: &Value, p: &Value) -> Vec<Value> {
    let mut out = Vec::new();
    let mut seen = std::collections::HashMap::new();
    // The two lists are queried separately. Locked rows take precedence, and
    // the authenticated inventory check also rejects non-unique stock IDs.
    for key in ["available", "locked"] {
        let Some(rows) = data[key].as_array() else {
            continue;
        };
        for row in rows {
            let stock = if row["stockid"].is_null() {
                &row["stock"]["id"]
            } else {
                &row["stockid"]
            };
            let id = field(stock).trim().parse::<u64>().ok().filter(|n| *n > 0);
            let index = id
                .map(|id| *seen.entry(id).or_insert(out.len()))
                .unwrap_or(out.len());
            let mut item = card(key, row, p);
            let state = if key == "locked" {
                "锁定"
            } else if [&row["remain"], &row["stock"]["remain"]]
                .iter()
                .any(|n| !n.is_null() && field(n).trim().parse::<f64>().is_ok_and(|v| v <= 0.0))
            {
                "无余量"
            } else if index < out.len()
                || id.is_none()
                || (row.get("status").is_some() && field(&row["status"]).trim() != "1")
            {
                "暂不可约"
            } else {
                item["links"] = json!([{"kind":"bookVenue","label":"核对预约",
                    "params":{"project":p["project"],"date":p["date"],"stock":id}}]);
                "可用"
            };
            item["title"] = json!(format!("{state} · {}", field(&item["title"])));
            if index < out.len() {
                out[index] = item;
            } else {
                out.push(item);
            }
        }
    }
    out
}

fn meta_is_page(kind: &str, data: &Value) -> bool {
    matches!(
        kind,
        "attendance"
            | "punches"
            | "teachers"
            | "drive"
            | "history"
            | "messages"
            | "tasks"
            | "reservations"
            | "leaveHistory"
            | "busBookings"
            | "venueOrders"
            | "sportsEvents"
            | "myEvents"
    ) && ["records", "teacherData", "items", "rows", "dataList"]
        .iter()
        .any(|key| data[*key].is_array())
}

pub(crate) fn cards(kind: &str, data: &Value, p: &Value) -> Vec<Value> {
    if kind == "venueAvailability" {
        return venue_cards(data, p);
    }
    let mut out = vec![];
    if let Some(rows) = data.as_array() {
        out.extend(rows.iter().map(|v| card(kind, v, p)));
        return out;
    }
    if !data.is_object() {
        return vec![card(kind, data, p)];
    }
    let mut meta = data.clone();
    let plan = json!({"plan":data["plan_id"]});
    let p = if kind == "fitnessPlans" { &plan } else { p };
    for key in [
        "plan_class",
        "items",
        "rows",
        "teacherData",
        "records",
        "dataList",
        "departments",
        "categories",
        "details",
        "slots",
        "videos",
    ] {
        if let Some(rows) = data[key].as_array() {
            meta.as_object_mut().unwrap().remove(key);
            out.extend(rows.iter().map(|row| card(kind, row, p)));
        }
    }
    // Page counters are for pagination, not records. Keep the original
    // payload intact for native filters and overview statistics.
    if let Some(fields) = meta.as_object_mut() {
        if meta_is_page(kind, data) {
            for key in [
                "page",
                "pageSize",
                "page_size",
                "pages",
                "current",
                "totalnum",
                "total",
            ] {
                fields.remove(key);
            }
        }
        if kind == "runningRecords" && data["records"].as_array().is_some_and(Vec::is_empty) {
            fields.remove("count");
        }
    }
    let summary = card(kind, &meta, p);
    if summary["title"] != "" || summary["text"] != "" {
        out.insert(0, summary)
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::campus::catalog;
    #[test]
    fn only_the_matching_sports_order_can_open_a_detail_preview() {
        let p = json!({"order":"002"});
        let row = json!({"order_id":"002","details_id":7,"title":"网球"});
        let result = cards("orderDetails", &row, &p);
        assert_eq!(result[0]["links"][0]["kind"], "sportsOrder");
        assert_eq!(
            result[0]["links"][0]["params"],
            json!({"order":"002","detail":"7"})
        );
        for bad in [
            json!({"order_id":"2","details_id":7}),
            json!({"order_id":"002","details_id":0}),
            json!({"order_id":"002","details_id":"unknown/1"}),
            json!({"order_id":"002","details":[{"details_id":"7"}]}),
            json!({"id":"002","detail":"7"}),
        ] {
            assert!(
                cards("orderDetails", &bad, &p)
                    .iter()
                    .all(|c| c["links"] == json!([]))
            );
        }
        let order = json!({"id":"002","order_id":"002","details_id":"7"});
        let venue = cards("venueOrders", &order, &p);
        assert_eq!(venue[0]["links"][0]["kind"], "cancelVenue");
        assert_eq!(venue[0]["links"].as_array().unwrap().len(), 1);
    }

    #[test]
    fn wallet_direction_stays_in_the_data_for_the_wallet_renderer() {
        let data = json!([{"merchant":"示例食堂","cents":500,"income":false}]);
        let rows = cards("transactions", &data, &json!({}));
        assert_eq!(rows[0]["title"], "示例食堂");
        assert_eq!(rows[0]["text"], "金额  ¥5.00");
        assert_eq!(data[0]["income"], false);
    }
    #[test]
    fn grade_has_enrollment_specific_meaning_and_preview_is_not_a_public_service() {
        let data = json!({"grade":"2024"});
        assert_eq!(
            cards("enrollment", &data, &json!({}))[0]["text"],
            "年级  2024"
        );
        assert_eq!(cards("other", &data, &json!({}))[0]["text"], "等级  2024");
        let entries = super::catalog();
        let rows = entries.as_array().unwrap();
        assert!(
            rows.iter()
                .any(|r| r["kind"] == "enrollment" && r["enrollmentPreview"] == true)
        );
        assert!(rows.iter().all(|r| r["kind"] != "enrollmentPreview"));
        assert!(!catalog::is_public("enrollmentPreview"));
    }
    #[tokio::test]
    async fn every_catalog_entry_has_one_route_and_rejects_malformed_requests() {
        let mut ids = std::collections::HashSet::new();
        let entries = super::catalog();
        let rows = entries.as_array().unwrap();
        let actions = crate::campus::actions::menu();
        let svc = xjtu_login_core::AccountContext::builder(
            xjtu_login_core::Account::new("synthetic", "sample".into()).unwrap(),
        )
        .device_name("test")
        .build()
        .unwrap()
        .services();
        for row in rows {
            let kind = row["kind"].as_str().unwrap();
            assert!(ids.insert(kind));
            assert_eq!(
                catalog::is_public(kind) as u8
                    + catalog::is_personal(kind) as u8
                    + actions.iter().any(|r| r["kind"] == kind) as u8,
                1
            );
            assert!(!row["section"].as_str().unwrap().is_empty());
            let mut fields = std::collections::HashSet::new();
            for f in row["fields"].as_array().unwrap() {
                assert!(fields.insert(f["key"].as_str().unwrap()));
                assert_ne!(f["label"], f["key"]);
            }
            if catalog::is_public(kind) {
                assert!(
                    catalog::public(
                        xjtu_login_core::service::PublicServices::new(),
                        kind,
                        &Value::Null
                    )
                    .await
                    .is_err()
                );
            } else if catalog::is_personal(kind) {
                assert!(catalog::read(&svc, kind, &Value::Null).await.is_err());
            } else {
                let invalid =
                    json!({"action":"prepare","operation":kind,"fields":{"unknown":true}});
                assert!(
                    crate::campus::actions::Desk::default()
                        .handle(svc.clone(), invalid)
                        .await
                        .is_err()
                );
            }
        }
        assert!(ids.contains("drive") && ids.contains("openMessage") && ids.contains("bookVenue"));
    }
    #[test]
    fn selectors_point_to_read_only_roots_and_keep_record_ids() {
        let menu = super::catalog();
        let rows = menu.as_array().unwrap();
        for row in rows.iter().filter(|r| r["source"].is_string()) {
            let root = rows.iter().find(|r| r["kind"] == row["source"]).unwrap();
            assert_ne!(root["write"], true);
            assert!(root.get("source").is_none());
            assert!(
                root["fields"]
                    .as_array()
                    .unwrap()
                    .iter()
                    .all(|f| f["optional"] == true)
            );
        }
        for kind in ["activities", "courseWork", "saveWork", "attachment"] {
            assert_eq!(origin(kind).unwrap().0, "courses");
        }
        let lessons = cards(
            "activities",
            &json!([{"id":9,"type":"lesson"},{"id":10,"type":"homework"}]),
            &json!({}),
        );
        assert_eq!(lessons[0]["links"].as_array().unwrap().len(), 1);
        assert_eq!(lessons[1]["links"][1]["params"]["id"], 10);
        assert_eq!(lessons[1]["links"][3]["params"]["activity"], 10);
    }

    #[test]
    fn homework_detail_actions_require_the_selected_activity() {
        let item = json!({"id":13,"title":"报告","type":"homework","uploads":[{"name":"实验","upload_id":17}]});
        let result = &cards("activity", &item, &json!({"id":13}))[0];
        assert_eq!(result["title"], "报告");
        assert!(!field(&result["text"]).contains("编号"));
        assert!(field(&result["text"]).contains("作业"));
        assert!(field(&result["reference"]).contains("活动编号  13"));
        assert_eq!(result["links"][0]["kind"], "submissions");
        assert_eq!(result["links"][2]["params"]["activity"], 13);
        assert_eq!(result["links"][3]["params"]["id"], 17);
        let wrong = &cards("activity", &item, &json!({"id":23}))[0];
        assert!(
            wrong["links"]
                .as_array()
                .unwrap()
                .iter()
                .all(|v| v["kind"] == "attachment")
        );
        let lesson = json!({"id":7,"type":"lesson"});
        let links = &cards("activity", &lesson, &json!({"id":7}))[0]["links"];
        assert_eq!(links.as_array().unwrap().len(), 1);
        assert_eq!(links[0]["kind"], "replay");
    }

    #[test]
    fn empty_lists_and_exam_timestamps_are_not_rows() {
        for kind in ["history", "drive", "teachers", "attendance", "punches"] {
            let d = json!({"records":[],"page":1,"pageSize":20,"total":0,"pages":0,"totalnum":0});
            assert!(cards(kind, &d, &json!({})).is_empty());
        }
        assert!(
            cards(
                "runningRecords",
                &json!({"records":[],"count":3}),
                &json!({})
            )
            .is_empty()
        );
        let data = json!([{"title":"考试","startAtMs":1234,"endAtMs":5678,"seat":"15"}]);
        let result = cards("termExams", &data, &json!({}));
        assert_eq!(result[0]["text"], "座位  15");
        assert_eq!(data[0]["endAtMs"], 5678);
    }

    #[test]
    fn receipts_and_verified_rows_are_the_only_action_sources() {
        let inbox = cards(
            "messages",
            &json!([{"id":null,"msgId":"M42"},{"id":""}]),
            &json!({}),
        );
        assert_eq!(inbox[0]["links"][0]["params"]["message"], "M42");
        assert_eq!(inbox[1]["links"], json!([]));
        let preview = json!({"evidence":"sample","type":"sick"});
        assert_eq!(
            cards("campusAction", &preview, &json!({}))[0]["links"],
            json!([])
        );
        let receipt = json!({"evidence":"sample","success":true});
        assert_eq!(
            cards("campusAction", &receipt, &json!({}))[0]["links"][0]["kind"],
            "applyLeave"
        );
        let records = json!([{"leaveId":71,"leaveStatus":"待审批"},{"leaveId":72,"leaveStatus":"待销假"},
            {"id":73,"leaveStatus":"待审批"},{"leaveId":74,"leaveStatus":0}]);
        let result = cards("leaveHistory", &records, &json!({}));
        assert_eq!(result[0]["links"][0]["kind"], "withdrawLeave");
        assert_eq!(result[1]["links"][0]["params"]["record"], "72");
        assert_eq!(result[2]["links"], json!([]));
        assert_eq!(result[3]["links"], json!([]));
        let slots = json!([{"class_id":"1","class_time":"9","test_time":"10"},{"class_id":"2","class_time":"9"}]);
        let rows = cards("fitnessSlots", &slots, &json!({"location":"L"}));
        assert_eq!(rows[0]["links"][0]["params"]["testTime"], "10");
        assert_eq!(rows[1]["links"][0]["kind"], "fitnessBooking");
        let preview = cards(
            "campusAction",
            &json!({"class":"A","location":"B"}),
            &json!({}),
        );
        assert!(preview[0]["text"].as_str().unwrap().contains("场次编号"));
    }

    #[test]
    fn files_and_slots_keep_context_but_locked_slots_cannot_book() {
        let rows = cards(
            "drive",
            &json!({"items":[{"id":7,"is_folder":true,"name":"课程"},{"id":9,"is_folder":false,"name":"课件","size":15}]}),
            &Value::Null,
        );
        assert_eq!(rows[0]["links"][0]["params"]["folder"], 7);
        assert_eq!(rows[1]["links"], json!([]));
        let rows = cards(
            "venueAvailability",
            &json!({"available":[{"sname":"A","stockid":1}],"locked":[{"sname":"B","stockid":2}]}),
            &json!({"project":10,"date":"2026-12-26"}),
        );
        assert_eq!(
            rows[0]["links"][0]["params"],
            json!({"stock":1,"date":"2026-12-26","project":10})
        );
        assert_eq!(rows[1]["links"], json!([]));
    }
    #[test]
    fn venue_slots_reject_empty_unavailable_duplicate_and_locked_inventory() {
        let rows = cards(
            "venueAvailability",
            &json!({"available":[
                {"sname":"A","stockid":1,"remain":0},
                {"sname":"B","stockid":"2","stock":{"remain":"0"}},
                {"sname":"C","stockid":3,"status":0},
                {"sname":"D","stockid":"4","status":"1","remain":2},
                {"sname":"E","stockid":5},{"sname":"E","stockid":"5"},
                {"sname":"F","stockid":"6","status":"1","remain":"3"},
                {"sname":"G","stockid":0}
            ],"locked":[{"sname":"D","stock":{"id":4}},{"sname":"D","stockid":"4"}]}),
            &json!({"project":10,"date":"2026-12-26"}),
        );
        assert_eq!(rows.len(), 7);
        assert_eq!(rows[0]["title"], "无余量 · A");
        assert_eq!(rows[1]["title"], "无余量 · B");
        assert_eq!(rows[2]["title"], "暂不可约 · C");
        assert_eq!(rows[3]["title"], "锁定 · D");
        assert_eq!(rows[4]["title"], "暂不可约 · E");
        assert_eq!(rows[5]["title"], "可用 · F");
        assert_eq!(rows[5]["links"][0]["params"]["stock"], 6);
        for (i, row) in rows.iter().enumerate() {
            if i != 5 {
                assert_eq!(row["links"], json!([]));
            }
        }
    }
    #[test]
    fn untyped_schemas_do_not_expose_location_tokens_or_fabricate_success() {
        let r=catalog::display(json!({"title":"课程","cookie":"secret","url":"https://example.org/private","files":[{"name":"资料","signed":"hidden"}]})).unwrap();
        assert_eq!(r, json!({"title":"课程","files":[{"name":"资料"}]}));
        assert!(catalog::display(json!({"unknown":1})).is_err());
        assert_eq!(catalog::display(json!([])).unwrap(), json!([]));
    }
}
