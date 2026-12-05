# Orbit

Orbit connects an Android phone and a Linux desktop over the local network. It is a personal, privacy-first project inspired by KDE Connect, with its own protocol (Orbit Link), identity system, pairing flow, and interface.

Target environment: Linux Mint 21.3 XFCE and Android 15. No accounts, cloud service, subscriptions, or analytics.

## Current status

**Phase 1 (secure connection and pairing), Phase 1d (desktop control window and Debian packaging), and Phase 2.1 (LAN discovery and Android connection service) are merged into `main`. Phase 2.2 (two-way file transfer) and Phase 2.3 (clipboard, notification, and device telemetry) are merged into `main` in PRs #6 and #7. Phase 2.4 (opt-in remote control) is merged into `main` in PR #9.**

Implemented:
- TLS 1.3 mutual authentication using per-device EC P-256 certificates.
- Certificate fingerprints and persistent paired-device trust.
- Two-sided pairing with a shared verification code and explicit approval on both devices.
- Android connection screen, identity validation, and pairing controls.
- Rust desktop daemon (`orbitd`) and CLI (`orbitctl`).
- Lightweight GTK3 desktop control window for daemon status, pairing approval/rejection, and unpairing.
- Debian package build for Linux Mint, including a systemd user service and XDG autostart.
- Desktop DNS-SD/mDNS advertisement as `_orbit._tcp.local.` and Android nearby-desktop discovery.
- Android connected-device foreground service and capped exponential-backoff reconnection.
- Two-way file transfer implementation in PR #6: Android file picker and save prompt, desktop `orbitctl send-file`, 128 KiB chunks, no size cap, SHA-256 verification, and temporary-file cleanup.
- Explicit two-way text clipboard sync, limited to 128 KiB.
- Android notification forwarding to Linux after Notification Access is enabled; Linux can send notifications to Android manually with `orbitctl notify`.
- Battery, OS, model, and storage telemetry exchanged between paired devices.

Remote control is implemented and merged. Real-device acceptance remains outstanding for the newly merged features.

Real-device Android/Linux interoperability, discovery over the owner's Wi-Fi, background survival on HiOS, file/clipboard/notification behavior, telemetry accuracy, and remote input still require manual testing. Green CI is not a substitute for that acceptance test.

## Repository layout

| Path | Contents |
|---|---|
| `desktop/` | Rust workspace: Orbit Link core, TLS/trust, daemon, and CLI |
| `desktop/ui/orbit-ui.py` | Lightweight GTK3/PyGObject desktop control window |
| `android/` | Kotlin + Jetpack Compose Android app (`app.orbit.android`) |
| `packaging/` | systemd user service, XDG autostart entry, Debian control metadata |
| `scripts/build-deb.sh` | Builds the Linux Mint `.deb` from release binaries |
| `branding/` | Orbit SVG mark |
| `docs/` | Project rules, owner context, handoff notes, and design references |

## Build the desktop binaries

Requires Rust:

```bash
cd desktop
cargo fmt --all --check
cargo clippy --workspace --all-targets -- -D warnings
cargo test --workspace
cargo build --release --workspace
cd ..
```

## Build and install the Linux Mint package

Requires `dpkg-deb` and the desktop build artifacts above:

```bash
./scripts/build-deb.sh
sudo apt install ./dist/orbit_0.1.0_amd64.deb
```

The package installs `orbitd`, `orbitctl`, the GTK3 control window, the per-user systemd service, and an XDG autostart entry. The daemon starts in the user's systemd session; the Orbit window opens when the desktop session starts.

Runtime dependencies are declared in the package: Python 3, PyGObject, GTK 3, systemd, xclip, libnotify-bin, and xdotool.

Useful desktop commands:

```bash
orbitctl status
orbitctl accept
orbitctl reject
orbitctl unpair <device-id>
orbitctl send-file <device-id> "/path/to/file"
orbitctl send-clipboard <device-id>
orbitctl notify <device-id> "Title" "Message"
orbitctl remote-enable
orbitctl remote-disable
orbitctl remote <device-id> back
orbit-ui
```

Orbit listens on TCP port `17160`. Pairing requires approval on both devices. Android discovery uses local DNS-SD/mDNS; if multicast is blocked by the router, the desktop can still be connected by entering its IP address manually.

The file-transfer implementation in PR #6 saves phone-originated files to `~/Downloads/Orbit/`. Desktop-originated transfers require the phone user to approve the offer and choose a destination. Clipboard text transfers are user-triggered and limited to 128 KiB. Notification forwarding requires enabling Orbit in Android's Notification Access settings. Remote input from phone to desktop is disabled by default and must be explicitly enabled with `orbitctl remote-enable`; it resets to disabled when the daemon restarts. Desktop-to-phone input requires enabling Orbit in Android Accessibility settings.

## Build Android

Requires JDK 17+ and Android SDK platform 37:

```bash
cd android
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is created at `android/build/outputs/apk/debug/`. GitHub Actions also uploads it as the `orbit-debug-apk` artifact.

## CI

GitHub Actions checks the Rust workspace, builds release binaries, runs Android unit tests, builds the debug APK, syntax-checks the GTK UI, builds the Debian package, and validates the package contents.

See [GitHub Actions](https://github.com/8mno/Orbit/actions) for the actual run results and downloadable artifacts.
