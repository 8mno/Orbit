use crate::packet::{has_payload, max_payload, Error, Packet};

pub const MAX_PACKET_SIZE: usize = 256 * 1024;

/// Accumulates bytes from a stream and yields complete packets.
#[derive(Debug, Default)]
pub struct PacketReader {
    buf: Vec<u8>,
    /// Bytes at the start of `buf` already known to contain no newline, so that a packet that
    /// arrives in many small reads is scanned once instead of once per read.
    scanned: usize,
    /// A data packet whose header was read and whose raw payload is still arriving.
    pending: Option<(Packet, usize)>,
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
        if let Some((_, size)) = &self.pending {
            if self.buf.len() < *size {
                return Ok(None);
            }
            let (mut packet, size) = self.pending.take().expect("pending checked above");
            packet.payload = self.buf.drain(..size).collect();
            self.scanned = 0;
            return Ok(Some(packet));
        }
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
            let packet: Packet = serde_json::from_slice(line)?;
            if has_payload(&packet.kind) {
                let size = packet.body["size"].as_u64().unwrap_or(0) as usize;
                if size == 0 || size > max_payload(&packet.kind) {
                    return Err(Error::TooLarge);
                }
                self.pending = Some((packet, size));
                return self.next_packet();
            }
            return Ok(Some(packet));
        }
    }
}

#[cfg(test)]
mod mirror_tests {
    use super::*;
    use crate::packet::{CLIPBOARD_IMAGE, MIRROR_FRAME};

    #[test]
    fn clipboard_payloads_may_be_larger_than_other_payloads() {
        let header = |kind: &str, size: usize| {
            let mut line =
                serde_json::to_vec(&Packet::new(kind, serde_json::json!({ "size": size })))
                    .unwrap();
            line.push(b'\n');
            line
        };
        let mut reader = PacketReader::new();
        reader.push(&header(CLIPBOARD_IMAGE, 5 * 1024 * 1024));
        assert!(reader.next_packet().unwrap().is_none());
        let mut reader = PacketReader::new();
        reader.push(&header(MIRROR_FRAME, 5 * 1024 * 1024));
        assert!(reader.next_packet().is_err());
        let mut reader = PacketReader::new();
        reader.push(&header(CLIPBOARD_IMAGE, 11 * 1024 * 1024));
        assert!(reader.next_packet().is_err());
    }

    #[test]
    fn clipboard_pictures_carry_a_raw_payload() {
        let mut packet = Packet::new(CLIPBOARD_IMAGE, serde_json::json!({ "size": 3 }));
        packet.payload = vec![0xFF, 0xD8, 0xFF];
        let mut reader = PacketReader::new();
        reader.push(&packet.encode().unwrap());
        let read = reader.next_packet().unwrap().unwrap();
        assert_eq!(read.kind, CLIPBOARD_IMAGE);
        assert_eq!(read.payload, vec![0xFF, 0xD8, 0xFF]);
    }

    #[test]
    fn mirror_frames_carry_a_raw_payload() {
        let mut packet = Packet::new(MIRROR_FRAME, serde_json::json!({ "size": 4, "key": true }));
        packet.payload = vec![0, 0, 0, 1];
        let mut reader = PacketReader::new();
        let bytes = packet.encode().unwrap();
        // Deliver in two reads, split inside the payload.
        reader.push(&bytes[..bytes.len() - 2]);
        assert!(reader.next_packet().unwrap().is_none());
        reader.push(&bytes[bytes.len() - 2..]);
        let read = reader.next_packet().unwrap().unwrap();
        assert_eq!(read.kind, MIRROR_FRAME);
        assert_eq!(read.payload, vec![0, 0, 0, 1]);
    }
}
