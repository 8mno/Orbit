package app.orbit.android.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.orbit.android.R

private const val CHANNEL_ID = "orbit_update_finished"
private const val NOTIFICATION_ID = 17162
private const val EXPIRES_AFTER_MS = 10L * 60 * 1000

/**
 * Tells the user that Orbit finished updating. Android closes the app during an install and does not let a
 * background app open its own screen afterwards, so a tap on this notification is what brings Orbit back.
 */
fun announceUpdated(context: Context) {
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    val open = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    val manager = context.getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 26) {
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Orbit update finished", NotificationManager.IMPORTANCE_HIGH))
    }
    val pending = PendingIntent.getActivity(context, NOTIFICATION_ID, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val notification = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_launcher_foreground)
        .setContentTitle("Orbit updated")
        .setContentText("Version ${Updater(context).installedVersion} is installed. Tap to open Orbit.")
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setContentIntent(pending)
        .setAutoCancel(true)
        .setTimeoutAfter(EXPIRES_AFTER_MS)
        .build()
    runCatching { manager.notify(NOTIFICATION_ID, notification) }
}
