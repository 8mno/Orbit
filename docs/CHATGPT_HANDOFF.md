# Orbit: engineering handoff

Read these together: `docs/PROJECT_RULES.md`, `docs/CONTEXT.md`, this file, and the design references in `docs/design/`.

Orbit is a personal Android <-> Linux desktop app inspired by KDE Connect. Personal use only: no accounts, cloud, analytics, or subscription infrastructure. Repository: https://github.com/8mno/Orbit

## Current status (2026-12-18)

The sections below are a dated log written phase by phase; several statements in them ("remain absent", "not yet merged") were true when written and are no longer. This section is the current picture. Check the code before relying on either.

- `main` contains the features listed in `README.md`: file transfer, text and links, clipboard (text and images), notification mirroring, remote input, screen viewing, find my phone, pairing from either device, backup and restore, and in-app update notices.
- Platforms in the repository: Linux (`.deb`, AppImage, Debian source package), Windows (service, window, installer; its CI jobs are not blocking), Android (APK). The desktop window is `desktop/ui/orbit-ui.py` (GTK3 via PyGObject); the daemon and CLI are Rust.
- License: GPL-3.0-or-later (`LICENSE`).
- CI proves build, formatting, Clippy (`-D warnings`), unit tests and window smoke tests. It does not prove real-device behavior.
- **Still not verified on the owner's hardware:** the checklist in `docs/DEVICE_ACCEPTANCE.md` (HiOS background survival, TLS interoperability, `orbitd` idle RAM and CPU on the Core 2, mirroring performance). Record pass/fail there before adding more features.
- Known structural debt: `android/.../link/LinkController.kt` (about 1,750 lines) and `desktop/ui/orbit-ui.py` (about 3,300 lines) each hold many unrelated features and are candidates for splitting; Android lint runs in CI but is not blocking yet.

## Ground rules

- Repository files are the source of truth. Inspect the actual file before changing it.
- Preserve working behavior and avoid unrelated rewrites.
- Do not copy KDE Connect code or branding; it is reference material and GPL-licensed.
- Keep the implementation lightweight for the owner's older Linux Mint PC.
- Do not claim tests or device behavior that were not actually verified.

## Owner environment

- Desktop: Linux Mint 21.3 XFCE (X11), x86_64, Intel Core 2 T5600 @ 1.83 GHz, 2.4 GiB RAM, 5.2 GiB swap. Do not build on this machine.
- Phone: Tecno Pova 6 Pro 5G, Android 15; HiOS aggressively kills background apps.
- GitHub Actions is the build/test environment. Real-device acceptance must still be done on the owner's hardware.

## Packaging

- Desktop binaries: native Rust `orbitd` daemon and `orbitctl` CLI.
- Desktop control window: lightweight GTK3/PyGObject application at `desktop/ui/orbit-ui.py`; no Electron or browser runtime.
- Linux Mint package: `scripts/build-deb.sh` creates `dist/orbit_0.1.0_amd64.deb` from release binaries. It installs the GTK UI, icon, systemd user service, and XDG autostart entry.
- Android: APK (debug now; signed release later).

## Orbit Link v1 architecture

- Packets: newline-delimited JSON `{id, type, body}`, max 256 KB.
- TLS 1.3 mutual authentication using self-signed EC P-256 certificates.
- The TLS layer proves possession of the presented key; the app validates and pins the SHA-256 certificate fingerprint after pairing.
- Device ID: first 32 lowercase hex digits of the certificate fingerprint.
- Desktop listens on TCP port 17160; Android connects.
- Packet types: `orbit.identity`, `orbit.pair` (request/accept/reject), and `orbit.ping`.
- Pairing requires both sides to accept. Verification code is the first 4 bytes of SHA-256(`orbit-pair-v1:` + low fingerprint + `:` + high fingerprint), using sorted lowercase fingerprints, shown as `XXXX-XXXX`.
- Pairing timeout: 60 seconds. Unpaired idle timeout: 30 seconds. One pending request at a time.
- Desktop control socket: `$XDG_RUNTIME_DIR/orbit.sock`; config: `~/.config/orbit`.
- Android: Kotlin + Jetpack Compose Material3, package `app.orbit.android`, Android Keystore EC key, minSdk 29, targetSdk 35, compileSdk 37.

## Merged status (2026-12-03)

