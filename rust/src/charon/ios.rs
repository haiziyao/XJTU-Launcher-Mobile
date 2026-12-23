//! WKWebView cannot intercept HTTP resources. Serve the same packaged clients
//! as Android. The bundled writer and packaged clients use only the APIs below.
use super::{Method, Request, Response, StatusCode, header};
use axum::body::Body;
use sha2::{Digest, Sha256};
use std::sync::atomic::{AtomicU64, Ordering};

const CHAT: &str = "chat.hub.xjtu.cn";
const LIFE: &str = "openlife.hub.xjtu.cn";
const THEME: &str = "html:root{--blue:#ad3e64;--accent:#ad3e64;--heading:#172133;--ink:#172133;--muted:#545f73;--surface:rgba(255,255,255,.79);--soft:#fff0f4d9;--line:#324d721c;--glass:1}";
macro_rules! asset {
    ($name:literal) => {
        include_str!(concat!("../../../android/app/src/main/assets/", $name))
    };
}

pub(super) fn local(
    host: &str,
    req: &Request,
    capability: &str,
) -> Result<Option<Response>, StatusCode> {
    let path = req.uri().path();
    let get = req.method() == Method::GET;
    let post = req.method() == Method::POST;
    if matches!((host, path), (CHAT, "/api/messages")) && (get || post)
        || matches!(
            (host, path),
            (
                LIFE,
                "/api/index" | "/api/article" | "/api/event" | "/api/posts"
            )
        ) && post
    {
        return Ok(None);
    }
    if !get {
        return Err(StatusCode::METHOD_NOT_ALLOWED);
    }
    let article = path
        .strip_prefix("/article/")
        .is_some_and(|id| (1..=18).contains(&id.len()) && id.bytes().all(|b| b.is_ascii_digit()));
    let mut builder = Response::builder()
        .header(header::CACHE_CONTROL, "no-store")
        .header(header::REFERRER_POLICY, "no-referrer")
        .header(header::X_CONTENT_TYPE_OPTIONS, "nosniff")
        .header(header::CONNECTION, "close");
    let (mime, body) = if host == CHAT && path == "/"
        || host == LIFE && (path == "/" || path == "/write" || article)
    {
        static SEQ: AtomicU64 = AtomicU64::new(0);
        let nonce = format!(
            "{:x}",
            Sha256::new()
                .chain_update(capability)
                .chain_update(SEQ.fetch_add(1, Ordering::Relaxed).to_le_bytes())
                .finalize()
        );
        let connect = if path == "/write" { "'none'" } else { "'self'" };
        builder = builder.header(header::CONTENT_SECURITY_POLICY, format!(
            "default-src 'none'; script-src 'nonce-{nonce}'; connect-src {connect}; img-src 'self' data:; font-src 'self' data:; style-src 'self' 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
        ));
        let doc = if host == CHAT {
            format!(
                r#"<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><link rel="stylesheet" href="/_community/chat.css"><style>{THEME}</style></head><body><div id="app"></div><script nonce="{nonce}" src="/_community/chat.js"></script></body></html>"#
            )
        } else {
            // The isolated WKWebView seeds reader preferences before browse.js executes.
            let template = if path == "/write" {
                asset!("openlife/writer.html")
            } else {
                asset!("openlife/index.html")
            };
            template
                .replace("__READER__", "")
                .replace("__NONCE__", &nonce)
                .replace("__SEASON__", THEME)
        };
        ("text/html; charset=utf-8", Body::from(doc))
    } else {
        let data = match (host, path) {
            (CHAT, "/_community/chat.js") => asset!("community/chat.js"),
            (CHAT, "/_community/chat.css") => asset!("community/chat.css"),
            (LIFE, "/_reader/writer.js") => asset!("openlife/writer.js"),
            (LIFE, "/_reader/browse.js") => asset!("openlife/browse.js"),
            (LIFE, "/_reader/home.css") => asset!("openlife/home.css"),
            (LIFE, "/_reader/story.css") => asset!("openlife/story.css"),
            (LIFE, "/_reader/code.css") => asset!("openlife/code.css"),
            (LIFE, "/_reader/code.js") => asset!("openlife/code.js"),
            (LIFE, "/_reader/math.js") => asset!("openlife/math.js"),
            (LIFE, "/_reader/math.css") => asset!("openlife/math.css"),
            _ => return Err(StatusCode::NOT_FOUND),
        };
        let mime = if path.ends_with(".js") {
            "text/javascript"
        } else {
            "text/css"
        };
        (mime, Body::from(data))
    };
    builder
        .header(header::CONTENT_TYPE, mime)
        .body(body)
        .map(Some)
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)
}

#[cfg(test)]
mod tests {
    use super::*;
    fn request(path: &str, method: Method) -> Request {
        Request::builder()
            .uri(path)
            .method(method)
            .body(Body::empty())
            .unwrap()
    }
    #[test]
    fn bundled_writer_only_on_openlife() {
        let req = request("/api/posts", Method::POST);
        assert!(local(LIFE, &req, "test").unwrap().is_none());
        assert!(local(CHAT, &req, "test").is_err());
        let script = format!("/assets/{}/writer.js", "a".repeat(64));
        for path in ["/write?kind=1", "/_reader/writer.js"] {
            assert!(
                local(LIFE, &request(path, Method::GET), "test")
                    .unwrap()
                    .is_some()
            );
            assert!(local(CHAT, &request(path, Method::GET), "test").is_err());
            assert!(local(LIFE, &request(path, Method::POST), "test").is_err());
        }
        for path in ["/api/posts", &script] {
            assert!(local(LIFE, &request(path, Method::GET), "test").is_err());
        }
    }

    #[tokio::test]
    async fn only_packaged_documents_and_expected_api_routes() {
        for (host, path) in [
            (LIFE, "/article/15"),
            (LIFE, "/write?kind=1"),
            (LIFE, "/?saved=1"),
            (CHAT, "/?channel=lobby"),
        ] {
            let result = local(host, &request(path, Method::GET), "synthetic-secret")
                .unwrap()
                .unwrap();
            let csp = result.headers()[header::CONTENT_SECURITY_POLICY]
                .to_str()
                .unwrap()
                .to_string();
            let text = String::from_utf8(
                axum::body::to_bytes(result.into_body(), 500_000)
                    .await
                    .unwrap()
                    .to_vec(),
            )
            .unwrap();
            assert!(!text.contains("synthetic-secret") && !text.contains("__NONCE__"));
            if path.starts_with("/write") {
                assert!(csp.contains("connect-src 'none'"));
                assert!(text.contains("/_reader/writer.js"));
            }
            let nonce = csp
                .split("nonce-")
                .nth(1)
                .unwrap()
                .split('\'')
                .next()
                .unwrap();
            assert!(text.contains(nonce));
        }
        for path in [
            "/_reader/../../Cargo.toml",
            "/_community/chat.js",
            "/article/x",
            "/article/1/write",
        ] {
            assert!(local(LIFE, &request(path, Method::GET), "test").is_err());
        }
        assert!(
            local(LIFE, &request("/api/article", Method::POST), "test")
                .unwrap()
                .is_none()
        );
        assert!(
            local(
                CHAT,
                &request("/api/messages?channel=lobby", Method::GET),
                "test"
            )
            .unwrap()
            .is_none()
        );
        assert!(local(CHAT, &request("/api/article", Method::POST), "test").is_err());
    }
}
