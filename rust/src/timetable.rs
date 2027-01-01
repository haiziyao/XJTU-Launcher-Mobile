//! One timetable handle per signed-in account and academic identity.

use chrono::{DateTime, Datelike, Days, NaiveDate, NaiveDateTime, TimeDelta, Utc};
use std::collections::{HashMap, VecDeque};
use std::sync::{Arc, Mutex, Weak};
use xjtu_login_core::{
    Error as RequestError,
    service::{self, Class, DateRange, Services},
};

/// Convert the device's instant to a campus date regardless of its time zone.
pub fn campus_date(instant: DateTime<Utc>) -> Result<NaiveDate, Error> {
    campus_time(instant).map(|time| time.date())
}

pub(crate) fn campus_time(instant: DateTime<Utc>) -> Result<NaiveDateTime, Error> {
    instant
        .naive_utc()
        .checked_add_signed(TimeDelta::hours(8))
        .ok_or(Error::InvalidDate)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Week {
    pub monday: NaiveDate,
    pub sunday: NaiveDate,
}

impl Week {
    pub fn containing(day: NaiveDate) -> Result<Self, Error> {
        let offset = u64::from(day.weekday().num_days_from_monday());
        let monday = day
            .checked_sub_days(Days::new(offset))
            .ok_or(Error::InvalidDate)?;
        let sunday = monday
            .checked_add_days(Days::new(6))
            .ok_or(Error::InvalidDate)?;
        Ok(Self { monday, sunday })
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Lesson {
    pub date: NaiveDate,
    pub name: String,
    pub room: Option<String>,
    pub teacher: Option<String>,
    pub start: u8,
    pub end: u8,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Schedule {
    pub week: Week,
    pub terms: Vec<(NaiveDate, NaiveDate)>,
    pub lessons: Vec<Lesson>,
    pub fetched_at: DateTime<Utc>,
}

#[derive(Debug, PartialEq, Eq)]
pub enum Query {
    Fresh(Schedule),
    Offline(Schedule),
}

#[derive(Debug, PartialEq, Eq)]
pub enum Error {
    InvalidDate,
    NoSemester,
    Network,
    EntryUnavailable,
    UnsupportedRoute,
    Parse,
    InvalidJson,
    SessionExpired,
    CredentialsRequired,
    Rejected,
    CaptchaRequired,
    MfaRequired,
    IdentityRequired,
    IdentityConflict,
    Unauthorized,
    Http(&'static str, u16),
    Unexpected(&'static str),
    IdentityMissing,
    InvalidRequest,
    ContextInit,
    AccountInit,
    Unavailable,
    Superseded,
}

impl Error {
    pub(crate) fn from_classes(error: service::Error) -> Self {
        use RequestError as R;
        use service::Error as S;
        match error {
            // Only this specific response proves an authenticated semester read.
            S::Input("所选日期无课表学期") => Self::NoSemester,
            S::Schema(_) => Self::Parse,
            S::Request(R::InvalidJson) => Self::InvalidJson,
            S::Request(R::Transport | R::Network(_)) => Self::Network,
            S::Request(R::ProbeUnavailable) => Self::EntryUnavailable,
            S::UnsupportedRoute | S::Request(R::UnsupportedRoute) => Self::UnsupportedRoute,
            S::Request(R::CredentialsRequired) => Self::CredentialsRequired,
            S::Request(R::SessionExpired) => Self::SessionExpired,
            S::Request(R::Http(step, status)) => Self::Http(step, status.as_u16()),
            S::Request(R::Unexpected(reason)) => Self::Unexpected(reason),
            S::Request(R::IdentityMissing) => Self::IdentityMissing,
            S::Request(R::InvalidRequest) => Self::InvalidRequest,
            S::Account(_) => Self::AccountInit,
            S::Context(_) => Self::ContextInit,
            S::Request(R::Rejected) => Self::Rejected,
            S::Request(R::MfaRequired) => Self::MfaRequired,
            S::Request(R::CaptchaRequired) => Self::CaptchaRequired,
            S::Request(R::IdentityRequired) => Self::IdentityRequired,
            S::Identity | S::Request(R::IdentityMismatch) => Self::IdentityConflict,
            S::Authorization(_) => Self::Unauthorized,
            _ => Self::Unavailable,
        }
    }
}

pub(crate) fn normalize(rows: Vec<Class>, range: DateRange) -> Result<Vec<Lesson>, Error> {
    let mut lessons = Vec::new();
    for row in rows.into_iter().filter(|row| range.contains(row.date)) {
        if row.course.trim().is_empty() || row.start == 0 || !(row.start..=16).contains(&row.end) {
            return Err(Error::Parse);
        }
        lessons.push(Lesson {
            date: row.date,
            name: row.course,
            room: row.room,
            teacher: row.teacher,
            start: row.start,
            end: row.end,
        });
    }
    lessons.sort_by_key(|l| (l.date, l.start, l.end));
    Ok(lessons)
}

struct CachedWeek {
    schedule: Schedule,
    // An attempted refresh makes the old copy suitable for offline display only.
    reusable: bool,
}

struct Session {
    services: Services,
    cache: VecDeque<CachedWeek>,
    // Dropping a cancelled future releases the strong reference immediately.
    pending: HashMap<NaiveDate, Weak<()>>,
}

pub struct Timetable(Mutex<Option<Session>>);

impl Timetable {
    /// Pass the existing context's services, including postgraduate() when applicable.
    pub fn new(services: Services) -> Self {
        Self(Mutex::new(Some(Session {
            services,
            cache: VecDeque::new(),
            pending: HashMap::new(),
        })))
    }

    /// Retire this handle permanently before publishing a new account or identity.
    pub fn close(&self) {
        self.0.lock().expect("timetable lock poisoned").take();
    }

    pub fn cached(&self, date: NaiveDate) -> Result<Option<Schedule>, Error> {
        self.lookup(date, |_| true)
    }

    #[cfg(any(feature = "live-services", test))]
    pub(crate) fn recent(
        &self,
        date: NaiveDate,
        now: DateTime<Utc>,
    ) -> Result<Option<Schedule>, Error> {
        self.lookup(date, |entry| {
            let age = now.signed_duration_since(entry.schedule.fetched_at);
            entry.reusable && (TimeDelta::zero()..TimeDelta::seconds(30)).contains(&age)
        })
    }

    fn lookup(
        &self,
        date: NaiveDate,
        accept: impl FnOnce(&CachedWeek) -> bool,
    ) -> Result<Option<Schedule>, Error> {
        let week = Week::containing(date)?;
        let guard = self.0.lock().expect("timetable lock poisoned");
        let session = guard.as_ref().ok_or(Error::Superseded)?;
        Ok(session
            .cache
            .iter()
            .find(|s| s.schedule.week == week)
            .filter(|entry| accept(entry))
            .map(|entry| entry.schedule.clone()))
    }

    pub async fn refresh(&self, date: NaiveDate) -> Result<Query, Error> {
        self.load(date, |services, range| async move {
            services.timetable().classes_with_calendar(range).await
        })
        .await
    }

    async fn load<
        F: Future<Output = service::Result<(Vec<Class>, Vec<(NaiveDate, NaiveDate)>)>>,
    >(
        &self,
        date: NaiveDate,
        fetch: impl FnOnce(Services, DateRange) -> F,
    ) -> Result<Query, Error> {
        let week = Week::containing(date)?;
        let range = DateRange::new(week.monday, week.sunday).map_err(|_| Error::InvalidDate)?;
        let ticket = Arc::new(());
        let services = {
            let mut guard = self.0.lock().expect("timetable lock poisoned");
            let session = guard.as_mut().ok_or(Error::Superseded)?;
            session.pending.retain(|_, weak| weak.strong_count() > 0);
            if let Some(entry) = session.cache.iter_mut().find(|s| s.schedule.week == week) {
                entry.reusable = false;
            }
            session.pending.insert(week.monday, Arc::downgrade(&ticket));
            session.services.clone()
        };

        let result = fetch(services, range)
            .await
            .map_err(Error::from_classes)
            .and_then(|(rows, terms)| Ok((normalize(rows, range)?, terms)));

        // Commit and check ownership under one lock. A late failure must not remove a newer ticket.
        let mut guard = self.0.lock().expect("timetable lock poisoned");
        let session = guard.as_mut().ok_or(Error::Superseded)?;
        if !session
            .pending
            .get(&week.monday)
            .is_some_and(|id| id.ptr_eq(&Arc::downgrade(&ticket)))
        {
            return Err(Error::Superseded);
        }
        session.pending.remove(&week.monday);
        match result {
            Ok((lessons, terms)) => {
                let schedule = Schedule {
                    week,
                    terms,
                    lessons,
                    fetched_at: Utc::now(),
                };
                session.cache.retain(|s| s.schedule.week != week);
                session.cache.push_front(CachedWeek {
                    schedule: schedule.clone(),
                    reusable: true,
                });
                session.cache.truncate(6);
                Ok(Query::Fresh(schedule))
            }
            Err(error @ (Error::Network | Error::EntryUnavailable)) => session
                .cache
                .iter()
                .find(|s| s.schedule.week == week)
                .map(|s| Query::Offline(s.schedule.clone()))
                .ok_or(error),
            Err(error) => Err(error),
        }
    }
}

#[cfg(test)]
mod tests;
