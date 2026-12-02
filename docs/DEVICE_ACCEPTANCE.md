# Orbit real-device acceptance

Run this checklist on the owner's Linux Mint 21.3 XFCE desktop and Android 15 Tecno phone. A CI-green build is not a substitute for these checks.

## Before testing

- Install the latest CI-generated Debian package on Linux Mint.
- Install the matching CI-generated debug APK on Android.
- Connect both devices to the same non-guest Wi-Fi network.
- Confirm the router does not enable client/AP isolation.
- Keep the desktop daemon running: `systemctl --user status orbitd.service`.
- Confirm the desktop TCP listener: `ss -ltnp | grep 17160`.

## Discovery

1. Open Orbit on Android and wait up to 30 seconds.
2. Confirm the Linux desktop appears under “Nearby Orbit desktops”.
3. Confirm the discovered port is 17160.
4. Select the desktop and tap Connect.
5. Confirm the desktop identity name and fingerprint match the expected paired desktop.
6. If the desktop is not discovered, run `avahi-browse -rt _orbit._tcp` on Linux and check that UDP 5353 multicast is allowed on the LAN.

## Pairing and transport

1. On a first connection, verify that Orbit requires a pairing request.
2. Compare the eight-digit verification code on phone and desktop.
3. Accept on both devices only when the codes match.
4. Confirm the phone reaches Connected and desktop `orbitctl status` lists the paired phone.
5. Disconnect, reconnect, and confirm the existing trust is reused without asking to pair again.
6. Reject a new/unpaired device and confirm it is not added to the trust store.

## Reconnection

1. Keep Orbit connected.
2. Disable Wi-Fi on one device for 15 seconds, then re-enable it.
3. Confirm Android shows Reconnecting and returns to Connected without another pairing.
4. Repeat by restarting `orbitd.service`.
5. Explicitly tap Disconnect and confirm the foreground notification disappears and no automatic reconnect starts.

## Background service

1. Connect Orbit and confirm the ongoing “Orbit is running” notification appears.
2. Press Home and leave the app backgrounded for at least five minutes.
3. Confirm the desktop connection remains usable.
4. Lock the phone for five minutes and repeat.
5. On HiOS, set Orbit battery usage to Unrestricted / allow background activity if the OS kills it; repeat after a reboot.
6. Confirm tapping Disconnect removes the ongoing notification.

## Record results

For each step, record Pass / Fail / Not tested, Android build number, Linux kernel version, router model, and relevant daemon logs. Do not report a failed or untested step as verified.


## File transfer (PR #6)

1. From Android, choose a small file and send it to the desktop.
2. Confirm it appears under `~/Downloads/Orbit/` with the expected name and byte-for-byte content.
3. Send a file larger than 128 KiB to exercise multiple chunks.
4. Send a zero-byte file and a file with a duplicate name; confirm collision-safe naming.
5. From Linux, run `orbitctl status` and copy the phone's device ID, then run `orbitctl send-file <device-id> "/path/to/test file.bin"`.
6. On Android, approve the incoming offer and choose a destination. Confirm the saved file matches the original.
7. Reject a desktop-originated offer and confirm the CLI reports rejection and no partial file remains.
8. Interrupt Wi-Fi during a transfer. Confirm the incomplete file is discarded and the connection can reconnect.
9. Repeat with insufficient phone storage and insufficient desktop storage if practical.

Record the source/destination sizes and SHA-256 values. Do not mark transfer as verified solely because the UI reported completion.


## Clipboard synchronization (Phase 2.3)

1. On Android, copy a short text string and use Orbit's Send clipboard action.
2. Confirm Linux Mint's clipboard contains the exact text.
3. On Linux, copy a different string and run `orbitctl send-clipboard <device-id>`.
4. Confirm Android's clipboard contains the desktop text.
5. Try empty and greater-than-128-KiB clipboard content; confirm the UI/CLI reports a clear error and does not truncate silently.
6. Confirm clipboard content is not sent until the user explicitly requests it.

## Notification forwarding (Phase 2.3)

1. Open Orbit's Notification sync panel and enable Notification Access in Android settings.
2. Generate a notification from another app.
3. Confirm Linux Mint shows it through the desktop notification daemon.
4. Disable Notification Access and confirm new notifications stop forwarding.
5. Confirm Orbit's own foreground-service notification is not forwarded back to the desktop.

## Device telemetry (Phase 2.3)

1. Connect and pair the phone.
2. Run `orbitctl status` on Linux and inspect the device status entry.
3. Compare phone model, Android version, battery percentage, charging state, and storage totals with Android Settings.
4. Wait at least one minute and confirm the update timestamp advances.
5. Confirm the Android screen shows desktop OS information and optional desktop battery status.
6. Disconnect and confirm the last report remains timestamped rather than being presented as live.


## Remote control (Phase 2.4)

1. Confirm remote input is disabled by default with `orbitctl status`.
2. From Android, try the touchpad before enabling desktop remote input; Linux must reject it.
3. Run `orbitctl remote-enable` on Linux and confirm `orbitctl status` reports enabled.
4. On Android, drag and tap the touchpad; verify pointer movement and clicks on the Linux X11 desktop.
5. Test right click, bounded scroll, Enter, Escape, Backspace, and text entry.
6. Run `orbitctl remote-disable` and confirm phone-originated input stops immediately.
7. Enable Orbit under Android Accessibility settings.
8. From Linux, test `orbitctl remote <device-id> back`, `home`, `tap <x> <y>`, and `text <message>`.
9. Disable the AccessibilityService in Android settings and confirm desktop-originated commands fail safely.
10. Restart the Linux daemon and confirm remote input returns to disabled.
11. Verify no screen contents are captured or transmitted and no remote action works from an unpaired device.


## Desktop-to-phone notifications

1. Grant Orbit Android notification display permission.
2. Run `orbitctl notify <device-id> "Orbit test" "Hello from Linux"`.
3. Confirm Android displays the notification and that it is not forwarded back to Linux as a loop.
4. Revoke Android notification permission and confirm Orbit reports the notification could not be displayed.
