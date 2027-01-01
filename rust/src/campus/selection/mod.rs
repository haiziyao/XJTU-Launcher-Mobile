//! Account-scoped course selection. There are deliberately no add/drop/submission operations.
//! Independent lanes prevent a slow count or academic audit from blocking the class list.
mod academic;
mod common;
mod window;

use academic::Academic;
use common::*;
use serde_json::{Value, json};
use std::{
    collections::{HashSet, VecDeque},
    sync::Arc,
    time::{Duration, Instant},
};
use tokio::sync::Mutex;
use window::Batch;
use xjtu_login_core::{
    AccountContext, Requester,
    service::{Error, Result},
};

#[derive(Default)]
struct Window {
    loaded: Option<(Instant, Arc<Batch>)>,
    ids: HashSet<String>,
    lanes: Arc<BatchLanes>,
}

// A refresh swaps the entire group. Never wait on the previous batch's network
// requests while opening a new one, or let an old reply populate the new cache.
#[derive(Default)]
struct BatchLanes {
    elective: Mutex<Lane>,
    recommended: Mutex<Lane>,
    counts: Mutex<Lane>,
}
#[derive(Default)]
struct Lane {
    pages: VecDeque<(String, Instant, Value)>,
    next: Option<Instant>,
}
impl Lane {
    fn get(&mut self, key: &str, age: u64) -> Option<Value> {
        self.pages
            .retain(|(_, at, _)| at.elapsed() < Duration::from_secs(age));
        self.pages
            .iter()
            .find(|(id, _, _)| id == key)
            .map(|(_, _, v)| v.clone())
    }
    fn put(&mut self, key: String, v: Value, cap: usize) {
        self.pages.retain(|(id, _, _)| *id != key);
        self.pages.push_front((key, Instant::now(), v));
        self.pages.truncate(cap);
    }
    async fn throttle(&mut self, ms: u64) {
        if let Some(d) = self
            .next
            .and_then(|t| t.checked_duration_since(Instant::now()))
        {
            tokio::time::sleep(d).await;
        }
        self.next = Some(Instant::now() + Duration::from_millis(ms));
    }
}
#[derive(Default)]
pub(crate) struct Desk {
    postgraduate: bool,
    academic: Academic,
    window: Mutex<Window>,
    timetable: Mutex<Lane>,
    catalog: Mutex<Lane>,
    degree: Mutex<Lane>,
}
impl Desk {
    pub fn new(postgraduate: bool) -> Self {
        Self {
            postgraduate,
            ..Default::default()
        }
    }
    async fn window(&self, r: &Requester, ctx: &AccountContext, force: bool) -> Result<Value> {
        let mut w = self.window.lock().await;
        if !force
            && let Some((at, b)) = &w.loaded
            && at.elapsed() < Duration::from_secs(300)
        {
            return Ok(b.summary());
        }
        let b = Batch::open(ctx, r).await?;
        let summary = b.summary();
        if force || !w.loaded.as_ref().is_some_and(|(_, o)| b.same_as(o)) {
            w.ids.clear();
            w.lanes = Arc::default();
        }
        w.loaded = Some((Instant::now(), Arc::new(b)));
        Ok(summary)
    }
    pub(crate) async fn read(
        &self,
        ctx: &AccountContext,
        r: &Requester,
        p: &Value,
    ) -> Result<Value> {
        if self.postgraduate {
            return Err(Error::Unsupported("本科选课"));
        }
        let op = p["action"].as_str().ok_or(INPUT)?;
        let force = p["force"] == true;
        let page = if p.get("page").is_none() {
            1
        } else {
            number(&p["page"])
                .filter(|n| (1..=1000).contains(n))
                .ok_or(INPUT)? as usize
        };
        match op {
            "terms" => {
                return Ok(
                    json!({"terms":self.academic.terms(r, force).await?.as_ref(),"at":now()}),
                );
            }
            "window" => return self.window(r, ctx, force).await,
            "progress" => {
                let mut lane = self.degree.lock().await;
                if !force && let Some(x) = lane.get(op, 900) {
                    return Ok(x);
                }
                let result = self.academic.progress(r, ctx).await?;
                lane.put(op.to_string(), result.clone(), 1);
                return Ok(result);
            }
            "timetable" => {
                let t = term(&p["term"])?;
                if page > 100 {
                    return Err(INPUT);
                }
                let key = format!("{t}/{page}");
                let mut lane = self.timetable.lock().await;
                if !force && let Some(x) = lane.get(&key, 900) {
                    return Ok(x);
                }
                lane.throttle(450).await;
                let result = self.academic.published(r, t, page).await?;
                lane.put(key, result.clone(), 12);
                return Ok(result);
            }
            "directory" | "detail" | "history" => {
                let query = if op == "directory" {
                    let q = p["q"].as_str().unwrap_or("").trim();
                    if q.chars().any(char::is_control)
                        || q.len() > 256
                        || q.split_whitespace().count() > 6
                    {
                        return Err(INPUT);
                    }
                    q
                } else {
                    code(&p["code"])?
                };
                let end = if op == "history" {
                    term(&p["term"])?
                } else {
                    ""
                };
                let key = format!("{op}/{end}/{page}/{query}");
                let mut lane = self.catalog.lock().await;
                if !force && let Some(x) = lane.get(&key, 1800) {
                    return Ok(x);
                }
                lane.throttle(350).await;
                let result = if op == "history" {
                    self.academic.history(r, query, end, page).await?
                } else {
                    self.academic
                        .directory(r, query, page, op == "detail")
                        .await?
                };
                lane.put(key, result.clone(), 16);
                return Ok(result);
            }
            "elective" | "recommended" | "count" => {}
            _ => return Err(INPUT),
        }
        let t = term(&p["term"])?;
        let (batch, lanes) = {
            let w = self.window.lock().await;
            let b = &w
                .loaded
                .as_ref()
                .filter(|(_, b)| b.active && b.term == t)
                .ok_or(INPUT)?
                .1;
            if op == "count" && !w.ids.contains(text(&p["id"], 128)?) {
                return Err(INPUT);
            }
            (b.clone(), w.lanes.clone())
        };
        if op == "count" {
            let sid = text(&p["id"], 128)?;
            let mut lane = lanes.counts.lock().await;
            if !force && let Some(reply) = lane.get(sid, 60) {
                return Ok(reply);
            }
            lane.throttle(1250).await;
            let result = batch.counts(r, sid).await?;
            lane.put(sid.to_owned(), result.clone(), 100);
            return Ok(result);
        }
        if page > 100 {
            return Err(INPUT);
        }
        let key = format!("{op}/{t}/{page}");
        let value = {
            let mut lane = if op == "elective" {
                lanes.elective.lock().await
            } else {
                lanes.recommended.lock().await
            };
            if !force && let Some(x) = lane.get(&key, 900) {
                return Ok(x);
            }
            lane.throttle(650).await;
            let result = if op == "elective" {
                batch.page(r, page).await?
            } else {
                batch.recommendations(r).await?
            };
            lane.put(key, result.clone(), 10);
            result
        };
        if op == "elective" {
            let mut w = self.window.lock().await;
            if !Arc::ptr_eq(&w.lanes, &lanes) {
                return Err(INPUT);
            }
            for item in value["items"].as_array().ok_or(BAD)? {
                w.ids.insert(text(&item["id"], 128)?.to_owned());
            }
        }
        Ok(value)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use xjtu_login_core::Account;
    #[tokio::test]
    async fn can_only_query_listed_classes_and_undergraduates() {
        let ctx = AccountContext::new(Account::new("demo", "sample".into()).unwrap()).unwrap();
        let r = ctx.requester();
        let desk = Desk::new(false);
        for p in [
            json!({"action":"submit"}),
            json!({"action":"drop"}),
            json!({"action":"count","term":"2026-2027-2","id":"other"}),
            json!({"action":"timetable","term":"invalid"}),
            json!({"action":"directory","page":0}),
            json!({"action":"detail","code":"../outside"}),
        ] {
            assert!(desk.read(&ctx, &r, &p).await.is_err());
        }
        assert!(
            Desk::new(true)
                .read(&ctx, &r, &json!({"action":"terms"}))
                .await
                .is_err()
        );
    }
    #[tokio::test]
    async fn pending_counts_and_recommendations_do_not_hold_up_the_roster() {
        let mut window = Window::default();
        let old = window.lanes.clone();
        let _counts = old.counts.lock().await;
        let _recommendations = old.recommended.lock().await;
        let _classes = old.elective.try_lock().unwrap();
        window.lanes = Arc::default();
        assert!(window.lanes.counts.try_lock().is_ok());
        assert!(window.lanes.elective.try_lock().is_ok());
        assert!(!Arc::ptr_eq(&old, &window.lanes));
    }

    #[test]
    fn independent_caches_do_not_carry_over() {
        let mut one = Lane::default();
        one.put("1".into(), json!(0), 1);
        assert_eq!(one.get("1", 60), Some(json!(0)));
        one.put("2".into(), json!(21), 1);
        assert!(one.get("1", 60).is_none());
        assert!(Lane::default().get("2", 60).is_none());
        assert!(one.get("2", 0).is_none());
    }
}
