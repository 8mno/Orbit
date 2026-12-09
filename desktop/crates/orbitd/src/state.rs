use std::collections::{HashMap, VecDeque};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;
use std::time::{Duration, Instant};

use orbit_core::{
    ActivityItem, ClipboardItem, DeviceStatus, InviteStatus, NotificationItem, Packet,
    PairedDevice, PendingPairing, StatusReply, TransferProgress, PROTOCOL_VERSION,
};
use orbit_net::pairing::verification_code;
use orbit_net::{Identity, TrustStore};
use tokio::sync::{mpsc, oneshot};

struct Pending {
    info: PendingPairing,
    decision: Option<oneshot::Sender<bool>>,
}

/// Device that owns an outgoing transfer, and where the answer to its offer is delivered.
type PendingApproval = (String, oneshot::Sender<Option<u64>>);

/// How long an invitation to pair stays open.
pub const INVITE_SECONDS: u64 = 120;

/// Another pairing request is already waiting for the user.
#[derive(Debug)]
pub struct Busy;

/// Daemon state shared by all connections and the control socket.
pub struct State {
    pub identity: Identity,
    pub device_name: String,
    pub port: u16,
    trust: Mutex<TrustStore>,
    pending: Mutex<Option<Pending>>,
    invite: Mutex<Option<(String, Instant)>>,
    connections: Mutex<HashMap<String, mpsc::Sender<Packet>>>,
    outgoing_transfers: Mutex<HashMap<String, PendingApproval>>,
    outgoing_results: Mutex<HashMap<String, (String, oneshot::Sender<bool>)>>,
    device_status: Mutex<HashMap<String, DeviceStatus>>,
    remote_control_enabled: AtomicBool,
    activity: Mutex<VecDeque<ActivityItem>>,
    progress: Mutex<HashMap<String, Progress>>,
    pub mirror: crate::mirror::MirrorHub,
    pub screen: crate::screen::ScreenShare,
    pub features: crate::features::FeatureStore,
    pub phone: crate::phone::PhoneHub,
    clipboard_history: Mutex<VecDeque<ClipboardItem>>,
    notifications: Mutex<VecDeque<NotificationItem>>,
}

struct Progress {
    info: TransferProgress,
    started: std::time::Instant,
    base: u64,
}

impl State {
    pub fn new(identity: Identity, device_name: String, port: u16, trust: TrustStore) -> Self {
        State {
            identity,
            device_name,
            port,
            trust: Mutex::new(trust),
            pending: Mutex::new(None),
            invite: Mutex::new(None),
            connections: Mutex::new(HashMap::new()),
            outgoing_transfers: Mutex::new(HashMap::new()),
            outgoing_results: Mutex::new(HashMap::new()),
            device_status: Mutex::new(HashMap::new()),
            activity: Mutex::new(VecDeque::new()),
            remote_control_enabled: AtomicBool::new(false),
            progress: Mutex::new(HashMap::new()),
            mirror: crate::mirror::MirrorHub::default(),
            screen: crate::screen::ScreenShare::default(),
            phone: crate::phone::PhoneHub::default(),
            features: crate::features::FeatureStore::load(
                orbit_core::paths::config_dir().join("features.json"),
            ),
            clipboard_history: Mutex::new(VecDeque::new()),
            notifications: Mutex::new(VecDeque::new()),
        }
    }

    pub fn is_trusted_device(&self, device_id: &str) -> bool {
        self.trust
            .lock()
            .unwrap()
            .devices()
            .iter()
            .any(|device| device.device_id == device_id)
    }

    pub fn is_trusted(&self, fingerprint: &str) -> bool {
        self.trust.lock().unwrap().is_trusted(fingerprint)
    }

    /// Registers a pairing request from the peer with the given certificate fingerprint.
    /// Returns the verification code and a receiver for the user's decision on this device.
    pub fn begin_pairing(
        &self,
        fingerprint: &str,
        device_name: &str,
    ) -> Result<(String, oneshot::Receiver<bool>), Busy> {
        let mut pending = self.pending.lock().unwrap();
        if pending.is_some() {
            return Err(Busy);
        }
        let code = verification_code(&self.identity.fingerprint(), fingerprint);
        let (tx, rx) = oneshot::channel();
        *pending = Some(Pending {
            info: PendingPairing {
                device_id: fingerprint[..32].to_string(),
                device_name: device_name.to_string(),
                code: code.clone(),
            },
            decision: Some(tx),
        });
        Ok((code, rx))
    }

