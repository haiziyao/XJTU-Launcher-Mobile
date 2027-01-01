//! Only the visible summaries are cached, in the authenticated account's directory.
use super::{
    AccountContext, Arc, Directory, Duration, Error, Request, SITES, header, relay, timeout,
};
use axum::{
    body::{Body, to_bytes},
    http::StatusCode,
    response::Response,
};
use chrono::{DateTime, FixedOffset};
use serde_json::{Value, json};
use std::time::Instant;
use tokio::sync::Mutex;

const CHANNELS: [(&str, &str); 3] = [
    ("lobby", "综合大厅"),
    ("netlab", "计网与 Rust"),
    ("life", "交大生活"),
];

const RECOVERY: Duration = Duration::from_secs(3);
const CATALOG_DIRECT: Duration = Duration::from_secs(3);
const BUDGET: Duration = Duration::from_secs(12);

// In-process marker, never a browser-controlled header. The fallback has
// already followed a failed catalog attempt on this endpoint.
#[derive(Clone, Copy)]
pub(super) struct AlternateFeed;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Failure {
    Directory,
    Transport,
    Unverified,
    Timeout,
    Http(u16),
    Body,
    Format,
    Access,
}

impl Failure {
    fn denied(status: StatusCode) -> bool {
        status.is_redirection() || matches!(status.as_u16(), 401 | 403 | 407)
    }

    fn relay(status: StatusCode) -> Self {
        if Self::denied(status) {
            return Self::Access;
        }
        match status.as_u16() {
            421 => Self::Directory,
            // The relay uses 502 for both network and login failures. Do not
            // infer a refusal, retry it or restore a previously visible message.
            502 => Self::Unverified,
            504 => Self::Timeout,
            _ => Self::Transport,
        }
    }

    fn blocks_reuse(self) -> bool {
        // Unexpected content (e.g. a sign-in page in place of JSON) cannot
        // establish which channel, if any, is still readable.
        matches!(self, Self::Access | Self::Unverified | Self::Format)
    }

    fn can_use_alternate(self) -> bool {
        matches!(self, Self::Timeout | Self::Http(404 | 405 | 501..=504))
    }

    // Only fixed categories and the numeric upstream status cross the bridge.
    fn describe(self, reply: &mut Value) {
        reply["feedStage"] = json!(match self {
            Self::Directory => "directory",
            Self::Transport | Self::Unverified => "transport",
            Self::Timeout => "timeout",
            Self::Http(status) => {
                reply["feedHttp"] = json!(status);
                "http"
            }
            Self::Body => "body",
            Self::Format => "format",
            Self::Access => "access",
        });
    }
}

type Load = Result<Value, Failure>;

fn success(items: Value) -> Load {
    Ok(json!({"status":"ok","items":items,"stale":false}))
}

struct Entry {
    completed: Instant,
    network: u64,
    incomplete: bool,
    reply: Value,
}

type Slot = Mutex<Option<Entry>>;

#[derive(Default)]
pub(super) struct Feeds {
    chat: Slot,
    life: Slot,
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
    // Keep the three concurrent channel futures off the session dispatcher's stack.
    let load = Box::pin(async {
        if site == "chat" {
            let [a, b, c] = CHANNELS.map(|(id, title)| channel(ctx, dir, id, title));
            let (a, b, c) = tokio::join!(a, b, c);
            chat_reply([a, b, c])
        } else {
            // One deadline for the primary read and any safe fallback combined.
            timeout(BUDGET, read_catalog(|req| relay(ctx, dir, SITES[2], req)))
                .await
                .unwrap_or(Err(Failure::Timeout))
        }
    });
    Ok(cached(
        slot,
        dir.selector().0,
        Duration::from_secs(ttl),
        refresh,
        load,
    )
    .await)
}

async fn cached(
    slot: &Slot,
    network: u64,
    ttl: Duration,
    refresh: bool,
    load: impl Future<Output = Load>,
) -> Value {
    let started = Instant::now();
    let mut cache = slot.lock().await;
    if let Some(entry) = cache.as_ref() {
        // Share failures with concurrent callers too, so a queue of refreshes
        // cannot each spend another 12 seconds on the same failed request.
        let ttl = if entry.incomplete { RECOVERY } else { ttl };
        if (!entry.incomplete || entry.network == network)
            && (entry.completed >= started || (!refresh && entry.completed.elapsed() < ttl))
        {
            return entry.reply.clone();
        }
    }
    let reply = match load.await {
        Ok(reply) => reply,
        Err(failure) => {
            let mut reply = match cache.take().map(|entry| entry.reply) {
                Some(mut previous) if previous["status"] == "ok" && !failure.blocks_reuse() => {
                    previous["stale"] = json!(true);
                    previous.as_object_mut().unwrap().remove("feedHttp");
                    previous
                }
                _ => json!({"status":"error","code":"Unavailable"}),
            };
            failure.describe(&mut reply);
            reply
        }
    };
    let incomplete = reply["status"] != "ok"
        || reply["stale"] == true
        || reply["alternate"] == true
        || reply["items"]
            .as_array()
            .is_some_and(|rows| rows.iter().any(|row| row["available"] == false));
    *cache = Some(Entry {
        completed: Instant::now(),
        network,
        incomplete,
        reply: reply.clone(),
    });
    reply
}

