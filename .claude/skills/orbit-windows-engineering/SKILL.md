---
name: orbit-windows-engineering
description: Use when changing Orbit's Windows build - the Windows window, PowerShell-based features, Inno Setup installer, the build-windows.ps1 pipeline, update flow, or Windows-specific behaviour of orbitd.
---

# Orbit Windows engineering

`docs/CROSS_PLATFORM.md` has the porting table (control channel, clipboard, input, notifications, capture, packaging) and says what is done; read it and check it against the code, since parts have moved.

## Files

- `desktop/windows/orbit-win.py` (about 655 lines) and `test_update.py`; packaged with PyInstaller by `scripts/build-windows.ps1`.
- `packaging/windows/orbit.iss` (Inno Setup; starts Orbit after a silent install, see `.10x/adrs/001-reopen-after-update.md`).
- `desktop/crates/orbitd/src/powershell.rs`, plus any `cfg(windows)` paths in the other daemon modules. Search for them (`grep -rn 'cfg(windows)\|cfg(target_os' desktop/crates`) rather than assuming which features have one.
- CI: `desktop.yml` jobs `windows-core` (protocol and TLS crates test, daemon build) and `windows-app` (service answers `orbitctl status`, update tests, window `--selftest`, installer and zip build); `release.yml` job `windows`. All are `continue-on-error: true`.

## Standards

- The daemon, `orbitctl` and the protocol crates stay buildable on `windows-latest` with `--locked`.
- Config lives under `%APPDATA%\Orbit`. The control channel is loopback TCP plus a secret ticket, not a Unix socket.
- PowerShell is invoked with argument arrays and `-NoProfile`; untrusted text is never interpolated into a script string.
- Only claim Windows behaviour that CI executed. A real desktop session (clipboard, input, notifications, toast, installer UX) is not exercised by CI; say so.
- The Windows jobs are advisory today. A PR must not make them newly fail without saying so in its description.

## Prohibited

Windows-only code that breaks the Linux build. Shipping an installer step that needs admin rights without need. Claiming support for Windows versions that were not tested.