    /// Opens an invitation that a phone can use to pair without waiting for approval on this PC.
    /// It ends after [`INVITE_SECONDS`] or when it is used.
    #[allow(deprecated)] // the same provider the TLS code uses; only its random source is needed
    pub fn start_invite(&self) -> Result<String, String> {
        let mut bytes = [0u8; 8];
        rustls::crypto::ring::default_provider()
            .secure_random
            .fill(&mut bytes)
            .map_err(|_| "could not create a pairing token".to_string())?;
        let token: String = bytes.iter().map(|b| format!("{b:02x}")).collect();
        *self.invite.lock().unwrap() = Some((
            token.clone(),
            Instant::now() + Duration::from_secs(INVITE_SECONDS),
        ));
        Ok(token)
    }

    pub fn end_invite(&self) {
        *self.invite.lock().unwrap() = None;
    }

    /// Whether an invitation is open (an expired one is closed on the way).
    pub fn invite_active(&self) -> bool {
        self.invite_status().is_some()
    }

    pub fn invite_status(&self) -> Option<InviteStatus> {
        let mut invite = self.invite.lock().unwrap();
        match invite.as_ref() {
            Some((token, expires)) => {
                let now = Instant::now();
                if *expires <= now {
                    *invite = None;
                    None
                } else {
                    Some(InviteStatus {
                        token: token.clone(),
                        seconds_left: (*expires - now).as_secs(),
                    })
                }
            }
            None => None,
        }
    }

    /// Uses up the invitation if `token` matches it; an invitation works once.
    pub fn use_invite(&self, token: &str) -> bool {
        let Some(open) = self.invite_status() else {
            return false;
        };
        let matches = open.token.len() == token.len()
            && open
                .token
                .bytes()
                .zip(token.bytes())
                .fold(0u8, |acc, (a, b)| acc | (a ^ b))
                == 0;
        if matches {
            self.end_invite();
        }
        matches
    }

    pub fn end_pairing(&self) {
        *self.pending.lock().unwrap() = None;
    }

    pub fn pending_info(&self) -> Option<PendingPairing> {
        self.pending
            .lock()
            .unwrap()
            .as_ref()
            .map(|p| p.info.clone())
    }

    /// Answers the pending pairing request on behalf of the user.
    pub fn decide(&self, accept: bool) -> Result<(), String> {
        let mut pending = self.pending.lock().unwrap();
        let pending = pending.as_mut().ok_or("no pairing request is pending")?;
        let sender = pending
            .decision
            .take()
            .ok_or("the request was already answered")?;
        sender
            .send(accept)
            .map_err(|_| "the device disconnected".to_string())
    }

    pub fn add_trusted(&self, device: PairedDevice) -> orbit_net::Result<()> {
        let mut trust = self.trust.lock().unwrap();
        trust.add(device);
        trust.save()
    }

    /// Updates a paired device's display name (the phone was renamed); saves only on change.
    pub fn rename_trusted(&self, device_id: &str, name: &str) -> orbit_net::Result<()> {
        let mut trust = self.trust.lock().unwrap();
        if trust.rename(device_id, name) {
            trust.save()?;
        }
        Ok(())
    }

    /// Removes a paired device; returns whether it existed.
    pub fn unpair(&self, device_id: &str) -> orbit_net::Result<bool> {
        let mut trust = self.trust.lock().unwrap();
        let removed = trust.remove(device_id);
        if removed {
            trust.save()?;
            self.device_status.lock().unwrap().remove(device_id);
            self.phone.device_gone(device_id);
            // Stop routing packets to the device; its session ends at the next trust check.
            self.connections.lock().unwrap().remove(device_id);
        }
        Ok(removed)
    }

    pub fn set_remote_control_enabled(&self, enabled: bool) {
        self.remote_control_enabled
            .store(enabled, Ordering::Relaxed);
    }

    pub fn remote_control_enabled(&self) -> bool {
        self.remote_control_enabled.load(Ordering::Relaxed)
    }

    pub fn update_device_status(&self, status: DeviceStatus) {
        self.device_status
            .lock()
            .unwrap()
            .insert(status.device_id.clone(), status);
    }

    /// Registers the active authenticated session for a paired device.
    pub fn register_connection(&self, device_id: String, sender: mpsc::Sender<Packet>) {
        self.connections.lock().unwrap().insert(device_id, sender);
    }

