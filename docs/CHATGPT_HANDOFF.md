# Orbit: handoff notes for another AI assistant (ChatGPT)

Read these together: `docs/PROJECT_RULES.md` (assistant rules), `docs/CONTEXT.md` (owner's context), this file (state of the code), and the images in `docs/design/`.

Orbit is a personal Android <-> Linux desktop app inspired by KDE Connect. Personal use only, no accounts, no cloud, no analytics. Repo: https://github.com/8mno/Orbit

## Ground rules (from the project instructions)
- Use the real files in the repo as the source of truth. Never invent files, APIs, crates or dependencies. If a file is missing from what you were given, ask for it.
- Give complete, working files with exact paths. No placeholders. Do not claim code is tested unless it was run.
- Preserve working functionality. Do not rewrite unrelated files.
- Be direct, no long essays, no piles of alternatives.
- Do not copy KDE Connect code or branding. It is reference only (GPL). Keep license headers if anything is ever adapted.

## Environment
- Desktop: Linux Mint 21.3 XFCE (X11), x86_64, Intel Core 2 T5600 @ 1.83 GHz, 2.4 GiB RAM, 5.2 GiB swap. Very weak: keep CPU and RAM tiny, never build on this machine.
- Phone: Tecno Pova 6 Pro 5G, Android 15 (HiOS aggressively kills background apps).
- All builds happen in GitHub Actions. CI is the only real test environment.

## Packaging (important)
- The desktop app is NOT an AppImage. It is a native Rust binary (`orbitd` daemon + `orbitctl` CLI), shipped as a `.deb` for Mint, with XDG autostart. AppImage is optional much later, not planned.
- Android ships as an APK (debug now, signed release later).

## Architecture (Orbit Link v1, Orbit's own protocol, NOT compatible with KDE Connect)
- Packets: JSON lines `{id, type, body}`, max 256 KB.
- TLS 1.3 only, mutual auth with self-signed EC P-256 certs. Verifiers accept any cert after checking signatures; the app pins the SHA-256 fingerprint. Device ID = first 32 hex digits of the fingerprint.
- Fixed roles: desktop listens (TCP 17160), phone connects.
- Packet types so far: `orbit.identity` (desktop -> phone: deviceId, deviceName, protocolVersion, paired), `orbit.pair` (action request|accept|reject), `orbit.ping`.
- Pairing needs both sides to accept. Verification code = first 4 bytes of SHA-256("orbit-pair-v1:" + low + ":" + high) over sorted lowercase-hex fingerprints, shown as XXXX-XXXX. 60 s pairing timeout, 30 s idle timeout for unpaired peers, one pending request at a time.
- Desktop: Rust workspace in `desktop/` (orbit-core, orbit-net, orbitd, orbitctl). tokio current_thread, rustls 0.23 (ring), tokio-rustls 0.26, rcgen 0.13, sha2, serde_json. Control socket at `$XDG_RUNTIME_DIR/orbit.sock`, config in `~/.config/orbit`.
- Android: Kotlin + Jetpack Compose Material3 in `android/`, package `app.orbit.android`, Keystore EC key, minSdk 29, targetSdk 35, compileSdk 37.

## Status
- Phase 0 (repo, CI, branding) merged to `main`.
- Phase 1a (desktop core + TLS), 1b (Android app skeleton + TLS client), 1c (pairing, both sides): built, CI green, on branches `phase-1a`, `phase-1b`, `phase-1c`. Not merged to `main`. Not yet tested on real devices.
- Next: 1d = GTK status window, `.deb` + autostart, ping polish.
- Later: mDNS discovery, reconnect + foreground service, file/link/text sharing, clipboard, battery/status, notification sync, remote input (X11), QR pairing.

## Known unverified risks
Keystore certificate parsing by rustls/webpki, Conscrypt TLS 1.3 client-auth signing, HiOS background killing, `orbitd` idle RAM on the Core 2.

## UI/UX target (mockups in `docs/design/`)
Files in `docs/design/`:
- `mobile-ui-mockup.png`: Android home screen target.
- `desktop-ui-mockup.png`: desktop window target.
- `logo-icon.png`: canonical square icon (planet + ring + star, wordmark below).
- `logo-banner.png`: canonical horizontal banner.
- `logo-banner-glow-offsystem.png`: older glowing banner, NOT part of the brand system (glow is against the rules); do not use.
- `branding/orbit-mark.svg` is a simplified redraw of the mark, an approximation of the original logo.
- Dark UI, purple/violet accents. Tokens: bg #07060D, surface #100D1C, raised #181428, border #2A2342, accent #8B5CF6, accent-light #B794FA, accent-deep #4F46E5, text #EDEAF7, muted #9B96B3. Online/connected status is green.
- Mobile home: header with logo + "Orbit" + tagline; "This Device" card (name, online, battery); Connected Devices list; Quick Actions grid (Send Files, Share Link, Sync Clipboard, Send Text, Control Phone, View Notifications); Device Info (Android version, battery bar, storage bar); Recent Activity; bottom nav Home / Features / Stats / Devices.
- Desktop window: left sidebar (Home, File Transfer, Clipboard, Notifications, Remote Control, Battery, Settings, About), top status bar ("Connected, both devices are online"), welcome header, two device cards, Recent Activity with Clear All, right column with Quick Actions and Device Info, footer with "Connected over Wi-Fi" and latency.

### Deviations from the mockups (deliberate, because of the project rules and the old PC)
- No full-window planet/wave wallpapers, glow effects or heavy gradients on the desktop: flat surfaces only. They cost CPU/RAM on a Core 2 and the brand rules say to avoid excess gradients.
- Desktop UI toolkit must be lightweight (GTK3), not Electron/web.
- Build screens only when their backend exists. Stats, Remote Control, Battery, etc. stay hidden or disabled until implemented; do not show fake data (the mockups' "78%", "42.7 GB", activity entries are placeholders).
- The mockup's iOS-style status bar is ignored; use normal Android system bars.
