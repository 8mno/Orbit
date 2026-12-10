//! Orbit Link protocol, version 1: packet type, newline-delimited JSON framing,
//! and the small types shared by the daemon and its control client.

pub mod control;
pub mod ipc;
pub mod paths;

mod packet;
mod reader;

pub use control::{
    ActivityItem, ClipboardItem, DeviceStatus, InviteStatus, MirrorStatus, NotificationItem,
    PairedDevice, PendingPairing, PhoneMediaStatus, QuietHours, ScreenShareStatus, StatusReply,
    TransferProgress,
};
pub use packet::{
    has_payload, max_payload, Error, Packet, CLIPBOARD_IMAGE, CLIPBOARD_TEXT, DATA_PACKET,
    MAX_CLIPBOARD_PAYLOAD, MAX_PAYLOAD_SIZE, MIRROR_FRAME, PROTOCOL_VERSION, SCREEN_FRAME,
};
pub use reader::{PacketReader, MAX_PACKET_SIZE};