async fn fetch(request: impl Future<Output = Result<Response, StatusCode>>) -> Load {
    let response = request.await.map_err(Failure::relay)?;
    let status = response.status();
    if Failure::denied(status) {
        return Err(Failure::Access);
    }
    if !status.is_success() {
        return Err(Failure::Http(status.as_u16()));
    }
    let body = to_bytes(response.into_body(), 2 * 1024 * 1024)
        .await
        .map_err(|_| Failure::Body)?;
    serde_json::from_slice(&body).map_err(|_| Failure::Format)
}

async fn read_catalog<F: Future<Output = Result<Response, StatusCode>>>(
    mut send: impl FnMut(Request) -> F,
) -> Load {
    let host = SITES[2];
    let req = Request::post("/api/index")
        .extension(charon_transport::CatalogDirectTimeout(CATALOG_DIRECT))
        .header(header::HOST, host)
        .header(header::ORIGIN, format!("https://{host}"))
        .header(header::CONTENT_TYPE, "application/json")
        .body(Body::from(
            r#"{"reader":"00000000000000000000000000000000"}"#,
        ))
        .unwrap();
    let failure = match fetch(send(req)).await {
        Ok(data) => return success(catalog(&data).ok_or(Failure::Format)?),
        Err(error) if error.can_use_alternate() => error,
        Err(error) => return Err(error),
    };
    // Do not replay the POST. The same authenticated relay can now select WebVPN
    // for an empty GET. This smaller public feed omits archives and has no reader.
    let req = Request::get("/api/feed?limit=2")
        .extension(AlternateFeed)
        .header(header::HOST, host)
        .body(Body::empty())
        .unwrap();
    let data = fetch(send(req)).await?;
    let mut rows = catalog(&data).ok_or(Failure::Format)?;
    let posts = rows.as_array_mut().unwrap();
    // An empty subset cannot prove the full catalog is empty. Preserve prior rows.
    if posts.is_empty() {
        return Err(failure);
    }
    posts.truncate(2);
    for row in posts {
        row["kind"] = json!(format!(
            "备用推荐 · {}",
            row["kind"].as_str().unwrap_or_default()
        ));
    }
    let mut reply = success(rows)?;
    reply["alternate"] = json!(true);
    failure.describe(&mut reply);
    Ok(reply)
}

async fn channel(
    ctx: &AccountContext,
    dir: &Arc<Directory>,
    id: &str,
    title: &str,
) -> (Value, Option<Failure>) {
    let host = SITES[1];
    let req = Request::get(format!("/api/messages?channel={id}"))
        .header(header::HOST, host)
        .body(Body::empty())
        .unwrap();
    let result = timeout(BUDGET, fetch(relay(ctx, dir, host, req)))
        .await
        .unwrap_or(Err(Failure::Timeout));
    let item = summary(result.as_ref().unwrap_or(&Value::Null), id, title);
    let error = (item["available"] == false).then(|| result.err().unwrap_or(Failure::Format));
    (item, error)
}

