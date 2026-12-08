package app.orbit.android.mirror

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import app.orbit.android.MainActivity
import app.orbit.android.OrbitApp
import app.orbit.android.R

/** Foreground service that owns the screen capture while the desktop is watching. */
class MirrorService : Service() {
    private var streamer: MirrorStreamer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            val controller = (application as OrbitApp).controller
            controller.stopMirrorFromPhone()
            return START_NOT_STICKY
        }
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        val params = MirrorParams(
            intent?.getIntExtra(EXTRA_MAX_SIZE, 1280) ?: 1280,
            intent?.getIntExtra(EXTRA_FPS, 30) ?: 30,
            intent?.getIntExtra(EXTRA_BITRATE, 4_000_000) ?: 4_000_000,
        )
        val controller = (application as OrbitApp).controller
        createChannel(this)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, runningNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, runningNotification())
        }
        if (data == null) {
            controller.reportMirror("error", message = "Screen sharing was not allowed")
            stopSelf()
            return START_NOT_STICKY
        }
        streamer?.stop()
        val projection = try {
            getSystemService(MediaProjectionManager::class.java).getMediaProjection(resultCode, data)
        } catch (e: Exception) {
            controller.reportMirror("error", message = "Could not start screen capture: ${e.message ?: e.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        if (projection == null) {
            controller.reportMirror("error", message = "Could not start screen capture")
            stopSelf()
            return START_NOT_STICKY
        }
        current = this
        streamer = MirrorStreamer(this, projection, params, controller::sendMirrorPacket) { state, width, height, screenWidth, screenHeight, message ->
            controller.reportMirror(state, width, height, screenWidth, screenHeight, message)
            if (state == "stopped" || state == "error") {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }.also { it.start() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        streamer?.stop()
        streamer = null
        if (current === this) current = null
        super.onDestroy()
    }

    private fun runningNotification(): Notification {
        val stop = PendingIntent.getService(
            this, 1, Intent(this, MirrorService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Orbit is sharing your screen")
            .setContentText("Your PC can see this screen. Tap Stop to end it.")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
    }

    companion object {
        const val ACTION_STOP = "app.orbit.android.action.STOP_MIRROR"
        const val EXTRA_MIRROR_REQUEST = "app.orbit.android.extra.MIRROR_REQUEST"
        private const val EXTRA_RESULT_CODE = "resultCode"
        private const val EXTRA_DATA = "data"
        private const val EXTRA_MAX_SIZE = "maxSize"
        private const val EXTRA_FPS = "fps"
        private const val EXTRA_BITRATE = "bitrate"
        private const val CHANNEL_ID = "orbit_mirror"
        private const val REQUEST_CHANNEL_ID = "orbit_mirror_request"
        private const val NOTIFICATION_ID = 17162
        private const val REQUEST_NOTIFICATION_ID = 17163

        @Volatile private var current: MirrorService? = null

        private fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= 26) {
                val manager = context.getSystemService(NotificationManager::class.java)
                manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Screen sharing", NotificationManager.IMPORTANCE_LOW))
                manager.createNotificationChannel(
                    NotificationChannel(REQUEST_CHANNEL_ID, "Screen sharing requests", NotificationManager.IMPORTANCE_HIGH),
                )
            }
        }

        fun start(context: Context, resultCode: Int, data: Intent, params: MirrorParams) {
            val intent = Intent(context, MirrorService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
                .putExtra(EXTRA_MAX_SIZE, params.maxSize)
                .putExtra(EXTRA_FPS, params.fps)
                .putExtra(EXTRA_BITRATE, params.bitrate)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MirrorService::class.java))
            cancelRequestNotification(context)
        }

        fun requestKeyFrame() {
            current?.streamer?.requestKeyFrame()
        }

        /** Tells the user the PC wants to show their screen; tapping opens Orbit, which asks for permission. */
        fun showRequestNotification(context: Context) {
            createChannel(context)
            val open = Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_MIRROR_REQUEST, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pending = PendingIntent.getActivity(context, 3, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notification = NotificationCompat.Builder(context, REQUEST_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("Your PC wants to show this screen")
                .setContentText("Tap to review and allow screen sharing.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            runCatching { context.getSystemService(NotificationManager::class.java).notify(REQUEST_NOTIFICATION_ID, notification) }
        }

        fun cancelRequestNotification(context: Context) {
            context.getSystemService(NotificationManager::class.java).cancel(REQUEST_NOTIFICATION_ID)
        }
    }
}
