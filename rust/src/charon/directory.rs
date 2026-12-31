//! Session-local routing. Atlas TTL is a heartbeat limit, not a client refresh interval.
//! Keep in sync with charon/app/src/directory.rs. No directory or credentials on disk.
use super::{AccountContext, AtlasClient, Endpoint, Error, Selector, routes};
use std::{
    collections::HashMap,
    sync::Arc,
    time::{Duration, Instant},
};
use tokio::sync::{Mutex, OnceCell, watch};
use xjtu_login_core::{AccessPolicy, RouteTarget};

const PERIOD: Duration = Duration::from_secs(3 * 3600);
const MAX_STALE: Duration = Duration::from_secs(24 * 3600);
const COOLDOWN: Duration = Duration::from_secs(30);
const NEGATIVE_TTL: Duration = Duration::from_secs(60);
const MAX_RETRY: Duration = Duration::from_secs(1800);

type Hosts = Arc<Vec<(Endpoint, String)>>;

struct State {
    hosts: Hosts,
    etag: Option<String>,
    valid_until: Instant,
    due: Instant,
    automatic_after: Instant,
    retry: Duration,
    missing: HashMap<String, Instant>,
    network: u64,
}

impl Default for State {
    fn default() -> Self {
        let now = Instant::now();
        Self {
            hosts: Arc::default(),
            etag: None,
            valid_until: now,
            due: now,
            automatic_after: now,
            retry: COOLDOWN,
            missing: HashMap::new(),
            network: 0,
        }
    }
}

impl State {
    fn observe_network(&mut self, network: u64, now: Instant) {
        if self.network == network {
            return;
        }
        self.network = network;
        self.missing.clear();
        self.automatic_after = now;
        // A failed Atlas request on the previous network must not block recovery.
        // A healthy directory still follows the three-hour schedule.
        if self.retry > COOLDOWN {
            self.due = now;
            self.retry = COOLDOWN;
        }
    }

    fn complete(&mut self, now: Instant, success: bool) {
        if success {
            self.valid_until = now + MAX_STALE;
            self.due = now + PERIOD;
            self.automatic_after = now + COOLDOWN;
            self.retry = COOLDOWN;
        } else {
            self.due = now + self.retry;
            self.automatic_after = self.due;
            self.retry = (self.retry * 2).min(MAX_RETRY);
        }
    }

    fn endpoint(&self, host: &str) -> Option<Endpoint> {
        self.hosts
            .iter()
            .find(|(_, name)| name == host)
            .map(|(ep, _)| *ep)
    }
}

#[derive(Default)]
pub(crate) struct Directory {
    atlas: OnceCell<AtlasClient>,
    state: Mutex<State>,
    changed: tokio::sync::Notify,
    selector: std::sync::Mutex<(u64, Selector)>,
    network_changed: tokio::sync::Notify,
    pub(super) feeds: super::feed::Feeds,
    pub(super) assets: super::openlife::Assets,
}

impl Directory {
    pub(super) fn selector(&self) -> (u64, Selector) {
        self.selector.lock().unwrap().clone()
    }

    pub(crate) fn network_changed(&self, ctx: &AccountContext) {
        ctx.clear_route_preferences();
        // In-flight requests keep the old per-endpoint cooldowns.
        let mut route = self.selector.lock().unwrap();
        *route = (route.0.wrapping_add(1), Selector::default());
        drop(route);
        self.changed.notify_one();
        self.network_changed.notify_one();
    }

    fn recovery_target(policy: AccessPolicy, postgraduate: bool) -> Option<RouteTarget> {
        (policy == AccessPolicy::Auto).then_some(if postgraduate {
            RouteTarget::Postgraduate
        } else {
            RouteTarget::Undergraduate
        })
    }

