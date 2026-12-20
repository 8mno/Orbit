---
name: orbit-linux-engineering
description: Use when changing Orbit's Linux desktop integration - systemd user service, autostart, .deb and AppImage packaging, Debian source package, orbit-doctor, xclip, xdotool, notify-send, X11 behaviour on Linux Mint XFCE.
---

# Orbit Linux engineering

Target: Linux Mint 21.3 XFCE on X11 (Ubuntu 22.04 base), x86_64, low-powered. CI builds on `ubuntu-22.04`. Do not build on the owner's PC; GitHub Actions is the build environment.

## Files

- `packaging/orbitd.service`: systemd user service. Already hardened (`NoNewPrivileges`, `ProtectSystem=full`, `PrivateTmp`, `RestrictAddressFamilies=AF_UNIX AF_INET AF_INET6`, and others). Keep or tighten; do not loosen without an ADR.
- `packaging/orbit.desktop`, `orbit-appimage.desktop`, `AppRun`, `orbit-doctor` (exit 0, 1, 2; options `--packages`, `--required`), `control`.
- `debian/` (source package) and `scripts/build-deb.sh`, `build-appimage.sh`, `build-debian-source.sh`. `debian/control` runtime Depends: python3, python3-gi, gir1.2-gtk-3.0, systemd, xclip, libnotify-bin, xdotool; Recommends: qrencode, GStreamer plugins, ffmpeg.
- Daemon features that call tools: `orbitd/src/{clipboard,notification,remote_input,screen}.rs`.
- Window: `desktop/ui/orbit-ui.py` (GTK3 via PyGObject; no Electron or browser runtime).

## Standards

- A new runtime tool is added in three places: `debian/control`, `packaging/orbit-doctor`, and the AppImage's check, so the owner sees a clear "missing on this computer" message instead of a silent failure.
- Under the systemd user service there may be no `DISPLAY`; the code already has a fallback. Keep it working.
- X11 only for input and capture today; do not assume Wayland works.
- Packaging changes are proven by the `check` (workflow Desktop) job: it builds the `.deb`, lists its contents (`/usr/bin/orbit-ui`, `orbitd.service`, `orbit.desktop`, `orbit-doctor`) and builds and extracts the AppImage. Extend those assertions when adding files.
- Idle CPU and RAM matter more than features.

## Prohibited

`curl | sh` installers. Writing outside the user's home and package-managed paths at runtime. Root-only operations in the daemon.

## Good and bad

- Good: a new tool (say `wmctrl`) is added to `Depends:`, checked by `orbit-doctor`, and asserted in the CI package-content step.
- Bad: call a new tool that is not packaged and let it fail silently.
