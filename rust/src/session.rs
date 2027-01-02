//! One process-local account. JNI callers run off the UI thread. When CAS needs
//! input the native future stays alive; answering never replays the password.
use crate::timetable::{Error, Query, Timetable, Week, campus_date};
use base64::{Engine, engine::general_purpose::STANDARD};
use chrono::{DateTime, NaiveDate, Utc};
use serde_json::{Value, json};
use std::{
    collections::HashMap,
    sync::{
        Arc, LazyLock, Mutex,
        atomic::{AtomicU64, Ordering},
    },
    time::{Duration, SystemTime},
};
use tokio::{
    sync::{oneshot, watch},
    time::timeout,
};
use xjtu_login_core::{AccessPolicy, Account, AccountContext, Answer, Challenge};

mod enrollment;

static STATE: LazyLock<Mutex<State>> = LazyLock::new(Mutex::default);
fn next_id() -> u64 {
    static SERIAL: AtomicU64 = AtomicU64::new(1);
    SERIAL.fetch_add(1, Ordering::Relaxed)
}

type Reply = oneshot::Sender<Value>;
type Result = std::result::Result<Value, Error>;
struct Session {
    ctx: AccountContext,
    services: xjtu_login_core::service::Services,
    policy: AccessPolicy,
    directory: Arc<crate::charon::Directory>,
    site: Option<crate::charon::Site>,
    opening: Option<String>,
    id: u64,
    table: Arc<Timetable>,
    stop: watch::Sender<()>,
    actions: Arc<crate::campus::actions::Desk>,
    selection: Arc<crate::campus::selection::Desk>,
    booking: Arc<xjtu_login_core::service::ReservationDesk>,
    authenticated: bool,
}
struct Prompt {
    session: u64,
    resume: oneshot::Sender<(String, Reply)>,
}
#[derive(Default)]
struct State {
    active: Option<Session>,
    prompts: HashMap<u64, Prompt>,
}
impl State {
    fn close(&mut self, session: u64) {
        if let Some(current) = self.active.take_if(|s| s.id == session) {
            current.table.close();
            // Dropping stop cancels pending reads and verification.
            self.prompts.retain(|_, p| p.session != session);
        }
    }
}

// Each concurrent week query has its own reply path, even on a shared account.
tokio::task_local! {
    static CALL: (u64, std::cell::RefCell<Option<Reply>>);
}
fn respond(body: Value) {
    CALL.with(|(_, slot)| {
        if let Some(reply) = slot.take() {
            let _ = reply.send(body);
        }
    });
}

async fn challenge(event: Challenge) -> Answer {
    // A WebView subrequest has no foreground user-interaction channel.
    let Ok(session) = CALL.try_with(|(id, _)| *id) else {
        return Answer::Cancel;
    };
    let id = next_id();
    let mut body = match &event {
        Challenge::ConfirmSms { phone_hint } => json!({"kind":"confirmSms","hint":phone_hint}),
        Challenge::SmsCode => json!({"kind":"sms"}),
        Challenge::Captcha(image) => json!({"kind":"captcha","image":STANDARD.encode(image)}),
        Challenge::ChooseIdentity(list) => json!({"kind":"identity","choices":list}),
    };
    body["status"] = json!("challenge");
    body["id"] = json!(id);
    let (resume, rx) = oneshot::channel();
    {
        let mut state = STATE.lock().unwrap();
        if !state.active.as_ref().is_some_and(|s| s.id == session) {
            return Answer::Cancel;
        }
        state.prompts.insert(id, Prompt { session, resume });
    }
    respond(body);
    let received = enrollment::challenge_wait(timeout(Duration::from_secs(180), rx)).await;
    STATE.lock().unwrap().prompts.remove(&id);
    let Ok(Ok((value, reply))) = received else {
        return Answer::Cancel;
    };
    CALL.with(|(_, slot)| slot.replace(Some(reply)));
    match event {
        Challenge::ConfirmSms { .. } if value == "send" => Answer::SendSms,
        Challenge::SmsCode | Challenge::Captcha(_) => Answer::Code(value),
        Challenge::ChooseIdentity(list) => value
            .parse::<usize>()
            .ok()
            .filter(|&i| i < list.len())
            .map(Answer::Identity)
            .unwrap_or(Answer::Cancel),
        _ => Answer::Cancel,
    }
}

