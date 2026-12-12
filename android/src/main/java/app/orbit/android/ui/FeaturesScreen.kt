package app.orbit.android.ui

import androidx.compose.runtime.Composable
import app.orbit.android.ui.theme.OrbitIcons
import app.orbit.android.link.LinkState

/** Features tab: the hub that opens each feature screen (docs/UI_SPEC.md 2.2). */
@Composable
fun FeaturesScreen(state: LinkState, nav: Nav) {
    val connected = state is LinkState.Connected
    if (!connected) {
        ErrorBanner("Not connected to your PC. Features that need it will wait for a connection.", "Find devices", { nav.goTab(OrbitTab.Devices) }, warning = true)
    }
    OrbitCard {
        NavRow("File Transfer", "Send files to your PC, receive, history", OrbitIcons.Upload, { nav.open("files") })
        NavRow("Clipboard", "Send this phone's clipboard to your PC", OrbitIcons.Clipboard, { nav.open("clipboard") })
        NavRow("Notifications", "Show phone notifications on your PC", OrbitIcons.Bell, { nav.open("notifications") })
        NavRow("Remote Control", "Touchpad and keyboard for your PC", OrbitIcons.Mouse, { nav.open("remote") })
        NavRow("Share Link / Send Text", "Send text or a link to your PC", OrbitIcons.Message, { nav.open("share") })
    }
}
