---
name: orbit-networking
description: Use when working on Orbit Link - discovery, TLS, pairing, trust, packet framing, reconnection, heartbeats, file-transfer protocol, or any change that must stay compatible between the Rust daemon and the Android app.
---

# Orbit networking and protocol

Details below come from `docs/CHATGPT_HANDOFF.md` and `docs/FILE_TRANSFER_PROTOCOL.md`. They are dated; confirm each against `desktop/crates/orbit-net/src/*`, `orbit-core/src/packet.rs`, `orbitd/src/{peer,session,sync,transfer}.rs` and Android `core/*`, `link/OrbitLink.kt`, `OrbitSession.kt`, `DesktopDiscovery.kt` before relying on it.

## Protocol summary (per docs)

TLS 1.3 mutual authentication with self-signed EC P-256 certificates; the app pins the SHA-256 fingerprint after pairing; device ID is the first 32 hex digits of that fingerprint. The desktop listens on TCP 17160; Android connects. Packets are newline-delimited JSON `{id, type, body}` (256 KB cap) with raw payloads for binary packets. Pairing needs both sides to accept and shows an `XXXX-XXXX` code derived from both fingerprints. Discovery is DNS-SD `_orbit._tcp.local.` with a TXT `id`; it only locates a host and grants no trust. Timeouts: pairing 60 s, unpaired idle 30 s, paired silence 90 s, Android heartbeat 20 s, reconnect backoff capped at 30 s.

## Standards

- Every packet from the network is untrusted: validate type, size, fields, offsets, IDs before use. Bounded buffers and bounded transfer IDs.
- Compatibility: the phone app and the desktop update independently through the updater, so for a while an old and a new version talk. New fields are optional; removing or renaming a field needs a protocol-version decision in `DECISIONS.md`.
- Both implementations change together and are tested together. Prefer adding a vector test (fixed bytes in, fixed result out) that both the Rust and the Kotlin suite run.
- Reconnection must not require re-pairing, must not loop tightly, and must stop after an explicit Disconnect.
- Never weaken the trust model to make discovery or reconnection easier.

## Prohibited

Treating a discovered host as trusted. Accepting a certificate without fingerprint pinning for a paired device. Unbounded reads or writes. Changing the pairing-code derivation on one side only.

## Good and bad

- Good: add `"resume_offset"` as optional, ignore when absent, test both parsers with and without it.
- Bad: make `"offset"` required in a new build while the installed phone still omits it.
- Good: log the fingerprint prefix on a rejected peer.
- Bad: log full packet bodies, which can contain clipboard or notification text.