    pub(crate) fn warm(
        self: Arc<Self>,
        ctx: AccountContext,
        policy: AccessPolicy,
        postgraduate: bool,
        mut stop: watch::Receiver<()>,
    ) {
        let target = Self::recovery_target(policy, postgraduate);
        tokio::spawn(async move {
            let ctx = &ctx;
            tokio::select! {
                biased;
                _ = stop.changed() => {},
                _ = self.schedule() => {},
                _ = self.watch_network(Duration::from_secs(3), || async {
                    if let Some(target) = target {
                        let _ = ctx.prewarm(&[target]).await;
                    }
                }), if cfg!(target_os = "android") && target.is_some() => {},
            }
        });
    }

    async fn watch_network<F: Future<Output = ()>>(&self, delay: Duration, warm: impl Fn() -> F) {
        // Login has already contacted this account's site. Only warm after a network change.
        self.network_changed.notified().await;
        loop {
            tokio::select! {
                biased;
                _ = self.network_changed.notified() => continue,
                _ = async {
                    // Android may announce Wi-Fi before DNS and campus access settle.
                    tokio::time::sleep(delay).await;
                    warm().await;
                } => {}
            }
            self.network_changed.notified().await;
        }
    }

    async fn schedule(&self) {
        loop {
            let due = {
                let mut state = self.state.lock().await;
                state.observe_network(self.selector().0, Instant::now());
                state.due
            };
            tokio::select! {
                _ = self.changed.notified() => continue,
                _ = tokio::time::sleep_until(due.into()) => {
                    let _ = self.lookup(None, None).await;
                }
            }
        }
    }

    async fn refresh(&self, state: &mut State) -> Result<(), Error> {
        let client = self
            .atlas
            .get_or_try_init(|| async {
                AtlasClient::new("https://atlas.xjtu-launcher.cn", "prod")
                    .map_err(|_| Error::Unavailable)
            })
            .await?;
        if let Some(mut snapshot) = client
            .fetch(state.etag.as_deref())
            .await
            .map_err(|_| Error::Network)?
        {
            state.etag = snapshot.etag.take();
            state.hosts = Arc::new(routes(snapshot));
            state.missing.clear();
        }
        // A 304 confirms the existing routes without changing their identity.
        Ok(())
    }

    async fn lookup(&self, host: Option<&str>, failed: Option<Endpoint>) -> Result<Hosts, Error> {
        // Lock across Atlas I/O to coalesce foreground opens, timer and failure reports.
        let mut state = self.state.lock().await;
        let now = Instant::now();
        state.observe_network(self.selector().0, now);
        let missing = host.filter(|name| state.endpoint(name).is_none());
        let miss =
            missing.is_some_and(|name| state.missing.get(name).is_none_or(|until| *until <= now));
        let failure = failed.is_some() && failed == host.and_then(|name| state.endpoint(name));
        if now >= state.due || ((miss || failure) && now >= state.automatic_after) {
            let result = self.refresh(&mut state).await;
            let now = Instant::now();
            state.complete(now, result.is_ok());
            self.changed.notify_one();
            if let Some(name) = host.filter(|name| state.endpoint(name).is_none()) {
                state.missing.insert(name.to_owned(), now + NEGATIVE_TTL);
            }
        }
        if Instant::now() >= state.valid_until {
            return Err(Error::Network);
        }
        Ok(state.hosts.clone())
    }

