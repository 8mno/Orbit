//! Automatic clipboard sync from this computer to connected phones.
//!
//! The desktop has no cheap "clipboard changed" event, so [`run`] checks it every couple of
//! seconds, and only while a phone is connected and the switch is on. [`SyncTracker`] holds the
//! decisions so they can be tested without a clipboard: nothing is sent when a phone first
//! connects, only changes are sent, and text that arrived from the phone is never sent back.

use std::sync::Arc;
use std::time::Duration;

use orbit_core::Packet;
use serde_json::json;

use crate::clipboard::{read_text, MAX_CLIPBOARD_BYTES};
use crate::state::State;

/// Name of the switch in `features.json`.
pub const FEATURE: &str = "clipboardAutoSync";

/// Remembers the last clipboard text seen so unchanged or echoed text is not sent again.
#[derive(Default)]
pub struct SyncTracker {
    last: Option<String>,
    armed: bool,
}

impl SyncTracker {
    /// Call after putting text the phone sent on the clipboard, so it is not sent back.
    pub fn remember(&mut self, text: &str) {
        self.last = Some(text.to_string());
    }

    /// Decides what to send. `connected` is whether a phone is connected and the switch is on;
    /// `current` is the clipboard text, if it could be read. Returns the text to send, if any.
    pub fn next(&mut self, connected: bool, current: Option<&str>) -> Option<String> {
        if !connected {
            self.armed = false;
            return None;
        }
        let text = current.filter(|t| !t.trim().is_empty() && t.len() <= MAX_CLIPBOARD_BYTES)?;
        if !self.armed {
            // Whatever is on the clipboard when the phone connects stays where it is.
            self.armed = true;
            self.last = Some(text.to_string());
            return None;
        }
        if self.last.as_deref() == Some(text) {
            return None;
        }
        self.last = Some(text.to_string());
        Some(text.to_string())
    }
}

/// Polling interval; the Windows path starts a PowerShell for every check, so it is slower.
fn interval() -> Duration {
    Duration::from_secs(if cfg!(windows) { 4 } else { 2 })
}

pub async fn run(state: Arc<State>) {
    let mut tick = tokio::time::interval(interval());
    tick.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Delay);
    loop {
        tick.tick().await;
        let connected = if state.features.enabled(FEATURE) {
            state.status().connected
        } else {
            Vec::new()
        };
        let active = !connected.is_empty();
        let current = if active { read_text().await.ok() } else { None };
        let to_send = state.clipboard_sync().next(active, current.as_deref());
        let Some(text) = to_send else { continue };
        let mut delivered = false;
        for device in &connected {
            let packet = Packet::new("orbit.clipboard.update", json!({ "text": text }));
            if state.send_to_device(device, packet).await.is_ok() {
                delivered = true;
            }
        }
        if delivered {
            state.record_clipboard("sent", &text);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn nothing_is_sent_when_the_phone_first_connects() {
        let mut tracker = SyncTracker::default();
        assert_eq!(tracker.next(true, Some("already there")), None);
        assert_eq!(tracker.next(true, Some("already there")), None);
    }

    #[test]
    fn a_change_is_sent_once() {
        let mut tracker = SyncTracker::default();
        tracker.next(true, Some("old"));
        assert_eq!(tracker.next(true, Some("new")), Some("new".to_string()));
        assert_eq!(tracker.next(true, Some("new")), None);
    }

    #[test]
    fn text_from_the_phone_is_not_sent_back() {
        let mut tracker = SyncTracker::default();
        tracker.next(true, Some("old"));
        tracker.remember("from phone");
        assert_eq!(tracker.next(true, Some("from phone")), None);
        assert_eq!(tracker.next(true, Some("again")), Some("again".to_string()));
    }

    #[test]
    fn disconnecting_stops_sending_and_rearms_on_reconnect() {
        let mut tracker = SyncTracker::default();
        tracker.next(true, Some("a"));
        assert_eq!(tracker.next(false, Some("b")), None);
        assert_eq!(tracker.next(true, Some("b")), None);
        assert_eq!(tracker.next(true, Some("c")), Some("c".to_string()));
    }

    #[test]
    fn empty_unreadable_and_oversized_text_is_ignored() {
        let mut tracker = SyncTracker::default();
        tracker.next(true, Some("a"));
        assert_eq!(tracker.next(true, None), None);
        assert_eq!(tracker.next(true, Some("   ")), None);
        let big = "x".repeat(MAX_CLIPBOARD_BYTES + 1);
        assert_eq!(tracker.next(true, Some(&big)), None);
        assert_eq!(tracker.next(true, Some("b")), Some("b".to_string()));
    }
}
