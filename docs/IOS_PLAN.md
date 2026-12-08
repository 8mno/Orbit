# iOS support: feasibility and plan

Status: **not started.** There is no iPhone or Mac available for testing, and I cannot test iOS code in this
environment, so nothing is written yet. This page records what is possible, so the work can start the day a device exists.

## What iOS can and cannot do for Orbit

| Orbit feature | iOS | Why |
| --- | --- | --- |
| Discovery and pairing (mDNS, TLS 1.3, pinned certificate) | Yes | `NWBrowser` and `NWConnection` with a custom TLS identity; needs the Local Network permission |
| Send and receive files | Yes, while the app is open | `UIDocumentPicker`, Files app, share extension |
| Send text and links, share sheet | Yes | Share extension (runs briefly, then hands off to the app) |
| Clipboard sync | Only while the app is in front | iOS 16+ shows a paste prompt and blocks background reads |
| Battery and storage to the PC | Yes, while connected | `UIDevice`, file system attributes |
| See and control the PC screen | Yes, while the app is open | VideoToolbox decodes the same H.264 stream; touches map to the existing `clickat` and `moveto` packets |
| Touchpad, keys, shortcuts, media keys on the PC | Yes, while the app is open | Same packets as Android |
| Phone screen mirroring to the PC | Possible, heavy | A ReplayKit broadcast extension (limited to roughly 50 MB of memory) |
| Phone notifications on the PC | **No** | iOS has no API for reading other apps' notifications |
| Reply to notifications from the PC | **No** | Same reason |
| PC controls the phone (taps, typing) | **No** | iOS has no accessibility injection for third-party apps |
| Find my phone ringing from the PC | **No** when the app is suspended | No way to wake the app and play sound; only Apple's own Find My can do this |
| Media control of the iPhone from the PC | **No** | No access to the system now-playing session |
| Always-on background link | **No** | iOS suspends the app shortly after it leaves the screen, so the connection drops and must be re-opened |

In short: iOS can be a good controller (touchpad, PC screen, file sending) but never the always-connected companion that
Android is.

## What it takes

- A Mac with Xcode to build and debug. The CI could build an unsigned app on a GitHub macOS runner, but installing on a
  real iPhone still needs signing: a free Apple ID (the install expires after 7 days) or a paid developer account (about
  99 USD a year, one year of validity and TestFlight).
- An iPhone for testing. The simulator cannot test Local Network permissions or real Wi-Fi behaviour.
- Swift and SwiftUI. Nothing from the Kotlin app can be reused except the protocol, which is language independent:
  `docs/FILE_TRANSFER_PROTOCOL.md` and the packet list in `docs/CONTEXT.md`.

## Suggested phases (once a device exists)

1. **Link:** TLS 1.3 client with a self-signed identity in the Keychain, pairing, ping, reconnect when the app opens.
2. **Files and text:** send and receive, share extension, a received-files folder inside the app.
3. **Controller:** touchpad, keys, shortcuts, media keys, PC screen viewing.
4. **Optional:** phone screen mirroring through a broadcast extension.

Nothing on the PC needs to change for phases 1 to 3.
