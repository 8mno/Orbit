package app.orbit.android.phone

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.Build

/** Rings loudly until stopped, for "Find my phone". Always uses the alarm volume, even in silent mode. */
class FindPhone(context: Context, private val onChange: (Boolean) -> Unit) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var previousVolume = -1
    private val autoStop = Runnable { stop() }

    @Volatile
    var ringing = false
        private set

    fun start() {
        main.post {
            if (ringing) return@post
            val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            previousVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) }
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val created = runCatching {
                MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    setDataSource(appContext, uri)
                    isLooping = true
                    prepare()
                    start()
                }
            }.getOrNull()
            player = created
            vibrate(true)
            ringing = true
            main.postDelayed(autoStop, MAX_RING_MS)
            onChange(true)
        }
    }

    fun stop() {
        main.post {
            if (!ringing) return@post
            main.removeCallbacks(autoStop)
            runCatching { player?.stop() }
            runCatching { player?.release() }
            player = null
            vibrate(false)
            if (previousVolume >= 0) {
                val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, previousVolume, 0) }
            }
            ringing = false
            onChange(false)
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrate(on: Boolean) {
        val vibrator = appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        runCatching {
            if (!on) {
                vibrator.cancel()
            } else if (Build.VERSION.SDK_INT >= 26) {
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 500), 0))
            } else {
                vibrator.vibrate(longArrayOf(0, 700, 500), 0)
            }
        }
    }

    private companion object {
        const val MAX_RING_MS = 2 * 60 * 1000L
    }
}
