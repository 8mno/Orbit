//! Relays the phone's H.264 screen stream from the TLS link to the window.
//!
//! The phone sends `orbit.mirror.frame` packets. The daemon forwards their raw bytes (Annex B) to
//! the single viewer connected to `orbit-mirror.sock`. A slow viewer never stalls the phone link:
//! frames are dropped instead, and everything after a dropped frame is skipped until the next
//! key frame so the picture never shows corrupted references.

use std::sync::{Arc, Mutex};
use std::time::Instant;

use orbit_core::{MirrorStatus, Packet};
use serde_json::{json, Value};
use tokio::io::AsyncWriteExt;
use tokio::sync::mpsc;

use crate::state::State;

const VIEWER_QUEUE: usize = 24;

#[derive(Debug, PartialEq, Eq)]
pub enum FrameAction {
    None,
    /// The viewer fell behind; ask the phone for a fresh key frame.
    RequestKeyframe,
}

struct Inner {
    status: Option<MirrorStatus>,
    config: Vec<u8>,
    viewer: Option<(u64, mpsc::Sender<Vec<u8>>)>,
    next_viewer: u64,
    waiting_key: bool,
    window_start: Instant,
    frames: u32,
    bytes: u64,
}

pub struct MirrorHub {
    inner: Mutex<Inner>,
}

impl Default for MirrorHub {
    fn default() -> Self {
        MirrorHub {
            inner: Mutex::new(Inner {
                status: None,
                config: Vec::new(),
                viewer: None,
                next_viewer: 1,
                waiting_key: true,
                window_start: Instant::now(),
                frames: 0,
                bytes: 0,
            }),
        }
    }
}

fn number(body: &Value, key: &str) -> u32 {
    body[key].as_u64().unwrap_or(0).min(100_000) as u32
}

impl MirrorHub {
    /// A mirroring session was requested for this phone.
    pub fn begin(&self, device_id: &str) {
        let mut inner = self.inner.lock().unwrap();
        inner.config.clear();
        inner.waiting_key = true;
        inner.frames = 0;
        inner.bytes = 0;
        inner.window_start = Instant::now();
        inner.status = Some(MirrorStatus {
            device_id: device_id.to_string(),
            state: "requested".to_string(),
            width: 0,
            height: 0,
            screen_width: 0,
            screen_height: 0,
            fps: 0,
            kbps: 0,
            message: String::new(),
        });
    }

    /// The phone reported a state change (consent given or denied, size changed, stopped).
    pub fn set_state(&self, device_id: &str, body: &Value) {
        let mut inner = self.inner.lock().unwrap();
        let state = body["state"].as_str().unwrap_or("error").to_string();
        let message: String = body["message"]
            .as_str()
            .unwrap_or("")
            .chars()
            .take(200)
            .collect();
        if state == "started" {
            // A new capture size means a new stream: wait for its first key frame.
            inner.config.clear();
            inner.waiting_key = true;
        }
        let (fps, kbps) = inner
            .status
            .as_ref()
            .map(|status| (status.fps, status.kbps))
            .unwrap_or((0, 0));
        inner.status = Some(MirrorStatus {
            device_id: device_id.to_string(),
            state,
            width: number(body, "width"),
            height: number(body, "height"),
            screen_width: number(body, "screenWidth"),
            screen_height: number(body, "screenHeight"),
            fps,
            kbps,
            message,
        });
    }

    /// Handles one frame from the phone and forwards it to the viewer.
    pub fn frame(&self, device_id: &str, body: &Value, payload: &[u8]) -> FrameAction {
        let mut inner = self.inner.lock().unwrap();
        if inner
            .status
            .as_ref()
            .map(|status| status.device_id != device_id || status.state != "started")
            .unwrap_or(true)
        {
            return FrameAction::None;
        }
        if body["config"].as_bool().unwrap_or(false) {
            inner.config = payload.to_vec();
            if let Some((_, viewer)) = &inner.viewer {
                let _ = viewer.try_send(payload.to_vec());
            }
            return FrameAction::None;
        }
        inner.frames += 1;
        inner.bytes += payload.len() as u64;
        let elapsed = inner.window_start.elapsed().as_secs_f64();
        if elapsed >= 1.0 {
            let fps = (inner.frames as f64 / elapsed).round() as u32;
            let kbps = (inner.bytes as f64 * 8.0 / 1000.0 / elapsed).round() as u32;
            if let Some(status) = inner.status.as_mut() {
                status.fps = fps;
                status.kbps = kbps;
            }
            inner.frames = 0;
            inner.bytes = 0;
            inner.window_start = Instant::now();
        }
        let key = body["key"].as_bool().unwrap_or(false);
        let Some((_, viewer)) = inner.viewer.clone() else {
            return FrameAction::None;
        };
        if inner.waiting_key && !key {
            return FrameAction::None;
        }
        match viewer.try_send(payload.to_vec()) {
            Ok(()) => {
                if key {
                    inner.waiting_key = false;
                }
                FrameAction::None
            }
            Err(_) => {
                let first_drop = !inner.waiting_key;
                inner.waiting_key = true;
                if first_drop {
                    FrameAction::RequestKeyframe
                } else {
                    FrameAction::None
                }
            }
        }
    }