    /// Removes a session only if it is still the current session for that device.
    pub fn unregister_connection(&self, device_id: &str, sender: &mpsc::Sender<Packet>) -> bool {
        let mut connections = self.connections.lock().unwrap();
        if connections
            .get(device_id)
            .is_some_and(|current| current.same_channel(sender))
        {
            connections.remove(device_id);
            true
        } else {
            false
        }
    }

    pub fn begin_outgoing_transfer(
        &self,
        device_id: String,
        transfer_id: String,
    ) -> oneshot::Receiver<Option<u64>> {
        let (sender, receiver) = oneshot::channel();
        self.outgoing_transfers
            .lock()
            .unwrap()
            .insert(transfer_id, (device_id, sender));
        receiver
    }

    /// `Some(offset)` accepts the transfer and says how many bytes the receiver already has;
    /// `None` rejects it.
    pub fn resolve_outgoing_transfer(&self, transfer_id: &str, accepted: Option<u64>) {
        if let Some((_, sender)) = self.outgoing_transfers.lock().unwrap().remove(transfer_id) {
            let _ = sender.send(accepted);
        }
    }

    pub fn begin_outgoing_result(
        &self,
        device_id: String,
        transfer_id: String,
    ) -> oneshot::Receiver<bool> {
        let (sender, receiver) = oneshot::channel();
        self.outgoing_results
            .lock()
            .unwrap()
            .insert(transfer_id, (device_id, sender));
        receiver
    }

    pub fn resolve_outgoing_result(&self, transfer_id: &str, success: bool) {
        if let Some((_, sender)) = self.outgoing_results.lock().unwrap().remove(transfer_id) {
            let _ = sender.send(success);
        }
    }

    pub fn cancel_transfers_for_device(&self, device_id: &str) {
        let mut approvals = self.outgoing_transfers.lock().unwrap();
        let approval_ids: Vec<String> = approvals
            .iter()
            .filter(|(_, (owner, _))| owner == device_id)
            .map(|(id, _)| id.clone())
            .collect();
        for id in approval_ids {
            if let Some((_, sender)) = approvals.remove(&id) {
                let _ = sender.send(None);
            }
        }
        drop(approvals);

        let mut results = self.outgoing_results.lock().unwrap();
        let result_ids: Vec<String> = results
            .iter()
            .filter(|(_, (owner, _))| owner == device_id)
            .map(|(id, _)| id.clone())
            .collect();
        for id in result_ids {
            if let Some((_, sender)) = results.remove(&id) {
                let _ = sender.send(false);
            }
        }
    }

    /// Queues a packet for the active authenticated session.
    /// Queues a packet without waiting; false when the connection is gone or its queue is full.
    pub fn try_send_to_device(&self, device_id: &str, packet: Packet) -> bool {
        let sender = self.connections.lock().unwrap().get(device_id).cloned();
        sender.is_some_and(|sender| sender.try_send(packet).is_ok())
    }

    pub async fn send_to_device(&self, device_id: &str, packet: Packet) -> Result<(), String> {
        let sender = self
            .connections
            .lock()
            .unwrap()
            .get(device_id)
            .cloned()
            .ok_or_else(|| "device is not connected".to_string())?;
        sender
            .send(packet)
            .await
            .map_err(|_| "device connection is no longer available".to_string())
    }

    pub fn status(&self) -> StatusReply {
        StatusReply {
            device_id: self.identity.device_id(),
            device_name: self.device_name.clone(),
            fingerprint: self.identity.fingerprint(),
            protocol_version: PROTOCOL_VERSION,
            port: self.port,
            paired: self.trust.lock().unwrap().devices().to_vec(),
            device_status: self
                .device_status
                .lock()
                .unwrap()
                .values()
                .cloned()
                .collect(),
            remote_control_enabled: self.remote_control_enabled(),
            pending: self.pending_info(),
            invite: self.invite_status(),
            connected: self.connections.lock().unwrap().keys().cloned().collect(),
            activity: self.activity.lock().unwrap().iter().cloned().collect(),
            clipboard_history: self
                .clipboard_history
                .lock()
                .unwrap()
                .iter()
                .cloned()
                .collect(),
            notifications: self.notifications.lock().unwrap().iter().cloned().collect(),
            mirror: self.mirror.status(),
            screen_share: self.screen.status(),
            features: self.features.all(),
            transfers: self.transfers_in_progress(),
            media: self.phone.media(),
            find_phone: self.phone.ringing(),
            quiet_hours: self.features.quiet_hours(),
        }
    }

