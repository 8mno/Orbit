package app.orbit.android.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeOnLanTest {
    @Test
    fun magicPacketIsSixFFsThenTheAddressSixteenTimes() {
        val packet = WakeOnLan.magicPacket("a4:bb:6d:12:34:56")!!
        assertEquals(102, packet.size)
        assertArrayEquals(ByteArray(6) { 0xFF.toByte() }, packet.copyOfRange(0, 6))
        val mac = byteArrayOf(0xA4.toByte(), 0xBB.toByte(), 0x6D, 0x12, 0x34, 0x56)
        for (i in 0 until 16) assertArrayEquals(mac, packet.copyOfRange(6 + i * 6, 12 + i * 6))
    }

    @Test
    fun malformedAddressesAreRejected() {
        assertNull(WakeOnLan.magicPacket("a4:bb:6d:12:34"))
        assertNull(WakeOnLan.magicPacket("zz:bb:6d:12:34:56"))
        assertFalse(WakeOnLan.isValidMac(""))
        assertTrue(WakeOnLan.isValidMac("A4:BB:6D:12:34:56"))
    }
}