- Phase 0 (repository skeleton, CI, branding): merged to `main`.
- Phase 1a–1c (Rust core/TLS/trust, Android TLS client, two-sided pairing, release binaries): merged in PR #1, merge commit `d19b6a1354bf47ee668bcdff9077574394204aee`.
- Android peer identity validation: included in PR #1. Android checks the identity packet type, certificate fingerprint format, certificate-derived device ID, protocol version, device name, and boolean pairing state. Seven focused unit tests were added.
- Phase 1d (GTK3 desktop control window, systemd user service, XDG autostart, Debian package): merged in PR #2, merge commit `237be707effff8381a09a5d3fe3d194b92599ab6`.
- PR #1 Android and desktop CI passed, including Android unit tests/debug APK, Rust formatting, Clippy, workspace tests, and release builds.
- PR #2 desktop CI passed, including Rust checks, Python syntax check, Debian package build, package metadata/content validation, and artifact uploads.
- PR #2 build artifact: GitHub Actions run https://github.com/8mno/Orbit/actions/runs/46987572399 (contains `orbit-desktop-linux-mint-deb` and release binaries).
- Current code is merged to `main`. CI proves the checks above; it does not prove actual Android/Linux device interoperability or launch behavior on Linux Mint.

## Current desktop UI scope

The GTK window shows daemon status, device ID, protocol/port, paired devices, and pending pairing requests. It can accept/reject a pairing request and unpair a device. It polls the local control socket every three seconds.

The daemon is installed as a systemd user service. The package enables it for the user's `default.target`; the XDG autostart entry launches the UI.

No fake battery, storage, activity, file-transfer, clipboard, notification, or remote-control data is shown.

## Next implementation priorities

1. Manual acceptance on Linux Mint XFCE and the Tecno Android 15 device: install the `.deb`, build/install APK, verify TLS 1.3 mutual auth, compare pairing codes, accept/reject, reconnect manually, and unpair.
2. Fix any Conscrypt/rustls interoperability issues revealed by the real devices.
3. mDNS discovery and reconnection, with Android foreground-service behavior designed around HiOS battery restrictions.
4. File/link/text transfer with bounded streaming, progress, cancellation, and safe file destinations.
5. Clipboard and notification sync with explicit Android permissions and privacy controls.
6. Battery/status reporting and remote input (X11) only after the core transport is stable.

## Known unverified risks

- Android Keystore certificate parsing by rustls/webpki.
- Conscrypt TLS 1.3 client-auth signing.
- GTK window and systemd user-service startup on Linux Mint 21.3 XFCE.
- HiOS background process restrictions.
- `orbitd` idle RAM and CPU usage on the Core 2.
- Real Wi-Fi/firewall conditions and simultaneous connection behavior.

## UI and branding references

- `docs/design/mobile-ui-mockup.png`: Android home screen target.
- `docs/design/desktop-ui-mockup.png`: desktop window target.
- `docs/design/logo-icon.png`: canonical square icon.
- `docs/design/logo-banner.png`: canonical horizontal banner.
- `docs/design/logo-banner-glow-offsystem.png`: old off-system variant; do not use.
- `branding/orbit-mark.png`, `branding/orbit-lockup.png`, `branding/icons/`: the real logo cut from the canonical artwork with a transparent background; these are what the apps use. See `docs/BRAND.md`.
- `branding/orbit-mark.svg`: older simplified redraw, kept only for the Windows icon script.
- Dark UI palette: bg #07060D, surface #100D1C, raised #181428, border #2A2342, accent #8B5CF6, accent-light #B794FA, accent-deep #4F46E5, text #EDEAF7, muted #9B96B3; online state green.

### Intentional deviations from mockups

- No full-window wallpaper, heavy glow, or animated gradients on desktop; keep it efficient on old hardware.
- GTK3, not Electron/web.
- Only show features backed by real implementation. Stats, file transfer, clipboard, battery, notifications, and remote control remain absent until implemented.
- Android uses normal system status/navigation bars, not the iOS-style mockup status bar.


## Phase 2.1 (PR #5): LAN discovery and persistent connection