    /// Remembers a clipboard text that was received from or sent to the phone (newest first, 20 kept).
    pub fn record_clipboard(&self, direction: &str, text: &str) {
        if text.trim().is_empty() || !self.features.enabled("keepHistory") {
            return;
        }
        let mut history = self.clipboard_history.lock().unwrap();
        if history.front().is_some_and(|item| item.text == text) {
            return;
        }
        history.push_front(ClipboardItem {
            text: text.to_string(),
            direction: direction.to_string(),
            at: now_secs(),
        });
        history.truncate(20);
    }

    pub fn clear_history(&self) {
        self.clipboard_history.lock().unwrap().clear();
        self.notifications.lock().unwrap().clear();
    }

    /// Remembers a forwarded phone notification (newest first, 30 kept).
    pub fn record_notification(&self, app: &str, title: &str, body: &str) {
        self.record_notification_from("", app, title, body, None);
    }

    /// Like [`State::record_notification`], remembering the phone and the id its reply box answers to.
    pub fn record_notification_from(
        &self,
        device_id: &str,
        app: &str,
        title: &str,
        body: &str,
        reply_id: Option<String>,
    ) {
        if !self.features.enabled("keepHistory") {
            return;
        }
        let mut list = self.notifications.lock().unwrap();
        list.push_front(NotificationItem {
            app: app.to_string(),
            title: title.to_string(),
            body: body.to_string(),
            at: now_secs(),
            device_id: device_id.to_string(),
            reply_id,
        });
        list.truncate(30);
    }

    /// Starts tracking a running transfer; `done` is the part that already exists (resume).
    pub fn progress_start(
        &self,
        id: &str,
        device_id: &str,
        name: &str,
        direction: &str,
        done: u64,
        total: u64,
    ) {
        self.progress.lock().unwrap().insert(
            id.to_string(),
            Progress {
                info: TransferProgress {
                    id: id.to_string(),
                    device_id: device_id.to_string(),
                    name: name.to_string(),
                    direction: direction.to_string(),
                    done,
                    total,
                    bytes_per_second: 0,
                },
                started: std::time::Instant::now(),
                base: done,
            },
        );
    }

    pub fn progress_update(&self, id: &str, done: u64) {
        if let Some(entry) = self.progress.lock().unwrap().get_mut(id) {
            entry.info.done = done;
            let elapsed = entry.started.elapsed().as_secs_f64();
            if elapsed > 0.2 {
                entry.info.bytes_per_second =
                    (done.saturating_sub(entry.base) as f64 / elapsed) as u64;
            }
        }
    }

    pub fn progress_end(&self, id: &str) {
        self.progress.lock().unwrap().remove(id);
    }

    fn transfers_in_progress(&self) -> Vec<TransferProgress> {
        let mut list: Vec<TransferProgress> = self
            .progress
            .lock()
            .unwrap()
            .values()
            .map(|entry| entry.info.clone())
            .collect();
        list.sort_by(|a, b| a.id.cmp(&b.id));
        list
    }

    /// Adds a line to the recent-activity feed (newest first, at most 30 kept).
    pub fn log_activity(&self, kind: &str, text: String) {
        let at = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_secs())
            .unwrap_or(0);
        let mut feed = self.activity.lock().unwrap();
        feed.push_front(ActivityItem {
            kind: kind.to_string(),
            text,
            at,
        });
        feed.truncate(30);
    }
}

fn now_secs() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

#[cfg(test)]
mod invite_tests {
    use super::*;

    fn state(name: &str) -> State {
        let dir = std::env::temp_dir().join(format!("orbit-invite-{}-{name}", std::process::id()));
        let identity = Identity::load_or_create(&dir).unwrap();
        let trust = TrustStore::load(dir.join("trusted.json")).unwrap();
        State::new(identity, "pc".into(), 17160, trust)
    }

    #[test]
    fn an_invitation_works_once() {
        let state = state("once");
        assert!(!state.use_invite("anything"));
        let token = state.start_invite().unwrap();
        assert_eq!(token.len(), 16);
        assert!(state.invite_active());
        assert!(!state.use_invite("0000000000000000"));
        assert!(state.use_invite(&token));
        assert!(!state.invite_active());
        assert!(!state.use_invite(&token));
    }

    #[test]
    fn an_expired_invitation_is_closed() {
        let state = state("expired");
        *state.invite.lock().unwrap() = Some(("ab".repeat(8), Instant::now()));
        assert!(!state.invite_active());
        assert!(state.invite.lock().unwrap().is_none());
    }
}
