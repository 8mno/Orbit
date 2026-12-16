# Architect: auto-reopen-after-update

- Scope: Android and Linux change; Windows already reopens (orbit.iss, `Check: WizardSilent`).
- Android component: `update/UpdatedNotice.kt` (`announceUpdated(context)`), called from `BootReceiver` on `MY_PACKAGE_REPLACED` only. Own channel `orbit_update_finished` (importance high), notification id 17162, expires after 10 minutes.
- Linux component: `update_done(..., restart=True)` in `desktop/ui/orbit-ui.py` calls `restart_orbit` through `GLib.timeout_add_seconds`.
- Failure modes: no notification permission (silent, stays closed); `execv` failure on Linux (existing notice tells the user to reopen by hand).
- See ADR-001.
