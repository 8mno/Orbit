//! What the daemon knows about the phone beyond files and clipboard: playback and "Find my phone".

use std::sync::Mutex;

use orbit_core::PhoneMediaStatus;
use serde_json::Value;

const MAX_TEXT_CHARS: usize = 200;

#[derive(Default)]
pub struct PhoneHub {
    media: Mutex<Option<PhoneMediaStatus>>,
    ringing: Mutex<Option<String>>,
}

fn clip(value: &Value) -> String {
    value
        .as_str()
        .unwrap_or("")
        .chars()
        .filter(|c| !c.is_control())
        .take(MAX_TEXT_CHARS)
        .collect()
}

impl PhoneHub {
    /// Stores a `orbit.media.state` packet; an empty title with nothing playing clears the card.
    pub fn set_media(&self, device_id: &str, body: &Value) {
        let title = clip(&body["title"]);
        let artist = clip(&body["artist"]);
        let playing = body["playing"].as_bool().unwrap_or(false);
        let mut media = self.media.lock().unwrap();
        *media = if title.is_empty() && artist.is_empty() {
            None
        } else {
            Some(PhoneMediaStatus {
                device_id: device_id.to_string(),
                title,
                artist,
                app: clip(&body["app"]),
                playing,
            })
        };
    }

    pub fn media(&self) -> Option<PhoneMediaStatus> {
        self.media.lock().unwrap().clone()
    }

    pub fn set_ringing(&self, device_id: &str, ringing: bool) {
        let mut slot = self.ringing.lock().unwrap();
        if ringing {
            *slot = Some(device_id.to_string());
        } else if slot.as_deref() == Some(device_id) {
            *slot = None;
        }
    }

    pub fn ringing(&self) -> Option<String> {
        self.ringing.lock().unwrap().clone()
    }

    pub fn device_gone(&self, device_id: &str) {
        self.set_ringing(device_id, false);
        let mut media = self.media.lock().unwrap();
        if media.as_ref().is_some_and(|m| m.device_id == device_id) {
            *media = None;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn media_is_limited_and_clears_when_empty() {
        let hub = PhoneHub::default();
        hub.set_media(
            "p",
            &json!({ "title": "x".repeat(500), "artist": "A\nB", "app": "Music", "playing": true }),
        );
        let media = hub.media().unwrap();
        assert_eq!(media.title.chars().count(), MAX_TEXT_CHARS);
        assert_eq!(media.artist, "AB");
        assert!(media.playing);
        hub.set_media("p", &json!({ "title": "", "artist": "" }));
        assert!(hub.media().is_none());
    }

    #[test]
    fn ringing_follows_the_device_and_clears_on_disconnect() {
        let hub = PhoneHub::default();
        hub.set_ringing("p", true);
        assert_eq!(hub.ringing().as_deref(), Some("p"));
        hub.set_ringing("other", false);
        assert!(hub.ringing().is_some());
        hub.device_gone("p");
        assert!(hub.ringing().is_none());
    }
}
