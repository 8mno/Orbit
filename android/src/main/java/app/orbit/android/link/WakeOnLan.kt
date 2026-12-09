package app.orbit.android.link

import android.content.Context
import android.net.ConnectivityManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress

/** Wake-on-LAN: a "magic packet" tells a sleeping computer's network card to switch the computer on. */
object WakeOnLan {
    private val MAC = Regex("^[0-9a-fA-F]{2}(:[0-9a-fA-F]{2}){5}$")

    fun isValidMac(mac: String): Boolean = MAC.matches(mac)

    /** Six 0xFF bytes followed by the MAC address sixteen times (102 bytes), or null for a malformed address. */
    fun magicPacket(mac: String): ByteArray? {
        if (!isValidMac(mac)) return null
        val bytes = mac.split(':').map { it.toInt(16).toByte() }.toByteArray()
        return ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { bytes[it % 6] }
    }

    /** Subnet broadcast address of the Wi-Fi or Ethernet network the phone is on, when it can be worked out. */
    private fun subnetBroadcast(context: Context): InetAddress? = runCatching {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val properties = manager.getLinkProperties(manager.activeNetwork) ?: return null
        val address = properties.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
        val ip = address.address.address
        val prefix = address.prefixLength
        if (prefix !in 8..30) return null
        val mask = (-1 shl (32 - prefix))
        val value = ((ip[0].toInt() and 0xFF) shl 24) or ((ip[1].toInt() and 0xFF) shl 16) or
            ((ip[2].toInt() and 0xFF) shl 8) or (ip[3].toInt() and 0xFF)
        val broadcast = value or mask.inv()
        InetAddress.getByAddress(byteArrayOf(
            (broadcast ushr 24).toByte(), (broadcast ushr 16).toByte(), (broadcast ushr 8).toByte(), broadcast.toByte(),
        ))
    }.getOrNull()

    /** Sends the magic packet for every address to the limited and the subnet broadcast; returns how many were sent. */
    fun send(context: Context, macs: List<String>): Int {
        val targets = listOfNotNull(InetAddress.getByName("255.255.255.255"), subnetBroadcast(context)).distinct()
        var sent = 0
        DatagramSocket().use { socket ->
            socket.broadcast = true
            for (mac in macs) {
                val packet = magicPacket(mac) ?: continue
                for (target in targets) {
                    for (port in intArrayOf(9, 7)) {
                        runCatching { socket.send(DatagramPacket(packet, packet.size, target, port)) }.onSuccess { sent++ }
                    }
                }
            }
        }
        return sent
    }
}
