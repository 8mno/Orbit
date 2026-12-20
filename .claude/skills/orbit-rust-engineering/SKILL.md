---
name: orbit-rust-engineering
description: Use when changing Orbit's Rust workspace under desktop/ - orbit-core, orbit-net, orbitd, orbitctl - including daemon features, clipboard and transfer logic, dependencies, formatting, Clippy and tests.
---

# Orbit Rust engineering

## Layout (`desktop/Cargo.toml`)

Workspace members: `orbit-core` (serde, serde_json), `orbit-net` (rustls with ring, rcgen, sha2), `orbitd` (tokio, tokio-rustls, mdns-sd, local-ip-address, base64), `orbitctl` (orbit-core only). Edition 2021, GPL-3.0-or-later. Release profile: `opt-level = "s"`, LTO, `codegen-units = 1`, `panic = "abort"`, strip. Largest files: `orbitd/src/transfer.rs` (815 lines), `peer.rs` (787), `state.rs` (546), `control.rs` (416), `screen.rs` (393).

## Standards

- Match what CI enforces exactly: `cargo fmt --all --check`; `cargo clippy --locked --workspace --all-targets -- -D warnings`; `cargo test --workspace`; `cargo build --release --workspace` (run from `desktop/`). `Cargo.lock` is committed. CI uses `--locked` for Clippy and for the Windows and release builds, not for `cargo test`; running `--locked` locally is a stricter extra. Changing dependencies updates the lockfile in the same PR.
- New dependency: justify in the PR (size, maintenance, licence compatible with GPL-3.0-or-later, effect on idle RAM). Prefer the standard library and existing dependencies. Review supply-chain risk before adding.
- Subprocesses (`xclip`, `xdotool`, `notify-send`, PowerShell): argument arrays only, with timeouts, never a shell string.
- Streaming code is bounded: channels with capacity, chunked reads. Never buffer a whole file.
- Errors are typed or contextual and reach the user as a message the owner can act on. No `unwrap()` on input from the network or the filesystem.
- The daemon must stay light at idle. Avoid polling loops; use timers with long periods or events.
- Platform code is gated with `cfg` and keeps the Linux build working (`powershell.rs` is the Windows side).

## Tests

Unit tests next to the code; integration tests in `crates/*/tests` (`framing.rs`, `storage.rs`, `tls_loopback.rs`, `pairing.rs`). A bug fix lands with a test that fails without it. Network handling is tested with loopback sockets, not mocks of the code under test.

## Prohibited

Copying KDE Connect code or branding (GPL reference only; see `docs/PROJECT_RULES.md` section 8). Silencing Clippy with blanket `allow`. The one accepted allow is `#[allow(deprecated)]` for rustls's `ring::default_provider`. Building on the owner's PC.

## Good and bad

- Good: `Command::new("xdotool").args(["mousemove_relative", "--", &dx.to_string(), &dy.to_string()])` after clamping `dx`, `dy`.
- Bad: `Command::new("sh").arg("-c").arg(format!("xdotool type {text}"))`.
- Good: truncate filenames by bytes and characters, keep the extension (a past bug with long Arabic names).
- Bad: truncate by character count and hit the 255-byte filesystem limit.
