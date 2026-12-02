use std::fs;
use std::time::{SystemTime, UNIX_EPOCH};

use orbit_core::DeviceStatus;

use crate::state::State;

pub fn desktop_status(state: &State) -> DeviceStatus {
    let (battery_percent, charging) = read_battery();
    DeviceStatus {
        device_id: state.identity.device_id(),
        device_name: state.device_name.clone(),
        platform: std::env::consts::OS.to_string(),
        os_version: read_os_name(),
        battery_percent,
        charging,
        storage_total_bytes: None,
        storage_free_bytes: None,
        updated_at: SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_millis() as u64,
    }
}

fn read_os_name() -> String {
    fs::read_to_string("/etc/os-release")
        .ok()
        .and_then(|contents| {
            contents.lines().find_map(|line| {
                line.strip_prefix("PRETTY_NAME=")
                    .map(|value| value.trim_matches('"').to_string())
            })
        })
        .unwrap_or_else(|| format!("{} {}", std::env::consts::OS, std::env::consts::ARCH))
}

fn read_battery() -> (Option<u8>, Option<bool>) {
    let entries = match fs::read_dir("/sys/class/power_supply") {
        Ok(entries) => entries,
        Err(_) => return (None, None),
    };
    for entry in entries.flatten() {
        let path = entry.path();
        let kind = fs::read_to_string(path.join("type")).unwrap_or_default();
        if kind.trim() != "Battery" {
            continue;
        }
        let capacity = fs::read_to_string(path.join("capacity"))
            .ok()
            .and_then(|value| value.trim().parse::<u8>().ok())
            .filter(|value| *value <= 100);
        let charging = fs::read_to_string(path.join("status"))
            .ok()
            .map(|value| matches!(value.trim(), "Charging" | "Full"));
        return (capacity, charging);
    }
    (None, None)
}
