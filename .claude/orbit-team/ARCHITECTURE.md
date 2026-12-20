# Architecture (as found in the repository)

Verified by listing the tree and reading manifests on 2026-12-19. Protocol details marked *(docs)* come from `docs/CHATGPT_HANDOFF.md` and still need to be checked against the code; that file says itself that parts of it are out of date.

## Components

```text
Android app (Kotlin, Compose)          Desktop (Linux, Windows)
android/src/main/java/app/orbit/...    desktop/
  core/    Packet, PacketReader,         crates/orbit-core   packet framing, control-socket protocol, paths
           Pairing (Kotlin)              crates/orbit-net    identity, TLS (rustls), pairing, trust store
  link/    LinkController (1781 lines)   crates/orbitd       daemon: peer sessions, transfer, clipboard,
           OrbitLink, OrbitSession,                           notifications, remote input, screen, mirror
           TrustStore, discovery,        crates/orbitctl     CLI that talks to orbitd's control socket
           backup, clipboard images      ui/orbit-ui.py      GTK3 window (Linux), 3337 lines
  ui/      Compose screens, theme        windows/orbit-win.py  Windows window (655 lines)
  remote/  AccessibilityService
  mirror/  MediaProjection streamer
  update/  in-app updater
        \________ TLS 1.3, mutual auth, port 17160 (docs) ________/
```

## Facts that shape every decision

- The protocol is implemented twice, independently: Rust in `orbit-core` and `orbit-net`, Kotlin in `android/.../core` and `link/`. There is no FFI or generated code between them. Any packet change must change both sides and the tests on both sides. "Rust-first" applies to the desktop; Android keeps Kotlin for the wire protocol today.
- Desktop dependencies are deliberately small: serde, serde_json, rustls (ring), tokio-rustls, rcgen, sha2, tokio, mdns-sd, local-ip-address, base64 (`desktop/Cargo.toml`, crate manifests). Release profile is size-optimised (`opt-level = "s"`, LTO, `panic = "abort"`). The owner's PC is a Core 2 T5600 with 2.4 GiB RAM. Do not add heavy dependencies without an ADR.
- `orbitd` runs desktop features by shelling out (`xclip`, `xdotool`, `notify-send` on Linux; PowerShell on Windows through `powershell.rs`). Arguments always go as arrays, never through a shell.
- There is no database. State is files under `~/.config/orbit` (`ORBIT_CONFIG_DIR` overrides it) and Android app storage. The control socket is `$XDG_RUNTIME_DIR/orbit.sock`.
- The window is a thin client of the daemon. It must not hold business logic that `orbitd` or `orbitctl` also need.
- Known structural debt (from `docs/CHATGPT_HANDOFF.md`, sizes confirmed): `LinkController.kt` and `orbit-ui.py` each carry many unrelated features.
- Discovery uses DNS-SD `_orbit._tcp.local.` *(docs)*; it only locates a host. Trust comes from certificate pinning and two-sided pairing *(docs)*.

## Documentation drift already found

- `docs/CHATGPT_HANDOFF.md` says Android `minSdk 29`; `android/build.gradle.kts` sets `minSdk = 24`.
- The handoff's dated phase logs describe early states (for example "Stats ... remain absent", Phase 1 desktop scope) that its own "Current status" section and the README have superseded. The Documentation Engineer checks each claim against the code before the next docs change; this audit has not been done yet.

## Change rules

1. A change to the wire protocol, trust model, storage layout or a new dependency needs an entry in `DECISIONS.md` approved by the architect before implementation.
2. Protocol changes stay backward compatible with the version the owner's phone currently runs, or ship with a version bump and a tested fallback.
3. Business logic lives in one place. If Kotlin and Rust both need a rule (size limit, filename sanitising), the rule is written down once in `docs/` and tested on both sides.
