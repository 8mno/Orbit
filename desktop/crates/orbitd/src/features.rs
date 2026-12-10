//! Switches that let the user turn off what they do not need. They are stored in `features.json`
//! in the config folder and checked by the daemon before it acts on something from the phone.

use std::collections::BTreeMap;
use std::path::PathBuf;
use std::sync::atomic::{AtomicI32, Ordering};
use std::sync::{Arc, Mutex};

use orbit_core::QuietHours;

/// Every switch the daemon knows. All of them default to on.
pub const NAMES: [&str; 11] = [
    "clipboardFromPhone",
    "notificationsFromPhone",
    "filesFromPhone",
    "textFromPhone",
    "screenForPhone",
    "keepHistory",
    "popupPhoneNotifications",
    "popupFiles",
    "popupConnection",
    "popupText",
    "quietMode",
];

/// Switches that start out off.
const OFF_BY_DEFAULT: [&str; 1] = ["quietMode"];

pub struct FeatureStore {
    path: PathBuf,
    values: Mutex<BTreeMap<String, bool>>,
    quiet_hours: Mutex<Option<QuietHours>>,
    /// Minutes east of UTC, refreshed by [`keep_timezone_fresh`].
    tz_offset_minutes: AtomicI32,
}

impl FeatureStore {
    pub fn load(path: PathBuf) -> Self {
        let saved: BTreeMap<String, bool> = std::fs::read_to_string(&path)
            .ok()
            .and_then(|text| serde_json::from_str(&text).ok())
            .unwrap_or_default();
        let values = NAMES
            .iter()
            .map(|name| {
                (
                    name.to_string(),
                    saved
                        .get(*name)
                        .copied()
                        .unwrap_or(!OFF_BY_DEFAULT.contains(name)),
                )
            })
            .collect();
        let quiet_hours = std::fs::read_to_string(path.with_file_name("quiet-hours.json"))
            .ok()
            .and_then(|text| serde_json::from_str::<QuietHours>(&text).ok())
            .filter(|hours| hours.start < 24 && hours.end < 24);
        FeatureStore {
            path,
            values: Mutex::new(values),
            quiet_hours: Mutex::new(quiet_hours),
            tz_offset_minutes: AtomicI32::new(0),
        }
    }

    pub fn quiet_hours(&self) -> Option<QuietHours> {
        *self.quiet_hours.lock().unwrap()
    }

    pub fn set_quiet_hours(&self, hours: Option<QuietHours>) -> Result<(), String> {
        if hours.is_some_and(|h| h.start >= 24 || h.end >= 24) {
            return Err("hours must be between 0 and 23".into());
        }
        let file = self.path.with_file_name("quiet-hours.json");
        if let Some(parent) = file.parent() {
            std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
        }
        match hours {
            Some(h) => {
                let text = serde_json::to_string(&h).map_err(|e| e.to_string())?;
                std::fs::write(&file, text).map_err(|e| format!("cannot save quiet hours: {e}"))?;
            }
            None => {
                let _ = std::fs::remove_file(&file);
            }
        }
        *self.quiet_hours.lock().unwrap() = hours;
        Ok(())
    }

    pub fn set_tz_offset_minutes(&self, minutes: i32) {
        self.tz_offset_minutes.store(minutes, Ordering::Relaxed);
    }

    /// True while quiet mode is on, or the local time is inside the quiet hours.
    pub fn is_quiet_now(&self) -> bool {
        if self.enabled("quietMode") {
            return true;
        }
        let Some(hours) = self.quiet_hours() else {
            return false;
        };
        let now = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_secs() as i64)
            .unwrap_or(0);
        let local = now + i64::from(self.tz_offset_minutes.load(Ordering::Relaxed)) * 60;
        let hour = local.div_euclid(3600).rem_euclid(24) as u8;
        in_quiet_window(hour, hours)
    }

    /// A pop-up of this kind is switched on and it is not quiet time.
    pub fn popup_allowed(&self, name: &str) -> bool {
        self.enabled(name) && !self.is_quiet_now()
    }

    pub fn enabled(&self, name: &str) -> bool {
        self.values
            .lock()
            .unwrap()
            .get(name)
            .copied()
            .unwrap_or(false)
    }

    pub fn set(&self, name: &str, enabled: bool) -> Result<(), String> {
        let mut values = self.values.lock().unwrap();
        let Some(slot) = values.get_mut(name) else {
            return Err(format!("unknown feature: {name}"));
        };
        *slot = enabled;
        let text = serde_json::to_string_pretty(&*values).map_err(|e| e.to_string())?;
        if let Some(parent) = self.path.parent() {
            std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
        }
        std::fs::write(&self.path, text).map_err(|e| format!("cannot save features: {e}"))
    }

    pub fn all(&self) -> BTreeMap<String, bool> {
        self.values.lock().unwrap().clone()
    }
}

