package app.orbit.android.pcscreen

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class H264Test {
    private val aud = byteArrayOf(0, 0, 0, 1, 0x09, 0xf0.toByte())
    private val sps = byteArrayOf(0, 0, 0, 1, 0x67, 1, 2, 3)
    private val pps = byteArrayOf(0, 0, 0, 1, 0x68, 4)
    private val idr = byteArrayOf(0, 0, 0, 1, 0x65, 9, 9)

    @Test
    fun findsSpsAndPpsInAKeyFrame() {
        val sets = extractParameterSets(aud + sps + pps + idr)
        assertNotNull(sets)
        assertArrayEquals(sps, sets!!.first)
        assertArrayEquals(pps, sets.second)
    }

    @Test
    fun aFrameWithoutParameterSetsGivesNothing() {
        assertNull(extractParameterSets(aud + byteArrayOf(0, 0, 0, 1, 0x41, 5)))
    }

    @Test
    fun theLastNalOfTheUnitIsKeptWhole() {
        val sets = extractParameterSets(aud + idr + sps + pps)
        assertEquals(pps.size, sets!!.second.size)
    }
}
