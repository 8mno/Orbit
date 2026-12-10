# Orbit on more platforms

Status today: Android phone and Linux PC. Nothing below has been built for another platform except the Windows
check in CI, which only covers the protocol (`orbit-core`) and TLS (`orbit-net`) crates.

## What the protocol already gives a port

Orbit Link v1 is TLS 1.3 over TCP port 17160 with newline-delimited JSON and raw payloads for binary packets,
pairing by certificate fingerprint, and discovery by mDNS (`_orbit._tcp`). None of that is Linux or Android
specific, so a new client can talk to the existing apps once it implements the same packets.

## Windows PC

The daemon (`orbitd`) is Rust and portable at the network level. These pieces are Linux-only and each needs a
Windows replacement:

| Piece today | Where | Windows replacement |
| --- | --- | --- |
| Control socket for the window and `orbitctl` | Unix domain socket (`control.rs`, `main.rs`, `orbitctl`) | Loopback TCP with a per-user secret, or a named pipe |
| Mirror stream to the window | Unix socket (`mirror.rs`) | Same loopback channel |
| Clipboard text and pictures | `xclip` | Win32 clipboard (`CF_UNICODETEXT`, `CF_DIB`/PNG) |
| Remote mouse and keyboard | `xdotool` | `SendInput` |
| Desktop notifications | `notify-send` | Windows toast notifications |
| Screen capture for phone viewing | `ffmpeg` x11grab | `ffmpeg` gdigrab or Desktop Duplication |
| Time zone offset | `date +%z` | Win32 time zone API |
| Config folder | `~/.config/orbit` | `%APPDATA%\Orbit` |
| Autostart | systemd user unit | Startup folder entry or a scheduled task |
| Window | GTK3 through PyGObject | A new UI (see below) |
| Packaging | `.deb` and AppImage | MSI or an installer built in CI |

Most of the window is GTK Python. PyGObject on Windows is possible but heavy to ship, so the realistic options are
a small native window (Rust with `egui` or Tauri) or a web UI served by the daemon on loopback. The second keeps
one UI for Windows and macOS. Either choice is a new front end; the daemon can be ported first and driven by
`orbitctl`.

Done so far: config folder, control channel (loopback TCP plus a secret in `control.ticket`), daemon and orbitctl build on Windows (`%APPDATA%\Orbit`, unit-tested in CI). Suggested order for the rest: control channel, clipboard, notifications, input, capture, UI, installer. Each step
is testable in CI on `windows-latest` except the parts that need a real desktop session.

## macOS PC

Same list as Windows with: `pbcopy`/`pbpaste` or `NSPasteboard`, `osascript` or UserNotifications for alerts,
`CGEvent` for input (needs the Accessibility permission), `ffmpeg avfoundation` or ScreenCaptureKit for capture
(needs the Screen Recording permission), and a launch agent for autostart. Notarized distribution needs an Apple
developer account; for personal use an unsigned build can be allowed manually.

## iPhone and iPad

See `docs/IOS_PLAN.md`. In short, iOS apps cannot run in the background like the Android connection service, cannot
read the clipboard freely, and cannot read other apps' notifications, so an iOS client would cover file sharing,
sending text and links, pairing, and clipboard sync while the app is open. It needs a Mac with Xcode and an Apple
developer account to build and install, which this project does not have today.

## What would make this cheaper

- Keep every platform call behind one small trait in the daemon (clipboard, input, notifications, capture) so each
  OS supplies an implementation, instead of calling tools directly from protocol code.
- Move the control channel off Unix sockets first; it blocks every other Windows step.
- Keep the window talking to the daemon only through that channel, so the UI can be replaced without touching
  the daemon.
