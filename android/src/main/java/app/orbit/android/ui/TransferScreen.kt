package app.orbit.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.orbit.android.link.ActivityKind
import app.orbit.android.link.LinkController
import app.orbit.android.link.receiveFolderLabel
import app.orbit.android.link.LinkState
import app.orbit.android.ui.theme.OrbitColors

/** File Transfer: Send / Receive / History (docs/UI_SPEC.md 3.4). */
@Composable
fun TransferScreen(controller: LinkController, state: LinkState, nav: Nav, onSendFiles: () -> Unit) {
    val connected = state is LinkState.Connected
    val transferStatus by controller.transferStatus.collectAsState()
    val progress by controller.transferProgress.collectAsState()
    val incomingOffer by controller.incomingFileOffer.collectAsState()
    val activity by controller.activity.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var autoAccept by remember { mutableStateOf(controller.autoAcceptFiles) }

    val shareNotice by controller.shareNotice.collectAsState()

    ScreenHeader("File Transfer", nav.back)
    shareNotice?.let { OrbitCard { Muted(it) } }
    if (!connected) ErrorBanner("Connect to your PC to transfer files.", "Find devices", { nav.goTab(OrbitTab.Devices) }, warning = true)
    SegmentedTabs(listOf("Send", "Receive", "History"), tab) { tab = it }

    when (tab) {
        0 -> {
            OrbitCard(onClick = if (connected) onSendFiles else null) {
                EmptyState(Icons.Filled.Send, "Tap to choose files to send to your PC.")
                Muted("Supports all file types. There is no size limit; free space on the PC is the only limit.")
                Button(enabled = connected, onClick = onSendFiles, modifier = Modifier.fillMaxWidth()) { Text("Choose files") }
            }
            transferStatus?.let { status ->
                OrbitCard {
                    SectionTitle("Current transfer")
                    Text(status, color = OrbitColors.Text)
                    val info = progress
                    if (info != null && info.total > 0) {
                        LinearProgressIndicator(
                            progress = { (info.done.toFloat() / info.total).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = OrbitColors.Accent,
                            trackColor = OrbitColors.Border,
                        )
                        Muted("${formatBytes(info.done)} of ${formatBytes(info.total)} · ${formatBytes(info.bytesPerSecond)}/s")
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = OrbitColors.Accent, trackColor = OrbitColors.Border)
                    }
                }
            }
        }
        1 -> {
            incomingOffer?.let { offer ->
                OrbitCard {
                    SectionTitle("Incoming file")
                    Text(offer.name, color = OrbitColors.Text)
                    Muted(formatBytes(offer.size) + " · SHA-256 verified after transfer")
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { controller.acceptIncomingFileToDownloads() }) { Text("Accept") }
                        SecondaryButton("Decline", { controller.rejectIncomingFile() })
                    }
                }
            }
            OrbitCard {
                SectionTitle("Receiving")
                LabeledValue("Saved to", receiveFolderLabel())
                ToggleRow("Accept files automatically", "Files from your paired PC are saved without asking.", autoAccept, {
                    autoAccept = it
                    controller.autoAcceptFiles = it
                })
            }
        }
        else -> {
            val history = activity.filter { it.kind != ActivityKind.Connection }
            OrbitCard {
                SectionTitle("Transfer history")
                if (history.isEmpty()) {
                    EmptyState(Icons.Filled.Send, "No transfers yet.")
                } else {
                    history.forEach { ActivityRow(it) }
                }
            }
        }
    }
}
