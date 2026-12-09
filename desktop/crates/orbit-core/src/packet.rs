use std::fmt;
use std::time::{SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};
use serde_json::Value;

pub const PROTOCOL_VERSION: u32 = 1;

/// Packet type whose JSON line is followed by `body.size` raw bytes (file data, no base64).
pub const DATA_PACKET: &str = "orbit.file.data";
/// Packet type carrying one chunk of the phone's H.264 screen stream as raw bytes.
pub const MIRROR_FRAME: &str = "orbit.mirror.frame";

/// Packet type carrying one chunk of this computer's H.264 screen stream to the phone.
pub const SCREEN_FRAME: &str = "orbit.screen.frame";

/// Packet type carrying one clipboard picture (PNG or JPEG) as raw bytes.
pub const CLIPBOARD_IMAGE: &str = "orbit.clipboard.image";

/// Packet type carrying clipboard text too long for a JSON line, as raw UTF-8 bytes.
pub const CLIPBOARD_TEXT: &str = "orbit.clipboard.text";

/// Whether packets of this type are followed by `body.size` raw bytes.
pub fn has_payload(kind: &str) -> bool {
    kind == DATA_PACKET
        || kind == MIRROR_FRAME
        || kind == SCREEN_FRAME
        || kind == CLIPBOARD_IMAGE
        || kind == CLIPBOARD_TEXT
}

/// Largest raw payload accepted after most data packet headers.
pub const MAX_PAYLOAD_SIZE: usize = 1024 * 1024;

/// Largest clipboard picture or text that is synced.
pub const MAX_CLIPBOARD_PAYLOAD: usize = 10 * 1024 * 1024;

/// The payload limit for packets of this type.
pub fn max_payload(kind: &str) -> usize {
    if kind == CLIPBOARD_IMAGE || kind == CLIPBOARD_TEXT {
        MAX_CLIPBOARD_PAYLOAD
    } else {
        MAX_PAYLOAD_SIZE
    }
}

#[derive(Debug)]
pub enum Error {
    Json(serde_json::Error),
    TooLarge,
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Error::Json(e) => write!(f, "invalid packet: {e}"),
            Error::TooLarge => write!(f, "packet exceeds maximum size"),
        }
    }
}

impl std::error::Error for Error {
    fn source(&self) -> Option<&(dyn std::error::Error + 'static)> {
        match self {
            Error::Json(e) => Some(e),
            Error::TooLarge => None,
        }
    }
}

impl From<serde_json::Error> for Error {
    fn from(e: serde_json::Error) -> Self {
        Error::Json(e)
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Packet {
    pub id: u64,
    #[serde(rename = "type")]
    pub kind: String,
    #[serde(default)]
    pub body: Value,
    /// Raw bytes that follow the JSON line of a [`DATA_PACKET`]; never serialized as JSON.
    #[serde(skip)]
    pub payload: Vec<u8>,
}

impl Packet {
    pub fn new(kind: impl Into<String>, body: Value) -> Self {
        let id = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as u64)
            .unwrap_or(0);
        Packet {
            id,
            kind: kind.into(),
            body,
            payload: Vec::new(),
        }
    }

    /// A file data packet: a JSON header line followed by `data` as raw bytes.
    pub fn data(transfer_id: &str, offset: u64, data: Vec<u8>) -> Self {
        let mut packet = Packet::new(
            DATA_PACKET,
            serde_json::json!({
                "transferId": transfer_id,
                "offset": offset,
                "size": data.len(),
            }),
        );
        packet.payload = data;
        packet
    }

    /// Serializes the packet as one JSON line terminated by `\n`.
    pub fn encode(&self) -> Result<Vec<u8>, Error> {
        let mut out = serde_json::to_vec(self)?;
        out.push(b'\n');
        out.extend_from_slice(&self.payload);
        Ok(out)
    }
}
