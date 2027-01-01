use super::*;
use tokio::sync::oneshot;
use xjtu_login_core::{Account, AccountContext};

fn day(d: u32) -> NaiveDate {
    NaiveDate::from_ymd_opt(2026, 9, d).unwrap()
}

fn client(user: &str) -> Timetable {
    let account = Account::new(user, "synthetic".to_owned()).unwrap();
    let context = AccountContext::builder(account)
        .device_name("offline-test")
        .build()
        .unwrap();
    Timetable::new(context.services())
}

fn class(d: u32, start: u8, name: &str) -> Class {
    Class {
        date: day(d),
        course: name.into(),
        start,
        end: start + 1,
        room: Some("东二 201".into()),
        teacher: None,
    }
}

async fn seed(t: &Timetable, date: u32) -> Schedule {
    let Query::Fresh(s) = t
        .load(day(date), |_, _| async move {
            Ok((vec![class(date, 1, "高等数学")], vec![(day(1), day(30))]))
        })
        .await
        .unwrap()
    else {
        panic!("expected fresh data")
    };
    s
}

#[test]
fn campus_midnight_and_year_boundary() {
    let at = |instant: &str| campus_date(instant.parse().unwrap()).unwrap();
    assert_eq!(at("2026-09-06T15:59:59Z"), day(6));
    assert_eq!(at("2026-09-06T16:00:00Z"), day(7));
    let week = Week::containing(at("2026-12-31T16:00:00Z")).unwrap();
    assert_eq!(week.monday.to_string(), "2026-12-28");
    assert_eq!(week.sunday.to_string(), "2027-01-03");
}

#[tokio::test]
async fn consumes_expanded_dates_including_sunday_without_inventing_week_two() {
    let t = client("alpha");
    for d in [7, 14, 21] {
        let Query::Fresh(s) = t
            .load(day(d + 6), |_, range| async move {
                assert!(range.contains(day(d)) && range.contains(day(d + 6)));
                assert!(!range.contains(day(d - 1)) && !range.contains(day(d + 7)));
                Ok((
                    vec![
                        class(21, 3, "计算机网络"),
                        class(7, 3, "计算机网络"),
                        class(13, 1, "英语"),
                        class(7, 1, "高等数学"),
                        class(21, 1, "高等数学"),
                    ],
                    vec![(day(1), day(30))],
                ))
            })
            .await
            .unwrap()
        else {
            panic!()
        };
        assert_eq!(s.terms, vec![(day(1), day(30))]);
        if d == 14 {
            assert!(s.lessons.is_empty());
            continue;
        }
        assert_eq!(s.lessons.len(), if d == 7 { 3 } else { 2 });
        assert_eq!(s.lessons[0].name, "高等数学");
        assert_eq!(s.lessons[1].date, day(d));
        assert_eq!(s.lessons[1].name, "计算机网络");
        assert_eq!(s.lessons[1].end, 4);
        if d == 7 {
            assert_eq!(s.lessons[2].date, day(13))
        }
    }
}

#[tokio::test]
async fn empty_week_keeps_the_published_calendar_offline_without_loading_next_term() {
    let t = client("alpha");
    let next = NaiveDate::from_ymd_opt(2027, 2, 24).unwrap();
    let terms = vec![(day(2), day(30)), (next, next + Days::new(100))];
    let Query::Fresh(saved) = t
        .load(day(7), |_, range| {
            assert!(!range.contains(next));
            async { Ok((vec![], terms.clone())) }
        })
        .await
        .unwrap()
    else {
        panic!("expected an empty teaching week")
    };
    assert!(saved.lessons.is_empty());
    assert_eq!(saved.terms, terms);
    assert_eq!(t.cached(next), Ok(None));
    assert_eq!(
        t.load(day(7), |_, _| async { Err(RequestError::Transport.into()) })
            .await,
        Ok(Query::Offline(saved))
    );
}

#[tokio::test]
async fn offline_cache_is_scoped_to_handle_and_week() {
    let t = client("alpha");
    let saved = seed(&t, 7).await;
    let offline = |_: Services, _: DateRange| async { Err(RequestError::Transport.into()) };
    let entry = |_: Services, _: DateRange| async { Err(RequestError::ProbeUnavailable.into()) };
    assert_eq!(
        t.load(day(13), entry).await,
        Ok(Query::Offline(saved.clone()))
    );
    assert_eq!(t.load(day(14), entry).await, Err(Error::EntryUnavailable));
    assert_eq!(t.load(day(13), offline).await, Ok(Query::Offline(saved)));
    assert_eq!(t.load(day(14), offline).await, Err(Error::Network));
    assert_eq!(
        client("beta").load(day(7), offline).await,
        Err(Error::Network)
    );
}

