package app.orbit.android.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** App-wide update state, so Home can show a banner and Settings can show the details. */
class UpdateManager(context: Context, private val scope: CoroutineScope) {
    private val appContext = context.applicationContext
    private val updater = Updater(appContext)
    private val prefs = appContext.getSharedPreferences("orbit", Context.MODE_PRIVATE)

    private val mutableAvailable = MutableStateFlow<UpdateInfo?>(null)
    val available: StateFlow<UpdateInfo?> = mutableAvailable.asStateFlow()
    private val mutableMessage = MutableStateFlow("")
    val message: StateFlow<String> = mutableMessage.asStateFlow()
    private val mutableFailed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = mutableFailed.asStateFlow()
    private val mutableBusy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = mutableBusy.asStateFlow()
    private val mutableProgress = MutableStateFlow<Int?>(null)
    /** Download percentage while an update is downloading, otherwise null. */
    val progress: StateFlow<Int?> = mutableProgress.asStateFlow()

    val installedVersion: String get() = updater.installedVersion

    var automatic: Boolean
        get() = prefs.getBoolean("autoUpdateCheck", true)
        set(value) = prefs.edit().putBoolean("autoUpdateCheck", value).apply()

    /** Whether a notification announces a new version; the Updates page still shows it either way. */
    var notify: Boolean
        get() = prefs.getBoolean("notifyUpdates", true)
        set(value) = prefs.edit().putBoolean("notifyUpdates", value).apply()

    private var periodic = false

    /** Checks at most every few hours, and only if the user has not turned automatic checks off. */
    fun checkIfDue() {
        val last = prefs.getLong("lastUpdateCheck", 0L)
        if (automatic && System.currentTimeMillis() - last > CHECK_INTERVAL_MS) check(manual = false)
    }

    /** Keeps checking while Orbit's connection service runs, so a new release is announced without opening the app. */
    fun startPeriodicChecks() {
        if (periodic) return
        periodic = true
        scope.launch {
            while (true) {
                checkIfDue()
                delay(CHECK_INTERVAL_MS)
            }
        }
    }

    private fun announce(info: UpdateInfo) {
        if (!notify || app.orbit.android.QuietMode(appContext).isQuiet() || prefs.getString("notifiedUpdate", "") == info.version) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = appContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Orbit updates", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName) ?: return
        val pending = PendingIntent.getActivity(appContext, NOTIFICATION_ID, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(app.orbit.android.R.drawable.ic_launcher_foreground)
            .setContentTitle("Orbit update available")
            .setContentText("Version ${info.version} is ready. Tap to open Orbit and install it.")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        if (runCatching { manager.notify(NOTIFICATION_ID, notification) }.isSuccess) {
            prefs.edit().putString("notifiedUpdate", info.version).apply()
        }
    }

    fun check(manual: Boolean) {
        if (mutableBusy.value) return
        mutableBusy.value = true
        mutableFailed.value = false
        if (manual) mutableMessage.value = "Checking…"
        scope.launch {
            try {
                val info = updater.check()
                mutableAvailable.value = info
                if (info != null) announce(info)
                prefs.edit().putLong("lastUpdateCheck", System.currentTimeMillis()).apply()
                mutableMessage.value = when {
                    info != null -> "Version ${info.version} is available."
                    manual -> "Orbit is up to date."
                    else -> ""
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                mutableFailed.value = manual
                mutableMessage.value = if (manual) "Could not check for updates: ${e.message ?: "no connection"}" else ""
            } finally {
                mutableBusy.value = false
            }
        }
    }

    fun install() {
        val info = mutableAvailable.value ?: return
        if (mutableBusy.value) return
        mutableBusy.value = true
        mutableFailed.value = false
        mutableProgress.value = 0
        mutableMessage.value = "Downloading version ${info.version}…"
        scope.launch {
            try {
                val apk = updater.download(info) { percent -> mutableProgress.value = percent }
                mutableMessage.value = if (updater.install(apk)) "Verified. Confirm the install on the next screen." else "Allow installs from Orbit, then tap Update again."
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                mutableFailed.value = true
                mutableMessage.value = "Update failed: ${e.message ?: "download error"}"
            } finally {
                mutableProgress.value = null
                mutableBusy.value = false
            }
        }
    }

    private companion object {
        const val CHECK_INTERVAL_MS = 6L * 3600 * 1000
        const val CHANNEL_ID = "orbit_updates"
        const val NOTIFICATION_ID = 17161
    }
}
