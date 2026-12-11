# Orbit UI/UX Specification

Status: draft for review. Nothing in this document is implemented by the PR that adds it.
Reference: `docs/design/` mockups plus the combined desktop + Android master image (`PC_and_Mobile_UIUX_all_in.png`).

## 0. What the master image establishes (and where this spec departs from it)

Taken from the image as fixed:
- Dark navy/black base with violet accent, rounded cards with a subtle violet border, planet-ring Orbit mark, "Connected. Together." tagline and version in the sidebar footer.
- Desktop: left sidebar (Home, File Transfer, Clipboard, Notifications, Remote Control, Battery, Settings, About Orbit), green "Connected - Both devices are online" header strip, hero with the two device cards (**This Device** tag marks the local device), Quick Actions grid (Send Files, Share Link, Sync Clipboard, Send Text, Control Phone, View Notifications), Device Info card, Recent Activity with Clear All.
- Desktop sub-windows: Settings (General, Appearance, Devices, Features, Notifications, Privacy, About), File Transfer (Send / Receive tabs, drop zone, "Supports all file types - Max size: 10 GB", Send Files button), Clipboard ("Clipboard Synced!" confirmation), Notifications list with unread dot and "View All".
- Android: top bar with menu icon, Orbit logo, gear; "This Device" card with battery; Connected Devices (count chip); Quick Actions 2x3; Device Info; Recent Activity with See All; bottom nav **Home, Features, Stats, Devices**.
- General settings rows: Launch on startup, Minimize to tray, Language, Check for updates (each with helper text and switch/dropdown).

Where this spec improves on it:
- The sidebar gains a **Devices** entry (pairing and device management need a first-class home); in the image they are only reachable by the device card chevron.
- "Battery" is expanded into **Battery & Status** (3.8) since storage, connection and stats belong with it.
- Android's **Features** tab is the hub that opens Files, Clipboard, Notifications, Remote, Share; **Stats** is the Battery & Status screen; both keep the image's names.
- Added what the image omits: pairing, onboarding, progress, history, errors, confirmations, empty states, About page, permission handling.
- The image's 10 GB limit and tray icon are treated as targets that need checking on the real hardware (section 10).

Legend used for every screen: **Exists** (already in the app), **Partial** (some of it exists), **New**.

---

## 1. Design system (shared by both platforms)

### 1.1 Principles
1. Utility first: every screen answers "what is connected, what can I do, what just happened".
2. Same vocabulary, platform-native layout. Desktop uses a sidebar and wide cards; Android uses bottom navigation, full-width lists and bottom sheets.
3. One accent (violet). Colour carries status only: green online, amber warning, red error.
4. Calm: no decorative gradients, animation limited to progress, state changes and sheet/dialog transitions (150-200 ms).
5. Light on resources: no blur, no shadows beyond a 1 px border, no animated backgrounds (old desktop hardware).

### 1.2 Colour tokens (already in `Theme.kt` and the GTK CSS)

| Token | Value | Use |
|---|---|---|
| background | #07060D | window / screen |
| surface | #100D1C | cards, sidebar |
| surfaceRaised | #181428 | dialogs, sheets, hover, inputs |
| border | #2A2342 | 1 px card and divider lines |
| accent | #8B5CF6 | primary buttons, selection, progress |
| accentLight | #B794FA | links, active icon, focus ring |
| accentDeep | #4F46E5 | pressed state |
| accentStrong | #7C3AED | fill behind white text: primary buttons, selected tabs (white on it is 5.7:1; white on accent is only 4.2:1) |
| text | #EDEAF7 | primary text |
| textMuted | #9B96B3 | secondary text, captions |
| online | #34D399 | connected, success |
| warning | #FBBF24 | needs attention |
| error (new) | #F87171 | failures, destructive actions |