    pub fn status(&self) -> Option<MirrorStatus> {
        self.inner.lock().unwrap().status.clone()
    }

    pub fn device(&self) -> Option<String> {
        self.status().map(|status| status.device_id)
    }

    /// The session is over (stopped by the user or the phone went away).
    pub fn end(&self) {
        let mut inner = self.inner.lock().unwrap();
        inner.status = None;
        inner.config.clear();
        inner.viewer = None;
    }

    pub fn device_gone(&self, device_id: &str) {
        if self.device().as_deref() == Some(device_id) {
            self.end();
        }
    }

    fn attach(&self) -> (u64, mpsc::Receiver<Vec<u8>>) {
        let (sender, receiver) = mpsc::channel(VIEWER_QUEUE);
        let mut inner = self.inner.lock().unwrap();
        let id = inner.next_viewer;
        inner.next_viewer += 1;
        if !inner.config.is_empty() {
            let _ = sender.try_send(inner.config.clone());
        }
        inner.waiting_key = true;
        inner.viewer = Some((id, sender));
        (id, receiver)
    }

    fn detach(&self, id: u64) {
        let mut inner = self.inner.lock().unwrap();
        if inner.viewer.as_ref().map(|(current, _)| *current) == Some(id) {
            inner.viewer = None;
        }
    }
}

/// Serves the window on the mirror socket until it disconnects or the session ends.
pub async fn serve_viewer<S>(state: Arc<State>, mut stream: S)
where
    S: tokio::io::AsyncWrite + Unpin,
{
    let (id, mut receiver) = state.mirror.attach();
    if let Some(device_id) = state.mirror.device() {
        let _ = state
            .send_to_device(&device_id, Packet::new("orbit.mirror.keyframe", json!({})))
            .await;
    }
    while let Some(chunk) = receiver.recv().await {
        if stream.write_all(&chunk).await.is_err() {
            break;
        }
    }
    state.mirror.detach(id);
}

#[cfg(test)]
mod tests {
    use super::*;

    fn started(hub: &MirrorHub) {
        hub.begin("phone");
        hub.set_state(
            "phone",
            &json!({ "state": "started", "width": 720, "height": 1600, "screenWidth": 1080, "screenHeight": 2400 }),
        );
    }

    #[tokio::test]
    async fn frames_reach_the_viewer_only_from_a_key_frame() {
        let hub = MirrorHub::default();
        started(&hub);
        hub.frame("phone", &json!({ "config": true }), b"cfg");
        let (_, mut viewer) = hub.attach();
        assert_eq!(viewer.recv().await.unwrap(), b"cfg");
        // A delta frame before any key frame is skipped.
        hub.frame("phone", &json!({ "key": false }), b"p1");
        hub.frame("phone", &json!({ "key": true }), b"k1");
        hub.frame("phone", &json!({ "key": false }), b"p2");
        assert_eq!(viewer.recv().await.unwrap(), b"k1");
        assert_eq!(viewer.recv().await.unwrap(), b"p2");
    }

    #[tokio::test]
    async fn a_full_queue_drops_frames_until_the_next_key_frame() {
        let hub = MirrorHub::default();
        started(&hub);
        let (_, mut viewer) = hub.attach();
        assert_eq!(
            hub.frame("phone", &json!({ "key": true }), b"k"),
            FrameAction::None
        );
        let mut requested = 0;
        for _ in 0..(VIEWER_QUEUE + 5) {
            if hub.frame("phone", &json!({ "key": false }), b"p") == FrameAction::RequestKeyframe {
                requested += 1;
            }
        }
        assert_eq!(requested, 1);
        while viewer.try_recv().is_ok() {}
        // Still waiting for a key frame, so a delta is skipped and a key frame resumes the stream.
        hub.frame("phone", &json!({ "key": false }), b"late");
        assert!(viewer.try_recv().is_err());
        hub.frame("phone", &json!({ "key": true }), b"k2");
        assert_eq!(viewer.recv().await.unwrap(), b"k2");
    }

    #[test]
    fn other_devices_and_stopped_sessions_are_ignored() {
        let hub = MirrorHub::default();
        started(&hub);
        let (_, mut viewer) = hub.attach();
        hub.frame("other", &json!({ "key": true }), b"x");
        assert!(viewer.try_recv().is_err());
        hub.end();
        assert!(hub.status().is_none());
    }

    #[test]
    fn fps_is_reported_after_a_second_of_frames() {
        let hub = MirrorHub::default();
        started(&hub);
        for _ in 0..3 {
            hub.frame("phone", &json!({ "key": true }), b"abcd");
        }
        std::thread::sleep(std::time::Duration::from_millis(1100));
        hub.frame("phone", &json!({ "key": true }), b"abcd");
        let status = hub.status().unwrap();
        assert!(status.fps >= 1);
        assert_eq!(status.width, 720);
    }
}