    pub(super) async fn resolve(
        &self,
        host: &str,
        failed: Option<Endpoint>,
    ) -> Result<(Endpoint, Hosts), Error> {
        if !super::SITES.contains(&host) {
            return Err(Error::Unauthorized);
        }
        let hosts = self.lookup(Some(host), failed).await?;
        let endpoint = hosts
            .iter()
            .find(|(_, name)| name == host)
            .ok_or(Error::Unavailable)?
            .0;
        Ok((endpoint, hosts))
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    use axum::{
        Router,
        http::{HeaderMap, StatusCode},
        routing::get,
    };
    use std::sync::atomic::{AtomicUsize, Ordering};

    #[test]
    fn new_network_clears_negative_cache_and_backoff_but_keeps_healthy_atlas() {
        let mut s = State::default();
        let now = Instant::now();
        s.complete(now, true);
        s.missing.insert("example".into(), now + NEGATIVE_TTL);
        s.observe_network(1, now);
        assert!(s.missing.is_empty());
        assert_eq!(s.due, now + PERIOD);
        s.complete(now, false);
        s.observe_network(1, now);
        assert_eq!(s.due, now + COOLDOWN);
        s.observe_network(2, now);
        assert_eq!(s.due, now);
        assert_eq!(s.valid_until, now + MAX_STALE);
    }

    #[test]
    fn recovery_only_targets_the_selected_identity_in_auto() {
        use AccessPolicy::*;
        assert_eq!(
            Directory::recovery_target(Auto, false),
            Some(RouteTarget::Undergraduate)
        );
        assert_eq!(
            Directory::recovery_target(Auto, true),
            Some(RouteTarget::Postgraduate)
        );
        for policy in [Direct, WebVpn] {
            assert_eq!(Directory::recovery_target(policy, false), None);
            assert_eq!(Directory::recovery_target(policy, true), None);
        }
    }

    #[tokio::test]
    async fn changes_cancel_old_recovery_and_do_not_trigger_startup_or_periodic_probes() {
        use xjtu_login_core::Account;
        let ctx = AccountContext::builder(Account::new("synthetic", "example".into()).unwrap())
            .build()
            .unwrap();
        let directory = Directory::default();
        let (tx, mut rx) = tokio::sync::mpsc::unbounded_channel();
        let watcher = directory.watch_network(Duration::ZERO, || async {
            let (done, wait) = tokio::sync::oneshot::channel::<()>();
            tx.send(done).unwrap();
            let _ = wait.await;
        });
        tokio::pin!(watcher);
        let idle = Duration::from_millis(15);
        assert!(tokio::time::timeout(idle, &mut watcher).await.is_err());
        assert!(rx.try_recv().is_err());
        tokio::select! {
            _ = &mut watcher => panic!("watcher exited"),
            _ = tokio::time::sleep(Duration::from_secs(1)) => panic!("missing recovery"),
            _ = async {
                directory.network_changed(&ctx);
                let first = rx.recv().await.unwrap();
                directory.network_changed(&ctx);
                let second = rx.recv().await.unwrap();
                assert!(first.is_closed());
                second.send(()).unwrap();
                tokio::time::sleep(idle).await;
                assert!(rx.try_recv().is_err());
            } => {}
        }
    }

    #[tokio::test]
    async fn shares_fetch_revalidates_and_limits_stale_on_failure() {
        let hits = Arc::new(AtomicUsize::new(0));
        let count = hits.clone();
        let app = Router::new().route("/api/v1/nodes", get(move |headers: HeaderMap| async move {
            let hit = count.fetch_add(1, Ordering::SeqCst);
            if hit == 0 {
                tokio::time::sleep(Duration::from_millis(25)).await;
                (StatusCode::OK, [("etag", "\"1\"")], r#"{"ttl":30,"nodes":[{"group":"prod","campus_ip":"10.0.0.1","services":[{"service_name":"welcome","protocol":"http","port":80,"healthy":true}]}]}"#)
            } else {
                assert_eq!(headers["if-none-match"], "\"1\"");
                (if hit == 1 { StatusCode::NOT_MODIFIED } else {StatusCode::SERVICE_UNAVAILABLE}, [("etag", "\"1\"")], "")
            }
        }));
        let listener = tokio::net::TcpListener::bind(("127.0.0.1", 0))
            .await
            .unwrap();
        let url = format!("http://{}", listener.local_addr().unwrap());
        let server = tokio::spawn(async move { axum::serve(listener, app).await.unwrap() });
        let directory = Directory::default();
        assert!(
            directory
                .atlas
                .set(AtlasClient::new(&url, "prod").unwrap())
                .is_ok()
        );
        let (first, second) =
            tokio::join!(directory.lookup(None, None), directory.lookup(None, None));
        let hosts = first.unwrap();
        assert_eq!(hosts.len(), 1);
        assert_eq!(second.unwrap(), hosts);
        assert_eq!(hits.load(Ordering::SeqCst), 1);
        directory.state.lock().await.due = Instant::now();
        assert_eq!(directory.lookup(None, None).await.unwrap(), hosts);
        assert_eq!(hits.load(Ordering::SeqCst), 2);
        directory.state.lock().await.due = Instant::now();
        assert_eq!(directory.lookup(None, None).await.unwrap(), hosts);
        assert_eq!(hits.load(Ordering::SeqCst), 3);
        directory.state.lock().await.valid_until = Instant::now();
        assert_eq!(directory.lookup(None, None).await, Err(Error::Network));
        server.abort();
    }

    #[tokio::test]
    async fn failures_update_live_routes_and_removed_sites_stay_absent() {
        let hits = Arc::new(AtomicUsize::new(0));
        let count = hits.clone();
        let app = Router::new().route("/api/v1/nodes", get(move || async move {
            let hit = count.fetch_add(1, Ordering::SeqCst);
            if hit >= 2 { return String::from(r#"{"nodes":[]}"#); }
            serde_json::json!({"ttl":45,"nodes":[{"group":"prod","campus_ip":"10.0.0.1",
                "services":[{"service_name":"welcome","protocol":"http","port":80+hit,"healthy":true}]
            }]}).to_string()
        }));
        let listener = tokio::net::TcpListener::bind(("127.0.0.1", 0))
            .await
            .unwrap();
        let url = format!("http://{}", listener.local_addr().unwrap());
        let server = tokio::spawn(async move { axum::serve(listener, app).await.unwrap() });
        let dir = Directory::default();
        assert!(
            dir.atlas
                .set(AtlasClient::new(&url, "prod").unwrap())
                .is_ok()
        );
        let host = super::super::SITES[0];
        let (first, _) = dir.resolve(host, None).await.unwrap();
        assert_eq!(first.addr.port(), 80);
        assert_eq!(dir.resolve(host, Some(first)).await.unwrap().0, first);
        assert_eq!(hits.load(Ordering::SeqCst), 1);
        dir.state.lock().await.automatic_after = Instant::now();
        let (next, _) = dir.resolve(host, Some(first)).await.unwrap();
        assert_eq!(next.addr.port(), 81);
        dir.state.lock().await.automatic_after = Instant::now();
        assert_eq!(dir.resolve(host, Some(first)).await.unwrap().0, next);
        assert_eq!(hits.load(Ordering::SeqCst), 2);
        assert_eq!(dir.resolve(host, Some(next)).await, Err(Error::Unavailable));
        dir.state.lock().await.automatic_after = Instant::now();
        assert_eq!(dir.resolve(host, None).await, Err(Error::Unavailable));
        assert_eq!(hits.load(Ordering::SeqCst), 3);
        assert_eq!(dir.resolve("unknown", None).await, Err(Error::Unauthorized));
        server.abort();
    }

    #[test]
    fn schedule_ignores_heartbeat_ttl_and_bounds_retries() {
        let mut state = State::default();
        let now = Instant::now();
        state.complete(now, true);
        assert_eq!(state.due - now, Duration::from_secs(10800));
        assert_eq!(state.valid_until - now, Duration::from_secs(86400));
        let limit = state.valid_until;
        for secs in [30, 60, 120, 240, 480, 960, 1800, 1800] {
            state.complete(now, false);
            assert_eq!(state.due - now, Duration::from_secs(secs));
            assert_eq!(state.automatic_after, state.due);
            assert_eq!(state.valid_until, limit);
        }
        state.complete(now, true);
        assert_eq!(state.retry, COOLDOWN);
    }

    #[tokio::test]
    #[ignore = "explicit public directory timing check, no account or site data"]
    async fn public_directory_timing() {
        let directory = Directory::default();
        let start = Instant::now();
        let hosts = directory.lookup(None, None).await.unwrap();
        let cold = start.elapsed();
        let start = Instant::now();
        assert_eq!(hosts, directory.lookup(None, None).await.unwrap());
        let warm = start.elapsed();
        let ttl = PERIOD;
        println!(
            "sites={} ttl={ttl:?} cold={cold:?} warm={warm:?}",
            hosts.len()
        );
    }
}