Contrast: text on background and on surface passes WCAG AA; textMuted is for secondary text of 12 sp / 12 px and above only. Text on a filled accent uses accentStrong with white, never accent. Disabled button text stays at 4.5:1 or better so it can still be read. Desktop keyboard focus is a 2 px accentLight outline.

### 1.3 Typography
- Android: Roboto (system default), desktop: system sans (Cantarell/Ubuntu on Mint). No bundled fonts.
- Scale (px desktop / sp Android): Display 28, Title 20, Section 16 semibold, Body 14, Caption 12. Monospace only for fingerprints and file paths.

### 1.4 Spacing, shape, size
- 4-pt grid: 4, 8, 12, 16, 24, 32.
- Radii: card 14, button 10, chip/pill 999, dialog 16, avatar circle.
- Card padding 16; page padding 24 desktop, 16 Android.
- Minimum touch target 48 dp (Android), minimum click target 32 px (desktop).
- Desktop window: min 900x600, default 1000x680, sidebar 220 px fixed.

### 1.5 Icons
One outline icon set at 1.5 px stroke, 20 px (desktop) / 24 dp (Android), monochrome, tinted by token. Android draws them from `OrbitIcons.kt` (own 24 dp outline paths, no icon dependency); desktop uses the GTK symbolic icons that map to the same meaning. Text glyphs (arrows, dots, ticks) are never used as icons. Icon vocabulary (identical meaning on both): home, file/send, clipboard, bell, remote (mouse), battery/status, devices, settings, info, link, text, check, warning, error, refresh, trash, lock.

Brand: `branding/orbit-mark.svg` (ring + dot). Used in the Android Home header (`OrbitIcons.Mark`), the desktop sidebar and window icon (`orbit` icon), onboarding, About, launcher icon and tray.

### 1.7 Shared components

| Component | Variants / states |
|---|---|
| Button | primary (accent fill), secondary (border), text, destructive (error); disabled, loading (spinner replaces label, width kept) |
| Card | default, interactive (hover/press), status (left 3 px colour bar) |
| Status pill | Connected (green), Connecting (amber, pulsing dot), Offline (muted), Needs attention (amber), Error (red) |
| Avatar | device photo or initial on accentDeep; 40, 56, 96 sizes; 8 px online dot |
| List row | icon/avatar, title, subtitle, trailing action; swipe actions on Android |
| Progress | linear bar with percent, speed, ETA, cancel; indeterminate when unknown |
| Toggle row | title, helper text, switch |
| Dialog | title, body, up to 2 buttons (confirm on the right); destructive confirms name the object |
| Snackbar / toast | one line, optional action ("Undo", "Retry"); 4 s |
| Empty state | 64 px outline icon, one sentence of what this is, one primary action |
| Error banner | inline strip at top of a page with message and action; never a modal for recoverable errors |
| Input | label above, helper below, error text replaces helper |

### 1.8 Platform adaptation rules
- Desktop: persistent sidebar, multi-column cards, hover states, keyboard shortcuts, drag-and-drop files, right-click context menus, optional tray icon.
- Android: bottom navigation (4 items), top app bar with title and overflow, bottom sheets instead of side panels, system share-sheet entry, system file/photo pickers, notifications and a persistent foreground notification.
- Same wording, same order of fields, same status colours everywhere.

### 1.9 Accessibility
Every control has a text label or content description; full keyboard navigation on desktop (Tab order = reading order, visible 2 px accentLight focus ring); no information by colour alone (status pills always carry text); Android respects font scale up to 200 %.

---

## 2. Navigation

### 2.1 Desktop (GTK window, sidebar)

| Sidebar item | Screen | Status |
|---|---|---|
| Home | 3.3 Home | Exists |
| File Transfer | 3.4 | Partial (send exists, inside Devices) |
| Clipboard | 3.5 | Partial (send only) |
| Notifications | 3.6 | Partial (mirror only, no list) |
| Remote Control | 3.7 | New |
| Battery | 3.8 Battery & Status | Partial (on Home) |
| Devices | 3.9 | Exists |
| Settings | 3.10 | Partial |
| About Orbit | 3.11 | New |

