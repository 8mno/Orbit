package app.orbit.android.link

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import app.orbit.android.core.MAX_CLIPBOARD_PAYLOAD
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/** A picture ready to cross the link: PNG or JPEG bytes no larger than one payload. */
class PreparedImage(val bytes: ByteArray, val mime: String)

object ClipboardImages {
    private const val MAX_SOURCE_BYTES = 40 * 1024 * 1024
    private const val MAX_SIDE = 2048

    /** "image/png" or "image/jpeg" judged by the first bytes, or null for anything else. */
    fun imageMime(bytes: ByteArray): String? = when {
        bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte() &&
            bytes[3] == 'G'.code.toByte() && bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte() -> "image/png"
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "image/jpeg"
        else -> null
    }

    /** The power-of-two sample size that brings the longer side of a [width] x [height] picture to [maxSide] or less. */
    fun sampleSize(width: Int, height: Int, maxSide: Int = MAX_SIDE): Int {
        var sample = 1
        var longest = maxOf(width, height)
        while (longest > maxSide) {
            longest /= 2
            sample *= 2
        }
        return sample
    }

    private fun readLimited(stream: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            if (out.size() > limit) return null
        }
        return out.toByteArray()
    }

    /** Reads the picture behind [uri]. A PNG or JPEG that already fits is sent as is, anything else is shrunk to a JPEG. */
    fun prepare(context: Context, uri: Uri): PreparedImage? = try {
        val resolver = context.contentResolver
        val raw = resolver.openInputStream(uri)?.use { readLimited(it, MAX_SOURCE_BYTES) }
        val mime = raw?.let(::imageMime)
        if (raw != null && mime != null && raw.size <= MAX_CLIPBOARD_PAYLOAD) {
            PreparedImage(raw, mime)
        } else if (raw == null) {
            null
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight) }
            var bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
            var result: PreparedImage? = null
            var attempts = 0
            while (bitmap != null && result == null && attempts < 6) {
                for (quality in intArrayOf(85, 70, 55)) {
                    val out = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                    if (out.size() <= MAX_CLIPBOARD_PAYLOAD) {
                        result = PreparedImage(out.toByteArray(), "image/jpeg")
                        break
                    }
                }
                if (result == null) {
                    val smaller = Bitmap.createScaledBitmap(bitmap, (bitmap.width * 3) / 4, (bitmap.height * 3) / 4, true)
                    if (smaller !== bitmap) bitmap.recycle()
                    bitmap = smaller
                    attempts++
                }
            }
            result
        }
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    /** Stores a received picture in the app cache and returns a content URI the clipboard can hand to other apps. */
    fun saveReceived(context: Context, bytes: ByteArray): Uri? {
        val mime = imageMime(bytes) ?: return null
        return try {
            val folder = File(context.cacheDir, "clipboard").apply { mkdirs() }
            folder.listFiles()?.forEach { it.delete() }
            val file = File(folder, "orbit-picture." + if (mime == "image/png") "png" else "jpg")
            file.writeBytes(bytes)
            FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        } catch (e: Exception) {
            null
        }
    }
}
