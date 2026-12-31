//! One loopback origin per visible Olympus site. Keep login credentials in Login Core.
mod directory;
pub(crate) mod feed;
#[cfg(any(target_os = "ios", test))]
mod ios;
mod openlife;
use crate::timetable::Error;
use axum::{
    Router,
    extract::Request,
    http::{HeaderValue, Method, StatusCode, header},
    response::Response,
};
use charon_core::atlas::{AtlasClient, Endpoint, Snapshot};
use charon_transport::Selector;
pub(crate) use directory::Directory;
use std::{net::IpAddr, sync::Arc, time::Duration};
use tokio::{net::TcpListener, sync::watch, task::JoinHandle, time::timeout};
use xjtu_login_core::AccountContext;

const SITES: [&str; 3] = [
    "welcome.hub.xjtu.cn",
    "chat.hub.xjtu.cn",
    "openlife.hub.xjtu.cn",
];

fn routes(snapshot: Snapshot) -> Vec<(Endpoint, String)> {
    snapshot
        .services
        .into_iter()
        .filter_map(|(name, endpoints)| {
            let host = format!("{name}.hub.xjtu.cn");
            if !SITES.contains(&host.as_str()) {
                return None;
            }
            let endpoint = endpoints.into_iter().find(|e| {
                matches!(e.addr.ip(),IpAddr::V4(ip) if ip.octets()[0]==10) && e.addr.port() != 0
            })?;
            Some((endpoint, host))
        })
        .collect()
}

pub struct Site {
    token: String,
    pub port: u16,
    server: JoinHandle<()>,
    _stop: watch::Sender<()>,
}
impl Drop for Site {
    fn drop(&mut self) {
        self.server.abort();
        // Dropping the watch sender also revokes accepted keep-alive connections.
    }
}

impl Site {
    pub fn matches(&self, token: &str) -> bool {
        self.token == token
    }
    pub async fn open(
        ctx: AccountContext,
        directory: Arc<Directory>,
        host: String,
        token: String,
    ) -> Result<Self, Error> {
        if !SITES.contains(&host.as_str())
            || token.len() != 36
            || !token.bytes().enumerate().all(|(i, b)| {
                if matches!(i, 8 | 13 | 18 | 23) {
                    b == b'-'
                } else {
                    b.is_ascii_hexdigit()
                }
            })
        {
            return Err(Error::Unauthorized);
        }
        directory.resolve(&host, None).await?;
        let socket = TcpListener::bind(("127.0.0.1", 0))
            .await
            .map_err(|_| Error::Unavailable)?;
        let addr = socket.local_addr().map_err(|_| Error::Unavailable)?;
        let (stop, rx) = watch::channel(());
        let gateway = Arc::new(Gateway {
            ctx,
            host,
            directory,
            authority: addr.to_string(),
            cookie: format!("charon={token}"),
        });
        let router = Router::new().fallback(move |req: Request| {
            let gateway = gateway.clone();
            let mut rx = rx.clone();
            async move {
                tokio::select! {
                    biased;
                    _ = rx.changed() => Err(StatusCode::GONE),
                    result = gateway.forward(req) => result,
                }
            }
        });
        let server = tokio::spawn(async move {
            let _ = axum::serve(socket, router).await;
        });
        Ok(Self {
            token,
            port: addr.port(),
            server,
            _stop: stop,
        })
    }
}

struct Gateway {
    ctx: AccountContext,
    host: String,
    directory: Arc<Directory>,
    authority: String,
    cookie: String,
}

fn retry_read(req: &Request) -> Option<Request> {
    use axum::body::{Body, HttpBody};
    if !matches!(*req.method(), Method::GET | Method::HEAD)
        || !req.body().is_end_stream()
        || req.body().size_hint().exact() != Some(0)
    {
        return None;
    }
    let mut copy = Request::builder()
        .method(req.method())
        .uri(req.uri())
        .version(req.version())
        .body(Body::empty())
        .ok()?;
    *copy.headers_mut() = req.headers().clone();
    Some(copy)
}

