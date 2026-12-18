package app.orbit.android.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.orbit.android.link.LinkController
import app.orbit.android.link.LinkState
import app.orbit.android.ui.theme.OrbitColors

/** Clipboard (docs/UI_SPEC.md 3.5). Android only lets Orbit read the clipboard while it is open, so phone-to-PC sync happens then. */
@Composable
fun ClipboardScreen(controller: LinkController, state: LinkState, nav: Nav) {
    val status by controller.clipboardStatus.collectAsState()
    val connected = state is LinkState.Connected

    ScreenHeader("Clipboard", nav.back)
    if (!connected) ErrorBanner("Connect to your PC to sync the clipboard.", "Find devices", { nav.goTab(OrbitTab.Devices) }, warning = true)
    OrbitCard {
        var auto by remember { mutableStateOf(controller.autoClipboardSync) }
        ToggleRow(
            "Sync automatically",
            "Text copied on your PC appears here by itself. Text copied here is sent to your PC when Orbit is open.",
            auto,
            { auto = it; controller.autoClipboardSync = it },
        )
    }
    OrbitCard {
        SectionTitle("Send to PC")
        Muted("Copy text or a picture (up to 10 MB) on this phone, then send it. It lands in your PC's clipboard.")
        Button(enabled = connected, onClick = { controller.sendClipboard() }, modifier = Modifier.fillMaxWidth()) {
            Text("Send clipboard")
        }
        status?.let { Text(it, color = OrbitColors.AccentLight) }
    }
    OrbitCard {
        SectionTitle("How it works")
        Muted("Your PC's clipboard reaches this phone within a couple of seconds, even in the background. Android lets an app read the clipboard only while it is on screen, so text you copy here is sent when you open Orbit. Use Send clipboard for pictures and long text.")
    }
}
