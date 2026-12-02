package app.orbit.android.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketTest {

    private fun ping(n: Int = 0) = Packet.create("orbit.ping", JSONObject().put("n", n))

    @Test
    fun roundtrip() {
        val encoded = ping(7).encode()
        assertEquals('\n'.code.toByte(), encoded.last())
        val reader = PacketReader()
        reader.push(encoded)
        val packet = reader.next()
        assertNotNull(packet)
        assertEquals("orbit.ping", packet!!.type)
        assertEquals(7, packet.body.getInt("n"))
        assertNull(reader.next())
    }

    @Test
    fun typeFieldIsNamedTypeOnTheWire() {
        val json = JSONObject(String(ping().encode()).trim())
        assertEquals("orbit.ping", json.getString("type"))
    }

    @Test
    fun packetSplitAcrossChunks() {
        val encoded = ping().encode()
        val reader = PacketReader()
        reader.push(encoded.copyOfRange(0, 7))
        assertNull(reader.next())
        reader.push(encoded.copyOfRange(7, encoded.size))
        assertNotNull(reader.next())
    }

    @Test
    fun severalPacketsInOneChunk() {
        val reader = PacketReader()
        for (i in 0 until 3) reader.push(ping(i).encode())
        for (i in 0 until 3) assertEquals(i, reader.next()!!.body.getInt("n"))
        assertNull(reader.next())
    }

    @Test
    fun invalidJsonIsReportedAndReaderRecovers() {
        val reader = PacketReader()
        reader.push("not json\n".toByteArray())
        reader.push(ping().encode())
        assertThrows(PacketException::class.java) { reader.next() }
        assertNotNull(reader.next())
    }

    @Test
    fun blankLinesAreSkipped() {
        val reader = PacketReader()
        reader.push("\n  \n".toByteArray())
        reader.push(ping().encode())
        assertNotNull(reader.next())
    }

    @Test
    fun oversizedLineIsRejected() {
        val reader = PacketReader()
        reader.push(ByteArray(MAX_PACKET_SIZE + 1) { 'a'.code.toByte() })
        assertThrows(PacketException::class.java) { reader.next() }
    }

    @Test
    fun missingBodyDefaultsToEmpty() {
        val reader = PacketReader()
        reader.push("{\"id\":1,\"type\":\"orbit.ping\"}\n".toByteArray())
        val packet = reader.next()
        assertNotNull(packet)
        assertTrue(packet!!.body.length() == 0)
    }
}
