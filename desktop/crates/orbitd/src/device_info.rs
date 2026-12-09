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
        mac_addresses: mac_addresses(),
        updated_at: SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_millis() as u64,
    }
}

/// MAC addresses of the physical network cards (wired and Wi-Fi), at most four.
fn mac_addresses() -> Vec<String> {
    let mut found = Vec::new();
    if let Ok(entries) = fs::read_dir("/sys/class/net") {
        for entry in entries.flatten() {
            let path = entry.path();
            // Virtual interfaces (loopback, bridges, VPNs, containers) have no `device` link.
            if !path.join("device").exists() {
                continue;
            }
            if let Ok(text) = fs::read_to_string(path.join("address")) {
                let mac = text.trim().to_ascii_lowercase();
                if is_usable_mac(&mac) && !found.contains(&mac) {
                    found.push(mac);
                }
            }
        }
    }
    found.sort();
    found.truncate(4);
    found
}

fn is_usable_mac(text: &str) -> bool {
    let parts: Vec<&str> = text.split(':').collect();
    parts.len() == 6
        && parts
            .iter()
            .all(|p| p.len() == 2 && p.bytes().all(|b| b.is_ascii_hexdigit()))
        && text != "00:00:00:00:00:00"
        && text != "ff:ff:ff:ff:ff:ff"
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

#[cfg(test)]
mod tests {
    use super::is_usable_mac;

    #[test]
    fn only_real_mac_addresses_are_shared() {
        assert!(is_usable_mac("a4:bb:6d:12:34:56"));
        assert!(!is_usable_mac("00:00:00:00:00:00"));
        assert!(!is_usable_mac("ff:ff:ff:ff:ff:ff"));
        assert!(!is_usable_mac("a4:bb:6d:12:34"));
        assert!(!is_usable_mac("zz:bb:6d:12:34:56"));
    }
}
