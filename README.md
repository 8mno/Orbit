# Orbit

Orbit connects an Android phone and a Linux desktop over the local network. It is a personal, privacy-first project inspired by KDE Connect, with its own protocol (Orbit Link), identity system, pairing flow, and interface.

Target environment: Linux Mint 21.3 XFCE and Android 15. No accounts, cloud service, subscriptions, or analytics.

## Current status

**Phase 1 (secure connection and pairing) and Phase 1d (desktop control window and Debian packaging) are merged into `main`.**

Implemented:
- TLS 1.3 mutual authentication using per-device EC P-256 certificates.
- Certificate fingerprints and persistent paired-device trust.
- Two-sided pairing with a shared verification code and explicit approval on both devices.
- Android connection screen, identity validation, and pairing controls.
- Rust desktop daemon (`orbitd`) and CLI (`orbitctl`).
- Lightweight GTK3 desktop control window for daemon status, pairing approval/rejection, and unpairing.
- Debian package build for Linux Mint, including a systemd user service and XDG autostart.

Not implemented yet: file/link/text transfer, clipboard sync, notification sync, battery reporting, mDNS discovery, automatic reconnect, and remote input. The current desktop UI does not pretend these features exist.

Real-device Android/Linux interoperability and GTK launch on the owner's Linux Mint machine still require manual testing. Green CI is not a substitute for that acceptance test.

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

Runtime dependencies are declared in the package: Python 3, PyGObject, GTK 3, and systemd.

Useful desktop commands:

```bash
orbitctl status
orbitctl accept
orbitctl reject
orbitctl unpair <device-id>
orbit-ui
```

Orbit listens on TCP port `17160`. Pairing requires approval on both devices.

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
