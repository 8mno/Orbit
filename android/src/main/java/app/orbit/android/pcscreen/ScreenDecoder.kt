package app.orbit.android.pcscreen

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import java.nio.ByteBuffer

/**
 * Decodes the PC's H.264 stream straight onto a [Surface].
 *
 * The decoder is created on the first key frame, because that frame carries the SPS/PPS it needs. A frame
 * that cannot be queued is dropped and everything after it is skipped until the next key frame (the PC sends
 * one every second), so the picture never smears and never lags behind.
 */
class ScreenDecoder {
    private var surface: Surface? = null
    private var width = 0
    private var height = 0
    private var codec: MediaCodec? = null
    private var waitingForKey = true

    @Synchronized
    fun configure(width: Int, height: Int) {
        if (width == this.width && height == this.height) return
        this.width = width
        this.height = height
        releaseCodec()
    }

    @Synchronized
    fun attach(target: Surface) {
        surface = target
        releaseCodec()
    }

    /** Stops drawing on [target]; ignored when a different surface has been attached since. */
    @Synchronized
    fun detach(target: Surface? = null) {
        if (target != null && target !== surface) return
        releaseCodec()
        surface = null
    }

    @Synchronized
    fun reset() {
        releaseCodec()
        width = 0
        height = 0
    }

    @Synchronized
    fun feed(data: ByteArray, key: Boolean) {
        if (key && codec == null) startCodec(data)
        val decoder = codec ?: return
        if (waitingForKey && !key) return
        try {
            val index = decoder.dequeueInputBuffer(0)
            if (index < 0) {
                waitingForKey = true
                return
            }
            val buffer: ByteBuffer = decoder.getInputBuffer(index) ?: return
            buffer.clear()
            if (data.size > buffer.capacity()) {
                decoder.queueInputBuffer(index, 0, 0, 0, 0)
                waitingForKey = true
                return
            }
            buffer.put(data)
            decoder.queueInputBuffer(index, 0, data.size, System.nanoTime() / 1000, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            if (key) waitingForKey = false
        } catch (_: IllegalStateException) {
            releaseCodec()
        }
    }

    private fun startCodec(keyFrame: ByteArray) {
        val target = surface ?: return
        if (width <= 0 || height <= 0) return
        val sets = extractParameterSets(keyFrame) ?: return
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(sets.first))
                setByteBuffer("csd-1", ByteBuffer.wrap(sets.second))
                setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                setInteger(MediaFormat.KEY_PRIORITY, 0)
            }
            val decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            decoder.configure(format, target, null, 0)
            decoder.start()
            codec = decoder
            waitingForKey = true
            Thread({ drain(decoder) }, "orbit-screen-decoder").start()
        } catch (_: Exception) {
            codec = null
        }
    }

    private fun drain(decoder: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (codec === decoder) {
            try {
                val index = decoder.dequeueOutputBuffer(info, 50_000)
                if (index >= 0) decoder.releaseOutputBuffer(index, true)
            } catch (_: Exception) {
                return
            }
        }
    }

    private fun releaseCodec() {
        val old = codec
        codec = null
        waitingForKey = true
        if (old != null) {
            runCatching { old.stop() }
            runCatching { old.release() }
        }
    }
}
