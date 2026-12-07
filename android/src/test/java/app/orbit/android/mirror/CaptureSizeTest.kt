package app.orbit.android.mirror

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureSizeTest {
    @Test
    fun scalesDownToTheLongSideAndAlignsTo16() {
        val size = captureSizeFor(1080, 2400, 1280)
        assertEquals(576, size.width)
        assertEquals(1280, size.height)
    }

    @Test
    fun neverScalesUp() {
        val size = captureSizeFor(480, 800, 1920)
        assertEquals(480, size.width)
        assertEquals(800, size.height)
    }

    @Test
    fun landscapeKeepsItsOrientation() {
        val size = captureSizeFor(2400, 1080, 1280)
        assertTrue(size.width > size.height)
        assertEquals(1280, size.width)
    }
}
