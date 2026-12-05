package app.orbit.android.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.orbit.android.link.LinkState

/** Send Text / Share Link (docs/UI_SPEC.md 3.12). The packet is added in the transfer phase; the screen is reachable now. */
@Composable
fun ShareScreen(state: LinkState, nav: Nav) {
    var text by rememberSaveable { mutableStateOf("") }
    ScreenHeader("Share Link / Send Text", nav.back)
    if (state !is LinkState.Connected) ErrorBanner("Connect to your PC to send text.", "Find devices", { nav.goTab(OrbitTab.Devices) }, warning = true)
    OrbitCard {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(4096) },
            label = { Text("Text or link") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
        )
        Button(enabled = false, onClick = { }, modifier = Modifier.fillMaxWidth()) { Text("Send (coming soon)") }
        Muted("Sending text and links to your PC arrives in the next update.")
    }
}
