package app.orbit.android.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings as SettingsIcon
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.orbit.android.link.Identity
import app.orbit.android.link.LinkController
import app.orbit.android.link.receiveFolderLabel
import app.orbit.android.ui.theme.OrbitColors

/** Settings index (docs/UI_SPEC.md 3.10). */
@Composable
fun SettingsHomeScreen(nav: Nav) {
    ScreenHeader("Settings", nav.back)
    OrbitCard {
        NavRow("General", "Device name", Icons.Filled.SettingsIcon, { nav.open("settings/general") })
        NavRow("Features", "Turn off what you do not use", Icons.Filled.Check, { nav.open("settings/features") })
        NavRow("Files", "Where received files go", Icons.Filled.Send, { nav.open("settings/files") })
        NavRow("Notifications", "Choose which alerts Orbit shows", Icons.Filled.Notifications, { nav.open("settings/notifications") })
        NavRow("Permissions", "What Orbit needs to keep connected", Icons.Filled.Check, { nav.open("settings/permissions") })
        NavRow("Privacy", "Network scope, forget devices", Icons.Filled.Lock, { nav.open("settings/privacy") })
        NavRow("Backup", "Save pairing and settings to a file", Icons.Filled.Lock, { nav.open("settings/backup") })
        NavRow("Updates", "Version and automatic checks", Icons.Filled.Refresh, { nav.open("settings/updates") })
        NavRow("Advanced", "Identity and connection details", Icons.Filled.Person, { nav.open("settings/advanced") })
        NavRow("Setup guide", "Walk through the permissions again", Icons.Filled.Check, { nav.open("guide") })
        NavRow("About Orbit", null, Icons.Filled.Info, { nav.open("settings/about") })
    }
}