pub(crate) fn failure(error: Error) -> Value {
    // Core supplies static descriptions. Do not serialize a URL, response or Debug payload.
    match error {
        Error::Http(step, status) => {
            return json!({"status":"error","code":"Http","httpStatus":status,"detail":step});
        }
        Error::Unexpected(reason) => {
            return json!({"status":"error","code":"Unexpected","detail":reason});
        }
        _ => {}
    }
    let code = match error {
        Error::InvalidJson => "Parse".to_owned(),
        _ => format!("{error:?}"),
    };
    json!({"status":"error","code":code})
}

fn login_failure(error: Error) -> Value {
    let stage = match error {
        Error::EntryUnavailable | Error::UnsupportedRoute => "route",
        Error::Rejected
        | Error::MfaRequired
        | Error::CaptchaRequired
        | Error::IdentityRequired
        | Error::CredentialsRequired
        | Error::IdentityConflict => "authentication",
        Error::Unauthorized => "siteAuthorization",
        Error::ContextInit | Error::AccountInit => "setup",
        Error::Unexpected(reason) if reason.contains("CAS") || reason.contains("认证") => {
            "authentication"
        }
        Error::IdentityMissing => "identity",
        Error::Parse => "timetable",
        _ => "unknown",
    };
    let mut reply = failure(error);
    reply["stage"] = json!(stage);
    reply
}

async fn run(
    session: u64,
    mut stop: watch::Receiver<()>,
    login: bool,
    job: impl Future<Output = Result> + Send + 'static,
) -> Result {
    let (reply, rx) = oneshot::channel();
    tokio::spawn(CALL.scope(
        (session, std::cell::RefCell::new(Some(reply))),
        async move {
            let result = tokio::select! {
                _ = stop.changed() => Err(Error::Superseded),
                result = job => result,
            };
            let mut state = STATE.lock().unwrap();
            let Some(active) = state.active.as_mut().filter(|s| s.id == session) else {
                respond(failure(Error::Superseded));
                return;
            };
            if login {
                if result.is_ok() {
                    active.authenticated = true
                } else {
                    state.close(session)
                }
            }
            respond(result.unwrap_or_else(if login { login_failure } else { failure }));
        },
    ));
    rx.await.map_err(|_| Error::Unavailable)
}

fn text<'a>(v: &'a Value, key: &str) -> std::result::Result<&'a str, Error> {
    v[key].as_str().ok_or(Error::Rejected)
}
fn number(v: &Value, key: &str) -> std::result::Result<u64, Error> {
    v[key].as_u64().ok_or(Error::Rejected)
}

pub(crate) fn network_changed() -> Result {
    let current = STATE
        .lock()
        .unwrap()
        .active
        .as_ref()
        .map(|s| (s.ctx.clone(), s.directory.clone()));
    if let Some((ctx, directory)) = current {
        directory.network_changed(&ctx);
    }
    Ok(json!({"status":"ok"}))
}

pub(crate) async fn login(mut v: Value) -> Result {
    let Value::String(password) = v["password"].take() else {
        return Err(Error::Rejected);
    };
    let account = Account::new(text(&v, "username")?, password).map_err(|_| Error::Rejected)?;
    let policy = match text(&v, "policy")? {
        "auto" => AccessPolicy::Auto,
        "direct" => AccessPolicy::Direct,
        "webvpn" => AccessPolicy::WebVpn,
        _ => return Err(Error::Rejected),
    };
    let ctx = AccountContext::builder(account)
        .device_name(v["device"].as_str().unwrap_or("Launcher Android"))
        .connect_timeout(Duration::from_secs(10))
        .timeout(Duration::from_secs(25))
        .on_challenge(challenge)
        .build()
        .map_err(|_| Error::ContextInit)?;
    let mut services = ctx.services().policy(policy);
    let postgraduate = v["postgraduate"] == true;
    if postgraduate {
        services = services.postgraduate();
    }
    let table = Arc::new(Timetable::new(services.clone()));
    let session = next_id();
    let (stop, rx) = watch::channel(());
    let directory = Arc::new(crate::charon::Directory::default());
    {
        let mut state = STATE.lock().unwrap();
        if let Some(id) = state.active.as_ref().map(|s| s.id) {
            state.close(id);
        }
        state.active = Some(Session {
            id: session,
            ctx: ctx.clone(),
            actions: Arc::default(),
            selection: Arc::new(crate::campus::selection::Desk::new(postgraduate)),
            booking: Arc::new(services.library().reservations()),
            services,
            policy,
            directory: directory.clone(),
            site: None,
            opening: None,
            table: table.clone(),
            stop,
            authenticated: false,
        });
    }
    let cancel = rx.clone();
    run(session, rx, true, async move {
        let today = campus_date(DateTime::<Utc>::from(SystemTime::now()))?;
        match table.refresh(today).await {
            Ok(_) | Err(Error::NoSemester) => {
                directory.warm(ctx, policy, postgraduate, cancel);
                Ok(json!({"status":"ok","session":session}))
            }
            Err(e) => Err(e),
        }
    })
    .await
}

