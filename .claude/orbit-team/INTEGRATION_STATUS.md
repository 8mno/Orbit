# Integration status

State of each cross-platform seam. "CI" means a GitHub Actions job proves it; "Device" means the owner has confirmed it on real hardware. Nothing is marked Device until the owner says so in `docs/DEVICE_ACCEPTANCE.md`.

| Seam | CI | Device | Evidence |
|---|---|---|---|
| Packet framing, Rust | `cargo test` (`orbit-core/tests/framing.rs`) | unknown | file exists; run pending, see `TEST_REPORTS/` |
| Packet framing, Kotlin | `PacketTest.kt` in `testDebugUnitTest` | unknown | file exists; not run here |
| Rust against Kotlin wire compatibility | none | unknown | No cross-language test was found in the file list (tests are `desktop/crates/*/tests` and `android/src/test`, run in separate jobs). Recorded as a suspected gap, to be confirmed by QA, not as a pass. |
| TLS 1.3 mutual auth (rustls with Android Conscrypt) | loopback test in Rust only (`orbit-net/tests/tls_loopback.rs`) | unknown | `docs/CHATGPT_HANDOFF.md` lists this as an unverified risk |
| Pairing code derivation, both sides | `Pairing.kt` test and `pairing.rs` | unknown | codes must be byte-identical; no cross-language test |
| Desktop window against a real daemon | `desktop.yml` smoke steps | unknown | workflow steps |
| Windows daemon and window | `desktop.yml` jobs `windows-core`, `windows-app` (advisory) | unknown | `continue-on-error: true` |
