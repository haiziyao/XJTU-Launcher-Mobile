//! One timetable handle per signed-in account and academic identity.

use chrono::{DateTime, Datelike, Days, NaiveDate, TimeDelta, Utc};
use std::collections::{HashMap, VecDeque};
use std::sync::{Arc, Mutex, Weak};
use xjtu_login_core::{
    Error as RequestError,
    service::{self, Class, DateRange, Services},
};

/// Convert the device's instant to a campus date regardless of its time zone.
pub fn campus_date(instant: DateTime<Utc>) -> Result<NaiveDate, Error> {
    instant
        .naive_utc()
        .checked_add_signed(TimeDelta::hours(8))
        .map(|t| t.date())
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
    Parse,
    SessionExpired,
    CredentialsRequired,
    Rejected,
    CaptchaRequired,
    MfaRequired,
    IdentityRequired,
    IdentityConflict,
    Unauthorized,
    Unavailable,
    Superseded,
}

impl Error {
    pub(crate) fn from_classes(error: service::Error) -> Self {
        use RequestError as R;
        use service::Error as S;
        match error {
            // In 0.1.1 classes() has only one Input branch. DateRange is validated separately.
            S::Input(_) => Self::NoSemester,
            S::Schema(_) | S::Request(R::InvalidJson) => Self::Parse,
            S::Request(R::Transport | R::Network(_) | R::ProbeUnavailable) => Self::Network,
            S::Request(R::CredentialsRequired) => Self::CredentialsRequired,
            S::Request(R::SessionExpired) => Self::SessionExpired,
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

struct Session {
    services: Services,
    cache: VecDeque<Schedule>,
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
        let week = Week::containing(date)?;
        let guard = self.0.lock().expect("timetable lock poisoned");
        let session = guard.as_ref().ok_or(Error::Superseded)?;
        Ok(session.cache.iter().find(|s| s.week == week).cloned())
    }

    pub async fn refresh(&self, date: NaiveDate) -> Result<Query, Error> {
        self.load_terms(date, |services, range| async move {
            services.timetable().classes_with_terms(range).await
        })
        .await
    }

    #[cfg(test)]
    async fn load<F: Future<Output = service::Result<Vec<Class>>>>(
        &self,
        date: NaiveDate,
        fetch: impl FnOnce(Services, DateRange) -> F,
    ) -> Result<Query, Error> {
        self.load_terms(date, |s, r| async move {
            fetch(s, r).await.map(|rows| (rows, vec![]))
        })
        .await
    }

    async fn load_terms<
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
            session.pending.insert(week.monday, Arc::downgrade(&ticket));
            session.services.clone()
        };

        let result = fetch(services, range)
            .await
            .map_err(Error::from_classes)
            .and_then(|(rows, terms)| normalize(rows, range).map(|rows| (rows, terms)));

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
                session.cache.retain(|s| s.week != week);
                session.cache.push_front(schedule.clone());
                session.cache.truncate(6);
                Ok(Query::Fresh(schedule))
            }
            Err(Error::Network) => session
                .cache
                .iter()
                .find(|s| s.week == week)
                .cloned()
                .map(Query::Offline)
                .ok_or(Error::Network),
            Err(error) => Err(error),
        }
    }
}

#[cfg(test)]
mod tests;
