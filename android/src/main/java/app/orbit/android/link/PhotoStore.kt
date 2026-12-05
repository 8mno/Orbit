package app.orbit.android.link

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

private const val PHOTO_SIZE = 256
private const val MAX_PHOTO_BYTES = 150 * 1024

/** Square device pictures: this phone's own and the ones paired desktops sent. */
class PhotoStore(context: Context) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, "photos").apply { mkdirs() }

    private fun fileFor(key: String) = File(directory, "$key.jpg")

    fun own(): Bitmap? = load("self")

    fun peer(deviceId: String): Bitmap? = if (isDeviceId(deviceId)) load(deviceId) else null

    fun ownBytes(): ByteArray? = fileFor("self").takeIf { it.isFile }?.readBytes()?.takeIf { it.size <= MAX_PHOTO_BYTES }

    /** Crops the picked image to a square, scales it down and stores it as this phone's picture. */
    fun setOwn(uri: Uri) {
        val resolver = appContext.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: throw IOException("Cannot read the picture")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Not a picture")
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= PHOTO_SIZE && bounds.outHeight / (sample * 2) >= PHOTO_SIZE) sample *= 2
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IOException("Cannot read the picture")
        val side = minOf(decoded.width, decoded.height)
        val square = Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(square, PHOTO_SIZE, PHOTO_SIZE, true)
        val output = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, output)
        fileFor("self").writeBytes(output.toByteArray())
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
