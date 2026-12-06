//! Device photos: this computer's own picture is sent to paired phones, and a phone's picture is
//! stored here for the window to show. Files are already-scaled JPEG or PNG images.

use std::fs;
use std::path::PathBuf;

use base64::engine::general_purpose::STANDARD;
use base64::Engine;
use orbit_core::{paths, Packet};
use serde_json::{json, Value};

/// Raw size limit; the base64 form must stay below the packet size limit.
pub const MAX_PHOTO_BYTES: usize = 150 * 1024;

pub fn photos_dir() -> PathBuf {
    paths::config_dir().join("photos")
}

fn looks_like_image(bytes: &[u8]) -> bool {
    bytes.starts_with(&[0xFF, 0xD8, 0xFF]) || bytes.starts_with(&[0x89, b'P', b'N', b'G'])
}

/// Packet carrying this computer's own photo, if one was chosen in the window.
pub fn own_packet() -> Option<Packet> {
    let bytes = fs::read(photos_dir().join("self.img")).ok()?;
    if bytes.is_empty() || bytes.len() > MAX_PHOTO_BYTES || !looks_like_image(&bytes) {
        return None;
    }
    Some(Packet::new(
        "orbit.device.photo",
        json!({ "data": STANDARD.encode(bytes) }),
    ))
}

/// Tells paired phones that this computer's picture was removed.
pub fn removal_packet() -> Packet {
    Packet::new("orbit.device.photo", json!({ "removed": true }))
}

/// Stores the photo a paired device sent. `device_id` must be a 32-character hex id.
pub fn save_peer(device_id: &str, body: &Value) -> Result<(), String> {
    if device_id.len() != 32 || !device_id.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err("invalid device id".into());
    }
    if body["removed"] == true {
        match fs::remove_file(photos_dir().join(format!("{device_id}.img"))) {
            Ok(()) => return Ok(()),
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Ok(()),
            Err(error) => return Err(error.to_string()),
        }
    }
    let encoded = body["data"].as_str().ok_or("missing photo data")?;
    let bytes = STANDARD
        .decode(encoded)
        .map_err(|_| "invalid photo encoding")?;
    if bytes.is_empty() || bytes.len() > MAX_PHOTO_BYTES || !looks_like_image(&bytes) {
        return Err("unsupported photo".into());
    }
    let directory = photos_dir();
    fs::create_dir_all(&directory).map_err(|e| e.to_string())?;
    let temporary = directory.join(format!(".{device_id}.tmp"));
    fs::write(&temporary, &bytes).map_err(|e| e.to_string())?;
    fs::rename(&temporary, directory.join(format!("{device_id}.img"))).map_err(|e| e.to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_images_with_a_valid_device_id_are_saved() {
        let jpeg = STANDARD.encode([0xFF, 0xD8, 0xFF, 0xE0, 1, 2, 3]);
        let text = STANDARD.encode(b"not an image");
        assert!(save_peer("../etc", &json!({ "data": jpeg })).is_err());
        assert!(save_peer(&"a".repeat(32), &json!({ "data": text })).is_err());
        assert!(save_peer(&"a".repeat(32), &json!({})).is_err());
    }
}