Order: Home, File Transfer, Clipboard, Notifications, Remote Control, Battery, Devices, Settings, then a separator and About Orbit with the logo, version and "Connected. Together." footer (as in the image). Top strip: connection status ("Connected - Both devices are online" / "Connecting..." / "Phone offline") with Wi-Fi and moon (do not disturb) icons. Active item: filled accent pill as in the image.

### 2.2 Android (bottom navigation + top bar)

| Tab | Content |
|---|---|
| Home | This Device card, Connected Devices, Quick Actions, Device Info, Recent Activity (3.3) |
| Features | hub list: File Transfer, Clipboard, Notifications, Remote Control, Share Link / Send Text (3.4-3.7, 3.12) |
| Stats | Battery & Status (3.8) |
| Devices | list, pairing, detail (3.9) |

Top bar: menu icon (drawer with Settings, About Orbit, Check for updates, Help), Orbit logo, gear (Settings, 3.10). Each Features item pushes a full screen with a back arrow. The Android share sheet adds an "Orbit" target for files, text and links (3.4, 3.12).

### 2.3 Rule: nothing is a dead end
Every card and button in the mockup maps to a screen below. A feature that is not built yet shows its screen with a disabled primary action and the line "Coming soon" instead of being hidden, until the phase that implements it.

---

## 3. Screens

Each screen lists layout, states, interactions, and data source. "Daemon" is `orbitd` (desktop) or `LinkController` (Android).

### 3.1 First run / requirements (Android: New, desktop: Partial)

**Android onboarding** (3 pages, skippable after page 1):
1. Welcome: mark, "Orbit connects your phone and PC on your own network. Nothing leaves your Wi-Fi." Button: Get started.
2. Permissions, one row each with status tick and "Allow" button: Notifications (post), Notification access (mirror to PC), Files (receive into Downloads/Orbit - no permission needed on Android 15, row shows "Ready"), Accessibility (only needed for PC control, optional), Battery optimisation exemption (recommended), Install unknown apps (only for updates). Required rows are marked; optional ones say "Later" is fine. Existing `SetupChecks` supplies the status.
3. Find your PC: runs discovery; list of found PCs; manual address entry link. Leads into 3.2.

**Desktop first run**: if `orbitd` is not running or packages are missing (xclip, xdotool, notify-send), a full-width banner on Home lists what is missing with the exact `apt install` command and a Copy button (exists as the "missing-package card"). If no device is paired, Home shows the pairing empty state (3.2).

### 3.2 Device pairing (Partial)

Flow, same steps both sides:
1. **Discover**: list of nearby devices (name, model, "on this network"). Refresh button. Empty state: "No devices found. Make sure both are on the same Wi-Fi." with Enter address manually and Troubleshoot links.
2. **Request**: selecting a device sends `orbit.pair`. Both sides show a dialog with the same 6-digit verification code derived from the two certificate fingerprints, "Confirm this code matches on the other device".
3. **Confirm**: buttons Pair / Cancel on both sides; waiting state "Waiting for other device..." with Cancel.
4. **Result**: success screen with both avatars joined by a line, "Paired with <name>", Done. Failure variants below.

Errors: code mismatch ("Codes don't match - pairing cancelled"), timeout after 60 s, other side declined, certificate changed for an already paired device (warning dialog, see 5.2), network lost.

Android: full-screen flow. Desktop: modal dialog over Devices.
Data: existing pairing + TLS fingerprint storage. New: the short code derivation shown in UI (display only, same hash both ends).

### 3.3 Home (Exists)

