package app.orbit.android.mirror

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.Display
import android.view.Surface
import app.orbit.android.core.MAX_PAYLOAD_SIZE
import app.orbit.android.core.Packet
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** What the desktop asked for. */
data class MirrorParams(val maxSize: Int, val fps: Int, val bitrate: Int)

/** Result of sizing the capture for a given screen. */
data class CaptureSize(val width: Int, val height: Int)

/** Largest size not above [maxSize] on its long side, keeping the aspect ratio, with sides divisible by 16. */
fun captureSizeFor(screenWidth: Int, screenHeight: Int, maxSize: Int): CaptureSize {
    val longSide = maxOf(screenWidth, screenHeight).coerceAtLeast(1)
    fun align(value: Int): Int {
        val scaled = if (longSide <= maxSize) value else (value.toLong() * maxSize / longSide).toInt()
        return (scaled / 16 * 16).coerceAtLeast(16)
    }
    return CaptureSize(align(screenWidth), align(screenHeight))
}

/**
 * Captures the screen with [projection], encodes it as H.264 and hands the pieces to [send].
 *
 * Encoding runs on the GPU/codec; a bounded queue sits between the encoder and the socket. When the
 * network cannot keep up, frames are dropped and everything until the next key frame is skipped, so
 * the desktop always shows a clean, recent picture instead of falling further behind.
 */
class MirrorStreamer(
    context: Context,
    private val projection: MediaProjection,
    private val params: MirrorParams,
    private val send: (Packet) -> Unit,
    private val report: (state: String, width: Int, height: Int, screenWidth: Int, screenHeight: Int, message: String) -> Unit,
) {
    private val displayManager = context.applicationContext.getSystemService(DisplayManager::class.java)
    private val thread = HandlerThread("orbit-mirror").apply { start() }
    private val handler = Handler(thread.looper)
    private val queue = ArrayBlockingQueue<Packet>(QUEUE_SIZE)

    @Volatile private var running = false
    @Volatile private var waitingForKey = false
    @Volatile private var codec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var screenWidth = 0
    private var screenHeight = 0
    private var writer: Thread? = null

    fun start() {
        running = true
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stop("The screen sharing permission ended")
            }
        }, handler)
        writer = Thread({ writeLoop() }, "orbit-mirror-writer").also { it.start() }
        handler.post { startPipeline(first = true) }
        handler.postDelayed(::watchRotation, ROTATION_POLL_MS)
    }

    fun requestKeyFrame() {
        try {
            codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        } catch (_: IllegalStateException) {
        }
    }

    fun stop(message: String = "") {
        if (!running) return
        running = false
        handler.removeCallbacksAndMessages(null)
        handler.post {
            releaseCodec()
            runCatching { virtualDisplay?.release() }
            virtualDisplay = null
            runCatching { projection.stop() }
            report("stopped", 0, 0, 0, 0, message)
            thread.quitSafely()
        }
        writer?.interrupt()
    }

    private fun realSize(): Triple<Int, Int, Int> {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        displayManager.getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(metrics)
        return Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
    }

    private fun startPipeline(first: Boolean) {
        if (!running) return
        val (width, height, dpi) = realSize()
        screenWidth = width
        screenHeight = height
        val size = captureSizeFor(width, height, params.maxSize)
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, size.width, size.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, params.bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, params.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
                setInteger(MediaFormat.KEY_PRIORITY, 0)
                setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                // Re-send the last picture when the screen is still, so key-frame requests and new viewers are served.
                setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 500_000L)
                setInteger("prepend-sps-pps-to-idr-frames", 1)
            }
            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = encoder.createInputSurface()
            encoder.start()
            codec = encoder
            inputSurface = surface
            waitingForKey = false
            val display = virtualDisplay
            if (display == null) {
                virtualDisplay = projection.createVirtualDisplay(
                    "orbit-mirror", size.width, size.height, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, handler,
                )
            } else {
                display.resize(size.width, size.height, dpi)
                display.surface = surface
            }
            Thread({ drainLoop(encoder) }, "orbit-mirror-encoder").start()
            report("started", size.width, size.height, width, height, "")
        } catch (e: Exception) {
            stop(if (first) "This phone could not start screen sharing: ${e.message ?: e.javaClass.simpleName}" else "Screen sharing stopped: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** Rotation changes the screen size; the encoder and virtual display are rebuilt for the new size. */
    private fun watchRotation() {
        if (!running) return
        val (width, height, _) = realSize()
        if (width != screenWidth || height != screenHeight) {
            releaseCodec()
            queue.clear()
            startPipeline(first = false)
        }
        handler.postDelayed(::watchRotation, ROTATION_POLL_MS)
    }

    private fun releaseCodec() {
        val old = codec
        codec = null
        if (old != null) {
            runCatching { old.stop() }
            runCatching { old.release() }
        }
        runCatching { inputSurface?.release() }
        inputSurface = null
    }

    private fun drainLoop(encoder: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (running && codec === encoder) {
            val index = try {
                encoder.dequeueOutputBuffer(info, 100_000)
            } catch (_: Exception) {
                break
            }
            if (index < 0) continue
            try {
                val buffer = encoder.getOutputBuffer(index)
                if (buffer != null && info.size > 0) {
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val bytes = ByteArray(info.size)
                    buffer.get(bytes)
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                    enqueue(bytes, key, config, info.presentationTimeUs)
                }
                encoder.releaseOutputBuffer(index, false)
            } catch (_: Exception) {
                break
            }
        }
    }

    private fun enqueue(bytes: ByteArray, key: Boolean, config: Boolean, presentationUs: Long) {
        if (bytes.size > MAX_PAYLOAD_SIZE) {
            if (!config) {
                waitingForKey = true
                requestKeyFrame()
            }
            return
        }
        val packet = Packet.frame(bytes, key, config, presentationUs)
        if (config) {
            queue.offer(packet, 200, TimeUnit.MILLISECONDS)
            return
        }
        if (waitingForKey && !key) return
        if (queue.offer(packet)) {
            if (key) waitingForKey = false
        } else {
            waitingForKey = true
            requestKeyFrame()
        }
    }

    private fun writeLoop() {
        try {
            while (running) {
                val packet = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                send(packet)
            }
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            stop("The connection to your PC was interrupted")
        }
    }

    private companion object {
        const val QUEUE_SIZE = 4
        const val ROTATION_POLL_MS = 1_000L
    }
}
