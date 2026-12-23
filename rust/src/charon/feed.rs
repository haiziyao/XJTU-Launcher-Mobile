//! Only the visible summaries are cached, in the authenticated account's directory.
use super::{
    AccountContext, Arc, Directory, Duration, Error, Request, SITES, header, relay, timeout,
};
use axum::body::{Body, to_bytes};
use chrono::{DateTime, FixedOffset};
use serde_json::{Value, json};
use std::time::Instant;
use tokio::sync::Mutex;

const CHANNELS: [(&str, &str); 3] = [
    ("lobby", "综合大厅"),
    ("netlab", "计网与 Rust"),
    ("life", "交大生活"),
];

#[derive(Default)]
pub(super) struct Feeds {
    chat: Mutex<Option<(Instant, Value)>>,
    life: Mutex<Option<(Instant, Value)>>,
}

pub(crate) async fn read(
    ctx: &AccountContext,
    dir: &Arc<Directory>,
    site: &str,
    refresh: bool,
) -> Result<Value, Error> {
    let (slot, ttl) = match site {
        "chat" => (&dir.feeds.chat, 10),
        "openlife" => (&dir.feeds.life, 180),
        _ => return Err(Error::Rejected),
    };
    let started = Instant::now();
    let mut cache = slot.lock().await;
    if let Some((at, reply)) = cache.as_ref()
        && (*at >= started || (!refresh && at.elapsed() < Duration::from_secs(ttl)))
    {
        return Ok(reply.clone());
    }
    let result = if site == "chat" {
        let [a, b, c] = CHANNELS.map(|(id, title)| channel(ctx, dir, id, title));
        let (a, b, c) = tokio::join!(a, b, c);
        let items = [a, b, c];
        items
            .iter()
            .any(|item| item["available"] == true)
            .then(|| json!(items))
    } else {
        // Public catalog read. No reader data, bookmarks or reactions enter the summary.
        let host = SITES[2];
        let req = Request::post("/api/index")
            .header(header::HOST, host)
            .header(header::ORIGIN, format!("https://{host}"))
            .header(header::CONTENT_TYPE, "application/json")
            .body(Body::from(
                r#"{"reader":"00000000000000000000000000000000"}"#,
            ))
            .unwrap();
        fetch(ctx, dir, host, req).await.and_then(|v| catalog(&v))
    };
    if let Some(items) = result {
        let reply = json!({"status":"ok","items":items,"stale":false});
        *cache = Some((Instant::now(), reply.clone()));
        Ok(reply)
    } else if let Some((_, reply)) = cache.as_ref() {
        let mut stale = reply.clone();
        stale["stale"] = json!(true);
        Ok(stale)
    } else {
        Err(Error::Unavailable)
    }
}

async fn fetch(
    ctx: &AccountContext,
    dir: &Arc<Directory>,
    host: &str,
    req: Request,
) -> Option<Value> {
    timeout(Duration::from_secs(12), async {
        let response = relay(ctx, dir, host, req).await.ok()?;
        if !response.status().is_success() {
            return None;
        }
        let body = to_bytes(response.into_body(), 2 * 1024 * 1024).await.ok()?;
        serde_json::from_slice(&body).ok()
    })
    .await
    .ok()
    .flatten()
}

async fn channel(ctx: &AccountContext, dir: &Arc<Directory>, id: &str, title: &str) -> Value {
    let host = SITES[1];
    let req = Request::get(format!("/api/messages?channel={id}"))
        .header(header::HOST, host)
        .body(Body::empty())
        .unwrap();
    let data = fetch(ctx, dir, host, req).await.unwrap_or(Value::Null);
    summary(&data, id, title)
}

fn snippet(v: &Value, limit: usize) -> String {
    v.as_str()
        .unwrap_or_default()
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .chars()
        .take(limit)
        .collect()
}

fn summary(data: &Value, id: &str, title: &str) -> Value {
    let rows = data["messages"]
        .as_array()
        .filter(|_| data["channel"] == id);
    let last = rows
        .and_then(|messages| messages.last())
        .unwrap_or(&Value::Null);
    let time = last["created_at"]
        .as_i64()
        .and_then(|s| DateTime::from_timestamp(s, 0))
        .map(|t| {
            t.with_timezone(&FixedOffset::east_opt(8 * 3600).unwrap())
                .format("%H:%M")
                .to_string()
        })
        .unwrap_or_default();
    json!({"id":id,"title":title,"available":rows.is_some(),"author":snippet(&last["author"],32),"text":snippet(&last["content"],96),"time":time})
}

fn catalog(data: &Value) -> Option<Value> {
    let rows = data["posts"].as_array()?;
    let items:Vec<_>=rows.iter().filter_map(|post|{
        let id=post["id"].as_u64()?.checked_add(5)?;
        let title=snippet(&post["title"],120);
        if title.is_empty(){return None;}
        let mut text=snippet(&post["lead"],160);
        if text.is_empty(){text=snippet(&post["excerpt"],160);}
        Some(json!({"id":id.to_string(),"path":format!("/article/{id}"),"title":title,"author":snippet(&post["name"],48),"kind":snippet(&post["kind"],32),"text":text}))
    }).take(6).collect();
    Some(Value::Array(items))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn last_message_is_channel_scoped() {
        let data = json!({"channel":"life","messages":[{"content":"first"},{"author":"同学","content":"最后\n一条","created_at":3600}]});
        let summary_row = summary(&data, "life", "生活");
        assert_eq!(summary_row["time"], "09:00");
        assert_eq!(summary_row["text"], "最后 一条");
        assert_eq!(summary(&data, "lobby", "大厅")["available"], false);
        assert_eq!(
            summary(&json!({"channel":"life","messages":[]}), "life", "生活")["available"],
            true
        );
    }
    #[test]
    fn public_article_number_and_excerpt() {
        let data = json!({"posts":[{"id":3,"title":"文章","lead":"","excerpt":"导读","body":"unused"},{"id":"wrong"}],"ids":[8]});
        let rows = catalog(&data).unwrap();
        assert_eq!(rows[0]["path"], "/article/8");
        assert_eq!(rows[0]["id"], "8");
        assert_eq!(rows[0]["text"], "导读");
        assert_eq!(rows.as_array().unwrap().len(), 1);
        assert!(rows[0].get("body").is_none());
    }
}
