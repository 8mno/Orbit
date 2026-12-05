package app.orbit.android.ui

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.orbit.android.link.LinkState

/** Notifications (docs/UI_SPEC.md 3.6): mirror phone notifications to the PC. */
@Composable
fun NotificationsScreen(state: LinkState, setup: SetupStatus, nav: Nav) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    ScreenHeader("Notifications", nav.back)
    if (!setup.notificationAccess) {
        ErrorBanner("Notification access is off, so nothing is sent to your PC.", "Allow", {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }, warning = true)
    }
    if (state !is LinkState.Connected) {
        Muted("Notifications are sent while your PC is connected.")
    }
    OrbitCard {
        SectionTitle("Mirror to PC")
        StatusPill(if (setup.notificationAccess) PillKind.Online else PillKind.Warning, if (setup.notificationAccess) "On" else "Needs access")
        Muted("Phone notifications appear on your PC while Orbit is connected. Android requires you to grant notification access explicitly.")
        SecondaryButton("Manage notification access", {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
    }
    OrbitCard {
        SectionTitle("Orbit's own notifications")
        StatusPill(if (setup.notificationsAllowed) PillKind.Online else PillKind.Warning, if (setup.notificationsAllowed) "Allowed" else "Blocked")
        Muted("Connection and transfer messages shown on this phone, and PC notifications shown here.")
        if (!setup.notificationsAllowed) {
            SecondaryButton("Allow Orbit notifications", { permission.launch(Manifest.permission.POST_NOTIFICATIONS) })
        }
    }
    OrbitCard {
        SectionTitle("Per-app filter")
        EmptyState(Icons.Filled.Notifications, "Choosing which apps are mirrored is coming in a later update.")
    }
}
