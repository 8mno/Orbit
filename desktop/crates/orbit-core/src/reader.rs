use crate::packet::{Error, Packet};

pub const MAX_PACKET_SIZE: usize = 256 * 1024;

/// Accumulates bytes from a stream and yields complete packets.
#[derive(Debug, Default)]
pub struct PacketReader {
    buf: Vec<u8>,
    /// Bytes at the start of `buf` already known to contain no newline, so that a packet that
    /// arrives in many small reads is scanned once instead of once per read.
    scanned: usize,
}

impl PacketReader {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn push(&mut self, data: &[u8]) {
        self.buf.extend_from_slice(data);
    }

    /// Returns the next complete packet, `Ok(None)` if more data is needed.
    /// After an error the offending line is discarded and reading can continue,
    /// except for `TooLarge`, after which the connection should be dropped.
    pub fn next_packet(&mut self) -> Result<Option<Packet>, Error> {
        loop {
            let found = self.buf[self.scanned..]
                .iter()
                .position(|&b| b == b'\n')
                .map(|offset| offset + self.scanned);
            let Some(pos) = found else {
                self.scanned = self.buf.len();
                if self.buf.len() > MAX_PACKET_SIZE {
                    return Err(Error::TooLarge);
                }
                return Ok(None);
            };
            if pos > MAX_PACKET_SIZE {
                return Err(Error::TooLarge);
            }
            let line: Vec<u8> = self.buf.drain(..=pos).collect();
            self.scanned = 0;
            let line = &line[..pos];
            if line.iter().all(u8::is_ascii_whitespace) {
                continue;
            }
            return Ok(Some(serde_json::from_slice(line)?));
        }
    }
}