Merged to `main` in PR #5 (merge commit `3663652d86fabccc848e9a681bbbdec9e9755141`):
- Desktop daemon advertises `_orbit._tcp.local.` using DNS-SD/mDNS and includes protocol version 1.
- Android uses `NsdManager` to discover Orbit desktops on the current LAN and lets the user select the advertised host and port.
- Android starts a connected-device foreground service from the explicit Connect action. The service holds the application process in the foreground while the controller owns the socket.
- The Android controller retries interrupted connections with exponential backoff capped at 30 seconds. Explicit disconnect disables retries and stops the foreground service.
- Discovery is a locator only: TLS 1.3 mutual authentication, certificate identity binding, and the existing two-sided pairing remain mandatory.

PR #5 CI initially exposed two straightforward issues (Rust import formatting and calling `LocalContext.current` inside a non-composable `remember` calculation); both were corrected. Final CI for the latest commit must be checked before merge.

### Real-device acceptance checklist

CI cannot prove Wi-Fi multicast routing, Android NSD behavior, HiOS background survival, or TLS interoperability on the owner's hardware. Use `docs/DEVICE_ACCEPTANCE.md` and record actual outcomes before calling device verification complete.

### Remaining phases

- Phase 2.2: bounded, integrity-checked two-way file transfer.
- Phase 2.3: user-initiated clipboard sync, notification-listener bridge, and device/battery telemetry.
- Phase 2.4: opt-in remote input with explicit Android AccessibilityService enablement and a narrow desktop input bridge.


## Phase 2.2 (PR #6): two-way file transfer

Implemented in open PR #6 on `feature/orbit-phase-2-file-transfer-v2`:
- Android can select and send a file to the paired Linux desktop.
- Linux desktop can send a file to Android with `orbitctl send-file <device-id> <path>`.
- Desktop receives into `~/Downloads/Orbit/`; Android uses the Storage Access Framework and asks the user to choose a destination for desktop-originated files.
- Transfer protocol uses offers, explicit accept/reject, 128 KiB chunks, ordered offsets, no size cap, temporary files, and SHA-256 integrity verification.
- Desktop outbound packet delivery uses a bounded channel to apply backpressure instead of buffering an entire file in memory.
- Desktop CLI waits for phone acceptance and final integrity result.
- Tests cover safe filenames, bounded transfer IDs, chunk ordering, SHA-256 verification, and server-initiated packets on paired sessions.

See `docs/FILE_TRANSFER_PROTOCOL.md` for the packet contract and acceptance cases.

Physical large-file testing, SAF provider compatibility, disk-full behavior, and interrupted-transfer behavior remain to be validated on the owner's actual devices.


## Phase 2.3 (follow-up branch): clipboard, notifications, and device telemetry

Merged into `main` in PR #7:
- Clipboard sync is explicitly user-triggered from Android or Linux CLI; no background clipboard scraping. Text is limited to 128 KiB. Android uses `ClipboardManager`; Linux Mint XFCE uses `xclip`. CLI: `orbitctl send-clipboard <device-id>`.
- Android notification forwarding uses a dedicated `NotificationListenerService`. The user must explicitly enable Orbit under Android Notification Access settings. Phone notifications are forwarded to the paired desktop and displayed with `notify-send`. Linux-originated notifications can be sent manually to Android with `orbitctl notify <device-id> <title> <message>`; Android requires its notification display permission. Orbit does not monitor the Linux desktop's entire notification bus or persist notification contents.
- Android sends model, Android version, battery percentage/charging state, storage total/free, and update time on connection and once per minute while connected.
- Desktop sends Linux platform, distribution name, optional battery percentage/charging state, and update time to Android. The desktop control status JSON includes the latest phone telemetry.

The Debian package adds `xclip` and `libnotify-bin` as runtime dependencies. Clipboard and notification payloads use fixed-size limits and subprocess argument arrays (no shell interpolation).

Remote control is merged into `main`. It requires explicit desktop opt-in and Android Accessibility permission, with a narrow command allowlist and a visible in-app status message.


## Phase 2.4 (follow-up branch): opt-in remote control

