package app.orbit.android.ui

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import app.orbit.android.ui.theme.OrbitIcons
import app.orbit.android.link.LinkController
import app.orbit.android.ui.theme.OrbitColors

private class GuideStep(
    val title: String,
    val body: String,
    val done: (SetupStatus) -> Boolean,
    val optional: Boolean = false,
    val actionLabel: String? = null,
    val action: (() -> Unit)? = null,
)

/** The first-run walkthrough. It reads the live setup status, so a finished step turns into a tick by itself. */
@Composable
fun OnboardingScreen(controller: LinkController, setup: SetupStatus, nav: Nav) {
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var index by rememberSaveable { mutableStateOf(0) }

    DisposableEffect(Unit) { onDispose { controller.guideDone = true } }

    val steps = listOf(
        GuideStep(
            "Welcome to Orbit",
            "Orbit links this phone to your Linux PC over your own Wi-Fi. There is no account and no cloud. This guide takes a minute and every step can be skipped.",
            { true },
        ),
        GuideStep(
            "Pair with your PC",
            "Install and start Orbit on the PC, keep both devices on the same network, then open the Devices tab on this phone, pick your PC and confirm the matching code on both screens.",
            { it.paired },
            actionLabel = "Open Devices",
            action = { nav.goTab(OrbitTab.Devices) },
        ),
        GuideStep(
            "Allow notifications",
            "Orbit shows a small status notification while it is connected and tells you about incoming files.",
            { it.notificationsAllowed },
            actionLabel = "Allow",
            action = { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) },
        ),
        GuideStep(
            "Keep Orbit connected",
            "Choose unrestricted battery use so Android does not stop the connection when the screen is off.",
            { it.batteryUnrestricted },
            actionLabel = "Open settings",
            action = { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
        ),
        GuideStep(
            "Show phone notifications on the PC",
            "Optional. Turn on Orbit under Notification access to mirror your phone alerts to the PC and reply to them from there.",
            { it.notificationAccess },
            optional = true,
            actionLabel = "Open settings",
            action = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
        ),
        GuideStep(
            "Let the PC control this phone",
            "Optional. Turn on the Orbit accessibility service so the PC can tap, swipe and type on this phone.",
            { it.remoteControlEnabled },
            optional = true,
            actionLabel = "Open settings",
            action = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
        ),
        GuideStep(
            "You are set",
            "You can run this guide again from Settings, and change any permission under Settings, Permissions.",
            { true },
        ),
    )
    val last = steps.lastIndex
    val step = steps[index.coerceIn(0, last)]
    val done = step.done(setup)

    ScreenHeader("Setup guide", nav.back)
    OrbitCard {
        if (index == 0) OrbitLogo(Modifier.height(72.dp), lockup = true)
        Muted("Step ${index + 1} of ${steps.size}" + if (step.optional) " · optional" else "")
        SectionTitle(step.title)
        Muted(step.body)
        if (step.action != null && step.actionLabel != null) {
            if (done) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(OrbitIcons.CheckCircle, contentDescription = null, tint = OrbitColors.Online, modifier = Modifier.size(20.dp))
                    Text("Done", color = OrbitColors.Online)
                }
            }
            else SecondaryButton(step.actionLabel, step.action, modifier = Modifier.fillMaxWidth())
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (index > 0) TextButton(onClick = { index-- }) { Text("Back", color = OrbitColors.AccentLight) }
        Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
            if (index < last) {
                Button(onClick = { index++ }) { Text(if (step.action != null && !done) "Skip" else "Next") }
            } else {
                Button(onClick = nav.back) { Text("Finish") }
            }
        }
    }
}
