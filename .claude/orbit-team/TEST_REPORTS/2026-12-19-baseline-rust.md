# Baseline: Rust workspace on `main` (7070320)

Environment: agent workspace, Linux, cargo 1.97.0, rustc 1.97.0. Not the owner's PC. Run from `desktop/`.

| Command | Result |
|---|---|
| `cargo fmt --all --check` | exit 0, no diff |
| `cargo test --locked --workspace` | exit 0, 82 passed, 0 failed, 0 ignored |

Per suite: orbit-core unit 7, `framing.rs` 12; orbit-net unit 4, `storage.rs` 4, `tls_loopback.rs` 2; orbitctl 0; orbitd unit 47 (lib), 1 (main), `pairing.rs` 5; doc-tests 0.

Implemented: n/a (no code changed).
Tested: the two commands above.
Verified: the Rust workspace formats and its tests pass in the agent environment.
Not tested: `cargo clippy -D warnings`, release build, window smoke tests, Android tests, Windows jobs, any device behaviour.
Blocked: Android Gradle build is not confirmed runnable here.
Follow-up: run Clippy and the release build as part of the next Rust task's QA.
