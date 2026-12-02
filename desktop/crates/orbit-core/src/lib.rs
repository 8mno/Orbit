//! Orbit Link protocol, version 1: packet type and newline-delimited JSON framing.

mod packet;
mod reader;

pub use packet::{Error, Packet, PROTOCOL_VERSION};
pub use reader::{PacketReader, MAX_PACKET_SIZE};
