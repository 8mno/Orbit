# SDE: auto-reopen-after-update

Built (branch `auto-reopen-after-update`, not committed or pushed):
- `android/src/main/java/app/orbit/android/update/UpdatedNotice.kt` (new)
- `android/src/main/java/app/orbit/android/BootReceiver.kt` (one call added)
- `desktop/ui/orbit-ui.py` (`RESTART_DELAY_SECONDS`, auto restart in `update_done`)

Checked: `py_compile` of `orbit-ui.py` passes.
Not checked: Android build (no SDK here, CI builds it), Android behaviour on the Tecno phone, Linux window (PyGObject unusable in the sandbox).
Deviations from plan: none. Tech debt: no unit test for the notification (needs a Context).