Desktop layout (matches the image):
- Header strip with connection status; hero with Orbit mark and "Your devices are connected and ready to go."
- Two device cards side by side: this PC (tagged "This Device", OS and desktop) and the paired phone (model, Android version, Online status, chevron to its detail page, 3.9).
- Quick Actions grid (6): Send Files, Share Link, Sync Clipboard, Send Text, Control Phone, View Notifications. Each opens the screen named in sections 3.4-3.7 and 3.12.
- Device Info card for the phone: photo, model, OS, battery bar, storage bar; collapsible.
- Recent Activity (last 8 from `StatusReply.activity`) with Clear All (confirmation) and a live Transfers strip when something is sending.
- Update card when a release is newer (exists).

Android layout:
- This Device card (phone photo, name, Online, battery) with chevron to Stats.
- Connected Devices card with count chip: paired PC row (thumbnail, name, status, OS), chevron to its detail; Connect/Disconnect.
- Quick Actions 2x3 grid, same six as desktop but Control Phone is replaced by **Use as touchpad** (phone-side meaning of remote control) and Share Link/Send Text use the system keyboard/share sheet.
- Device Info and Recent Activity with See All.
- Update card.

States: Connected, Connecting (pill pulses, actions disabled), Offline (hero greyed, "Reconnect" primary), Not paired (empty state, 3.2), Daemon not running (desktop only, banner with Start button that runs `orbitd`).
Interactions: tap an activity row to open the item (file location, clipboard text copy, notification).

### 3.4 File Transfer (Partial)

Layout desktop: three tabs - Send, Receive, History.
- **Send tab**: large drop zone ("Drop files here or choose"), Choose files button, Choose folder (New, sends as multiple files), target device selector when more than one paired. Below: the queue.
- **Queue / progress rows** (used on both tabs and on Android): file icon, name, size, state, progress bar with `42 %  18 MB/s  12 s left`, pause/resume and cancel buttons. States: Waiting for approval, Sending, Paused (connection lost, "Will resume automatically"), Completed (open, show in folder), Failed (reason + Retry), Cancelled, Declined.
- **Receive tab**: incoming offers shown as cards with Accept / Decline; setting "Auto-accept from paired devices" (3.10). Save location line with Open folder.
- **History tab**: last 100 transfers, search, filter All/Sent/Received/Failed, Clear history (confirmation).
Android: Files tab with segmented control Send | Receive | History; Send has "Choose files" (system picker, multi-select) and "Choose photos". Share-sheet launches straight into the queue with the target preselected. Notification with progress for each active transfer, actions Cancel.

Edge cases: file larger than the limit (5.1), disk full (5.1), duplicate name (auto-suffix " (1)", shown in row), same file re-offered after interruption (resumes from offset, exists), connection drops mid-transfer (row goes Paused and resumes on reconnect).

Daemon/API gaps (see 6): live progress events, history store, folder send, pause.

### 3.5 Clipboard (Partial)

Layout: toggle "Sync clipboard automatically" at the top; "Send current clipboard" and "Request from other device" buttons; history list (last 20 text items, newest first, timestamp, source device icon, Copy and Delete per row, Clear all).
States: sync off (banner "Automatic sync is off - items are only sent when you press Send"), empty history, large content (truncated preview, "Copy full text"), non-text clipboard ignored (caption "Only text is synced").
Android: Clipboard reads are restricted in the background on Android 10+. The screen explains this and offers a persistent "Send clipboard" action (notification button + quick tile) in addition to the in-app button. Automatic phone-to-PC sync is only possible while the app is in the foreground; the UI says so.
Privacy: an "Ignore content from password managers" option is a future item, listed in 6.

### 3.6 Notifications (Partial)

Layout: toggle "Mirror phone notifications to this PC"; list of mirrored notifications (app icon letter, app name, title, text, time), Dismiss on PC; per-app filter table (switch per app, search) - Android side provides the app list.
States: permission missing (Android "Notification access" required - button opens system settings; desktop shows "Waiting for phone permission"), empty ("No notifications yet"), do-not-disturb mode ("Muted until 18:00").
Desktop also: Settings option for showing text on lock/privacy ("Hide message content" shows only the app name).
Android side screen: the same toggle and per-app list, plus "Show PC notifications on this phone" (exists via `orbit.notification.display`).

