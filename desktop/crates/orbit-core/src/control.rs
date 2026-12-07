use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PairedDevice {
    pub device_id: String,
    pub name: String,
    pub fingerprint: String,
}

/// A pairing request waiting for the user's decision on this device.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PendingPairing {
    pub device_id: String,
    pub device_name: String,
    pub code: String,
}

/// Latest privacy-conscious status report from an authenticated paired device.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DeviceStatus {
    pub device_id: String,
    pub device_name: String,
    pub platform: String,
    pub os_version: String,
    pub battery_percent: Option<u8>,
    pub charging: Option<bool>,
    pub storage_total_bytes: Option<u64>,
    pub storage_free_bytes: Option<u64>,
    pub updated_at: u64,
}

/// One line of the recent-activity feed shown in the window.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ActivityItem {
    /// `connection`, `sent`, `received` or `failure`.
    pub kind: String,
    pub text: String,
    /// Seconds since the Unix epoch.
    pub at: u64,
}

/// One entry of the clipboard history.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ClipboardItem {
    pub text: String,
    /// `received` from the phone or `sent` to it.
    pub direction: String,
    pub at: u64,
}

/// A phone notification that was forwarded to this desktop.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct NotificationItem {
    pub app: String,
    pub title: String,
    pub body: String,
    pub at: u64,
}

/// The PC screen being shown on the phone.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ScreenShareStatus {
    pub device_id: String,
    pub width: u32,
    pub height: u32,
    pub fps: u32,
}

/// State of the phone-screen mirroring session, if one was requested.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MirrorStatus {
    pub device_id: String,
    /// `requested`, `started`, `denied`, `stopped` or `error`.
    pub state: String,
    /// Size of the video, in pixels.
    pub width: u32,
    pub height: u32,
    /// Size of the phone's real screen, used to map clicks to touches.
    pub screen_width: u32,
    pub screen_height: u32,
    pub fps: u32,
    pub kbps: u32,
    #[serde(default)]
    pub message: String,
}

/// A file transfer that is currently running, in either direction.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TransferProgress {
    pub id: String,
    pub device_id: String,
    pub name: String,
    /// `sending` or `receiving`.
    pub direction: String,
    pub done: u64,
    pub total: u64,
    /// Average speed since the transfer (or its resumed part) started.
    #[serde(default)]
    pub bytes_per_second: u64,
}

/// Reply of the daemon's control socket to the `status` command.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct StatusReply {
    pub device_id: String,
    pub device_name: String,
    pub fingerprint: String,
    pub protocol_version: u32,
    pub port: u16,
    pub paired: Vec<PairedDevice>,
    #[serde(default)]
    pub device_status: Vec<DeviceStatus>,
    #[serde(default)]
    pub remote_control_enabled: bool,
    #[serde(default)]
    pub pending: Option<PendingPairing>,
    /// Device ids of paired devices that currently have an authenticated session.
    #[serde(default)]
    pub connected: Vec<String>,
    /// Newest first.
    #[serde(default)]
    pub activity: Vec<ActivityItem>,
    /// Newest first, at most 20.
    #[serde(default)]
    pub clipboard_history: Vec<ClipboardItem>,
    /// Newest first, at most 30.
    #[serde(default)]
    pub notifications: Vec<NotificationItem>,
    #[serde(default)]
    pub mirror: Option<MirrorStatus>,
    /// Set while the phone is looking at this computer's screen.
    #[serde(default)]
    pub screen_share: Option<ScreenShareStatus>,
    /// Feature switches (name to on/off).
    #[serde(default)]
    pub features: std::collections::BTreeMap<String, bool>,
    /// File transfers in progress right now.
    #[serde(default)]
    pub transfers: Vec<TransferProgress>,
}
