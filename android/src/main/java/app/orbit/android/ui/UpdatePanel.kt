package app.orbit.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.orbit.android.update.UpdateManager
import app.orbit.android.ui.theme.OrbitColors

/** Settings > Updates: version, release notes, progress and the install button. */
@Composable
fun UpdatePanel(manager: UpdateManager) {
    val available by manager.available.collectAsState()
    val message by manager.message.collectAsState()
    val failed by manager.failed.collectAsState()
    val busy by manager.busy.collectAsState()
    val progress by manager.progress.collectAsState()
    var automatic by remember { mutableStateOf(manager.automatic) }

    OrbitCard {
        SectionTitle("Updates")
        LabeledValue("Installed version", manager.installedVersion)
        Muted("Updates come from this project's GitHub releases and are checked against the release's checksum before Android asks you to confirm the install.")
        if (failed) ErrorBanner(message, "Retry", { if (available != null) manager.install() else manager.check(true) })
        else if (message.isNotBlank()) Text(message, color = OrbitColors.AccentLight)
        progress?.let { percent ->
            LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth(), color = OrbitColors.Accent, trackColor = OrbitColors.Border)
        }
        available?.takeIf { it.notes.isNotBlank() }?.let { info ->
            SectionTitle("What's new in ${info.version}")
            Muted(info.notes.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.take(12).joinToString("\n"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SecondaryButton("Check for updates", { manager.check(true) }, enabled = !busy)
            available?.let { info ->
                Button(enabled = !busy, onClick = { manager.install() }) {
                    Text("Update to ${info.version}")
                }
            }
        }
        ToggleRow("Check once a day", null, automatic, {
            automatic = it
            manager.automatic = it
        })
    }
}
