package app.orbit.android.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Send
import androidx.compose.runtime.Composable
import app.orbit.android.link.LinkState

/** Features tab: the hub that opens each feature screen (docs/UI_SPEC.md 2.2). */
@Composable
fun FeaturesScreen(state: LinkState, nav: Nav) {
    val connected = state is LinkState.Connected
    if (!connected) {
        ErrorBanner("Not connected to your PC. Features that need it will wait for a connection.", "Find devices", { nav.goTab(OrbitTab.Devices) }, warning = true)
    }
    OrbitCard {
        NavRow("File Transfer", "Send files to your PC, receive, history", Icons.Filled.Send, { nav.open("files") })
        NavRow("Clipboard", "Send this phone's clipboard to your PC", Icons.Filled.Create, { nav.open("clipboard") })
        NavRow("Notifications", "Show phone notifications on your PC", Icons.Filled.Notifications, { nav.open("notifications") })
        NavRow("Remote Control", "Touchpad and keyboard for your PC", Icons.Filled.LocationOn, { nav.open("remote") })
        NavRow("Share Link / Send Text", "Send text or a link to your PC", Icons.Filled.Email, { nav.open("share") })
    }
}
