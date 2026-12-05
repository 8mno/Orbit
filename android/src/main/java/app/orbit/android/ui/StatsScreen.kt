package app.orbit.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.orbit.android.link.LinkController
import app.orbit.android.link.LinkState
import app.orbit.android.ui.theme.OrbitColors

/** Stats tab: battery and status of this phone and the PC (docs/UI_SPEC.md 3.8). */
@Composable
fun StatsScreen(controller: LinkController, state: LinkState, nav: Nav) {
    val remote by controller.remoteDeviceStatus.collectAsState()
    val battery = rememberBattery()
    val (summary, kind) = stateSummary(state)

    DeviceInfoCard(battery)
    OrbitCard {
        SectionTitle("Connection")
        StatusPill(kind)
        Muted(summary)
        (state as? LinkState.Connected)?.lastPingMs?.let { LabeledValue("Latency", "$it ms") }
    }
    OrbitCard {
        SectionTitle("Your PC")
        val status = remote
        if (state !is LinkState.Connected || status == null) {
            EmptyState(Icons.Filled.Phone, "Waiting for your PC to connect.", "Find devices") { nav.goTab(OrbitTab.Devices) }
        } else {
            LabeledValue("Device", status.deviceName)
            LabeledValue("System", status.osVersion.ifBlank { status.platform })
            status.batteryPercent?.let { percent ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Battery $percent%" + if (status.charging == true) " · charging" else "", color = OrbitColors.Text)
                    LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth(), color = OrbitColors.Accent, trackColor = OrbitColors.Border)
                }
            }
            val total = status.storageTotalBytes
            val free = status.storageFreeBytes
            if (total != null && free != null && total > 0) {
                Text("Storage ${formatBytes((total - free).coerceAtLeast(0))} / ${formatBytes(total)}", color = OrbitColors.Text)
            }
        }
    }
}
