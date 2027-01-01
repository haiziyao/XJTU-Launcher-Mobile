//! A prepared operation stays inside the owning session. Never reconstruct a write from UI fields.
use super::catalog::{date, display, leave_kind, number, slot, string};
use base64::{Engine, engine::general_purpose::STANDARD};
use serde_json::{Value, json};
use std::{
    pin::Pin,
    sync::atomic::{AtomicU64, Ordering},
    time::{Duration, Instant},
};
use tokio::sync::{Mutex, oneshot};
use xjtu_login_core::service::*;

const OPERATIONS: &[(&str, &str, &str, &str)] = &[
    ("openMessage", "办事", "打开消息并标为已读", "message"),
    ("uploadLeave", "办事", "上传请假证明", "file"),
    (
        "applyLeave",
        "办事",
        "申请请假",
        "type start end reason destination? phone? evidence?",
    ),
    ("withdrawLeave", "办事", "撤回请假申请", "record"),
    ("cancelLeave", "办事", "销假", "record"),
    (
        "saveWork",
        "学堂",
        "保存作业草稿",
        "activity comment? file?",
    ),
    ("submitWork", "学堂", "提交作业", "activity comment? file?"),
    ("bookVenue", "体育", "预约场馆", "project date stock"),
    ("cancelVenue", "体育", "取消场馆订单", "order"),
    ("bookFitness", "体育", "预约体测", "class time location"),
    ("cancelFitness", "体育", "取消体测", "class time location"),
    ("registerEvent", "体育", "赛事报名", "match"),
    ("withdrawEvent", "体育", "撤销赛事报名", "match"),
    ("runningExemption", "体育", "申请校园跑免跑", ""),
    (
        "fitnessExemption",
        "体育",
        "申请体测免测",
        "freeType description photo itemCode subtype?",
    ),
    ("sportsOrder", "体育", "提交体育订单", "order detail"),
];
pub(crate) fn menu() -> Vec<Value> {
    OPERATIONS.iter().map(|(kind,group,title,params)|json!({"kind":kind,"group":group,"title":title,"params":params,"write":true})).collect()
}

