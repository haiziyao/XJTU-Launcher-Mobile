//! Per-call measurements only. Never log the result or the authentication challenge.
use super::{Result, failure, present};
use crate::campus::tools;
use serde_json::{Value, json};
use std::{
    cell::Cell,
    time::{Duration, Instant},
};
use xjtu_login_core::{
    AccountContext, AuthState, Error as RequestError, Requester, Service, endpoints::LMS_PROFILE,
    service,
};

// Only the four organization labels shared with enrollment cross the bridge.
// The LMS profile also contains contacts and identifiers. Never forward the profile.
fn study_fields(ctx: &AccountContext, profile: &Value) -> Result {
    let id = &profile["id"];
    let identifier = id.as_u64().or_else(|| id.as_str()?.trim().parse().ok());
    if profile["success"] == false || !identifier.is_some_and(|v| v > 0) {
        return Err(crate::timetable::Error::IdentityMissing);
    }
    let number = match &profile["user_no"] {
        Value::String(s) => s.clone(),
        Value::Number(n) if n.as_u64().is_some_and(|v| v > 0) => n.to_string(),
        _ => return Err(crate::timetable::Error::IdentityMissing),
    };
    ctx.check_student_number(&number)
        .map_err(|e| crate::timetable::Error::from_classes(service::Error::Request(e)))?;
    let mut data = json!({});
    for (source, field) in [
        ("grade", "grade"),
        ("department", "department"),
        ("program", "major"),
        ("klass", "class"),
    ] {
        let value = &profile[source];
        let label = value.get("name").unwrap_or(value);
        let text = match label {
            Value::String(s) => s.trim().to_owned(),
            Value::Number(n) if field == "grade" && n.is_u64() => n.to_string(),
            _ => continue,
        };
        if !text.is_empty() && text.len() <= 256 && !text.chars().any(char::is_control) {
            data[field] = Value::String(text);
        }
    }
    Ok(data)
}

// An optional parallel read for an already authenticated LMS session. No login,
// challenge, alternate account or replacement of the authoritative enrollment result.
pub(super) async fn preview(ctx: &AccountContext, client: &Requester) -> Result {
    use crate::timetable::Error;
    let unavailable = || Ok(json!({"status":"unavailable"}));
    let Ok(mode) = client.mode_for(LMS_PROFILE).await else {
        return unavailable();
    };
    let signed_in = || ctx.auth_state(mode, Service::Lms) == AuthState::Authenticated;
    if !signed_in() {
        return unavailable();
    }
    let profile = client
        .clone()
        .auto_login(false)
        .get(LMS_PROFILE)
        .timeout(Duration::from_millis(1800))
        .send_json()
        .await;
    let profile = match profile {
        Err(RequestError::IdentityMismatch) => return Err(Error::IdentityConflict),
        Ok(value) if signed_in() => value,
        _ => return unavailable(),
    };
    let data = study_fields(ctx, &profile)?;
    if data == json!({}) {
        return unavailable();
    }
    Ok(json!({"status":"ok","data":data}))
}

tokio::task_local! {
    static INTERACTION: Cell<Duration>;
}

// A challenge suspends the same Core future until a new bridge call answers it.
// Concurrent requests have independent scopes, including on the same account.
pub(super) async fn challenge_wait<T>(wait: impl Future<Output = T>) -> T {
    let start = Instant::now();
    let result = wait.await;
    let _ = INTERACTION.try_with(|elapsed| elapsed.set(elapsed.get() + start.elapsed()));
    result
}

fn stage(result: &service::Result<Value>) -> &'static str {
    use RequestError as R;
    use service::Error as S;
    let Err(error) = result else {
        return "complete";
    };
    match error {
        S::Request(R::ProbeUnavailable) => "entry",
        S::UnsupportedRoute | S::Request(R::UnsupportedRoute) => "route",
        S::Request(R::Http("读取 JSON", _)) => "read",
        S::Request(R::Http(step, _) | R::Network(step)) => match *step {
            "认证跳转"
            | "CAS 页面"
            | "短信验证"
            | "图形验证码"
            | "提交二次验证"
            | "提交身份选择"
            | "重新读取授权入口" => "authentication",
            "身份校验" => "identity",
            _ => "unknown",
        },
        S::Request(R::Unexpected(
            "业务回调重复跳转"
            | "认证跳转次数过多"
            | "未授权的认证跳转"
            | "禁止重放认证表单"
            | "登录跳转地址无效",
        )) => "authentication",
        S::Request(R::Unexpected(reason)) if reason.contains("CAS") => "authentication",
        S::Request(
            R::CredentialsRequired
            | R::Rejected
            | R::CaptchaRequired
            | R::MfaRequired
            | R::IdentityRequired,
        ) => "authentication",
        S::Authorization(_) => "siteAuthorization",
        S::Request(R::SessionExpired) => "session",
        S::Request(R::IdentityMismatch | R::IdentityMissing) | S::Identity => "identity",
        S::Schema(_) | S::Request(R::InvalidJson) => "parse",
        _ => "unknown",
    }
}

