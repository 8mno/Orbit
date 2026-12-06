package app.orbit.android.update

import android.content.Context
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

    /** Checks at most once a day, and only if the user has not turned automatic checks off. */
    fun checkIfDue() {
        val last = prefs.getLong("lastUpdateCheck", 0L)
        if (automatic && System.currentTimeMillis() - last > DAY_MS) check(manual = false)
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
        const val DAY_MS = 24L * 3600 * 1000
    }
}