@Composable
fun SettingsPageScreen(id: String, controller: LinkController, setup: SetupStatus, nav: Nav) {
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    when (id) {
        "features" -> {
            ScreenHeader("Features", nav.back)
            Muted("Everything is on until you switch it off. A switch that is off blocks that feature completely, even for your paired PC.")
            OrbitCard {
                SectionTitle("From your PC to this phone")
                FeatureSwitch("Clipboard from the PC", "Let the PC put text on this phone's clipboard.", controller.allowClipboardFromPc) { controller.allowClipboardFromPc = it }
                FeatureSwitch("Text and links from the PC", "Shared text opens a notification and is copied.", controller.allowTextFromPc) { controller.allowTextFromPc = it }
                FeatureSwitch("Files from the PC", "Turn off to refuse every file the PC sends.", controller.allowFilesFromPc) { controller.allowFilesFromPc = it }
                FeatureSwitch("PC screen sharing requests", "Let the PC ask to see this screen. Android still asks every time.", controller.allowScreenRequests) { controller.allowScreenRequests = it }
                FeatureSwitch("PC taps and typing", "Let the PC control this phone (also needs Accessibility).", controller.allowRemoteControl) { controller.allowRemoteControl = it }
                FeatureSwitch("Find my phone", "Let the PC make this phone ring at full volume.", controller.allowFindPhone) { controller.allowFindPhone = it }
                FeatureSwitch("PC controls playback", "Let the PC play, pause and skip what this phone is playing.", controller.allowMediaControl) { controller.allowMediaControl = it }
                FeatureSwitch("Replies from the PC", "Let the PC answer chat notifications from this phone. Needs notification access.", controller.allowReplies) { controller.allowReplies = it }
            }
            OrbitCard {
                SectionTitle("From this phone to your PC")
                FeatureSwitch("Phone notifications", "Show this phone's notifications on the PC. Pick apps under Notifications.", controller.forwardNotifications) { controller.forwardNotifications = it }
                FeatureSwitch("Battery and storage", "Share battery level and free space with the PC.", controller.shareDeviceStatus) { controller.shareDeviceStatus = it }
                FeatureSwitch("My picture", "Show your picture on the PC. Off removes it there.", controller.sharePhoto) { controller.sharePhoto = it }
                FeatureSwitch("What is playing", "Show the song or video playing here on the PC. Needs notification access.", controller.shareMedia) { controller.shareMedia = it }
            }
        }
        "general" -> {
            ScreenHeader("General", nav.back)
            val photoVersion by controller.photoVersion.collectAsState()
            val photoStatus by controller.photoStatus.collectAsState()
            val ownPhoto = remember(photoVersion) { controller.photos.own() }
            val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                uri?.let(controller::setOwnPhoto)
            }
            var name by rememberSaveable { mutableStateOf(controller.deviceName) }
            var saved by rememberSaveable { mutableStateOf(controller.deviceName) }
            var nameMessage by rememberSaveable { mutableStateOf("") }
            OrbitCard {
                SectionTitle("Picture")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Avatar(ownPhoto?.asImageBitmap(), controller.deviceName, 72)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Muted("Shown on your PC. Any image works; it is cropped to a square.")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Choose picture") }
                    SecondaryButton("Remove", { controller.removeOwnPhoto() }, ownPhoto != null)
                }
                photoStatus?.let {
                    if (it.startsWith("Cannot")) ErrorBanner(it, "Dismiss", { controller.clearPhotoStatus() }) else Text(it, color = OrbitColors.AccentLight)
                }
            }
            OrbitCard {
                SectionTitle("Name")
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it.take(64)
                        nameMessage = ""
                    },
                    label = { Text("Name shown on your PC") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (name.trim() != saved) {
                    Button(enabled = name.isNotBlank(), onClick = {
                        if (controller.setDeviceName(name)) {
                            saved = name.trim()
                            nameMessage = "Saved. Your PC shows the new name now if connected, or when it next connects."
                        } else {
                            nameMessage = "That name is not valid."
                        }
                    }) { Text("Save name") }
                }
                if (nameMessage.isNotEmpty()) {
                    if (nameMessage.startsWith("That")) ErrorBanner(nameMessage) else Text(nameMessage, color = OrbitColors.AccentLight)
                }
            }
            var startOnBoot by remember { mutableStateOf(controller.startOnBoot) }
            OrbitCard {
                ToggleRow("Start when the phone restarts", "Orbit reconnects to your PC by itself after a reboot or an update.", startOnBoot, {
                    startOnBoot = it
                    controller.startOnBoot = it
                })
            }
        }
        "files" -> {
            ScreenHeader("Files", nav.back)
            var autoAccept by remember { mutableStateOf(controller.autoAcceptFiles) }
            OrbitCard {
                LabeledValue("Received files are saved to", receiveFolderLabel())
                ToggleRow("Accept files automatically", "Files from your paired PC are saved without asking.", autoAccept, {
                    autoAccept = it
                    controller.autoAcceptFiles = it
                })
            }
        }
        "notifications" -> {
            ScreenHeader("Notifications", nav.back)
            val updates = (context.applicationContext as app.orbit.android.OrbitApp).updates
            var notifyConnection by remember { mutableStateOf(controller.notifyConnection) }
            var notifyFiles by remember { mutableStateOf(controller.notifyFiles) }
            var notifyText by remember { mutableStateOf(controller.notifyText) }
            var notifyUpdates by remember { mutableStateOf(updates.notify) }
            var hideContent by remember { mutableStateOf(controller.hideNotificationContent) }
            var quietOn by remember { mutableStateOf(controller.quiet.enabled) }
            var hoursOn by remember { mutableStateOf(controller.quiet.hoursEnabled) }
            var startHour by remember { mutableStateOf(controller.quiet.startHour) }
            var endHour by remember { mutableStateOf(controller.quiet.endHour) }
            OrbitCard {
                SectionTitle("Quiet mode")
                ToggleRow("Quiet mode", "Hold back all of Orbit's alerts on this phone until you switch it off. Find my phone still rings.", quietOn, {
                    quietOn = it
                    controller.quiet.enabled = it
                })
                ToggleRow("Quiet hours", "Hold back alerts every day between these hours.", hoursOn, {
                    hoursOn = it
                    controller.quiet.hoursEnabled = it
                })
                if (hoursOn) {
                    HourStepper("From", startHour) {
                        startHour = it
                        controller.quiet.startHour = it
                    }
                    HourStepper("To", endHour) {
                        endHour = it
                        controller.quiet.endHour = it
                    }
                }
            }
            OrbitCard {
                SectionTitle("Orbit's own notifications")
                ToggleRow("Connected and disconnected", "A notice when the link to your PC starts or ends.", notifyConnection, {
                    notifyConnection = it
                    controller.notifyConnection = it
                })
                ToggleRow("Files sent and received", "Failed transfers always notify you.", notifyFiles, {
                    notifyFiles = it
                    controller.notifyFiles = it
                })
                ToggleRow("Text and links from the PC", "Shown when your PC shares text or a link.", notifyText, {
                    notifyText = it
                    controller.notifyText = it
                })
                ToggleRow("Update available", "A notice when a new version of Orbit is ready.", notifyUpdates, {
                    notifyUpdates = it
                    updates.notify = it
                })
                SecondaryButton("Android notification settings", {
                    val intent = if (Build.VERSION.SDK_INT >= 26) {
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    } else {
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    }
                    context.startActivity(intent)
                })
                Muted("The \"Orbit is running\" notice keeps the connection alive and cannot be removed. On Android 8 and later you can hide it from the Android settings above.")
            }
            OrbitCard {
                SectionTitle("Phone notifications on your PC")
                ToggleRow("Hide notification content", "Your PC only learns that a notification arrived, not what it says. Useful for private messages.", hideContent, {
                    hideContent = it
                    controller.hideNotificationContent = it
                })
            }
            OrbitCard {
                SetupRow(setup.notificationAccess, "Send phone notifications to your PC", "Open") {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                SetupRow(setup.notificationsAllowed, "Allow Orbit's own notifications", "Allow") {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            val apps = remember { controller.notificationApps() }
            OrbitCard {
                SectionTitle("Apps")
                if (apps.isEmpty()) {
                    Muted("Apps that send notifications show up here after their first one. Turn an app off to stop forwarding its notifications to your PC.")
                } else {
                    Muted("Choose which apps may send notifications to your PC.")
                    apps.forEach { pkg ->
                        val appLabel = remember(pkg) {
                            runCatching {
                                val pm = context.packageManager
                                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                            }.getOrDefault(pkg)
                        }
                        var allowed by remember(pkg) { mutableStateOf(pkg !in controller.blockedNotificationApps()) }
                        ToggleRow(appLabel, pkg, allowed, {
                            allowed = it
                            controller.setNotificationAppBlocked(pkg, !it)
                        })
                    }
                }
            }
        }
        "permissions" -> {
            ScreenHeader("Permissions", nav.back)
            OrbitCard {
                SetupRow(setup.paired, "Pair with your PC")
                SetupRow(setup.notificationsAllowed, "Allow Orbit notifications", "Allow") {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                SetupRow(setup.batteryUnrestricted, "Unrestricted battery use", "Open") {
                    context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
                SetupRow(setup.notificationAccess, "Notification sync (optional)", "Open") {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                SetupRow(setup.remoteControlEnabled, "Let the PC control this phone (optional)", "Open") {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                Muted(
                    if (setup.ready) "Ready. Orbit reconnects to your PC automatically."
                    else "Finish the unchecked items so the connection survives with the screen off.",
                )
            }
        }
        "backup" -> BackupScreen(controller, nav)
        "privacy" -> {
            ScreenHeader("Privacy", nav.back)
            var confirm by rememberSaveable { mutableStateOf(false) }
            var pairedCount by remember { mutableStateOf(controller.trust.all().size) }
            OrbitCard {
                SectionTitle("Local network only")
                Muted("Orbit talks directly to your PC over your Wi-Fi with TLS 1.3. There are no accounts, no cloud and no analytics.")
            }
            OrbitCard {
                SectionTitle("Paired devices")
                Muted("$pairedCount paired")
                SecondaryButton("Forget all paired devices", { confirm = true }, pairedCount > 0)
            }
            if (confirm) {
                ConfirmDialog(
                    title = "Forget all devices?",
                    body = "Every paired PC is removed from this phone. You will need to pair again.",
                    confirmLabel = "Forget all",
                    destructive = true,
                    onConfirm = {
                        confirm = false
                        controller.trust.all().forEach { controller.forget(it.deviceId) }
                        pairedCount = controller.trust.all().size
                    },
                    onDismiss = { confirm = false },
                )
            }
        }
        "updates" -> {
            ScreenHeader("Updates", nav.back)
            UpdatePanel((context.applicationContext as app.orbit.android.OrbitApp).updates)
        }
        "advanced" -> {
            ScreenHeader("Advanced", nav.back)
            var identity by remember { mutableStateOf<Result<Identity>?>(null) }
            LaunchedEffect(Unit) { identity = controller.identity() }
            OrbitCard {
                LabeledValue("Model", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
                LabeledValue("Android", android.os.Build.VERSION.RELEASE)
                val result = identity
                when {
                    result == null -> Muted("Creating device identity…")
                    result.isFailure -> ErrorBanner("Identity error: ${result.exceptionOrNull()?.message}")
                    else -> {
                        val own = result.getOrThrow()
                        LabeledValue("Device ID", own.deviceId, mono = true)
                        LabeledValue("Fingerprint", own.fingerprint.chunked(32).joinToString("\n"), mono = true)
                    }
                }
                LabeledValue("Last PC address", controller.lastHost.ifEmpty { "none" } + ":" + controller.lastPort)
            }
        }
        "about" -> {
            ScreenHeader("About Orbit", nav.back)
            val updater = remember { app.orbit.android.update.Updater(context) }
            OrbitCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Orbit", style = MaterialTheme.typography.headlineMedium, color = OrbitColors.Text, fontWeight = FontWeight.SemiBold)
                    Text("v${updater.installedVersion}", color = OrbitColors.AccentLight, modifier = Modifier.padding(top = 6.dp))
                }
                Muted("Connected. Together.")
                Muted("A personal Android and Linux link, inspired by KDE Connect. KDE Connect is a separate project by the KDE community; Orbit shares no branding with it.")
                LabeledValue("Source", "github.com/8mno/Orbit")
            }
        }
        else -> Unit
    }
}

@Composable
fun SetupRow(done: Boolean, title: String, actionLabel: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (if (done) "✓ " else "○ ") + title,
            color = if (done) OrbitColors.AccentLight else OrbitColors.Text,
            modifier = Modifier.weight(1f),
        )
        if (!done && actionLabel != null) SecondaryButton(actionLabel, onAction)
    }
}

@Composable
private fun FeatureSwitch(title: String, helper: String, initial: Boolean, onChange: (Boolean) -> Unit) {
    var on by remember(title) { mutableStateOf(initial) }
    ToggleRow(title, helper, on, {
        on = it
        onChange(it)
    })
}

@Composable
private fun HourStepper(label: String, hour: Int, onChange: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f))
        SecondaryButton("-", { onChange((hour + 23) % 24) })
        Text("%02d:00".format(hour))
        SecondaryButton("+", { onChange((hour + 1) % 24) })
    }
}
