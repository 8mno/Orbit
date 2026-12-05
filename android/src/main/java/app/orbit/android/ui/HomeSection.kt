package app.orbit.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.orbit.android.link.ActivityEntry
import app.orbit.android.link.ActivityKind
import app.orbit.android.link.LinkController
import app.orbit.android.link.LinkState
import app.orbit.android.ui.theme.OrbitColors

/** The dashboard at the top of the app: this phone, the connected desktop, quick actions and recent activity. */
@Composable
fun HomeSection(
    controller: LinkController,
    state: LinkState,
    onPickPhoto: () -> Unit,
    onSendFiles: () -> Unit,
) {
    val version by controller.photoVersion.collectAsState()
    val remote by controller.remoteDeviceStatus.collectAsState()
    val activity by controller.activity.collectAsState()
    val ownPhoto = remember(version) { controller.photos.own() }
    val connected = state as? LinkState.Connected

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column {
            Text("Orbit", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground)
            Text("Connected across your devices", color = OrbitColors.AccentLight)
        }

        HomeCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Avatar(ownPhoto?.asImageBitmap(), controller.deviceName, 72, Modifier.clickable(onClick = onPickPhoto))
                Column(modifier = Modifier.weight(1f)) {
                    Text("This device", color = OrbitColors.AccentLight, style = MaterialTheme.typography.labelLarge)
                    Text(controller.deviceName, color = OrbitColors.Text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Android ${android.os.Build.VERSION.RELEASE}", color = OrbitColors.TextMuted)
                }
            }
            Row {
                TextButton(onClick = onPickPhoto) { Text("Change photo") }
                if (ownPhoto != null) TextButton(onClick = { controller.removeOwnPhoto() }) { Text("Remove") }
            }
        }

        HomeCard {
            Text("Connected devices", color = OrbitColors.Text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (connected == null) {
                Text("No desktop connected. Orbit reconnects automatically when it is nearby.", color = OrbitColors.TextMuted)
            } else {
                val peerPhoto = remember(version, connected.peer.deviceId) { controller.photos.peer(connected.peer.deviceId) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Avatar(peerPhoto?.asImageBitmap(), connected.peer.deviceName, 56)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(connected.peer.deviceName, color = OrbitColors.Text, fontWeight = FontWeight.SemiBold)
                        val details = listOfNotNull(
                            "Online",
                            remote?.osVersion?.takeIf { it.isNotBlank() },
                            connected.lastPingMs?.let { "$it ms" },
                        ).joinToString(" · ")
                        Text(details, color = OrbitColors.Online)
                    }
                }
            }
        }

        HomeCard {
            Text("Quick actions", color = OrbitColors.Text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionTile("Send files", connected != null, onSendFiles, Modifier.weight(1f))
                ActionTile("Send clipboard", connected != null, { controller.sendClipboard() }, Modifier.weight(1f))
            }
        }

        HomeCard {
            Text("Recent activity", color = OrbitColors.Text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (activity.isEmpty()) {
                Text("Nothing yet. Files you send or receive show up here.", color = OrbitColors.TextMuted)
            } else {
                activity.take(5).forEach { entry -> ActivityRow(entry) }
            }
        }
    }
}

@Composable
private fun HomeCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = OrbitColors.SurfaceRaised),
        border = BorderStroke(1.dp, OrbitColors.Border),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun Avatar(image: androidx.compose.ui.graphics.ImageBitmap?, name: String, size: Int, modifier: Modifier = Modifier) {
    val base = modifier.size(size.dp).clip(CircleShape)
    if (image != null) {
        Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = base)
    } else {
        Box(base.background(OrbitColors.Accent), contentAlignment = Alignment.Center) {
            Text(name.firstOrNull()?.uppercase() ?: "?", color = OrbitColors.Text, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun ActionTile(label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(OrbitColors.Surface)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 18.dp, horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (enabled) OrbitColors.Text else OrbitColors.TextMuted)
    }
}

@Composable
private fun ActivityRow(entry: ActivityEntry) {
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

private fun relativeTime(at: Long): String {
    val seconds = (System.currentTimeMillis() - at) / 1000
    return when {
        seconds < 60 -> "just now"
        seconds < 3600 -> "${seconds / 60} min ago"
        seconds < 86_400 -> "${seconds / 3600} h ago"
        else -> "${seconds / 86_400} d ago"
    }
}
