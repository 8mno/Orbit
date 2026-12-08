//! Switches that let the user turn off what they do not need. They are stored in `features.json`
//! in the config folder and checked by the daemon before it acts on something from the phone.

use std::collections::BTreeMap;
use std::path::PathBuf;
use std::sync::Mutex;

/// Every switch the daemon knows. All of them default to on.
pub const NAMES: [&str; 10] = [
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
];

pub struct FeatureStore {
    path: PathBuf,
    values: Mutex<BTreeMap<String, bool>>,
}

impl FeatureStore {
    pub fn load(path: PathBuf) -> Self {
        let saved: BTreeMap<String, bool> = std::fs::read_to_string(&path)
            .ok()
            .and_then(|text| serde_json::from_str(&text).ok())
            .unwrap_or_default();
        let values = NAMES
            .iter()
            .map(|name| (name.to_string(), saved.get(*name).copied().unwrap_or(true)))
            .collect();
        FeatureStore {
            path,
            values: Mutex::new(values),
        }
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

#[cfg(test)]
mod tests {
    use super::*;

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
        assert!(NAMES.iter().all(|name| store.enabled(name)));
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
