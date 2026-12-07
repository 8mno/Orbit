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

    @Test
    fun largePacketArrivingInSmallReadsIsParsedOnceComplete() {
        val packet = Packet.create("orbit.file.chunk", JSONObject().put("data", "x".repeat(200_000)))
        val encoded = packet.encode()
        val reader = PacketReader()
        var parsed: Packet? = null
        var offset = 0
        while (offset < encoded.size) {
            val end = minOf(offset + 97, encoded.size)
            reader.push(encoded.copyOfRange(offset, end))
            reader.next()?.let { parsed = it }
            offset = end
        }
        assertNotNull(parsed)
        assertEquals(200_000, parsed!!.body.getString("data").length)
        assertNull(reader.next())
    }

    @Test
    fun readerKeepsScanningCorrectlyAfterAPartialLine() {
        val first = ping(1).encode()
        val second = ping(2).encode()
        val reader = PacketReader()
        reader.push(first.copyOfRange(0, first.size - 1))
        assertNull(reader.next())
        reader.push(first.copyOfRange(first.size - 1, first.size) + second)
        assertEquals(1, reader.next()!!.body.getInt("n"))
        assertEquals(2, reader.next()!!.body.getInt("n"))
        assertNull(reader.next())
    }

    @Test
    fun dataPacketCarriesRawBytesSplitAcrossReads() {
        val bytes = ByteArray(5000) { (it % 256).toByte() }
        val wire = Packet.data("t1", 0, bytes).encode() + Packet.create("orbit.ping").encode()
        val reader = PacketReader()
        val seen = mutableListOf<Packet>()
        for (start in wire.indices step 7) {
            val end = minOf(start + 7, wire.size)
            reader.push(wire.copyOfRange(start, end))
            while (true) seen.add(reader.next() ?: break)
        }
        assertEquals(2, seen.size)
        assertEquals(DATA_PACKET, seen[0].type)
        assertTrue(bytes.contentEquals(seen[0].payload))
        assertEquals("orbit.ping", seen[1].type)
    }

    @Test
    fun dataPacketWithOversizedPayloadIsRejected() {
        val reader = PacketReader()
        reader.push("{\"id\":1,\"type\":\"orbit.file.data\",\"body\":{\"size\":99999999}}\n".toByteArray())
        assertThrows(PacketException::class.java) { reader.next() }
    }

    @Test
    fun mirrorFramesCarryARawPayload() {
        val data = byteArrayOf(0, 0, 0, 1, 0x65, 9)
        val encoded = Packet.frame(data, key = true, config = false, presentationUs = 42).encode()
        val reader = PacketReader()
        reader.push(encoded, encoded.size - 3)
        assertNull(reader.next())
        reader.push(encoded.copyOfRange(encoded.size - 3, encoded.size))
        val packet = reader.next()!!
        assertEquals(MIRROR_FRAME, packet.type)
        assertTrue(packet.body.getBoolean("key"))
        assertTrue(data.contentEquals(packet.payload))
    }
}
