package app.orbit.android.link

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

private const val PHOTO_SIZE = 256
private const val MAX_PHOTO_BYTES = 150 * 1024
private const val MAX_SOURCE_BYTES = 100L * 1024 * 1024

/** Size arithmetic for decoding a large picture down to a small square. */
internal object PhotoMath {
    /** Largest power-of-two sample size that still leaves both sides at least [target] pixels. */
    fun sampleSize(width: Int, height: Int, target: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= target && height / (sample * 2) >= target) sample *= 2
        return sample
    }
}

/** Square device pictures: this phone's own and the ones paired desktops sent. */
class PhotoStore(context: Context) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, "photos").apply { mkdirs() }

    private fun fileFor(key: String) = File(directory, "$key.jpg")

    fun own(): Bitmap? = load("self")

    fun peer(deviceId: String): Bitmap? = if (isDeviceId(deviceId)) load(deviceId) else null

    fun ownBytes(): ByteArray? = fileFor("self").takeIf { it.isFile }?.readBytes()?.takeIf { it.size <= MAX_PHOTO_BYTES }

    /**
     * Crops the picked image to a square, scales it down and stores it as this phone's picture.
     *
     * The picked file is copied to the cache first: picker and cloud providers hand out Uris that
     * cannot always be opened twice, and both decoders then work on a plain file.
     */
    fun setOwn(uri: Uri) {
        val source = File.createTempFile("pick", ".img", appContext.cacheDir)
        try {
            copyPicked(uri, source)
            val decoded = try {
                decode(source)
            } catch (e: OutOfMemoryError) {
                throw IOException("The picture is too large to open")
            }
            val side = minOf(decoded.width, decoded.height)
            val square = Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
            val scaled = Bitmap.createScaledBitmap(square, PHOTO_SIZE, PHOTO_SIZE, true)
            val output = ByteArrayOutputStream()
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, 85, output)) throw IOException("Cannot save the picture")
            fileFor("self").writeBytes(output.toByteArray())
        } finally {
            source.delete()
        }
    }

    private fun copyPicked(uri: Uri, target: File) {
        val input = try {
            appContext.contentResolver.openInputStream(uri)
        } catch (e: java.io.FileNotFoundException) {
            null
        } catch (e: SecurityException) {
            null
        } ?: throw IOException("Orbit cannot open that file. Pick it from Gallery or Files instead")
        input.use { stream ->
            target.outputStream().use { out ->
                val copied = stream.copyTo(out)
                if (copied <= 0L) throw IOException("The file is empty")
                if (copied > MAX_SOURCE_BYTES) throw IOException("The picture is larger than 100 MB")
            }
        }
    }

    /** Newer Android decodes HEIC, AVIF and WebP and applies the camera rotation itself. */
    private fun decode(file: File): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                return decodeWithImageDecoder(file)
            } catch (e: IOException) {
                // Fall through to the older decoder before giving up.
            } catch (e: RuntimeException) {
                // Some devices throw instead of reporting an unsupported format.
            }
        }
        return decodeWithBitmapFactory(file)
    }

    @android.annotation.TargetApi(28)
    private fun decodeWithImageDecoder(file: File): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(PhotoMath.sampleSize(info.size.width, info.size.height, PHOTO_SIZE))
        }

    private fun decodeWithBitmapFactory(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("That file is not a picture Orbit can read")
        val options = BitmapFactory.Options().apply { inSampleSize = PhotoMath.sampleSize(bounds.outWidth, bounds.outHeight, PHOTO_SIZE) }
        val decoded = BitmapFactory.decodeFile(file.path, options) ?: throw IOException("That picture format is not supported")
        return rotateUpright(file, decoded)
    }

    /** Camera photos are stored sideways with an orientation tag; turn them the right way up. */
    private fun rotateUpright(file: File, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    fun clearPeer(deviceId: String) {
        if (isDeviceId(deviceId)) fileFor(deviceId).delete()
    }

    fun clearOwn() {
        fileFor("self").delete()
    }

    /** Stores a picture received from a paired desktop; false when it is not a reasonable image. */
    fun savePeer(deviceId: String, bytes: ByteArray): Boolean {
        if (!isDeviceId(deviceId) || bytes.isEmpty() || bytes.size > MAX_PHOTO_BYTES) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 1..1024 || bounds.outHeight !in 1..1024) return false
        fileFor(deviceId).writeBytes(bytes)
        return true
    }

    private fun load(key: String): Bitmap? =
        fileFor(key).takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) }

    private fun isDeviceId(value: String) = value.length == 32 && value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
}