/// Whether [hour] is inside the window, which may wrap past midnight (22 to 7). Equal ends mean never.
pub fn in_quiet_window(hour: u8, hours: QuietHours) -> bool {
    if hours.start == hours.end {
        false
    } else if hours.start < hours.end {
        hour >= hours.start && hour < hours.end
    } else {
        hour >= hours.start || hour < hours.end
    }
}

/// Parses the output of `date +%z`, such as `+0300` or `-0430`, into minutes east of UTC.
pub fn parse_utc_offset(text: &str) -> Option<i32> {
    let text = text.trim();
    let (sign, digits) = match text.as_bytes().first()? {
        b'+' => (1, &text[1..]),
        b'-' => (-1, &text[1..]),
        _ => return None,
    };
    if digits.len() != 4 || !digits.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    let hours: i32 = digits[..2].parse().ok()?;
    let minutes: i32 = digits[2..].parse().ok()?;
    (hours <= 14 && minutes < 60).then_some(sign * (hours * 60 + minutes))
}

/// Keeps the local time zone offset current so quiet hours follow the clock and daylight saving.
pub async fn keep_timezone_fresh(state: Arc<crate::state::State>) {
    loop {
        let text = if cfg!(windows) {
            crate::powershell::run("(Get-Date).ToString('zzz').Replace(':', '')", &[], None, 64)
                .await
                .ok()
        } else {
            tokio::process::Command::new("date")
                .arg("+%z")
                .output()
                .await
                .ok()
                .map(|output| output.stdout)
        };
        if let Some(minutes) =
            text.and_then(|bytes| parse_utc_offset(&String::from_utf8_lossy(&bytes)))
        {
            state.features.set_tz_offset_minutes(minutes);
        }
        tokio::time::sleep(std::time::Duration::from_secs(600)).await;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn quiet_windows_wrap_past_midnight() {
        let night = QuietHours { start: 22, end: 7 };
        assert!(in_quiet_window(23, night));
        assert!(in_quiet_window(3, night));
        assert!(!in_quiet_window(7, night));
        assert!(!in_quiet_window(12, night));
        let day = QuietHours { start: 9, end: 17 };
        assert!(in_quiet_window(9, day));
        assert!(!in_quiet_window(17, day));
        assert!(!in_quiet_window(5, QuietHours { start: 5, end: 5 }));
    }

    #[test]
    fn utc_offsets_parse() {
        assert_eq!(parse_utc_offset("+0300\n"), Some(180));
        assert_eq!(parse_utc_offset("-0430"), Some(-270));
        assert_eq!(parse_utc_offset("0300"), None);
        assert_eq!(parse_utc_offset("+3"), None);
    }

    #[test]
    fn quiet_hours_persist() {
        let dir = temp_path();
        let store = FeatureStore::load(dir.join("features.json"));
        assert!(store.quiet_hours().is_none());
        store
            .set_quiet_hours(Some(QuietHours { start: 23, end: 6 }))
            .unwrap();
        let reloaded = FeatureStore::load(dir.join("features.json"));
        assert_eq!(
            reloaded.quiet_hours(),
            Some(QuietHours { start: 23, end: 6 })
        );
        assert!(store
            .set_quiet_hours(Some(QuietHours { start: 24, end: 1 }))
            .is_err());
        let _ = std::fs::remove_dir_all(dir);
    }

    fn temp_path() -> PathBuf {
        let unique = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        std::env::temp_dir().join(format!("orbit-features-{}-{unique}", std::process::id()))
    }

    #[test]
    fn everything_is_on_by_default_and_changes_persist() {
        let dir = temp_path();
        let path = dir.join("features.json");
        let store = FeatureStore::load(path.clone());
        assert!(NAMES
            .iter()
            .all(|name| store.enabled(name) == !OFF_BY_DEFAULT.contains(name)));
        store.set("screenForPhone", false).unwrap();
        assert!(!store.enabled("screenForPhone"));
        let reloaded = FeatureStore::load(path);
        assert!(!reloaded.enabled("screenForPhone"));
        assert!(reloaded.enabled("clipboardFromPhone"));
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn unknown_names_are_rejected() {
        let store = FeatureStore::load(temp_path().join("features.json"));
        assert!(store.set("rootAccess", true).is_err());
        assert!(!store.enabled("rootAccess"));
    }
}
