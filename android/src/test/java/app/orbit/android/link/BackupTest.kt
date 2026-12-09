package app.orbit.android.link

import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupTest {
    @Test
    fun pbkdf2MatchesTheRfc7914Vector() {
        // PBKDF2-HMAC-SHA256, password "passwd", salt "salt", 1 iteration, 64 bytes (RFC 7914 section 11).
        val key = BackupCrypto.pbkdf2("passwd".toByteArray(), "salt".toByteArray(), 1, 64)
        val hex = key.joinToString("") { "%02x".format(it) }
        assertTrue(hex.startsWith("55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc"))
    }

    @Test
    fun encryptedBackupsComeBackWithTheRightPassword() {
        val plain = """{"hello":"orbit"}""".toByteArray()
        val data = BackupCrypto.encrypt(plain, "correct horse", iterations = 1000)
        assertFalse(String(data, Charsets.ISO_8859_1).contains("orbit\""))
        assertArrayEquals(plain, BackupCrypto.decrypt(data, "correct horse"))
    }

    @Test
    fun aWrongPasswordOrDamagedFileIsRefused() {
        val data = BackupCrypto.encrypt("secret".toByteArray(), "right", iterations = 1000)
        try {
            BackupCrypto.decrypt(data, "wrong")
            fail("expected a refusal")
        } catch (e: BackupException) {
            assertTrue(e.message!!.contains("password"))
        }
        data[data.size - 1] = (data[data.size - 1].toInt() xor 1).toByte()
        try {
            BackupCrypto.decrypt(data, "right")
            fail("expected a refusal")
        } catch (e: BackupException) {
        }
        try {
            BackupCrypto.decrypt("not a backup at all, just text".toByteArray(), "right")
            fail("expected a refusal")
        } catch (e: BackupException) {
        }
    }

    @Test
    fun settingsKeepTheirTypesAndSkipHalfReceivedFiles() {
        val json = BackupManager.prefsToJson(
            mapOf("a" to true, "b" to "text", "c" to 5, "d" to setOf("x", "y"), "partial.k" to "content://file"),
        )
        assertEquals(setOf("a", "b", "c", "d"), json.keys().asSequence().toSet())
        assertEquals("set", json.getJSONObject("d").getString("t"))
        assertEquals(2, json.getJSONObject("d").getJSONArray("v").length())
    }

    @Test
    fun aSoftwareCertificateParsesAndSurvivesStorage() {
        val pair = KeyPairGenerator.getInstance("EC").run {
            initialize(ECGenParameterSpec("secp256r1"))
            generateKeyPair()
        }
        val certificate = SelfSignedCertificate.create(pair)
        certificate.verify(pair.public)
        assertEquals("CN=orbit", certificate.subjectX500Principal.name)
        assertEquals(64, fingerprintOf(certificate).length)
    }
}
