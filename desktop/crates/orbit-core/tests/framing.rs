use orbit_core::{Error, Packet, PacketReader, MAX_PACKET_SIZE};
use serde_json::json;

#[test]
fn roundtrip() {
    let p = Packet::new("orbit.ping", json!({"message": "hi"}));
    let bytes = p.encode().unwrap();
    assert_eq!(*bytes.last().unwrap(), b'\n');
    let mut r = PacketReader::new();
    r.push(&bytes);
    assert_eq!(r.next_packet().unwrap(), Some(p));
    assert_eq!(r.next_packet().unwrap(), None);
}

#[test]
fn type_field_is_named_type_on_the_wire() {
    let bytes = Packet::new("orbit.ping", json!({})).encode().unwrap();
    let v: serde_json::Value = serde_json::from_slice(&bytes).unwrap();
    assert_eq!(v["type"], "orbit.ping");
}

#[test]
fn packet_split_across_chunks() {
    let bytes = Packet::new("orbit.ping", json!({"n": 1})).encode().unwrap();
    let (a, b) = bytes.split_at(7);
    let mut r = PacketReader::new();
    r.push(a);
    assert_eq!(r.next_packet().unwrap(), None);
    r.push(b);
    assert!(r.next_packet().unwrap().is_some());
}

#[test]
fn several_packets_in_one_chunk() {
    let mut data = Vec::new();
    for i in 0..3 {
        data.extend(
            Packet::new("orbit.ping", json!({ "i": i }))
                .encode()
                .unwrap(),
        );
    }
    let mut r = PacketReader::new();
    r.push(&data);
    for i in 0..3 {
        assert_eq!(r.next_packet().unwrap().unwrap().body["i"], i);
    }
    assert_eq!(r.next_packet().unwrap(), None);
}

#[test]
fn invalid_json_is_reported_and_reader_recovers() {
    let mut r = PacketReader::new();
    r.push(b"not json\n");
    r.push(&Packet::new("orbit.ping", json!({})).encode().unwrap());
    assert!(matches!(r.next_packet(), Err(Error::Json(_))));
    assert!(r.next_packet().unwrap().is_some());
}

#[test]
fn blank_lines_are_skipped() {
    let mut r = PacketReader::new();
    r.push(b"\n  \n");
    r.push(&Packet::new("orbit.ping", json!({})).encode().unwrap());
    assert!(r.next_packet().unwrap().is_some());
}

#[test]
fn oversized_line_is_rejected() {
    let mut r = PacketReader::new();
    r.push(&vec![b'a'; MAX_PACKET_SIZE + 1]);
    assert!(matches!(r.next_packet(), Err(Error::TooLarge)));
}

#[test]
fn missing_body_defaults_to_null() {
    let mut r = PacketReader::new();
    r.push(b"{\"id\":1,\"type\":\"orbit.ping\"}\n");
    let p = r.next_packet().unwrap().unwrap();
    assert!(p.body.is_null());
}

#[test]
fn large_packet_arriving_in_small_reads_is_parsed_once_complete() {
    let packet = Packet::new("orbit.file.chunk", json!({ "data": "x".repeat(200_000) }));
    let bytes = packet.encode().unwrap();
    let mut r = PacketReader::new();
    let mut parsed = None;
    for piece in bytes.chunks(97) {
        r.push(piece);
        if let Some(found) = r.next_packet().unwrap() {
            parsed = Some(found);
        }
    }
    assert_eq!(parsed, Some(packet));
    assert_eq!(r.next_packet().unwrap(), None);
}

#[test]
fn reader_keeps_scanning_correctly_after_a_partial_line() {
    let first = Packet::new("orbit.ping", json!({ "n": 1 }))
        .encode()
        .unwrap();
    let second = Packet::new("orbit.ping", json!({ "n": 2 }))
        .encode()
        .unwrap();
    let mut r = PacketReader::new();
    r.push(&first[..first.len() - 1]);
    assert_eq!(r.next_packet().unwrap(), None);
    r.push(&first[first.len() - 1..]);
    r.push(&second);
    assert_eq!(r.next_packet().unwrap().unwrap().body["n"], 1);
    assert_eq!(r.next_packet().unwrap().unwrap().body["n"], 2);
    assert_eq!(r.next_packet().unwrap(), None);
}

#[test]
fn data_packet_carries_raw_bytes_split_across_reads() {
    let bytes: Vec<u8> = (0..=255u8).cycle().take(5000).collect();
    let mut wire = Packet::data("t1", 0, bytes.clone()).encode().unwrap();
    wire.extend(
        Packet::new("orbit.ping", serde_json::json!({}))
            .encode()
            .unwrap(),
    );

    let mut reader = PacketReader::new();
    let mut seen = Vec::new();
    for piece in wire.chunks(7) {
        reader.push(piece);
        while let Some(packet) = reader.next_packet().unwrap() {
            seen.push(packet);
        }
    }
    assert_eq!(seen.len(), 2);
    assert_eq!(seen[0].kind, "orbit.file.data");
    assert_eq!(seen[0].payload, bytes);
    assert_eq!(seen[1].kind, "orbit.ping");
}

#[test]
fn data_packet_with_oversized_payload_is_rejected() {
    let mut reader = PacketReader::new();
    reader.push(b"{\"id\":1,\"type\":\"orbit.file.data\",\"body\":{\"size\":99999999}}\n");
    assert!(reader.next_packet().is_err());
}