### 3.7 Remote Control (New for PC to phone; Exists for phone to PC)

Two directions, each its own area.

**Phone controls the PC** (Android Remote tab, exists in part):
- Trackpad area (full width, 16:10), left/right/middle buttons below, two-finger scroll, tap = click, double-tap-and-drag = drag.
- Keyboard button opens the system keyboard; special-key row (Esc, Tab, Ctrl, Alt, Super, arrows, F-keys via the allowed-key list).
- Media row: play/pause, previous, next, volume.
- Sensitivity slider and "Invert scroll" in Settings.
- State: PC offline disables the surface with a banner "Connect to your PC to use remote control".

**PC controls the phone** (Desktop Remote Control page, New):
- Left: live phone screen (mirror) at phone aspect ratio inside a bezel-free frame; click = tap, drag = swipe, wheel = scroll, right click = Back, middle click = Home, keyboard typing goes to the focused phone field.
- Right control column: Back, Home, Recents (Recents not available through the accessibility API without extra work - listed as Coming soon), Screen off, Lock, Volume up/down, Screenshot, Quality (Low/Medium/High), Stop mirroring.
- Start button "Start screen mirroring": the phone shows the system screen-capture consent dialog; the PC shows "Waiting for the phone to allow screen capture". Consent is required every time Android starts a capture; this cannot be bypassed and the UI says so.
- Without mirroring, input-only mode: a blank control pad with Back / Home / typed text still works through the accessibility service.
- Android requires the Accessibility service for input and a visible notification while capturing ("Orbit is sharing your screen", Stop button).
- States: accessibility service off (card with steps and button on the phone side; PC shows "Enable Orbit remote control on your phone"), mirroring not started, starting, live (shows fps and latency), paused (phone screen off), stopped by phone, error.
- Secure screens (banking apps, password fields) are blanked by Android; the PC shows a notice "This screen is protected by the phone".
- Safety: the phone asks once per session to allow PC control (dialog with Allow / Deny), and any phone-side Stop button ends it immediately.

### 3.8 Device Status (Partial)

Card grid: Battery (percentage, charging, estimated time), Connection (Wi-Fi name, signal, IP, latency, link status, last seen), Storage (free of total), Device (model, OS version, Orbit version), Transfer stats (today / total sent and received). Refresh icon and "Updated 5 s ago" caption.
States: offline shows last known values, greyed, with "Last seen 10 min ago". Data not provided by the other side shows "-" rather than a guess.
Android: same cards stacked, showing the PC's details (hostname, OS, CPU load, uptime - requires a PC status packet extension).

### 3.9 Devices (Exists)

List of paired devices (avatar, name, status pill, last seen), plus "Pair a new device". Detail page per device: large avatar with Change photo (exists), Rename (New), model and OS, Orbit version, fingerprint (monospace, copy), Features (per-device toggles: files, clipboard, notifications, remote), Reconnect, Unpair (destructive).
Empty state: "No devices paired yet" + Pair a device.
Dialogs: Unpair confirmation naming the device ("Unpair Pova 6 Pro? You'll need to pair again to reconnect."); Rename (text field, max 32 chars); Change photo (choose, remove).

### 3.10 Settings (Partial)

Desktop: a page with a second-level list on the left (General, Appearance, Devices, Features, Notifications, Privacy, Updates, Advanced) and the section on the right. Android: a single scrolling list of grouped sections that push full screens.

