package app.orbit.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PairingTest {

    @Test
    fun matchesTheDesktopImplementation() {
        // Same vector as orbit_net::pairing::tests::known_vector.
        assertEquals("DE95-0E1C", Pairing.verificationCode("aa".repeat(32), "bb".repeat(32)))
    }

    @Test
    fun orderIndependent() {
        val a = "01".repeat(32)
        val b = "fe".repeat(32)
        assertEquals(Pairing.verificationCode(a, b), Pairing.verificationCode(b, a))
    }

    @Test
    fun differentPeersGiveDifferentCodes() {
        val a = "01".repeat(32)
        assertNotEquals(
            Pairing.verificationCode(a, "02".repeat(32)),
            Pairing.verificationCode(a, "03".repeat(32)),
        )
    }
}