#[tokio::test]
async fn failed_or_cancelled_refresh_leaves_an_offline_copy_only() {
    let t = client("alpha");
    let other = seed(&t, 14).await;
    let saved = seed(&t, 7).await;
    let at = saved.fetched_at;
    assert_eq!(t.recent(day(7), at), Ok(Some(saved.clone())));
    let offline = |_: Services, _: DateRange| async { Err(RequestError::Transport.into()) };
    assert_eq!(
        t.load(day(7), offline).await,
        Ok(Query::Offline(saved.clone()))
    );
    assert_eq!(t.cached(day(7)), Ok(Some(saved)));
    assert_eq!(t.recent(day(7), at), Ok(None));
    assert_eq!(t.recent(day(14), other.fetched_at), Ok(Some(other)));

    let next = seed(&t, 7).await;
    let (send, pending) = paused(&t).await;
    drop(pending);
    assert!(send.send(()).is_err());
    assert_eq!(t.recent(day(7), next.fetched_at), Ok(None));
    assert_eq!(t.cached(day(7)), Ok(Some(next)));
}

#[tokio::test]
async fn recent_requires_nonnegative_age_under_thirty_seconds() {
    let t = client("alpha");
    let saved = seed(&t, 7).await;
    let at = saved.fetched_at;
    assert_eq!(t.recent(day(7), at - TimeDelta::milliseconds(1)), Ok(None));
    assert_eq!(t.recent(day(7), at + TimeDelta::seconds(30)), Ok(None));
    assert_eq!(
        t.recent(day(7), at + TimeDelta::milliseconds(29999)),
        Ok(Some(saved))
    );
}

#[tokio::test]
async fn failures_are_not_empty_weeks_and_do_not_overwrite_cache() {
    let t = client("alpha");
    let saved = seed(&t, 7).await;
    for (error, expected) in [
        (
            service::Error::Input("所选日期无课表学期"),
            Error::NoSemester,
        ),
        (service::Error::Input("other input"), Error::Unavailable),
        (service::Error::Schema("courses"), Error::Parse),
        (RequestError::InvalidJson.into(), Error::InvalidJson),
        (RequestError::SessionExpired.into(), Error::SessionExpired),
        (
            RequestError::IdentityMismatch.into(),
            Error::IdentityConflict,
        ),
        (RequestError::MfaRequired.into(), Error::MfaRequired),
    ] {
        assert_eq!(
            t.load(day(7), |_, _| async move { Err(error) }).await,
            Err(expected)
        );
    }
    assert_eq!(
        t.load(day(7), |_, _| async {
            Ok((vec![class(7, 0, "invalid")], vec![(day(1), day(30))]))
        })
        .await,
        Err(Error::Parse)
    );
    assert_eq!(t.cached(day(7)).unwrap(), Some(saved));
    t.load(day(7), |_, _| async {
        Ok((vec![], vec![(day(1), day(30))]))
    })
    .await
    .unwrap();
    assert!(t.cached(day(7)).unwrap().unwrap().lessons.is_empty());
}

// The request has registered its ticket before this helper returns. No timing sleeps.
async fn paused(
    t: &Timetable,
) -> (
    oneshot::Sender<()>,
    impl Future<Output = Result<Query, Error>> + '_,
) {
    let (tx, rx) = oneshot::channel();
    let mut pending = Box::pin(t.load(day(7), |_, _| async move {
        rx.await.unwrap();
        Ok((vec![class(7, 3, "旧结果")], vec![(day(1), day(30))]))
    }));
    tokio::select! {
        biased;
        _ = &mut pending => panic!("response not released"),
        _ = std::future::ready(()) => {}
    }
    (tx, pending)
}

#[tokio::test]
async fn switching_away_and_back_never_revives_old_handle() {
    let old = client("alpha");
    let (send, pending) = paused(&old).await;
    old.close();
    let other = client("beta");
    assert_eq!(other.cached(day(7)), Ok(None));
    other.close();
    let current = client("alpha");
    send.send(()).unwrap();
    assert_eq!(pending.await, Err(Error::Superseded));
    assert_eq!(old.refresh(day(7)).await, Err(Error::Superseded));
    assert_eq!(current.cached(day(7)), Ok(None));
}

#[tokio::test]
async fn newer_same_week_wins_even_if_earlier_query_finishes_last() {
    let t = client("alpha");
    let (send, pending) = paused(&t).await;
    let saved = seed(&t, 9).await;
    send.send(()).unwrap();
    assert_eq!(pending.await, Err(Error::Superseded));
    assert_eq!(t.cached(day(7)), Ok(Some(saved)));
}

#[tokio::test]
async fn cancellation_and_other_weeks_do_not_block_future_refreshes() {
    let t = client("alpha");
    let (send, cancelled) = paused(&t).await;
    drop(cancelled);
    assert!(send.send(()).is_err());
    let (send, pending) = paused(&t).await;
    let other = seed(&t, 14).await;
    send.send(()).unwrap();
    assert!(matches!(pending.await, Ok(Query::Fresh(_))));
    assert_eq!(t.cached(day(14)), Ok(Some(other)));
}

#[tokio::test]
async fn cache_keeps_six_distinct_successful_weeks_and_close_clears_access() {
    let t = client("alpha");
    for i in 0..7 {
        let monday = day(7) + Days::new(i * 7);
        t.load(monday, |_, _| async {
            Ok((vec![], vec![(day(1), day(30))]))
        })
        .await
        .unwrap();
    }
    assert!(t.cached(day(7)).unwrap().is_none());
    assert!(t.cached(day(14)).unwrap().is_some());
    t.close();
    assert_eq!(t.cached(day(14)), Err(Error::Superseded));
}