type Job = Pin<Box<dyn Future<Output = Result<Value>> + Send>>;
type Barrier = (Value, oneshot::Sender<String>);
struct Draft {
    token: u64,
    created: Instant,
    proceed: oneshot::Sender<String>,
    job: Job,
    previews: tokio::sync::mpsc::Receiver<Barrier>,
    title: &'static str,
}
#[derive(Default)]
pub(crate) struct Desk(std::sync::Arc<Mutex<Option<Draft>>>);
struct Gate(tokio::sync::mpsc::Sender<Barrier>);
impl Gate {
    async fn wait(&self, data: Value) -> Result<String> {
        let (send, receive) = oneshot::channel();
        self.0
            .send((data, send))
            .await
            .map_err(|_| Error::DraftExpired("预览"))?;
        receive.await.map_err(|_| Error::DraftExpired("确认"))
    }
}
// Each barrier has its own token. Uploading an attachment never implies permission
// to submit homework, and a venue captcha cannot replay the original confirmation.
async fn advance(
    state: &mut Option<Draft>,
    mut job: Job,
    mut previews: tokio::sync::mpsc::Receiver<Barrier>,
    title: &'static str,
) -> Result<Value> {
    let (mut data, proceed) = tokio::select! {
        biased;
        result=&mut job=>return result,
        value=previews.recv()=>value.ok_or(Error::DraftExpired("预览"))?,
    };
    static NEXT: AtomicU64 = AtomicU64::new(1);
    let token = NEXT.fetch_add(1, Ordering::Relaxed);
    let caption = data
        .as_object_mut()
        .and_then(|m| m.remove("_title"))
        .unwrap_or(json!(title));
    let captcha = data.as_object_mut().and_then(|m| m.remove("_captcha"));
    *state = Some(Draft {
        token,
        created: Instant::now(),
        proceed,
        job,
        previews,
        title,
    });
    Ok(json!({"title":caption,"token":token,"preview":data,"captcha":captcha}))
}
impl Desk {
    pub(crate) async fn handle(&self, s: Services, mut p: Value) -> Result<Value> {
        let mut state = self
            .0
            .try_lock()
            .map_err(|_| Error::Input("请等待上次操作完成"))?;
        let result = match string(&p, "action")? {
            "prepare" => {
                state.take();
                let operation = string(&p, "operation")?.to_owned();
                let (_, _, title, keys) = OPERATIONS
                    .iter()
                    .find(|r| r.0 == operation)
                    .ok_or(Error::Input("操作"))?;
                let fields = p["fields"].as_object().ok_or(Error::Input("字段"))?;
                if fields.keys().any(|k| {
                    !keys
                        .split_whitespace()
                        .any(|f| f.trim_end_matches('?') == k)
                }) {
                    return Err(Error::Input("字段"));
                }
                let (preview, receive) = tokio::sync::mpsc::channel(1);
                let job: Job = Box::pin(perform(s, operation, p["fields"].take(), Gate(preview)));
                advance(&mut state, job, receive, title).await
            }
            "confirm" | "discard" => {
                let token = number(&p, "token")?;
                if state.as_ref().is_none_or(|d| d.token != token) {
                    return Err(Error::DraftExpired("预览"));
                }
                let draft = state.take().unwrap();
                if p["action"] == "discard" {
                    return Ok(json!({"discarded":true}));
                }
                if p["confirmed"] != true || draft.created.elapsed() >= Duration::from_secs(60) {
                    return Err(Error::DraftExpired("确认"));
                }
                draft
                    .proceed
                    .send(p["captcha"].as_str().unwrap_or("").trim().into())
                    .map_err(|_| Error::DraftExpired("确认"))?;
                advance(&mut state, draft.job, draft.previews, draft.title).await
            }
            _ => Err(Error::Input("操作")),
        };
        if let Some(draft) = state.as_ref() {
            let token = draft.token;
            let weak = std::sync::Arc::downgrade(&self.0);
            tokio::spawn(async move {
                tokio::time::sleep(Duration::from_secs(60)).await;
                if let Some(desk) = weak.upgrade() {
                    let mut pending = desk.lock().await;
                    if pending.as_ref().is_some_and(|d| d.token == token) {
                        pending.take();
                    }
                }
            });
        }
        result
    }
}