const KNOWN_FAILURE_REASONS: &[&str] = &[
    "未识别 CAS 密码登录表单",
    "无法识别 CAS 认证配置",
    "无法确认 CAS 二次验证配置",
    "业务回调重复跳转",
    "认证跳转次数过多",
    "未授权的认证跳转",
    "禁止重放认证表单",
    "登录跳转地址无效",
    "未授权的 CAS 回调",
    "CAS 缺少回调",
    "CAS 公钥格式无效",
];

fn failure_reason(result: &service::Result<Value>) -> Option<String> {
    match result {
        Err(service::Error::Request(RequestError::Unexpected(reason)))
            if KNOWN_FAILURE_REASONS.iter().any(|known| *known == *reason) =>
        {
            Some((*reason).to_owned())
        }
        Err(service::Error::Request(RequestError::Unexpected(_))) => None,
        Err(service::Error::Request(RequestError::Network(step) | RequestError::Http(step, _))) => {
            Some((*step).to_owned())
        }
        _ => None,
    }
}

pub(super) async fn measured(
    queued: Instant,
    params: &Value,
    read: impl Future<Output = service::Result<Value>>,
) -> Result {
    let started = Instant::now();
    let (result, interaction) = INTERACTION
        .scope(Cell::default(), async {
            (read.await, INTERACTION.with(Cell::get))
        })
        .await;
    let returned = Instant::now();
    let source = stage(&result);
    let reason = failure_reason(&result);
    let mut reply = tools::response("enrollment", result)
        .and_then(|reply| present("enrollment", params, reply))
        .unwrap_or_else(failure);
    let finished = Instant::now();
    // Core does not expose its CAS lock, token, read or decode boundaries separately.
    // The bridge queue covers session lookup and scheduling, not Core's CAS lock.
    let core = (returned - started).saturating_sub(interaction);
    let mut diagnostics = json!({
        "stage": source,
        "bridgeQueueMs": (started - queued).as_millis(),
        "coreMs": core.as_millis(),
        "challengeMs": interaction.as_millis(),
        "presentationMs": (finished - returned).as_millis(),
        "totalMs": (finished - queued).as_millis(),
    });
    if let Some(reason) = reason {
        diagnostics["reason"] = json!(reason);
    }
    reply["enrollmentDiagnostics"] = diagnostics;
    Ok(reply)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::timetable::Error;
    use RequestError as R;
    use reqwest::StatusCode;
    use service::Error as S;

    fn synthetic_account() -> AccountContext {
        let account = xjtu_login_core::Account::new("example", "unused".into()).unwrap();
        let ctx = AccountContext::builder(account)
            .device_name("test")
            .build()
            .unwrap();
        ctx.check_student_number("001").unwrap();
        ctx
    }

    #[tokio::test]
    async fn cold_lms_session_does_not_attempt_login() {
        let ctx = synthetic_account();
        ctx.forget_password();
        for policy in [
            xjtu_login_core::AccessPolicy::Auto,
            xjtu_login_core::AccessPolicy::Direct,
            xjtu_login_core::AccessPolicy::WebVpn,
        ] {
            let preview = preview(&ctx, &ctx.requester().policy(policy))
                .await
                .unwrap();
            assert_eq!(preview, json!({"status":"unavailable"}));
        }
    }

    #[test]
    fn lms_summary_requires_matching_identity_and_only_projects_organization() {
        let ctx = synthetic_account();
        let mut raw = json!({
            "id": 103, "user_no": "001", "email":"private", "name":"private",
            "mobile_phone":"private", "avatar_big_url":"private",
            "grade":2024, "program":{"name":" 示例专业 "}, "department":{"name":"示例院系"},
            "klass":"示例班级", "org":"private"
        });
        assert_eq!(
            study_fields(&ctx, &raw).unwrap(),
            json!({
                "grade":"2024", "major":"示例专业", "department":"示例院系", "class":"示例班级"
            })
        );
        raw["user_no"] = json!("002");
        assert_eq!(study_fields(&ctx, &raw), Err(Error::IdentityConflict));
        raw["user_no"] = Value::Null;
        assert_eq!(study_fields(&ctx, &raw), Err(Error::IdentityMissing));
        let expired = json!({"id":103,"user_no":"001","success":false,"grade":"private"});
        assert_eq!(study_fields(&ctx, &expired), Err(Error::IdentityMissing));
        let empty = json!({"id":103,"user_no":"001","program":{"id":"private"},"klass":" "});
        assert_eq!(study_fields(&ctx, &empty).unwrap(), json!({}));
    }

    #[tokio::test]
    async fn failures_keep_bridge_codes_and_only_classify_known_sources() {
        for (error, code, phase) in [
            (R::ProbeUnavailable, "EntryUnavailable", "entry"),
            (
                R::Unexpected("业务回调重复跳转"),
                "Unexpected",
                "authentication",
            ),
            (
                R::Http("认证跳转", StatusCode::FORBIDDEN),
                "Http",
                "authentication",
            ),
            (
                R::Http("读取 JSON", StatusCode::SERVICE_UNAVAILABLE),
                "Http",
                "read",
            ),
            (R::InvalidJson, "Parse", "parse"),
            (R::IdentityMismatch, "IdentityConflict", "identity"),
            (R::SessionExpired, "SessionExpired", "session"),
            (R::Network("认证跳转"), "Network", "authentication"),
            (R::Transport, "Network", "unknown"),
            (R::Unexpected("synthetic-unknown"), "Unexpected", "unknown"),
        ] {
            let baseline = tools::response("enrollment", Err(S::Request(error.clone())))
                .unwrap_or_else(failure);
            let mut reply = measured(Instant::now(), &json!({}), async { Err(S::Request(error)) })
                .await
                .unwrap();
            let sample = reply
                .as_object_mut()
                .unwrap()
                .remove("enrollmentDiagnostics")
                .unwrap();
            assert_eq!(reply, baseline);
            assert_eq!(reply["code"], code);
            assert_eq!(sample["stage"], phase);
            assert!(!sample.to_string().contains("synthetic"));
            assert!(matches!(sample.as_object().unwrap().len(), 6 | 7));
        }
        assert_eq!(stage(&Err(S::Authorization("学籍"))), "siteAuthorization");
        assert_eq!(stage(&Err(S::Schema("学籍"))), "parse");
    }

    #[tokio::test]
    async fn interaction_time_is_separate_and_scoped_to_its_own_read() {
        let params = json!({});
        let slow = measured(Instant::now() - Duration::from_millis(5), &params, async {
            challenge_wait(tokio::time::sleep(Duration::from_millis(4))).await;
            Ok(json!({"academy":"synthetic-example"}))
        });
        let other = measured(Instant::now(), &params, async { Ok(json!({})) });
        let (slow, other) = tokio::join!(slow, other);
        let slow = slow.unwrap();
        let sample = &slow["enrollmentDiagnostics"];
        assert_eq!(sample["stage"], "complete");
        assert!(sample["bridgeQueueMs"].as_u64().unwrap() >= 5);
        assert!(sample["challengeMs"].as_u64().unwrap() >= 4);
        let measured_ms: u64 = ["bridgeQueueMs", "coreMs", "challengeMs", "presentationMs"]
            .iter()
            .map(|key| sample[*key].as_u64().unwrap())
            .sum();
        assert!(measured_ms <= sample["totalMs"].as_u64().unwrap());
        assert!(!sample.to_string().contains("synthetic"));
        assert!(
            slow["cards"][0]["text"]
                .as_str()
                .unwrap()
                .contains("synthetic-example")
        );
        assert_eq!(other.unwrap()["enrollmentDiagnostics"]["challengeMs"], 0);
        assert!(INTERACTION.try_with(|_| ()).is_err());
    }
}
