package app.orbit.android.link

import app.orbit.android.core.Packet
import app.orbit.android.core.PacketReader
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch

private const val READ_BUFFER_SIZE = 64 * 1024

/** Packets queued between the socket and the handler; a full queue pauses reading (TCP backpressure). */
private const val INBOUND_BUFFER = 64

/** An established TLS connection to the desktop, after its identity packet has been read. */
class OrbitSession(
    private val socket: SSLSocket,
    val peer: PeerInfo,
    private val reader: PacketReader,
) : Closeable {
    private val output: OutputStream = socket.getOutputStream()

    /** Blocking write; call from an IO dispatcher. */
    fun send(packet: Packet) {
        synchronized(output) {
            output.write(packet.encode())
            output.flush()
        }
    }

    /**
     * Starts reading packets on an IO thread. The channel closes when the connection ends,
     * with the failure as its cause if there was one.
     */
    fun startReading(scope: CoroutineScope): ReceiveChannel<Packet> {
        val channel = Channel<Packet>(INBOUND_BUFFER)
        scope.launch(Dispatchers.IO) {
            try {
                while (true) {
                    val packet = reader.next() ?: break
                    channel.send(packet)
                }
                val input = socket.getInputStream()
                val buffer = ByteArray(READ_BUFFER_SIZE)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    reader.push(buffer, n)
                    while (true) {
                        val packet = reader.next() ?: break
                        channel.send(packet)
                    }
                }
                channel.close()
            } catch (e: Exception) {
                channel.close(e)
            }
        }
        return channel
    }

    override fun close() {
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }
}