pub(crate) async fn week(v: &Value) -> Result {
    let id = number(v, "session")?;
    let date = text(v, "monday")?
        .parse::<NaiveDate>()
        .map_err(|_| Error::InvalidDate)?;
    if Week::containing(date)?.monday != date {
        return Err(Error::InvalidDate);
    }
    let (table, rx) = {
        let state = STATE.lock().unwrap();
        let active = state
            .active
            .as_ref()
            .filter(|s| s.id == id && s.authenticated)
            .ok_or(Error::Superseded)?;
        (active.table.clone(), active.stop.subscribe())
    };
    let force = v["force"] == true;
    run(id,rx,false,async move {
        let fresh = if force { None } else { table.recent(date, Utc::now())? };
        let (schedule,offline) = if let Some(s) = fresh { (s,false) } else {
            match table.refresh(date).await? { Query::Fresh(s)=>(s,false), Query::Offline(s)=>(s,true) }
        };
        let terms = schedule.terms.iter().map(|(a,b)| [a.to_string(),b.to_string()]).collect::<Vec<_>>();
        let rows = schedule.lessons.into_iter().map(|l|json!({
            "title":l.name,"room":l.room.unwrap_or_default(),"start":l.start,"end":l.end,"date":l.date.to_string()
        })).collect::<Vec<_>>();
        Ok(json!({"status":"ok","courses":rows,"terms":terms,"offline":offline,"fetchedAt":schedule.fetched_at.timestamp_millis()}))
    }).await
}

fn authenticated(state: &mut State, id: u64) -> std::result::Result<&mut Session, Error> {
    state
        .active
        .as_mut()
        .filter(|s| s.id == id && s.authenticated)
        .ok_or(Error::Superseded)
}

pub(crate) async fn community_feed(v: &Value) -> Result {
    let id = number(v, "session")?;
    let site = text(v, "site")?.to_owned();
    let refresh = v["refresh"] == true;
    let (ctx, directory, stop) = {
        let mut state = STATE.lock().unwrap();
        let session = authenticated(&mut state, id)?;
        (
            session.ctx.clone(),
            session.directory.clone(),
            session.stop.subscribe(),
        )
    };
    run(id, stop, false, async move {
        crate::charon::feed::read(&ctx, &directory, &site, refresh).await
    })
    .await
}

pub(crate) async fn site(v: &Value) -> Result {
    let id = number(v, "session")?;
    let token = text(v, "token")?.to_owned();
    let (ctx, directory, mut stop) = {
        let mut state = STATE.lock().unwrap();
        let session = authenticated(&mut state, id)?;
        if v["op"] == "closeSite" {
            if session.opening.as_ref() == Some(&token) {
                session.opening = None;
            }
            if session.site.as_ref().is_some_and(|s| s.matches(&token)) {
                session.site = None;
            }
            return Ok(json!({"status":"ok"}));
        }
        session.site = None;
        session.opening = Some(token.clone());
        (
            session.ctx.clone(),
            session.directory.clone(),
            session.stop.subscribe(),
        )
    };
    let opened = tokio::select! {
        _=stop.changed()=> return Err(Error::Superseded),
        site=crate::charon::Site::open(ctx,directory,text(v,"host")?.to_owned(),token.clone())=>site,
    };
    let mut state = STATE.lock().unwrap();
    let session = authenticated(&mut state, id)?;
    if session.opening.as_ref() != Some(&token) {
        return Err(Error::Superseded);
    }
    session.opening = None;
    let opened = opened?;
    let port = opened.port;
    session.site = Some(opened);
    Ok(json!({"status":"ok","port":port}))
}