| Section | Items |
|---|---|
| General | This device name; Launch on startup (desktop autostart entry; Android: start after reboot - New); Minimize to tray (desktop; Android: foreground notification); Check for updates (automatic, on/off) |
| Appearance | Dark theme only; Compact density (desktop); accent is fixed violet |
| Devices | Default device; Auto-reconnect; Reconnect interval |
| Features | Enable/disable File transfer, Clipboard, Notifications, Remote control globally |
| Files | Save location (Downloads/Orbit default); Ask before accepting / Auto-accept from paired; Open folder when finished; Keep history (30 days / 1 year / never) |
| Notifications | Show transfer notifications; Show connection notifications; Hide message content |
| Privacy | Network scope: local network only (shown, not editable); Forget all paired devices (destructive, typed confirmation); Export/Import settings (New, optional) |
| Updates | Current version; Check now; Automatic checks (on/off); Update channel stays "latest release"; Install (Android internal installer, PC .deb/AppImage instructions) |
| Advanced | Port (17160), Log level, Open logs folder, Run diagnostics (doctor output in a dialog with Copy) |
| About | link to 3.11 |

Rules: changes apply immediately without a Save button; destructive actions always confirm; every row has helper text for non-obvious items.

### 3.11 About (New)
Mark, name, version (v0.1.N), build number, GitHub link, licences (including the KDE Connect attribution that the project rules require), "Check for updates", "Copy diagnostics".

### 3.12 Send Text / Share Link (New)
A small dialog (desktop) or bottom sheet (Android) with a text field and Send; link detection turns a URL into "Open on other device" which opens it in the browser there. Receiving side shows a notification with Open and Copy. Reachable from Home quick action, the Android share sheet (text/URL), and a desktop tray menu item.

### 3.13 Incoming request dialogs (cross-cutting)
- Incoming file offer: name, size, sender, Accept / Decline, "Always accept from this device".
- Incoming PC control request on the phone: Allow once / Deny.
- Incoming pairing: see 3.2.
Desktop shows these as a transient popup window plus a notification; Android as a heads-up notification that opens the dialog.

---

## 4. Empty states (copy)

| Where | Text | Action |
|---|---|---|
| Home, no device | "Pair your phone to get started." | Pair a device |
| Devices | "No devices paired yet." | Pair a device |
| Transfers | "Nothing sent yet. Drop files here." | Choose files |
| History | "No transfers yet." | - |
| Clipboard | "Copied text from either device appears here." | Send clipboard |
| Notifications | "Phone notifications will show up here." | Open phone settings (if permission missing) |
| Remote control, not mirroring | "See and control your phone from this PC." | Start screen mirroring |
| Device status, offline | "Waiting for the device to connect." | Reconnect |

## 5. Errors and confirmations

### 5.1 Error catalogue (recoverable errors are inline banners or snackbars)
| Condition | Message | Action |
|---|---|---|
| Not on same network | "Can't reach your PC. Check that both devices are on the same Wi-Fi." | Retry, Troubleshoot |
| Connection lost | "Connection lost. Reconnecting..." (auto) | Reconnect now |
| Pairing rejected / timeout | "Pairing was declined." / "Pairing timed out." | Try again |
| Transfer failed | "Couldn't send <file>: <reason>." | Retry |
| Disk full | "Not enough space to receive <file>." | OK |
| Daemon not running (desktop) | "Orbit service isn't running." | Start |
| Missing system package (desktop) | "xclip is needed for clipboard sync." | Copy install command |
| Permission missing (Android) | per-feature banner | Open settings |
| Update failed | "Update could not be installed." | Retry, Open release page |
| Screen capture denied | "The phone didn't allow screen capture." | Try again |

### 5.2 Confirmation dialogs
Unpair device; Forget all devices; Cancel active transfer (when over 50 % done); Clear history; Clear clipboard history; Stop mirroring (only when typing in progress is unlikely - otherwise immediate); Install update; Certificate changed for a paired device ("This device's identity has changed. Only continue if you reset Orbit on it." with Cancel as default).
Destructive confirm buttons use the error colour and name the action ("Unpair"), never "OK".

---

