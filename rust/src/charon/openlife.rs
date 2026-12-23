//! OpenLife's loader selects opaque WebVPN assets by hostname. On loopback
//! the gateway must do that work while keeping the original same-origin URLs.
use axum::{
    body::{Body, to_bytes},
    extract::Request,
    http::{HeaderValue, Method, StatusCode, header},
    response::Response,
};
use sha2::{Digest, Sha256};

use axum::body::Bytes;
use std::{collections::VecDeque, sync::Mutex};

#[derive(Default)]
pub(super) struct Assets(Mutex<VecDeque<(Asset, Bytes)>>);

impl Assets {
    pub(super) fn get(&self, asset: &Asset) -> Option<Response> {
        let entries = self.0.lock().ok()?;
        let (_, bytes) = entries.iter().find(|(key, _)| key == asset)?;
        // Never replay upstream cookies, user headers, or arbitrary content types.
        Response::builder()
            .header(header::CONTENT_TYPE, asset.mime)
            .header(header::X_CONTENT_TYPE_OPTIONS, "nosniff")
            .body(Body::from(bytes.clone()))
            .ok()
    }

    fn insert(&self, asset: Asset, bytes: Bytes) {
        let Ok(mut entries) = self.0.lock() else {
            return;
        };
        entries.retain(|(key, _)| key != &asset);
        entries.push_back((asset, bytes));
        while entries.len() > 12
            || entries.iter().map(|(_, b)| b.len()).sum::<usize>() > 4 * 1024 * 1024
        {
            entries.pop_front();
        }
    }
}

#[derive(PartialEq, Eq)]
pub struct Asset {
    digest: String,
    mime: &'static str,
}

pub fn prepare(host: &str, req: &mut Request) -> Option<Asset> {
    if host != "openlife.hub.xjtu.cn" || req.method() != Method::GET || req.uri().query().is_some()
    {
        return None;
    }
    let path = req.uri().path();
    let (digest, name) = path.strip_prefix("/assets/")?.split_once('/')?;
    if digest.len() != 64
        || !digest
            .bytes()
            .all(|b| b.is_ascii_digit() || matches!(b, b'a'..=b'f'))
    {
        return None;
    }
    let mime = match name {
        "browse.js" | "writer.js" | "math.js" | "code.js" => "text/javascript; charset=utf-8",
        "home.css" | "story.css" | "math.css" | "code.css" => "text/css; charset=utf-8",
        _ => return None,
    };
    let asset = Asset {
        digest: digest.to_owned(),
        mime,
    };
    let uri = format!("{path}.bin").parse().ok()?;
    *req.uri_mut() = uri;
    for key in [
        header::RANGE,
        header::IF_RANGE,
        header::IF_NONE_MATCH,
        header::IF_MATCH,
        header::IF_MODIFIED_SINCE,
        header::IF_UNMODIFIED_SINCE,
    ] {
        req.headers_mut().remove(key);
    }
    Some(asset)
}

impl Asset {
    pub(super) async fn decode(
        self,
        response: Response,
        cache: &Assets,
    ) -> Result<Response, StatusCode> {
        let (mut parts, body) = response.into_parts();
        if parts.status != StatusCode::OK {
            return Err(StatusCode::BAD_GATEWAY);
        }
        let data = to_bytes(body, 4 * 1024 * 1024)
            .await
            .map_err(|_| StatusCode::BAD_GATEWAY)?;
        if format!("{:x}", Sha256::digest(&data)) != self.digest {
            return Err(StatusCode::BAD_GATEWAY);
        }
        for key in [
            header::CONTENT_ENCODING,
            header::CONTENT_DISPOSITION,
            header::CONTENT_LENGTH,
        ] {
            parts.headers.remove(key);
        }
        parts
            .headers
            .insert(header::CONTENT_TYPE, HeaderValue::from_static(self.mime));
        let reusable = !parts.headers.contains_key(header::SET_COOKIE)
            && parts
                .headers
                .get_all(header::CACHE_CONTROL)
                .iter()
                .all(|value| {
                    value.to_str().is_ok_and(|s| {
                        s.split(',').all(|part| {
                            matches!(
                                part.trim().to_ascii_lowercase().as_str(),
                                "public" | "immutable" | "max-age=31536000"
                            )
                        })
                    })
                });
        if reusable {
            cache.insert(self, data.clone());
        }
        Ok(Response::from_parts(parts, Body::from(data)))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    const HOST: &str = "openlife.hub.xjtu.cn";

    fn get(path: &str) -> Request {
        Request::builder()
            .uri(path)
            .header("range", "bytes=0-1")
            .body(Body::empty())
            .unwrap()
    }

    #[tokio::test]
    async fn only_verified_complete_assets_are_executable() {
        let path = format!("/assets/{:x}/browse.js", Sha256::digest(b"ok"));
        let mut request = get(&path);
        let asset = prepare(HOST, &mut request).unwrap();
        assert_eq!(request.uri().path(), format!("{path}.bin"));
        assert!(!request.headers().contains_key(header::RANGE));
        let cache = Assets::default();
        let response = asset
            .decode(Response::new(Body::from("ok")), &cache)
            .await
            .unwrap();
        let key = prepare(HOST, &mut get(&path)).unwrap();
        assert!(cache.get(&key).is_some());
        assert!(Assets::default().get(&key).is_none());
        let private = Assets::default();
        let mut uncached = Response::new(Body::from("ok"));
        uncached
            .headers_mut()
            .insert(header::CACHE_CONTROL, HeaderValue::from_static("no-store"));
        prepare(HOST, &mut get(&path))
            .unwrap()
            .decode(uncached, &private)
            .await
            .unwrap();
        assert!(private.get(&key).is_none());
        assert_eq!(
            response.headers()[header::CONTENT_TYPE],
            "text/javascript; charset=utf-8"
        );
        assert_eq!(
            prepare(HOST, &mut get(&path))
                .unwrap()
                .decode(Response::new(Body::from("changed")), &private)
                .await
                .unwrap_err(),
            StatusCode::BAD_GATEWAY
        );
        assert!(prepare("chat.hub.xjtu.cn", &mut get(&path)).is_none());
        for invalid in [
            format!("{path}?x"),
            format!("{path}.bin"),
            path.replace("browse.js", "other.js"),
            "/assets/short/home.css".into(),
        ] {
            assert!(prepare(HOST, &mut get(&invalid)).is_none());
        }
    }
}