fn upload(p: &Value) -> Result<(&str, &str, Vec<u8>)> {
    let f = &p["file"];
    let encoded = f["bytes"]
        .as_str()
        .filter(|s| s.len() <= 8 * 1024 * 1024)
        .ok_or(Error::Input("文件过大"))?;
    let bytes = STANDARD
        .decode(encoded)
        .map_err(|_| Error::Input("文件内容"))?;
    Ok((string(f, "name")?, string(f, "mime")?, bytes))
}
async fn perform(s: Services, op: String, p: Value, gate: Gate) -> Result<Value> {
    let field = |k| string(&p, k);
    match op.as_str() {
        "openMessage" => {
            let draft = s.messages().detail(field("message")?)?;
            gate.wait(json!({"message":draft.preview()})).await?;
            display(draft.confirm().await?).map_err(|_| Error::OutcomeUnknown("消息"))
        }
        "uploadLeave" => {
            let (name, mime, bytes) = upload(&p)?;
            let size = bytes.len();
            let draft = s.leave().prepare_upload(name, mime, bytes)?;
            gate.wait(json!({"filename":name,"size":size})).await?;
            let receipt = draft.confirm().await?;
            Ok(json!({"evidence":receipt.id,"success":true}))
        }
        "applyLeave" | "withdrawLeave" | "cancelLeave" => {
            let draft = match op.as_str() {
                "applyLeave" => {
                    let dt = |k| {
                        chrono::NaiveDateTime::parse_from_str(field(k)?, "%Y-%m-%d %H:%M")
                            .map_err(|_| Error::Input(k))
                    };
                    let mut a = LeaveApplication::new(
                        leave_kind(&p)?,
                        dt("start")?,
                        dt("end")?,
                        field("reason")?,
                    );
                    if p.get("destination").is_some() {
                        a = a.destination(field("destination")?)
                    }
                    if p.get("phone").is_some() {
                        a = a.contact_phone(field("phone")?)
                    }
                    if p.get("evidence").is_some() {
                        a = a.evidence(field("evidence")?)
                    }
                    s.leave().prepare_apply(a)?
                }
                "withdrawLeave" => s.leave().prepare_withdraw(field("record")?)?,
                _ => s.leave().prepare_cancel(field("record")?)?,
            };
            gate.wait(p.clone()).await?;
            let r = draft.confirm().await?;
            Ok(json!({"record":r.id,"success":true}))
        }
        "saveWork" | "submitWork" => {
            let id = number(&p, "activity")?;
            let mut work = Homework::new(id, p["comment"].as_str().unwrap_or(""));
            if p.get("file").is_some() {
                let (name, _, bytes) = upload(&p)?;
                let pending = s.learning().prepare_upload(name, bytes).await?;
                let (filename, size) = pending.preview();
                gate.wait(json!({"_title":"上传作业附件","filename":filename,"size":size,"activity":id,"remark":"此步仅上传文件，随后需另行确认作业。"})).await?;
                work = work.with_file(pending.confirm().await?);
            }
            let draft = if op == "saveWork" {
                s.learning().save_draft(work).await?
            } else {
                s.learning().submit(work).await?
            };
            let v = draft.preview();
            gate.wait(json!({"activity":v.activity_id,"title":v.title,"course":v.course_id,"group":v.group_id,"comment":v.comment,"draft":v.save_only,"files":v.files.iter().map(|f|f.name()).collect::<Vec<_>>()})).await?;
            let receipt = draft.confirm().await?;
            Ok(
                json!({"submission":receipt.submission_id,"draft":receipt.saved_as_draft,"success":true}),
            )
        }
        "bookVenue" | "cancelVenue" => {
            let draft = if op == "bookVenue" {
                s.venues()
                    .book(
                        number(&p, "project")?,
                        date(&p, "date")?,
                        &[number(&p, "stock")?],
                    )
                    .await?
            } else {
                s.venues().cancel(field("order")?).await?
            };
            let mut preview = match draft.preview() {
                VenuePreview::Book {
                    project,
                    date,
                    slots,
                } => {
                    json!({"project":project,"date":date.to_string(),"slots":slots.iter().map(|r|json!({"area":r.area,"time":r.time,"price":r.price,"stock":r.stock_id})).collect::<Vec<_>>()})
                }
                VenuePreview::Cancel(order) => json!(order),
            };
            gate.wait(preview.clone()).await?;
            let mut result = draft.confirm().await?;
            if matches!(result, VenueReceipt::CaptchaRequired) && op == "bookVenue" {
                let next = s
                    .venues()
                    .book(
                        number(&p, "project")?,
                        date(&p, "date")?,
                        &[number(&p, "stock")?],
                    )
                    .await?;
                let VenuePreview::Book { slots, .. } = next.preview() else {
                    return Err(Error::DraftExpired("场馆"));
                };
                preview["slots"] = json!(slots
                    .iter()
                    .map(
                        |r| json!({"area":r.area,"time":r.time,"price":r.price,"stock":r.stock_id})
                    )
                    .collect::<Vec<_>>());
                preview["_captcha"] = json!(STANDARD.encode(next.captcha().await?));
                let code = gate.wait(preview).await?;
                if code.is_empty() {
                    return Err(Error::Input("验证码"));
                }
                result = next.confirm_with_captcha(&code).await?;
            }
            match result {
                VenueReceipt::Booked { order_id } | VenueReceipt::Cancelled { order_id } => {
                    Ok(json!({"order":order_id,"success":true}))
                }
                VenueReceipt::CaptchaRequired => {
                    Err(Error::Request(xjtu_login_core::Error::CaptchaRequired))
                }
            }
        }
        _ => {
            let sport = s.sports();
            let draft = match op.as_str() {
                "bookFitness" => sport.fitness().prepare_book(slot(&p)?)?,
                "cancelFitness" => sport.fitness().prepare_cancel(slot(&p)?)?,
                "registerEvent" => sport.events().prepare_registration(field("match")?)?,
                "withdrawEvent" => sport.events().prepare_withdrawal(field("match")?)?,
                "runningExemption" => sport.running().prepare_exemption()?,
                "sportsOrder" => s
                    .venues()
                    .prepare_order(field("order")?, field("detail")?)?,
                "fitnessExemption" => sport.fitness().prepare_exemption(FitnessExemption {
                    free_type: field("freeType")?,
                    description: field("description")?,
                    photo: field("photo")?,
                    item: field("itemCode")?,
                    stype: p.get("subtype").map(|_| field("subtype")).transpose()?,
                })?,
                _ => return Err(Error::Input("操作")),
            };
            // This action takes no fields. Show its scope in the local review
            // without treating the term browsed on the results page as a parameter.
            let preview = if op == "runningExemption" {
                json!({"info":"本次免跑申请不指定学期，适用范围以学校公布的规则为准。"})
            } else {
                p.clone()
            };
            gate.wait(preview).await?;
            draft.confirm().await?;
            Ok(json!({"success":true}))
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use xjtu_login_core::{Account, AccountContext};
    fn services() -> Services {
        AccountContext::builder(Account::new("offline", "synthetic".into()).unwrap())
            .device_name("test")
            .build()
            .unwrap()
            .services()
    }

    #[tokio::test]
    async fn stages_are_inert_until_confirmed_once_and_unknown_is_terminal() {
        use std::sync::{Arc, atomic::AtomicUsize};
        let calls = Arc::new(AtomicUsize::new(0));
        let count = calls.clone();
        let desk = Desk::default();
        let (tx, rx) = tokio::sync::mpsc::channel(1);
        let job = Box::pin(async move {
            let gate = Gate(tx);
            gate.wait(json!({"_title":"上传","filename":"sample.txt"}))
                .await?;
            count.fetch_add(1, Ordering::SeqCst);
            gate.wait(json!({"activity":8})).await?;
            count.fetch_add(1, Ordering::SeqCst);
            Err(Error::OutcomeUnknown("作业"))
        });
        let s = services();
        let first = advance(&mut *desk.0.lock().await, job, rx, "提交")
            .await
            .unwrap();
        assert_eq!(first["title"], "上传");
        assert_eq!(calls.load(Ordering::SeqCst), 0);
        let confirm = |v: &Value| json!({"action":"confirm","confirmed":true,"token":v["token"]});
        let other = Desk::default();
        assert!(other.handle(s.clone(), confirm(&first)).await.is_err());
        let next = desk.handle(s.clone(), confirm(&first)).await.unwrap();
        assert_ne!(next["token"], first["token"]);
        assert_eq!(next["title"], "提交");
        assert!(desk.handle(s.clone(), confirm(&first)).await.is_err());
        assert_eq!(calls.load(Ordering::SeqCst), 1);
        assert!(matches!(
            desk.handle(s.clone(), confirm(&next)).await,
            Err(Error::OutcomeUnknown(_))
        ));
        assert!(desk.handle(s, confirm(&next)).await.is_err());
        assert_eq!(calls.load(Ordering::SeqCst), 2);
    }
    #[tokio::test]
    async fn invalid_expired_and_discarded_tokens_do_not_open_messages() {
        let s = services();
        let desk = Desk::default();
        for mode in ["discard", "expired", "missing"] {
            let preview=desk.handle(s.clone(),json!({"action":"prepare","operation":"openMessage","fields":{"message":"sample"}})).await.unwrap();
            assert_eq!(preview["preview"]["message"], "sample");
            let token = preview["token"].as_u64().unwrap();
            if mode == "expired" {
                desk.0.lock().await.as_mut().unwrap().created -= Duration::from_secs(61)
            }
            let payload = json!({"action":if mode=="discard"{"discard"}else{"confirm"},"token":token,"confirmed":mode=="expired"});
            let outcome = desk.handle(s.clone(), payload).await;
            assert_eq!(outcome.is_ok(), mode == "discard");
            assert!(matches!(
                desk.handle(
                    s.clone(),
                    json!({"action":"confirm","token":token,"confirmed":true})
                )
                .await,
                Err(Error::DraftExpired(_))
            ));
        }
    }
    #[tokio::test]
    async fn leave_upload_previews_only_filename_and_size() {
        let d = Desk::default();
        let request = json!({"action":"prepare","operation":"uploadLeave","fields":{"file":{"name":"sample.txt","mime":"text/plain","bytes":"YWJj"}}});
        let reply = d.handle(services(), request).await.unwrap();
        assert_eq!(reply["preview"], json!({"filename":"sample.txt","size":3}));
        assert!(!reply.to_string().contains("YWJj"));
    }

    #[tokio::test]
    async fn running_exemption_has_a_reviewable_scope_without_sending_a_term() {
        let s = services();
        let d = Desk::default();
        let prepare = |fields: Value| json!({"action":"prepare","operation":"runningExemption","fields":fields});
        assert!(
            d.handle(s.clone(), prepare(json!({"term":"1"})))
                .await
                .is_err()
        );
        let preview = d.handle(s.clone(), prepare(json!({}))).await.unwrap();
        let cards =
            crate::campus::presentation::cards("campusAction", &preview["preview"], &Value::Null);
        assert_eq!(cards.len(), 1);
        assert!(cards[0]["text"].as_str().unwrap().contains("不指定学期"));
        assert!(preview["preview"].get("term").is_none());
        assert_eq!(cards[0]["links"], json!([]));
        d.handle(s, json!({"action":"discard","token":preview["token"]}))
            .await
            .unwrap();
    }

    #[tokio::test]
    async fn local_previews_never_dispatch_on_prepare() {
        let s = services();
        let d = Desk::default();
        for (name, fields) in [
            (
                "applyLeave",
                json!({"type":"sick","start":"2026-12-26 08:00","end":"2026-12-26 16:00","reason":"synthetic"}),
            ),
            ("cancelLeave", json!({"record":"123"})),
            ("withdrawLeave", json!({"record":"123"})),
            ("registerEvent", json!({"match":"1"})),
            ("withdrawEvent", json!({"match":"1"})),
            (
                "bookFitness",
                json!({"class":"3","time":"08:00","location":"5"}),
            ),
            (
                "cancelFitness",
                json!({"class":"3","time":"08:00","location":"5"}),
            ),
            ("sportsOrder", json!({"order":"1","detail":"2"})),
        ] {
            let result = d
                .handle(
                    s.clone(),
                    json!({"action":"prepare","operation":name,"fields":fields}),
                )
                .await;
            let preview = result.unwrap_or_else(|_| panic!("preview failed: {name}"));
            assert_eq!(preview["preview"], fields);
            assert!(
                !crate::campus::presentation::cards(
                    "campusAction",
                    &preview["preview"],
                    &Value::Null
                )
                .is_empty(),
                "missing review for {name}"
            );
            d.handle(
                s.clone(),
                json!({"action":"discard","token":preview["token"]}),
            )
            .await
            .unwrap();
        }
    }
}
