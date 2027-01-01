use crate::{session, timetable::Error};
use serde_json::Value;

use std::sync::LazyLock;
use tokio::runtime::{Builder, Runtime};
use zeroize::Zeroizing;
pub(crate) static RUNTIME: LazyLock<std::io::Result<Runtime>> = LazyLock::new(|| {
    Builder::new_multi_thread()
        .worker_threads(2)
        .thread_stack_size(8 * 1024 * 1024)
        .enable_all()
        .build()
});

pub(crate) async fn request(v: Value) -> Result<Value, Error> {
    match v["op"].as_str().ok_or(Error::Rejected)? {
        "teachingDay" => {
            crate::teaching::day(&v, crate::timetable::campus_time(chrono::Utc::now())?)
        }
        "networkChanged" => session::network_changed(),
        "login" => Box::pin(session::login(v)).await,
        "week" => session::week(&v).await,
        "openSite" | "closeSite" => session::site(&v).await,
        "communityFeed" => session::community_feed(&v).await,
        "campus" => Box::pin(session::campus(&v)).await,
        "logout" => session::logout(&v),
        "answer" | "cancel" => session::answer(v).await,
        _ => Err(Error::Rejected),
    }
}

/// UniFFI polls from Swift threads. Keep HTTP, challenges and the site
/// listener on the same persistent Tokio runtime across calls.
pub async fn request_json(json: String) -> String {
    let body = Zeroizing::new(json);
    let Ok(runtime) = RUNTIME.as_ref() else {
        return session::failure(Error::Unavailable).to_string();
    };
    runtime
        .spawn(async move {
            let value = serde_json::from_str(&body).map_err(|_| Error::Rejected)?;
            drop(body);
            request(value).await
        })
        .await
        .unwrap_or(Err(Error::Unavailable))
        .unwrap_or_else(session::failure)
        .to_string()
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[tokio::test]
    async fn live_envelope_is_safe_without_credentials() {
        for (request, code) in [
            ("invalid", "Rejected"),
            (
                r#"{"op":"login","username":"","password":"sentinel"}"#,
                "Rejected",
            ),
            (
                r#"{"op":"week","session":0,"monday":"2026-09-08"}"#,
                "InvalidDate",
            ),
            (
                r#"{"op":"week","session":0,"monday":"2026-09-07"}"#,
                "Superseded",
            ),
            (r#"{"op":"answer","id":0}"#, "Superseded"),
            (r#"{"op":"cancel","id":0}"#, "Superseded"),
            (
                r#"{"op":"campus","session":0,"kind":"grades"}"#,
                "Superseded",
            ),
            (
                r#"{"op":"communityFeed","session":0,"site":"welcome"}"#,
                "Superseded",
            ),
            (
                r#"{"op":"openSite","session":0,"token":"sample"}"#,
                "Superseded",
            ),
            (
                r#"{"op":"closeSite","session":0,"token":"sample"}"#,
                "Superseded",
            ),
        ] {
            let response = request_json(request.into()).await;
            assert_eq!(
                serde_json::from_str::<Value>(&response).unwrap(),
                json!({"status":"error","code":code})
            );
        }
        let closed = request_json(r#"{"op":"logout","session":0}"#.into()).await;
        assert_eq!(
            serde_json::from_str::<Value>(&closed).unwrap(),
            json!({"status":"ok"})
        );
    }
}
