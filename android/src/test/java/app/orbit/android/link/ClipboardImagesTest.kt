package app.orbit.android.link

import app.orbit.android.core.CLIPBOARD_IMAGE
import app.orbit.android.core.Packet
import app.orbit.android.core.hasPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardImagesTest {
    @Test
    fun recognisesPngAndJpegByTheirFirstBytes() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0)
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertEquals("image/png", ClipboardImages.imageMime(png))
        assertEquals("image/jpeg", ClipboardImages.imageMime(jpeg))
        assertNull(ClipboardImages.imageMime("GIF89a".toByteArray()))
        assertNull(ClipboardImages.imageMime(ByteArray(0)))
    }

    @Test
    fun sampleSizeShrinksTheLongerSideBelowTheLimit() {
        assertEquals(1, ClipboardImages.sampleSize(1920, 1080))
        assertEquals(2, ClipboardImages.sampleSize(4000, 3000))
        assertEquals(4, ClipboardImages.sampleSize(8000, 6000))
    }

    @Test
    fun clipboardPayloadsMayBeLargerThanOtherPayloads() {
        assertEquals(10 * 1024 * 1024, app.orbit.android.core.maxPayload(CLIPBOARD_IMAGE))
        assertEquals(10 * 1024 * 1024, app.orbit.android.core.maxPayload(app.orbit.android.core.CLIPBOARD_TEXT))
        assertEquals(1024 * 1024, app.orbit.android.core.maxPayload(app.orbit.android.core.MIRROR_FRAME))
    }

    @Test
    fun clipboardPicturesAreSentWithARawPayload() {
        assertTrue(hasPayload(CLIPBOARD_IMAGE))
        val packet = Packet.clipboardImage(byteArrayOf(1, 2, 3), "image/png")
        assertEquals(3, packet.body.getInt("size"))
        assertEquals("image/png", packet.body.getString("mime"))
        assertEquals(3, packet.payload!!.size)
    }
}
