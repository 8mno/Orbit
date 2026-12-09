package app.orbit.android.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PairInviteTest {
    private val fingerprint = "ab".repeat(32)
    private val token = "0123456789abcdef"

    @Test
    fun readsTheLinkInThePcQrCode() {
        val invite = PairInvite.parse("orbit://pair?h=192.168.1.20&p=17160&f=$fingerprint&t=$token&n=My+PC")
        assertNotNull(invite)
        assertEquals("192.168.1.20", invite!!.host)
        assertEquals(17160, invite.port)
        assertEquals(fingerprint, invite.fingerprint)
        assertEquals(token, invite.token)
        assertEquals("My PC", invite.name)
    }

    @Test
    fun refusesLinksThatAreNotWellFormed() {
        assertNull(PairInvite.parse("https://example.com"))
        assertNull(PairInvite.parse("orbit://pair?h=192.168.1.20&p=0&f=$fingerprint&t=$token"))
        assertNull(PairInvite.parse("orbit://pair?h=192.168.1.20&p=17160&f=short&t=$token"))
        assertNull(PairInvite.parse("orbit://pair?h=192.168.1.20&p=17160&f=$fingerprint&t=zz"))
        assertNull(PairInvite.parse("orbit://pair?h=a b&p=17160&f=$fingerprint&t=$token"))
        assertNull(PairInvite.parse("orbit://pair?p=17160&f=$fingerprint&t=$token"))
    }
}
