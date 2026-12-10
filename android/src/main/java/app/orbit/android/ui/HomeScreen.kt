package app.orbit.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import app.orbit.android.link.ActivityEntry
import app.orbit.android.link.ActivityKind
import app.orbit.android.link.LinkController
import app.orbit.android.link.LinkState
import app.orbit.android.ui.theme.OrbitColors

/** Home tab: this phone, the connected PC, quick actions, device info and recent activity (docs/UI_SPEC.md 3.3). */
@Composable
fun HomeScreen(
    controller: LinkController,
    state: LinkState,
    setup: SetupStatus,
    updates: app.orbit.android.update.UpdateManager,
    nav: Nav,
    onPickPhoto: () -> Unit,
    onSendFiles: () -> Unit,
) {
    val version by controller.photoVersion.collectAsState()
    val remote by controller.remoteDeviceStatus.collectAsState()
    val activity by controller.activity.collectAsState()
    val photoStatus by controller.photoStatus.collectAsState()
    val ownPhoto = remember(version) { controller.photos.own() }
    val connected = state as? LinkState.Connected
    val battery = rememberBattery()
    var showAll by rememberSaveable { mutableStateOf(false) }

    if (setup.paired && !setup.ready) {
        ErrorBanner("Finish setup so the connection survives with the screen off.", "Open", { nav.open("settings/permissions") }, warning = true)
    }
    (state as? LinkState.Failed)?.let {
        ErrorBanner(it.message, "Find devices", { nav.goTab(OrbitTab.Devices) })
    }

    photoStatus?.let {
        if (it.startsWith("Cannot")) ErrorBanner(it, "Dismiss", { controller.clearPhotoStatus() })
        else Text(it, color = OrbitColors.AccentLight, style = MaterialTheme.typography.bodyMedium)
    }

    OrbitCard(onClick = { nav.goTab(OrbitTab.Stats) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Avatar(ownPhoto?.asImageBitmap(), controller.deviceName, 64, Modifier.clickable(onClick = onPickPhoto))
            Column(modifier = Modifier.weight(1f)) {
                Text("This device", color = OrbitColors.AccentLight, style = MaterialTheme.typography.labelLarge)
                Text(controller.deviceName, color = OrbitColors.Text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull("Android ${android.os.Build.VERSION.RELEASE}", battery?.let { "${it.percent}% battery" }).joinToString(" · "),
                    color = OrbitColors.TextMuted,
                )
            }
        }
        Row {
            TextButton(onClick = onPickPhoto) { Text("Change photo") }
            if (ownPhoto != null) TextButton(onClick = { controller.removeOwnPhoto() }) { Text("Remove") }
        }
    }

    OrbitCard {
        SectionTitle("Connected devices", if (connected == null) "Find devices" else null) { nav.goTab(OrbitTab.Devices) }
        if (connected == null) {
            val (text, _) = stateSummary(state)
            Muted("$text. Orbit reconnects to your PC automatically when it is on the same Wi-Fi.")
            val canWake by controller.canWake.collectAsState()
            val wakeStatus by controller.wakeStatus.collectAsState()
            if (canWake) {
                SecondaryButton("Wake PC", { controller.wakePc() })
                wakeStatus?.let { Muted(it) }
            }
        } else {
            val peerPhoto = remember(version, connected.peer.deviceId) { controller.photos.peer(connected.peer.deviceId) }
            Row(
                modifier = Modifier.fillMaxWidth().clickable { nav.open("device/${connected.peer.deviceId}") },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Avatar(peerPhoto?.asImageBitmap(), connected.peer.deviceName, 56)
                Column(modifier = Modifier.weight(1f)) {
                    Text(connected.peer.deviceName, color = OrbitColors.Text, fontWeight = FontWeight.SemiBold)
                    Muted(listOfNotNull(remote?.osVersion?.takeIf { it.isNotBlank() }, connected.lastPingMs?.let { "$it ms" }).joinToString(" · "))
                }
                StatusPill(PillKind.Online, "Online")
            }
        }
    }

    OrbitCard {
        SectionTitle("Quick actions")
        val enabled = connected != null
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionTile("Send Files", Icons.Filled.Send, enabled, onSendFiles, Modifier.weight(1f))
            ActionTile("Share Link", Icons.Filled.Share, true, { nav.open("share") }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionTile("Sync Clipboard", Icons.Filled.Create, enabled, { controller.sendClipboard() }, Modifier.weight(1f))
            ActionTile("Send Text", Icons.Filled.Email, true, { nav.open("share") }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionTile("Use as touchpad", Icons.Filled.LocationOn, true, { nav.open("remote") }, Modifier.weight(1f))
            ActionTile("View Notifications", Icons.Filled.Notifications, true, { nav.open("notifications") }, Modifier.weight(1f))
        }
        var quietOn by remember { mutableStateOf(controller.quiet.enabled) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionTile("PC screen", Icons.Filled.PlayArrow, enabled, { nav.open("pcscreen") }, Modifier.weight(1f))
            ActionTile(if (quietOn) "Quiet mode: on" else "Quiet mode: off", Icons.Filled.Lock, true, {
                quietOn = !quietOn
                controller.quiet.enabled = quietOn
            }, Modifier.weight(1f))
        }
    }

    DeviceInfoCard(battery)

    OrbitCard {
        SectionTitle("Recent activity", if (activity.size > 5) (if (showAll) "Show less" else "See all") else null) { showAll = !showAll }
        if (activity.isEmpty()) {
            EmptyState(Icons.Filled.Send, "Nothing yet. Files you send or receive show up here.")
        } else {
            (if (showAll) activity else activity.take(5)).forEach { entry -> ActivityRow(entry) }
        }
    }
}

@Composable
fun DeviceInfoCard(battery: PhoneBattery?) {
    val storage = remember { readPhoneStorage() }
    OrbitCard {
        SectionTitle("Device info")
        LabeledValue("Model", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
        LabeledValue("Android", android.os.Build.VERSION.RELEASE)
        if (battery != null) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Battery ${battery.percent}%" + if (battery.charging) " · charging" else "", color = OrbitColors.Text)
                LinearProgressIndicator(progress = { battery.percent / 100f }, modifier = Modifier.fillMaxWidth(), color = OrbitColors.Accent, trackColor = OrbitColors.Border)
            }
        }
        val used = (storage.totalBytes - storage.freeBytes).coerceAtLeast(0)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Storage ${formatBytes(used)} / ${formatBytes(storage.totalBytes)}", color = OrbitColors.Text)
            LinearProgressIndicator(
                progress = { if (storage.totalBytes > 0) used.toFloat() / storage.totalBytes else 0f },
                modifier = Modifier.fillMaxWidth(),
                color = OrbitColors.Accent,
                trackColor = OrbitColors.Border,
            )
        }
    }
}

@Composable
fun ActivityRow(entry: ActivityEntry) {
    val marker = when (entry.kind) {
        ActivityKind.Connection -> "●"
        ActivityKind.FileSent -> "↑"
        ActivityKind.FileReceived -> "↓"
        ActivityKind.Failure -> "!"
    }
    val color = if (entry.kind == ActivityKind.Failure) OrbitColors.Warning else OrbitColors.AccentLight
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(marker, color = color)
        Text(entry.text, color = OrbitColors.Text, modifier = Modifier.weight(1f))
        Text(relativeTime(entry.at), color = OrbitColors.TextMuted, style = MaterialTheme.typography.bodySmall)
    }
}

internal fun relativeTime(at: Long): String {
    val seconds = (System.currentTimeMillis() - at) / 1000
    return when {
        seconds < 60 -> "just now"
        seconds < 3600 -> "${seconds / 60} min ago"
        seconds < 86_400 -> "${seconds / 3600} h ago"
        else -> "${seconds / 86_400} d ago"
    }
}