Merged into `main` in PR #9:
- Android provides a touchpad that sends relative pointer movement, click, and scroll actions to the paired Linux desktop.
- Linux accepts phone-originated input only after the user explicitly runs `orbitctl remote-enable`. The setting defaults to disabled and resets to disabled when the daemon restarts. `orbitctl remote-disable` revokes it immediately.
- Desktop input is executed through `xdotool` argument arrays, never a shell. Actions are allowlisted (relative pointer movement, left/middle/right click, bounded scroll, a fixed key allowlist, and bounded text entry) and rate-limited to 30 events per second.
- Desktop can send `back`, `home`, `tap`, and `text` commands to Android with `orbitctl remote <device-id> ...`.
- Android executes desktop-originated commands only when the user has explicitly enabled Orbit's AccessibilityService in Android settings. Supported actions are back/home, tap, swipe, and text into the currently focused field.
- The AccessibilityService does not capture, inspect, or transmit screen contents. Remote actions require the existing paired TLS session.

Remote control remains subject to physical-device acceptance on the owner's Linux Mint X11 desktop and Android 15 phone. In particular, verify X11 availability, pointer scaling, touchpad behavior, accessibility settings, and disable/re-enable behavior after daemon restart.

## Review fixes (Claude, 2026-12-03, branch `claude/review-fixes`)
CI was already green on `main`, so these are runtime/logic bugs found by reading the code. Nothing here has been run on real devices.

Fixed:
- `orbitctl notify "a b" "c"` split the title at its first space (control socket now tab-separates title and message).
- `orbitctl send-file` with a relative path resolved it against the daemon's directory (now canonicalized by orbitctl).
- Desktop kept pushing a whole file after the phone rejected/cancelled it.
- Unpairing a device did not end its live session; silent half-open sessions were never closed (paired sessions now time out after 90 s of silence; Android sends a heartbeat every 20 s and drops a connection whose replies stop).
- File names were truncated by characters, so long Arabic names exceeded the 255-byte filesystem limit (now limited by bytes and characters, extension kept).
- xclip/xdotool/notify-send ran without DISPLAY under the systemd user service (fallback added, timeouts, `--` before notification text).
- mDNS never started if the daemon launched before the network was up, and went stale when the LAN address changed (now refreshed every 15 s).
- Packet framing rescanned the whole buffer on every 4 KB read (both desktop and Android); now single pass with 32 KiB reads.
- Android: the 60 s status coroutine could crash the app on a dead socket; a file that could not be opened put the whole link into `Failed`; touchpad movement exceeded the desktop's 30 events/s limit and most of it was dropped (now coalesced to 40 ms); no feedback for file transfers (progress/success/failure now shown); no notification-permission prompt; repeated/group-summary notifications were forwarded.
- Package: Orbit now has an app-menu launcher (`/usr/share/applications/orbit.desktop`).

Added: pairing-request desktop notification, `connected` in the status reply, GTK window shows online state, phone battery/OS, Send file, Send clipboard, remote-input toggle and an unpair confirmation; Android battery-optimization shortcut.

Not done / open:
- `desktop/Cargo.lock` is not committed (CI uploads it as an artifact); commit one for reproducible builds.
- Android does not re-discover the desktop if its IP changes while reconnecting.
- GTK window changes were only syntax-checked, not run.
- Everything still needs the device checks in `docs/DEVICE_ACCEPTANCE.md`.

## Auto-discovery, setup and AppImage (Claude, 2026-12-04)

- The desktop advertises `_orbit._tcp` with TXT `id` = its device id. The phone (`DesktopDiscovery.find`, `LinkController.run/autoConnect`) re-finds a trusted desktop by that id after an IP change and connects automatically at launch.
- Android: setup checklist in `ConnectScreen` (`ui/SetupChecks.kt`) and an editable phone name (`LinkController.setDeviceName`).
- `packaging/orbit-doctor` reports missing packages (exit 0/1/2; `--packages`, `--required`). Used by `orbitctl doctor`, the GTK "Missing on this computer" card and the AppImage launcher.
- AppImage: `scripts/build-appimage.sh`, `packaging/AppRun`, CI artifact `orbit-desktop-appimage` (`Orbit-x86_64.AppImage`). Running it needs `libfuse2`. `AppRun --install-autostart` starts the daemon at login.
- The GTK window no longer autostarts at login; the systemd user service still starts `orbitd`.
- `desktop/Cargo.lock` is committed; CI uses `--locked`. rustls deprecation of `ring::default_provider` is allowed with `#[allow(deprecated)]`.
- Not verified on real devices: auto-discovery, setup checklist, GTK card, AppImage launch. See `docs/DEVICE_ACCEPTANCE.md`.