fn present(kind: &str, p: &Value, mut reply: Value) -> Result {
    if reply["status"] == "ok" {
        let data = &reply["data"];
        let source = data.get("preview").unwrap_or(data);
        reply["cards"] = json!(crate::campus::presentation::cards(kind, source, p));
    }
    Ok(reply)
}

pub(crate) async fn campus(v: &Value) -> Result {
    use crate::campus::{catalog, tools};
    let kind = text(v, "kind")?.to_owned();
    let params = v["params"].clone();
    if kind == "catalog" {
        return Ok(json!({"status":"ok","data":crate::campus::presentation::catalog()}));
    }
    if catalog::is_public(&kind) {
        let reply = tools::response(
            &kind,
            catalog::public(
                xjtu_login_core::service::PublicServices::new(),
                &kind,
                &params,
            )
            .await,
        )?;
        return present(&kind, &params, reply);
    }
    let id = number(v, "session")?;
    let enrollment_start =
        (kind == "enrollment" && params.is_object()).then(std::time::Instant::now);
    let (services, client, desk, actions, selection, ctx, stop, policy) = {
        let mut state = STATE.lock().unwrap();
        let session = authenticated(&mut state, id)?;
        (
            session.services.clone(),
            session.ctx.requester().policy(session.policy),
            session.booking.clone(),
            session.actions.clone(),
            session.selection.clone(),
            session.ctx.clone(),
            session.stop.subscribe(),
            session.policy,
        )
    };
    run(id, stop, false, async move {
        if kind == "sportsH5" {
            let grant = ctx
                .site_login(policy, xjtu_login_core::SsoSite::Sports)
                .await
                .map_err(|error| {
                    Error::from_classes(xjtu_login_core::service::Error::Request(error))
                })?;
            services.invalidate_site_token(xjtu_login_core::SsoSite::Sports);
            Ok(json!({"status":"ok","url": grant.callback.as_str()}))
        } else if let Some(started) = enrollment_start {
            // Observe the typed error before tools::response erases its source.
            enrollment::measured(started, &params, catalog::read(&services, &kind, &params)).await
        } else if kind == "enrollmentPreview" {
            enrollment::preview(&ctx, &client).await
        } else if kind == "selection" {
            tools::response(
                &kind,
                Box::pin(selection.read(&ctx, &client, &params)).await,
            )
        } else if kind == "libraryBooking" {
            Ok(desk.handle(&params).await)
        } else if kind == "campusAction" {
            present(
                &kind,
                &Value::Null,
                tools::response(&kind, actions.handle(services, params).await)?,
            )
        } else if params.is_null() {
            crate::campus::fetch(&services, &kind).await
        } else {
            let reply = tools::query(&services, &client, &kind, &params).await?;
            if catalog::is_personal(&kind) {
                present(&kind, &params, reply)
            } else {
                Ok(reply)
            }
        }
    })
    .await
}
pub(crate) fn logout(v: &Value) -> Result {
    STATE.lock().unwrap().close(number(v, "session")?);
    Ok(json!({"status":"ok"}))
}
pub(crate) async fn answer(mut v: Value) -> Result {
    let id = number(&v, "id")?;
    let prompt = STATE
        .lock()
        .unwrap()
        .prompts
        .remove(&id)
        .ok_or(Error::Superseded)?;
    if v["op"] == "cancel" {
        return Ok(json!({"status":"ok"}));
    }
    let Value::String(value) = v["value"].take() else {
        return Err(Error::Rejected);
    };
    let (reply, rx) = oneshot::channel();
    prompt
        .resume
        .send((value, reply))
        .map_err(|_| Error::Superseded)?;
    rx.await.map_err(|_| Error::Superseded)
}
#[cfg(test)]
mod tests {
    use super::*;
    use crate::dispatch::request;