fn transient_home(req: &Request, status: StatusCode, attempts: usize) -> bool {
    attempts == 1
        && req.method() == Method::GET
        && req.uri().path() == "/"
        && req.uri().query().is_none()
        && matches!(status.as_u16(), 502..=504)
}

impl Gateway {
    async fn forward(&self, mut req: Request) -> Result<Response, StatusCode> {
        authorize(&mut req, &self.authority, &self.cookie, &self.host)?;
        #[cfg(target_os = "ios")]
        if let Some(response) = ios::local(&self.host, &req, &self.cookie)? {
            return Ok(response);
        }
        let mut response = relay(&self.ctx, &self.directory, &self.host, req).await?;
        response.headers_mut().insert(
            header::REFERRER_POLICY,
            HeaderValue::from_static("no-referrer"),
        );
        response
            .headers_mut()
            .insert(header::CONNECTION, HeaderValue::from_static("close"));
        Ok(response)
    }
}

// Callers supply either an authorized WebView request or a fixed internal read.
async fn relay(
    ctx: &AccountContext,
    directory: &Arc<Directory>,
    host: &str,
    mut req: Request,
) -> Result<Response, StatusCode> {
    let asset = openlife::prepare(host, &mut req);
    let relay = async {
        let (endpoint, hosts) = directory
            .resolve(host, None)
            .await
            .map_err(|_| StatusCode::MISDIRECTED_REQUEST)?;
        if let Some(hit) = asset.as_ref().and_then(|a| directory.assets.get(a)) {
            return Ok(hit);
        }
        // Transport already retries direct -> WebVPN. Never amplify that retry
        // or replay a write. A failed write still updates routes for the next request.
        let retry = retry_read(&req);
        let alternate = req.extensions().get::<feed::AlternateFeed>().is_some();
        let (network, selector) = directory.selector();
        let mut attempts = 0;
        let response =
            match charon_transport::forward(ctx, endpoint, &selector, req, &hosts, |_, _| {
                attempts += 1
            })
            .await
            {
                // An HTTP error page can arrive over a healthy tunnel. Reuse
                // the current route once, keeping the original timeout budget.
                Ok(response)
                    if retry
                        .as_ref()
                        .is_some_and(|read| transient_home(read, response.status(), attempts)) =>
                {
                    let status = response.status();
                    drop(response);
                    tokio::time::sleep(Duration::from_millis(400)).await;
                    if directory.selector().0 != network {
                        return Err(status);
                    }
                    charon_transport::forward(
                        ctx,
                        endpoint,
                        &selector,
                        retry.expect("checked above"),
                        &hosts,
                        |_, _| {},
                    )
                    .await
                    .map_err(|e| e.status)?
                }
                Ok(response) => response,
                Err(err) if err.refresh_worthy() && directory.selector().0 == network => {
                    let (new_endpoint, hosts) = directory
                        .resolve(host, Some(endpoint))
                        .await
                        .map_err(|_| err.status)?;
                    // A fallback GET need not hit the same gateway again after
                    // an unchanged Atlas response. Other reads retain their policy.
                    let Some(read) = retry.filter(|_| {
                        attempts == 1
                            && directory.selector().0 == network
                            && (!alternate || new_endpoint != endpoint)
                    }) else {
                        return Err(err.status);
                    };
                    charon_transport::forward(ctx, new_endpoint, &selector, read, &hosts, |_, _| {})
                        .await
                        .map_err(|e| e.status)?
                }
                Err(err) => return Err(err.status),
            };
        match asset {
            Some(asset) => asset.decode(response, &directory.assets).await,
            None => Ok(response),
        }
    };
    timeout(Duration::from_secs(55), relay)
        .await
        .map_err(|_| StatusCode::GATEWAY_TIMEOUT)?
}

