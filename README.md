# Orbit

A personal cross-device app that connects an Android phone and a Linux desktop over the local network: file and link sharing, clipboard, notifications, battery status and remote input.

Orbit is inspired by KDE Connect but is its own project with its own protocol (Orbit Link) and interface. It is built for personal use on Linux Mint 21.3 (XFCE) and Android 15.

## Status

Phase 0: repository skeleton. The protocol crate (packet type and framing) and an empty Android app with the Orbit theme exist. Nothing connects yet.

## Layout

| Path | Contents |
|---|---|
| `desktop/` | Rust workspace. `crates/orbit-core`: Orbit Link packet type and newline-delimited JSON framing |
| `android/` | Kotlin + Jetpack Compose app (`app.orbit.android`) |
| `branding/` | Orbit mark (SVG) |
| `.github/workflows/` | CI: desktop checks and tests, Android debug APK |

## Build

Desktop (needs Rust):

```
cd desktop
cargo test
```

Android (needs JDK 17+ and the Android SDK, platform 37):

```
cd android
./gradlew assembleDebug
```

CI builds both on every push. The debug APK is attached to each Android workflow run as the `orbit-debug-apk` artifact.
