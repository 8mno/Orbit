package app.orbit.android.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.orbit.android.link.LinkController
import app.orbit.android.link.LinkState
import app.orbit.android.ui.theme.OrbitColors

/** Remote control (docs/UI_SPEC.md 3.7): this phone as a touchpad and keyboard, plus the PC-controls-phone setup. */
@Composable
fun RemoteScreen(controller: LinkController, state: LinkState, setup: SetupStatus, nav: Nav) {
    val context = LocalContext.current
    val status by controller.remoteControlStatus.collectAsState()
    val connected = state is LinkState.Connected
    var remoteText by rememberSaveable { mutableStateOf("") }

    ScreenHeader("Remote Control", nav.back)
    if (!connected) ErrorBanner("Connect to your PC to use remote control.", "Find devices", { nav.goTab(OrbitTab.Devices) }, warning = true)

    OrbitCard {
        SectionTitle("PC screen")
        Muted("See your PC's screen here and control it by touch.")
        SecondaryButton("Open PC screen", { nav.open("pcscreen") }, connected, Modifier.fillMaxWidth())
    }

    var tab by rememberSaveable { mutableStateOf(0) }
    OrbitCard {
        SegmentedTabs(listOf("Touchpad", "Keys", "Shortcuts", "Media"), tab) { tab = it }
        when (tab) {
            0 -> {
                Touchpad(controller, connected)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Left", { controller.sendRemoteInput("click", button = 1) }, connected, Modifier.weight(1f))
                    SecondaryButton("Double", { controller.sendRemoteDoubleClick() }, connected, Modifier.weight(1f))
                    SecondaryButton("Middle", { controller.sendRemoteInput("click", button = 2) }, connected, Modifier.weight(1f))
                    SecondaryButton("Right", { controller.sendRemoteInput("click", button = 3) }, connected, Modifier.weight(1f))
                }
            }
            1 -> {
                NavigationKeyGrid(controller, connected)
                OutlinedTextField(
                    value = remoteText,
                    onValueChange = { remoteText = it.take(512) },
                    label = { Text("Type on PC") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                SecondaryButton("Send text", {
                    controller.sendRemoteText(remoteText)
                    remoteText = ""
                }, connected && remoteText.isNotEmpty(), Modifier.fillMaxWidth())
            }
            2 -> ShortcutKeyGrid(controller, connected)
            else -> MediaKeyGrid(controller, connected)
        }
        status?.let { Text(it, color = OrbitColors.AccentLight) }
    }

    OrbitCard {
        SectionTitle("Let your PC control this phone")
        StatusPill(if (setup.remoteControlEnabled) PillKind.Online else PillKind.Offline, if (setup.remoteControlEnabled) "Allowed" else "Off")
        Muted("Turn on Orbit under Accessibility so your paired PC can tap, swipe and type on this phone. To see the screen, start mirroring from the Remote Control page on your PC; Android asks for your permission every time.")
        SecondaryButton("Open Accessibility settings", {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
    }

    val mirrorStatus by controller.mirrorStatus.collectAsState()
    val mirrorRequest by controller.mirrorRequest.collectAsState()
    if (mirrorStatus.isNotEmpty() || mirrorRequest != null) {
        OrbitCard {
            SectionTitle("Screen sharing")
            Text(mirrorStatus, color = OrbitColors.AccentLight)
            if (mirrorRequest != null) {
                Muted("Android shows a permission dialog. Nothing is shared until you allow it.")
                SecondaryButton("Decline", { controller.declineMirror() })
            } else {
                SecondaryButton("Stop sharing", { controller.stopMirrorFromPhone() })
            }
        }
    }
}