## 6. Gaps the UI needs from the protocol and daemons

| Need | Current state | Work |
|---|---|---|
| Transfer progress and speed events | none exposed to UI | daemon emits progress via control socket; Android exposes StateFlow |
| Transfer history store | none | small JSON/SQLite store on each side |
| Pause/resume control | resume after drop only | pause command in transfer layer |
| Clipboard history | none | ring buffer of 20 on each side |
| Notification list on PC | notify-send only | keep recent list in daemon |
| Send text / link packet | none | new `orbit.share.text` packet (v1-compatible, unknown types ignored) |
| Rename device | none | `orbit.device.name` packet |
| Find my phone | none | `orbit.ring` packet |
| PC status for Android | none | extend `orbit.device.status` from PC |
| Screen frames | none | new `orbit.screen.*` stream (JPEG frames as binary payload frames, reusing payload framing) |
| Settings storage | scattered | one `settings.json` per side with defaults |
| Android start on boot | none | BOOT_COMPLETED receiver starting the foreground service |
| Desktop autostart | none | `.desktop` autostart file toggle |
| Tray icon | none | optional, GTK StatusIcon / AppIndicator availability on XFCE to be verified |

---

## 7. Improvements over the mockup
- Add Send Text/Link, Find my phone, folder send and drag-and-drop.
- Pairing verification code instead of silent trust.
- Persistent history so a transfer is never "lost" after the window closes.
- Settings apply immediately and are searchable on desktop.
- Android Home shows the PC, not a copy of the desktop dashboard.
- Remote control separates "phone as mouse" from "PC controls phone" so each is clear.
- Honest limits shown in the UI (clipboard in background, screen capture consent, secure screens).

## 8. Implementation plan (after approval)

1. **Phase A - design system**: tokens, typography, shared components, icon set (both platforms), error colour, dialogs/snackbars/empty-state components.
2. **Phase B - structure**: desktop sidebar with all items and Android bottom navigation, placeholder-complete screens (every item reachable), settings storage.
3. **Phase C - transfers**: progress events, queue UI, history, share sheet, send text/link.
4. **Phase D - pairing and devices**: verification code, rename, per-device features, unpair flows, onboarding.
5. **Phase E - clipboard, notifications, status screens** with their states.
6. **Phase F - remote control**: PC to phone input, then screen mirroring.
7. **Phase G - polish**: autostart/boot, tray (if feasible), About, accessibility pass, real-device acceptance (`docs/DEVICE_ACCEPTANCE.md`).

Each phase ends with CI green and a release; each screen is checked against this document's states list.

## 9. Acceptance checklist (per screen)
- Reachable from navigation and from its quick action.
- Loading, empty, offline and error states exist.
- Keyboard-only usable (desktop), 48 dp targets (Android).
- Uses only tokens and shared components.
- Strings match sections 4 and 5.

## 10. Decisions (confirmed by the owner)
1. **File size: unlimited.** The 2 GiB cap is removed; the UI text says "Supports all file types" with no size line. Only free disk space limits a transfer; a full disk fails the transfer with "Not enough space to receive <file>" (a pre-check using the offered size is a later improvement).
2. **Tray icon: yes.** Minimize to tray on desktop; availability on XFCE (Mint 21.3) is verified before it is built, with a clean fallback to window-only if the indicator library is missing.
3. **Theme: dark only.** No light theme and no theme switcher; Appearance page keeps density and the (fixed) accent preview.
4. **Language: English only.** No Arabic or right-to-left work; the Language row is removed from Settings.
5. **Autostart: on by default** (desktop launch on startup, Android start after reboot), both toggleable.
6. **Screen mirroring: smooth.** Target 30 fps with adaptive quality that drops resolution before frame rate; hardware H.264 (MediaCodec) on the phone if the old PC can decode it cheaply, otherwise JPEG tiles. To be benchmarked on the real PC before committing to a codec.