fn authorize(
    req: &mut Request,
    authority: &str,
    cookie: &str,
    host: &str,
) -> Result<(), StatusCode> {
    let uri = req.uri();
    if uri.authority().is_some()
        || uri.scheme().is_some()
        || !uri.path().starts_with('/')
        || uri.path().starts_with("//")
    {
        return Err(StatusCode::BAD_REQUEST);
    }
    let write = !matches!(*req.method(), Method::GET | Method::HEAD);
    let headers = req.headers_mut();
    if !headers.get(header::HOST).is_some_and(|v| v == authority)
        || !headers
            .get(header::COOKIE)
            .and_then(|v| v.to_str().ok())
            .is_some_and(|v| v.split(';').any(|part| part.trim() == cookie))
    {
        return Err(StatusCode::FORBIDDEN);
    }
    if write {
        if !headers
            .get(header::ORIGIN)
            .is_some_and(|v| v == format!("http://{authority}").as_str())
        {
            return Err(StatusCode::FORBIDDEN);
        }
        headers.insert(
            header::ORIGIN,
            format!("https://{host}")
                .parse()
                .map_err(|_| StatusCode::BAD_REQUEST)?,
        );
    }
    headers.remove(header::COOKIE);
    headers.insert(
        header::HOST,
        host.parse().map_err(|_| StatusCode::BAD_REQUEST)?,
    );
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::body::Body;

    #[test]
    fn directory_only_accepts_known_sites_and_campus_targets() {
        let endpoint = |addr: &str| Endpoint {
            addr: addr.parse().unwrap(),
            https: false,
        };
        let valid = endpoint("10.1.2.3:8080");
        let snapshot = Snapshot {
            etag: None,
            ttl: 30,
            direct: false,
            services: [
                ("chat".into(), vec![valid]),
                ("other".into(), vec![valid]),
                ("welcome".into(), vec![endpoint("127.0.0.1:8888")]),
                ("openlife".into(), vec![endpoint("10.1.2.3:0")]),
            ]
            .into(),
        };
        assert_eq!(routes(snapshot), vec![(valid, "chat.hub.xjtu.cn".into())]);
    }

    #[test]
    fn transient_home_retries_only_initial_navigation_once() {
        for (uri, status, attempts, yes) in [
            ("/", 502, 1, true),
            ("/", 504, 2, false),
            ("/", 403, 1, false),
            ("/?action=test", 502, 1, false),
            ("/chat", 503, 1, false),
        ] {
            let request = Request::builder().uri(uri).body(Body::empty()).unwrap();
            assert_eq!(
                transient_home(&request, StatusCode::from_u16(status).unwrap(), attempts),
                yes
            );
        }
    }

    #[test]
    fn only_bodyless_reads_can_be_replayed() {
        for (method, body, allowed) in [
            ("GET", Body::empty(), true),
            ("HEAD", Body::empty(), true),
            ("GET", Body::from("data"), false),
            ("POST", Body::empty(), false),
            ("PUT", Body::from("data"), false),
        ] {
            let request = Request::builder()
                .method(method)
                .uri("/path")
                .body(body)
                .unwrap();
            assert_eq!(retry_read(&request).is_some(), allowed);
        }
    }

    #[test]
    fn writes_need_matching_cookie_host_and_origin() {
        let mut request = Request::builder()
            .method("POST")
            .uri("/api")
            .header("host", "127.0.0.1:9000")
            .header("cookie", "charon=abc")
            .header("origin", "http://127.0.0.1:9000")
            .body(Body::empty())
            .unwrap();
        let check = |req: &mut Request| authorize(req, "127.0.0.1:9000", "charon=abc", SITES[0]);
        for (key, invalid) in [
            (header::COOKIE, "charon=old"),
            (header::ORIGIN, "http://127.0.0.1:9001"),
            (header::HOST, "localhost:9000"),
        ] {
            let valid = request
                .headers_mut()
                .insert(&key, invalid.parse().unwrap())
                .unwrap();
            assert_eq!(check(&mut request), Err(StatusCode::FORBIDDEN));
            request.headers_mut().insert(key, valid);
        }
        check(&mut request).unwrap();
        assert!(!request.headers().contains_key(header::COOKIE));
        assert_eq!(
            request.headers()[header::ORIGIN],
            "https://welcome.hub.xjtu.cn"
        );
    }
}
