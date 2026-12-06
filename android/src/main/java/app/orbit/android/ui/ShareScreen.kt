package app.orbit.android.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.orbit.android.link.LinkController
import app.orbit.android.link.LinkState
import app.orbit.android.ui.theme.OrbitColors

/** Send Text / Share Link (docs/UI_SPEC.md 3.12). Text from the Android share sheet arrives pre-filled. */
@Composable
fun ShareScreen(controller: LinkController, state: LinkState, nav: Nav) {
    val shared by controller.sharedText.collectAsState()
    val status by controller.shareStatus.collectAsState()
    var text by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(shared) {
        shared?.let {
            text = it
            controller.offerSharedText(null)
        }
    }
    val connected = state is LinkState.Connected

    ScreenHeader("Share Link / Send Text", nav.back)
    if (!connected) ErrorBanner("Connect to your PC to send text.", "Find devices", { nav.goTab(OrbitTab.Devices) }, warning = true)
    OrbitCard {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(4096) },
            label = { Text("Text or link") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
        )
        Button(
            enabled = connected && text.isNotBlank(),
            onClick = {
                controller.sendText(text)
                text = ""
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Send to PC") }
        status?.let { Text(it, color = OrbitColors.AccentLight) }
        Muted("The PC copies it to its clipboard and shows a notification. Links are never opened automatically.")
    }
}
