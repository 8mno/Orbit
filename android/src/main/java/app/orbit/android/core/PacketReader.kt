package app.orbit.android.core

/** Accumulates bytes from a stream and yields complete newline-terminated packets. */
class PacketReader {
    private var buffer = ByteArray(1024)
    private var size = 0

    /** Bytes at the start of [buffer] already known to contain no newline. */
    private var scanned = 0

    fun push(data: ByteArray, length: Int = data.size) {
        if (size + length > buffer.size) {
            buffer = buffer.copyOf(maxOf(buffer.size * 2, size + length))
        }
        System.arraycopy(data, 0, buffer, size, length)
        size += length
    }

    /**
     * Returns the next complete packet, or null if more data is needed.
     * After a [PacketException] the offending line is discarded and reading can continue,
     * except when a line exceeds [MAX_PACKET_SIZE], after which the connection should be dropped.
     */
    fun next(): Packet? {
        while (true) {
            val newline = indexOfNewline()
            if (newline < 0) {
                scanned = size
                if (size > MAX_PACKET_SIZE) throw PacketException("packet exceeds maximum size")
                return null
            }
            if (newline > MAX_PACKET_SIZE) throw PacketException("packet exceeds maximum size")
            val line = String(buffer, 0, newline, Charsets.UTF_8)
            val consumed = newline + 1
            System.arraycopy(buffer, consumed, buffer, 0, size - consumed)
            size -= consumed
            scanned = 0
            if (line.isBlank()) continue
            return Packet.parse(line)
        }
    }

    private fun indexOfNewline(): Int {
        for (i in scanned until size) {
            if (buffer[i] == '\n'.code.toByte()) return i
        }
        return -1
    }
}
