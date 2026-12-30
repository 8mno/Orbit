# Integration status

State of each cross-platform seam. "CI" means a GitHub Actions job proves it; "Device" means the owner has confirmed it on real hardware. Nothing is marked Device until the owner says so in `docs/DEVICE_ACCEPTANCE.md`.

| Seam | CI | Device | Evidence |
|---|---|---|---|
| Packet framing, Rust | `cargo test` (`orbit-core/tests/framing.rs`) | unknown | 12 framing tests pass (82 total workspace tests, `TEST_REPORTS/2026-12-28-T-002-baseline-rust-and-idle.md`) |
| Packet size cap | `MAX_PACKET_SIZE` is 256 KiB in `orbit-core/src/reader.rs` and `android/.../core/Packet.kt` (verified equal 2026-12-28) | unknown | Value matches; byte-level packet parity is still untested across languages |
| Packet framing, Kotlin | `PacketTest.kt` in `testDebugUnitTest` | unknown | file exists; not run here |
| Rust against Kotlin wire compatibility | none | unknown | No cross-language test was found in the file list (tests are `desktop/crates/*/tests` and `android/src/test`, run in separate jobs). Recorded as a suspected gap, to be confirmed by QA, not as a pass. |
| TLS 1.3 mutual auth (rustls with Android Conscrypt) | loopback test in Rust only (`orbit-net/tests/tls_loopback.rs`) | unknown | `docs/CHATGPT_HANDOFF.md` lists this as an unverified risk |
| Pairing code derivation, both sides | `PairingTest.kt` and `orbit-net/src/pairing.rs` tests assert the same literal vector (`"aa"x32` and `"bb"x32` give `DE95-0E1C`); derivations compared by reading both (`orbit-pair-v1:{low}:{high}`, SHA-256, first 4 bytes) | unknown | Parity covered by matching vectors; verified 2026-12-28 by reading both implementations |
| Desktop window against a real daemon | `desktop.yml` smoke steps | unknown | workflow steps |
| Windows daemon and window | `desktop.yml` jobs `windows-core`, `windows-app` (advisory) | unknown | `continue-on-error: true` |