    #[test]
    fn diagnostic_codes_keep_static_stage_and_status_separate() {
        let http = login_failure(Error::Http("认证跳转", 503));
        assert_eq!(http["code"], "Http");
        assert_eq!(http["detail"], "认证跳转");
        assert_eq!(http["httpStatus"], 503);
        let cas = login_failure(Error::Unexpected("未识别 CAS 密码登录表单"));
        assert_eq!(cas["stage"], "authentication");
        assert_eq!(cas["detail"], "未识别 CAS 密码登录表单");
    }

    #[test]
    fn login_stages_do_not_guess_the_origin_of_transport_errors() {
        for (error, stage) in [
            (Error::EntryUnavailable, "route"),
            (Error::Rejected, "authentication"),
            (Error::Unauthorized, "siteAuthorization"),
            (Error::Parse, "timetable"),
            (Error::Network, "unknown"),
            (Error::InvalidJson, "unknown"),
        ] {
            assert_eq!(login_failure(error)["stage"], stage);
        }
    }

    #[tokio::test]
    async fn rejects_invalid_inputs_without_network() {
        assert_eq!(
            request(json!({"op":"login","username":"","password":""})).await,
            Err(Error::Rejected)
        );
        assert_eq!(
            request(json!({"op":"week","session":0,"monday":"2026-09-08"})).await,
            Err(Error::InvalidDate)
        );
        assert_eq!(
            request(json!({"op":"week","session":0,"monday":"2026-09-07"})).await,
            Err(Error::Superseded)
        );
    }

    async fn answer(prompt: &Value, value: &str) -> Result {
        request(json!({"op":"answer","id":prompt["id"],"value":value})).await
    }

    #[tokio::test]
    async fn prompts_are_one_shot_and_logout_retires_pending_challenges() {
        let ctx = AccountContext::builder(Account::new("synthetic", "example".into()).unwrap())
            .device_name("mock")
            .build()
            .unwrap();
        let table = Arc::new(Timetable::new(ctx.services()));
        let id = next_id();
        let (stop, rx) = watch::channel(());
        STATE.lock().unwrap().active = Some(Session {
            id,
            actions: Arc::default(),
            selection: Arc::new(crate::campus::selection::Desk::new(false)),
            booking: Arc::new(ctx.services().library().reservations()),
            services: ctx.services(),
            policy: AccessPolicy::Auto,
            ctx,
            directory: Arc::default(),
            site: None,
            opening: None,
            table: table.clone(),
            stop,
            authenticated: false,
        });
        let sms = run(id, rx.clone(), true, async {
            assert!(matches!(
                challenge(Challenge::ConfirmSms { phone_hint: None }).await,
                Answer::SendSms
            ));
            assert!(
                matches!(challenge(Challenge::SmsCode).await,Answer::Code(code) if code=="1234")
            );
            assert!(matches!(
                challenge(Challenge::ChooseIdentity(vec!["example".into()])).await,
                Answer::Identity(0)
            ));
            Ok(json!({"status":"ok"}))
        })
        .await
        .unwrap();
        assert_eq!(sms["kind"], "confirmSms");
        let code = answer(&sms, "send").await.unwrap();
        assert_eq!(code["kind"], "sms");
        assert_eq!(answer(&sms, "send").await, Err(Error::Superseded));
        let identity = answer(&code, "1234").await.unwrap();
        assert_eq!(identity["choices"], json!(["example"]));
        assert_eq!(answer(&identity, "0").await.unwrap()["status"], "ok");

        let captcha = run(id, rx.clone(), false, async {
            assert!(matches!(
                challenge(Challenge::Captcha(vec![1, 2, 3])).await,
                Answer::Cancel
            ));
            Err(Error::CaptchaRequired)
        })
        .await
        .unwrap();
        assert_eq!(captcha["image"], "AQID");
        request(json!({"op":"cancel","id":captcha["id"]}))
            .await
            .unwrap();
        assert_eq!(answer(&captcha, "test").await, Err(Error::Superseded));
        let pending = run(id, rx, false, async {
            challenge(Challenge::SmsCode).await;
            Err(Error::MfaRequired)
        })
        .await
        .unwrap();
        request(json!({"op":"logout","session":id})).await.unwrap();
        assert_eq!(answer(&pending, "1234").await, Err(Error::Superseded));
        assert_eq!(
            table.cached(NaiveDate::from_ymd_opt(2026, 9, 7).unwrap()),
            Err(Error::Superseded)
        );
    }
}
