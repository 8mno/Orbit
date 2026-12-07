package app.orbit.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import app.orbit.android.link.LinkController

/** Keeps an explicitly started Orbit connection alive while the app is not visible. */
class OrbitConnectionService : Service() {
    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            (application as OrbitApp).controller.stopAutoReconnect()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification())
        (application as OrbitApp).controller.resumeAutoReconnect()
        (application as OrbitApp).updates.startPeriodicChecks()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Orbit connection", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
        else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Orbit is running")
            .setContentText("Keeping your paired desktop connection available")
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_STOP = "app.orbit.android.action.STOP_CONNECTION"
        private const val CHANNEL_ID = "orbit_connection"
        private const val NOTIFICATION_ID = 17160
    }
}
