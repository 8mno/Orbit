//! Orbit Link protocol, version 1: packet type, newline-delimited JSON framing,
//! and the small types shared by the daemon and its control client.

pub mod control;
pub mod paths;

mod packet;
mod reader;

pub use control::{
    ActivityItem, ClipboardItem, DeviceStatus, NotificationItem, PairedDevice, PendingPairing,
    StatusReply, TransferProgress,
};
pub use packet::{Error, Packet, DATA_PACKET, MAX_PAYLOAD_SIZE, PROTOCOL_VERSION};
pub use reader::{PacketReader, MAX_PACKET_SIZE};