fn chat_reply(mut items: [(Value, Option<Failure>); 3]) -> Load {
    let mut issue = None;
    for (row, error) in &mut items {
        if error.is_some_and(Failure::blocks_reuse) {
            // Mark the individual row, and give this failure precedence over
            // transient sibling failures when the entire group is unavailable.
            row["restricted"] = json!(true);
            if issue != Some(Failure::Access) {
                issue = *error;
            }
        }
        issue = issue.or(*error);
    }
    if let Some(error) = issue.filter(|_| items.iter().all(|(_, fault)| fault.is_some())) {
        return Err(error);
    }
    let mut reply = success(json!(items.map(|(item, _)| item)))?;
    if let Some(error) = issue {
        error.describe(&mut reply);
    }
    Ok(reply)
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
    if !rows.is_empty() && items.is_empty() {
        return None;
    }
    Some(Value::Array(items))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::future::ready;

    #[tokio::test]
    async fn catalog_timeout_can_recover_with_one_empty_get_and_no_post_replay() {
        use axum::body::HttpBody;
        let mut calls = 0;
        let reply = read_catalog(|req| {
            calls += 1;
            assert_eq!(req.headers()[header::HOST], SITES[2]);
            if calls == 1 {
                assert_eq!(req.method(), "POST");
                assert_eq!(req.uri(), "/api/index");
                assert!(req.extensions().get::<AlternateFeed>().is_none());
                assert!(req.extensions().get::<charon_transport::CatalogDirectTimeout>().is_some());
                return ready(Err(StatusCode::GATEWAY_TIMEOUT));
            }
            assert_eq!(req.method(), "GET");
            assert_eq!(req.uri(), "/api/feed?limit=2");
            assert!(req.extensions().get::<AlternateFeed>().is_some());
            assert_eq!(req.body().size_hint().exact(), Some(0));
            assert!(!req.headers().contains_key(header::COOKIE));
            let data = json!({"posts":[{"id":7,"title":"推荐","body":"private-body","kind":"个人自述","counts":{"save":1}}]});
            ready(Ok(Response::new(Body::from(data.to_string()))))
        }).await.unwrap();
        assert_eq!(calls, 2);
        assert_eq!(reply["items"][0]["id"], "12");
        assert_eq!(reply["alternate"], true);
        assert_eq!(reply["stale"], false);
        assert_eq!(reply["feedStage"], "timeout");
        assert!(!reply.to_string().contains("private-body"));
        assert!(!reply.to_string().contains("counts"));
    }

    #[tokio::test]
    async fn restricted_chat_keeps_fresh_siblings_but_a_denied_group_clears_cache() {
        let slot = Slot::default();
        let ttl = Duration::from_secs(10);
        let rows = CHANNELS.map(|(id, title)| {
            if id == "netlab" {
                (summary(&Value::Null, id, title), Some(Failure::Access))
            } else {
                (
                    summary(&json!({"channel":id,"messages":[]}), id, title),
                    None,
                )
            }
        });
        let partial = cached(&slot, 1, ttl, false, ready(chat_reply(rows))).await;
        assert_eq!(partial["status"], "ok");
        assert_eq!(partial["feedStage"], "access");
        assert_eq!(partial["items"][0]["available"], true);
        assert_eq!(partial["items"][1]["available"], false);
        assert_eq!(partial["items"][1]["restricted"], true);
        assert_eq!(partial["items"][2]["available"], true);
        let stale = cached(&slot, 1, ttl, true, ready(Err(Failure::Transport))).await;
        assert_eq!(stale["items"][1]["restricted"], true);
        let denied =
            CHANNELS.map(|(id, title)| (summary(&Value::Null, id, title), Some(Failure::Access)));
        let blocked = cached(&slot, 1, ttl, true, ready(chat_reply(denied))).await;
        assert_eq!(blocked["status"], "error");
        assert_eq!(blocked["feedStage"], "access");
        assert!(blocked.get("items").is_none());
    }

    #[tokio::test]
    async fn ordinary_empty_or_restricted_catalog_makes_only_one_call() {
        for (status, expected) in [
            (200, None),
            (302, Some(Failure::Access)),
            (401, Some(Failure::Access)),
            (403, Some(Failure::Access)),
            (429, Some(Failure::Http(429))),
        ] {
            let mut calls = 0;
            let result = read_catalog(|_| {
                calls += 1;
                ready(Ok(Response::builder()
                    .status(status)
                    .body(Body::from(r#"{"posts":[]}"#))
                    .unwrap()))
            })
            .await;
            assert_eq!(result.err(), expected);
            assert_eq!(calls, 1);
        }
        for status in [StatusCode::MISDIRECTED_REQUEST, StatusCode::BAD_GATEWAY] {
            let mut calls = 0;
            let result = read_catalog(|_| {
                calls += 1;
                ready(Err(status))
            })
            .await;
            assert_eq!(result, Err(Failure::relay(status)));
            assert_eq!(calls, 1);
        }
    }

    #[tokio::test]
    async fn unverified_relay_or_invalid_catalog_clears_old_rows_without_fallback() {
        let ttl = Duration::from_secs(180);
        for (status, stage) in [
            (302, "access"),
            (401, "access"),
            (403, "access"),
            (407, "access"),
            (502, "transport"),
            (200, "format"),
        ] {
            let slot = Slot::default();
            let initial = success(json!([{"id":"8","title":"旧文章"}]));
            cached(&slot, 1, ttl, false, ready(initial)).await;
            let mut calls = 0;
            let reply = cached(
                &slot,
                1,
                ttl,
                true,
                read_catalog(|_| {
                    calls += 1;
                    ready(if status == 200 {
                        Ok(Response::new(Body::from("<html>sign in</html>")))
                    } else {
                        Err(StatusCode::from_u16(status).unwrap())
                    })
                }),
            )
            .await;
            assert_eq!(calls, 1);
            assert_eq!(reply["status"], "error");
            assert_eq!(reply["feedStage"], stage);
            assert!(reply.get("items").is_none());
            let later = cached(&slot, 1, ttl, true, ready(Err(Failure::Timeout))).await;
            assert!(later.get("items").is_none());
        }
    }

    #[test]
    fn a_timeout_cannot_mask_unverified_or_denied_chat_access() {
        let rows = |errors: [Option<Failure>; 3]| {
            let mut errors = errors.into_iter();
            CHANNELS.map(|(id, title)| {
                let fault = errors.next().unwrap();
                let body = match fault {
                    Some(_) => Value::Null,
                    None => json!({"channel":id,"messages":[{"content":"新消息"}]}),
                };
                (summary(&body, id, title), fault)
            })
        };
        let timeout = Some(Failure::Timeout);
        let unknown = Some(Failure::relay(StatusCode::BAD_GATEWAY));
        let denied = Some(Failure::Access);
        let partial = chat_reply(rows([timeout, unknown, None])).unwrap();
        assert_eq!(partial["items"][1]["restricted"], true);
        assert_eq!(partial["items"][2]["text"], "新消息");
        assert_eq!(partial["feedStage"], "transport");
        assert_eq!(
            chat_reply(rows([timeout, unknown, timeout])),
            Err(Failure::Unverified)
        );
        assert_eq!(
            chat_reply(rows([timeout, denied, unknown])),
            Err(Failure::Access)
        );
    }

    #[tokio::test]
    async fn empty_alternate_keeps_prior_catalog_and_denial_purges_it() {
        let slot = Slot::default();
        let ttl = Duration::from_secs(180);
        let items = json!([{"id":"8"}]);
        cached(&slot, 1, ttl, false, ready(success(items.clone()))).await;
        let stale = cached(
            &slot,
            1,
            ttl,
            true,
            read_catalog(|req| {
                if req.method() == "POST" {
                    ready(Ok(Response::builder()
                        .status(503)
                        .body(Body::empty())
                        .unwrap()))
                } else {
                    ready(Ok(Response::new(Body::from(r#"{"posts":[]}"#))))
                }
            }),
        )
        .await;
        assert_eq!(stale["stale"], true);
        assert_eq!(stale["items"], items);
        assert_eq!(stale["feedHttp"], 503);
        let denied = cached(&slot, 1, ttl, true, ready(Err(Failure::Access))).await;
        assert_eq!(denied["feedStage"], "access");
        assert!(denied.get("items").is_none());
        let again = cached(&slot, 1, ttl, true, ready(Err(Failure::Timeout))).await;
        assert!(again.get("items").is_none());
    }

    #[tokio::test]
    async fn failed_requests_coalesce_and_network_change_or_manual_retry_recovers() {
        let slot = Slot::default();
        let ttl = Duration::from_secs(180);
        let (first, second) = tokio::join!(biased;
            cached(&slot, 1, ttl, true, async {
                tokio::task::yield_now().await;
                Err(Failure::Timeout)
            }),
            cached(&slot, 1, ttl, true, async { panic!("duplicate load") })
        );
        assert_eq!(first["code"], "Unavailable");
        assert_eq!(first["feedStage"], "timeout");
        assert_eq!(second, first);
        let items = json!([{"id":"8"}]);
        let ok = cached(&slot, 2, ttl, false, ready(success(items.clone()))).await;
        assert_eq!(ok["items"], items);
        let stale = cached(&slot, 2, ttl, true, ready(Err(Failure::Transport))).await;
        assert_eq!(stale["items"], items);
        assert_eq!(stale["stale"], true);
        let again = cached(&slot, 2, ttl, false, async { panic!("too soon") }).await;
        assert_eq!(again, stale);
        assert_eq!(cached(&slot, 2, ttl, true, ready(success(items))).await, ok);
    }

    #[tokio::test]
    async fn partially_available_channels_get_a_shorter_retry_window() {
        let slot = Slot::default();
        let ttl = Duration::from_secs(10);
        let partial = json!([{"available":false},{"available":true}]);
        let all = json!([{"available":true},{"available":true}]);
        let result = cached(&slot, 1, ttl, false, ready(success(partial.clone()))).await;
        assert_eq!(result["items"], partial);
        slot.lock().await.as_mut().unwrap().completed -= RECOVERY;
        let recovered = cached(&slot, 1, ttl, false, ready(success(all.clone()))).await;
        assert_eq!(recovered["items"], all);
        slot.lock().await.as_mut().unwrap().completed -= RECOVERY;
        assert_eq!(
            cached(&slot, 1, ttl, false, async { panic!("cache miss") }).await,
            recovered
        );
    }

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
