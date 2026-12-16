# ADR-001: Reopening Orbit after an update

**Status:** Accepted
**Date:** 2026-12-15
**Feature:** auto-reopen-after-update
**Author:** 10x-Team (Architect + Staff Engineer)

## Context
Orbit updates itself on Android (APK handed to Android's installer), Linux (`orbit-ui.py`: AppImage swap or `.deb` through pkexec) and Windows (silent Inno Setup run). The owner wants the app to reopen when an update completes.
- Windows: `packaging/windows/orbit.iss` already starts Orbit after a silent install (`Check: WizardSilent`). No change.
- Linux: the update finished with a "Restart Orbit" button that waited for a click.
- Android: Android kills the app during the install. `BootReceiver` already receives `MY_PACKAGE_REPLACED` but only reconnects the service. Since Android 10, a background app cannot start an activity; a system broadcast like `MY_PACKAGE_REPLACED` is not an exemption, a notification tap is.

## Decision
- Linux: after a successful update, `update_done` schedules `restart_orbit` two seconds later (`RESTART_DELAY_SECONDS`). The manual button stays as the fallback if the restart fails.
- Android: on `MY_PACKAGE_REPLACED`, `BootReceiver` calls `announceUpdated`, which posts a high-importance "Orbit updated, tap to open" notification. One tap reopens Orbit.
- Windows: unchanged.

## Alternatives Considered
| Alternative | Pros | Cons | Why Not |
|-------------|------|------|---------|
| Android: `SYSTEM_ALERT_WINDOW` so the receiver can start the activity | Fully automatic | Extra sensitive permission; Android 15 narrowed related exemptions; untested on Tecno HiOS | Owner chose notification only |
| Android: full-screen intent | Opens over the screen | Restricted to calling and alarm apps on Android 14+ | Unreliable |
| Linux: restart immediately with no delay | Faster | The "Updated" message is never seen | Two seconds keeps feedback |

## Consequences
### Positive
- No new permission or dependency; works the first time the new version is installed.
### Negative
- Android needs one tap; it cannot be fully automatic without the overlay permission.
- The update notification is shown even in quiet mode, because it follows an action the owner just took.
### Risks
- Notification permission denied: nothing is shown and Orbit stays closed until opened by hand.
- Android and Linux behaviour not yet run on a device.

## Dependencies
- Android `POST_NOTIFICATIONS` (already declared); `MY_PACKAGE_REPLACED` receiver (already declared).
