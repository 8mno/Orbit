package app.orbit.android.phone

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState

/** What the phone is playing right now. */
data class MediaInfo(val title: String, val artist: String, val app: String, val playing: Boolean)

/**
 * Watches the phone's media sessions (needs Orbit's notification access) and reports the one that is
 * playing, or the most recent one. Also carries out play, pause and skip.
 */
class MediaMonitor(context: Context, private val onChange: (MediaInfo?) -> Unit) {
    private val appContext = context.applicationContext
    private var manager: MediaSessionManager? = null
    private var component: ComponentName? = null
    private val callbacks = HashMap<MediaController, MediaController.Callback>()
    private var last: MediaInfo? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        synchronized(this) { attach(controllers.orEmpty()) }
        report()
    }

    @Synchronized
    fun start(listener: ComponentName) {
        if (manager != null) return
        component = listener
        val sessions = appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        try {
            sessions.addOnActiveSessionsChangedListener(sessionsListener, listener)
            manager = sessions
            attach(sessions.getActiveSessions(listener))
        } catch (_: SecurityException) {
            manager = null
            return
        }
        report()
    }

    @Synchronized
    fun stop() {
        runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        callbacks.forEach { (controller, callback) -> runCatching { controller.unregisterCallback(callback) } }
        callbacks.clear()
        manager = null
        last = null
    }

    private fun attach(controllers: List<MediaController>) {
        callbacks.keys.filter { it !in controllers }.forEach { gone ->
            callbacks.remove(gone)?.let { runCatching { gone.unregisterCallback(it) } }
        }
        controllers.forEach { controller ->
            if (controller in callbacks) return@forEach
            val callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = report()
                override fun onMetadataChanged(metadata: MediaMetadata?) = report()
            }
            callbacks[controller] = callback
            runCatching { controller.registerCallback(callback) }
        }
    }

    @Synchronized
    private fun best(): MediaController? {
        val all = callbacks.keys.toList()
        return all.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: all.firstOrNull { it.metadata != null }
    }

    private fun appLabel(packageName: String): String = runCatching {
        val pm = appContext.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)

    fun current(): MediaInfo? {
        val controller = best() ?: return null
        val meta = controller.metadata ?: return null
        val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = (meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty()
        if (title.isBlank() && artist.isBlank()) return null
        return MediaInfo(title, artist, appLabel(controller.packageName), controller.playbackState?.state == PlaybackState.STATE_PLAYING)
    }

    private fun report() {
        val info = current()
        synchronized(this) {
            if (info == last) return
            last = info
        }
        onChange(info)
    }

    /** Sends the current state again, for example after the PC reconnects. */
    fun resend() {
        synchronized(this) { last = null }
        report()
    }

    fun command(action: String): Boolean {
        val controls = best()?.transportControls ?: return false
        when (action) {
            "play" -> controls.play()
            "pause" -> controls.pause()
            "playpause" -> if (best()?.playbackState?.state == PlaybackState.STATE_PLAYING) controls.pause() else controls.play()
            "next" -> controls.skipToNext()
            "previous" -> controls.skipToPrevious()
            else -> return false
        }
        return true
    }
}
