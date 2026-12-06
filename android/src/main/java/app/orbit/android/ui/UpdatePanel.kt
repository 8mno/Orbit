package app.orbit.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.orbit.android.ui.theme.OrbitColors
import kotlinx.coroutines.launch

@Composable
fun UpdatePanel() {
    val context = LocalContext.current
    val updater = remember { app.orbit.android.update.Updater(context) }
    val prefs = remember { context.getSharedPreferences("orbit", android.content.Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var available by remember { mutableStateOf<app.orbit.android.update.UpdateInfo?>(null) }
    var message by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var automatic by remember { mutableStateOf(prefs.getBoolean("autoUpdateCheck", true)) }

    fun check(manual: Boolean) {
        if (busy) return
        busy = true
        failed = false
        if (manual) message = "Checking…"
        scope.launch {
            try {
                available = updater.check()
                prefs.edit().putLong("lastUpdateCheck", System.currentTimeMillis()).apply()
                message = if (available != null) "Version ${available!!.version} is available." else if (manual) "Orbit is up to date." else ""
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                failed = manual
                message = if (manual) "Could not check for updates: ${e.message ?: "no connection"}" else ""
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        val last = prefs.getLong("lastUpdateCheck", 0L)
        if (automatic && System.currentTimeMillis() - last > 24L * 3600 * 1000) check(false)
    }

    OrbitCard {
        SectionTitle("Updates")
        LabeledValue("Installed version", updater.installedVersion)
        Muted("Updates come from this project's GitHub releases; Android asks you to confirm each install.")
        if (failed) ErrorBanner(message, "Retry", { check(true) }) else if (message.isNotBlank()) Text(message, color = OrbitColors.AccentLight)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SecondaryButton("Check for updates", { check(true) }, enabled = !busy)
            available?.let { info ->
                Button(enabled = !busy, onClick = {
                    busy = true
                    failed = false
                    message = "Downloading…"
                    scope.launch {
                        try {
                            val apk = updater.download(info) { percent -> message = "Downloading… $percent%" }
                            message = if (updater.install(apk)) "Confirm the install on the next screen." else "Allow installs from Orbit, then tap Update again."
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            failed = true
                            message = "Update failed: ${e.message ?: "download error"}"
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Update") }
            }
        }
        ToggleRow("Check once a day", null, automatic, {
            automatic = it
            prefs.edit().putBoolean("autoUpdateCheck", it).apply()
        })
    }
}
