package app.orbit.android.link

import android.annotation.SuppressLint
import app.orbit.android.core.PacketReader
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager

/**
 * What the desktop told us about itself, plus the fingerprint of the certificate it presented.
 * [paired] is whether the desktop currently considers this phone paired.
 */
data class PeerInfo(
    val deviceId: String,
    val deviceName: String,
    val protocolVersion: Int,
    val fingerprint: String,
    val paired: Boolean,
)

/**
 * TLS 1.3 client with mutual authentication by self-signed certificates.
 *
 * The server certificate is accepted at the TLS level; its fingerprint is returned so the caller
 * can pin it. Nothing the peer sends may be acted upon until the fingerprint is trusted.
 */
object OrbitLink {
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val IDENTITY_TIMEOUT_MS = 10_000

    /** Connects, completes the handshake and reads the desktop's `orbit.identity` packet. */
    fun connect(identity: Identity, host: String, port: Int): OrbitSession {
        val context = SSLContext.getInstance("TLSv1.3")
        context.init(
            arrayOf<KeyManager>(IdentityKeyManager(identity)),
            arrayOf<TrustManager>(AcceptAnyServer),
            null,
        )
        val socket = context.socketFactory.createSocket() as SSLSocket
        try {
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = IDENTITY_TIMEOUT_MS
            socket.keepAlive = true
            socket.enabledProtocols = arrayOf("TLSv1.3")
            socket.startHandshake()
            val fingerprint = fingerprintOf(socket.session.peerCertificates[0])
            val reader = PacketReader()
            val peer = readIdentity(socket, reader, fingerprint)
            socket.soTimeout = 0
            return OrbitSession(socket, peer, reader)
        } catch (e: Throwable) {
            try {
                socket.close()
            } catch (_: IOException) {
            }
            throw e
        }
    }

    private fun readIdentity(socket: Socket, reader: PacketReader, fingerprint: String): PeerInfo {
        val input = socket.getInputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val packet = reader.next()
            if (packet != null) {
                if (packet.type != "orbit.identity") {
                    throw IOException("unexpected first packet: ${packet.type}")
                }
                return PeerInfo(
                    deviceId = packet.body.optString("deviceId"),
                    deviceName = packet.body.optString("deviceName"),
                    protocolVersion = packet.body.optInt("protocolVersion"),
                    fingerprint = fingerprint,
                    paired = packet.body.optBoolean("paired"),
                )
            }
            val n = input.read(buffer)
            if (n < 0) throw IOException("the desktop closed the connection before identifying itself")
            reader.push(buffer, n)
        }
    }

    private class IdentityKeyManager(private val identity: Identity) : X509KeyManager {
        override fun chooseClientAlias(
            keyType: Array<out String>?,
            issuers: Array<out Principal>?,
            socket: Socket?,
        ): String = Identity.ALIAS

        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String> =
            arrayOf(Identity.ALIAS)

        override fun getCertificateChain(alias: String?): Array<X509Certificate> =
            arrayOf(identity.certificate)

        override fun getPrivateKey(alias: String?): PrivateKey = identity.privateKey

        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null

        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
    }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private object AcceptAnyServer : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
