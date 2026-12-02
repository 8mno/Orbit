package app.orbit.android.link

import app.orbit.android.core.Packet
import app.orbit.android.core.PROTOCOL_VERSION
import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbitLinkTest {
    private val fingerprint = "ab".repeat(32)

    private fun identity(
        deviceId: String = fingerprint.take(32),
        protocolVersion: Int = PROTOCOL_VERSION,
        deviceName: String = "Orbit Desktop",
        paired: Boolean = true,
    ) = Packet.create(
        "orbit.identity",
        JSONObject()
            .put("deviceId", deviceId)
            .put("deviceName", deviceName)
            .put("protocolVersion", protocolVersion)
            .put("paired", paired),
    )

    @Test
    fun acceptsIdentityBoundToTheTlsCertificate() {
        val peer = OrbitLink.parseIdentity(identity(), fingerprint)
        assertEquals(fingerprint.take(32), peer.deviceId)
        assertEquals("Orbit Desktop", peer.deviceName)
        assertEquals(PROTOCOL_VERSION, peer.protocolVersion)
        assertEquals(fingerprint, peer.fingerprint)
        assertTrue(peer.paired)
    }

    @Test
    fun rejectsDeviceIdThatDoesNotMatchTheTlsCertificate() {
        assertThrows(IOException::class.java) {
            OrbitLink.parseIdentity(identity(deviceId = "cd".repeat(16)), fingerprint)
        }
    }

    @Test
    fun rejectsUnsupportedProtocolVersion() {
        assertThrows(IOException::class.java) {
            OrbitLink.parseIdentity(identity(protocolVersion = PROTOCOL_VERSION + 1), fingerprint)
        }
    }

    @Test
    fun rejectsMalformedCertificateFingerprint() {
        assertThrows(IOException::class.java) {
            OrbitLink.parseIdentity(identity(), "not-a-fingerprint")
        }
    }

    @Test
    fun rejectsMissingOrInvalidDeviceName() {
        assertThrows(IOException::class.java) {
            OrbitLink.parseIdentity(identity(deviceName = "  "), fingerprint)
        }
        assertThrows(IOException::class.java) {
            OrbitLink.parseIdentity(identity(deviceName = "x".repeat(65)), fingerprint)
        }
    }

    @Test
    fun rejectsNonBooleanPairingState() {
        val packet = Packet.create(
            "orbit.identity",
            JSONObject()
                .put("deviceId", fingerprint.take(32))
                .put("deviceName", "Orbit Desktop")
                .put("protocolVersion", PROTOCOL_VERSION)
                .put("paired", "true"),
        )
        assertThrows(IOException::class.java) {
            OrbitLink.parseIdentity(packet, fingerprint)
        }
    }

    @Test
    fun rejectsUnexpectedFirstPacket() {
        assertThrows(IOException::class.java) {
            OrbitLink.parseIdentity(Packet.create("orbit.ping"), fingerprint)
        }
    }

    @Test
    fun preservesUnpairedState() {
        val peer = OrbitLink.parseIdentity(identity(paired = false), fingerprint)
        assertFalse(peer.paired)
    }
}
