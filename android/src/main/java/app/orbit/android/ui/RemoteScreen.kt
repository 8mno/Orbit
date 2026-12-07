package app.orbit.android.ui

import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.orbit.android.link.LinkController
import app.orbit.android.link.LinkState
import app.orbit.android.ui.theme.OrbitColors
import kotlin.math.roundToInt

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

    OrbitCard {
        SectionTitle("Touchpad")
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .background(OrbitColors.SurfaceRaised, RoundedCornerShape(14.dp))
                .pointerInput(controller) {
                    detectTapGestures { controller.sendRemoteInput("click", button = 1) }
                }
                .pointerInput(controller) {
                    // The PC accepts at most 30 input events per second, but touch events arrive
                    // faster. Sum the movement and send it every 25 ms instead of dropping the excess.
                    var pendingX = 0f
                    var pendingY = 0f
                    var lastSent = 0L
                    fun flush() {
                        val dx = pendingX.roundToInt()
                        val dy = pendingY.roundToInt()
                        if (dx != 0 || dy != 0) {
                            controller.sendRemoteInput("move", dx, dy)
                            pendingX -= dx
                            pendingY -= dy
                        }
                        lastSent = SystemClock.uptimeMillis()
                    }
                    detectDragGestures(
                        onDragEnd = { flush() },
                        onDragCancel = { flush() },
                    ) { change, dragAmount ->
                        change.consume()
                        // Faster finger movement travels further, like a real touchpad.
                        val speed = kotlin.math.hypot(dragAmount.x, dragAmount.y)
                        val gain = (1.2f + speed / 25f).coerceAtMost(3f)
                        pendingX += dragAmount.x * gain
                        pendingY += dragAmount.y * gain
                        if (SystemClock.uptimeMillis() - lastSent >= 25L) flush()
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text("Drag to move · tap to click", color = OrbitColors.TextMuted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Right click", { controller.sendRemoteInput("click", button = 3) }, connected)
            SecondaryButton("Scroll up", { controller.sendRemoteScroll("up", 2) }, connected)
            SecondaryButton("Scroll down", { controller.sendRemoteScroll("down", 2) }, connected)
        }
    }

    OrbitCard {
        SectionTitle("Keyboard")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Enter", { controller.sendRemoteKey("Return") }, connected)
            SecondaryButton("Esc", { controller.sendRemoteKey("Escape") }, connected)
            SecondaryButton("Backspace", { controller.sendRemoteKey("BackSpace") }, connected)
        }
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
        }, connected && remoteText.isNotEmpty())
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
