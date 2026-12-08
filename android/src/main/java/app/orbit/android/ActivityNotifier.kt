package app.orbit.android

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** Short-lived notifications about connection and file events (the foreground service has its own). */
class ActivityNotifier(private val context: Context) {
    private val quiet = QuietMode(context)
    private var nextId = FIRST_ID

    init {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Orbit activity", NotificationManager.IMPORTANCE_DEFAULT)
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    /** Posts [text]; [replaceKey] events (like "connected") reuse one slot instead of stacking. */
    fun notify(title: String, text: String, replaceKey: Int? = null, link: String? = null) {
        if (quiet.isQuiet()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
        val id = replaceKey ?: synchronized(this) { nextId++ }
        if (link != null && (link.startsWith("https://") || link.startsWith("http://"))) {
            val open = Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            builder.setContentIntent(PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        val notification = builder.build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(id, notification) }
    }

    companion object {
        private const val CHANNEL_ID = "orbit_activity"
        private const val FIRST_ID = 20_000
        const val CONNECTION_SLOT = 19_999
    }
}
