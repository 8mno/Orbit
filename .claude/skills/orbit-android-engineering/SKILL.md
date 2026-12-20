---
name: orbit-android-engineering
description: Use when changing Orbit's Android app under android/ - Kotlin, Jetpack Compose, foreground service, permissions, notification listener, accessibility service, clipboard, discovery, updater, Gradle config, or Android unit tests.
---

# Orbit Android engineering

## Facts from `android/`

Package `app.orbit.android`. Kotlin 2.4.21, Android Gradle Plugin 9.5.3, Compose with Material3, `minSdk = 24`, `targetSdk = 35`, `compileSdk = 37`, Kotlin JVM target 17 (CI builds with Temurin 21). Version code comes from `-PbuildNumber`; CI computes it from `VERSION` and the release tags. The APK that CI publishes is the `debug` build type, signed with a key supplied as CI secrets (there is no separate release build type); without it the debug key is used and the app cannot update an installed Orbit.

Structure: `core/` (Packet, PacketReader, Pairing), `link/` (LinkController, OrbitLink, OrbitSession, TrustStore, Identity, DesktopDiscovery, backup, clipboard images), `ui/` (Compose screens, theme), `notifications/` (NotificationListenerService), `remote/` (AccessibilityService), `mirror/` (screen capture), `pcscreen/` (H.264 decode), `update/`. `OrbitConnectionService` is the foreground service. `BootReceiver` reconnects after boot and after an update.

## Standards

- Android-native behaviour stays native. Do not push Rust into code that needs Android APIs. Shared protocol rules are kept identical to the Rust side by tests, not by FFI.
- The owner's phone runs HiOS, which kills background apps aggressively. Treat the foreground service, battery-optimisation prompts and reconnection backoff as core behaviour.
- Every sensitive capability is opt-in with a visible state: notification access, accessibility service, screen capture. No capture or transmission of screen contents by the accessibility service.
- Threading: no blocking I/O on the main thread; coroutines are cancelled on disconnect; a dead socket must not crash a status coroutine (a past bug).
- `LinkController.kt` is about 1,780 lines and one task at a time may edit it. New logic goes into new classes, not into it, unless the task is the split.
- Compose: reuse `OrbitComponents.kt` and `theme/Theme.kt`; palette lives in `docs/CHATGPT_HANDOFF.md`.

## Tests and proof

`./gradlew testDebugUnitTest assembleDebug` from `android/` is the CI gate (`build` (workflow Android)). Lint runs but does not block. Unit tests live in `android/src/test/java/app/orbit/android/**`. Local Gradle availability in the agent environment is unconfirmed; if it cannot run, say "not run locally, proven by CI only".

## Prohibited

Adding permissions without an ADR and a user-visible explanation. Logging notification contents or clipboard data. Claiming behaviour on HiOS without the owner's confirmation.

## Good and bad

- Good: a new `link/ReconnectPolicy.kt` (hypothetical file) with a unit test, called from `LinkController`.
- Bad: another 300 lines inside `LinkController.kt`.
- Good: notification forwarding skips group summaries and repeats, with a test.
- Bad: forwarding every notification including the user's private message text with no per-app filter.
