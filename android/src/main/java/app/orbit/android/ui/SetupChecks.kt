package app.orbit.android.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

data class SetupStatus(
    val paired: Boolean,
    val notificationsAllowed: Boolean,
    val notificationAccess: Boolean,
    val batteryUnrestricted: Boolean,
    val remoteControlEnabled: Boolean,
) {
    /** Everything Orbit needs for a connection that survives the screen turning off. */
    val ready: Boolean get() = paired && notificationsAllowed && batteryUnrestricted
}

/** True if a ':'-separated list of component names (as Android stores them) names [packageName]. */
fun listNamesPackage(list: String?, packageName: String): Boolean =
    list.orEmpty().split(':').any { it.startsWith("$packageName/") }

fun readSetupStatus(context: Context, paired: Boolean): SetupStatus {
    val resolver = context.contentResolver
    val notificationsAllowed = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    return SetupStatus(
        paired = paired,
        notificationsAllowed = notificationsAllowed,
        notificationAccess = listNamesPackage(
            Settings.Secure.getString(resolver, "enabled_notification_listeners"),
            context.packageName,
        ),
        batteryUnrestricted = power.isIgnoringBatteryOptimizations(context.packageName),
        remoteControlEnabled = listNamesPackage(
            Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
            context.packageName,
        ),
    )
}
