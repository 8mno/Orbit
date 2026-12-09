package app.orbit.android.link

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class BackupException(message: String) : Exception(message)

/** Password-based encryption for backup files: PBKDF2-HMAC-SHA256 into AES-256-GCM. */
object BackupCrypto {
    private val MAGIC = "ORBITBK1".toByteArray(Charsets.US_ASCII)
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val ITERATIONS = 150_000

    /** PBKDF2 with HMAC-SHA256, written out because the platform only offers it from Android 8. */
    fun pbkdf2(password: ByteArray, salt: ByteArray, iterations: Int, length: Int = 32): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password, "HmacSHA256"))
        val result = ByteArray(length)
        var produced = 0
        var block = 1
        while (produced < length) {
            mac.update(salt)
            mac.update(byteArrayOf((block ushr 24).toByte(), (block ushr 16).toByte(), (block ushr 8).toByte(), block.toByte()))
            var u = mac.doFinal()
            val t = u.copyOf()
            for (i in 1 until iterations) {
                u = mac.doFinal(u)
                for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            val count = minOf(t.size, length - produced)
            System.arraycopy(t, 0, result, produced, count)
            produced += count
            block++
        }
        return result
    }

    fun encrypt(plain: ByteArray, password: String, iterations: Int = ITERATIONS): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val key = pbkdf2(password.toByteArray(Charsets.UTF_8), salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val iterationBytes = byteArrayOf((iterations ushr 24).toByte(), (iterations ushr 16).toByte(), (iterations ushr 8).toByte(), iterations.toByte())
        val header = MAGIC + iterationBytes + salt + iv
        cipher.updateAAD(header)
        return header + cipher.doFinal(plain)
    }

    fun decrypt(data: ByteArray, password: String): ByteArray {
        val headerSize = MAGIC.size + 4 + SALT_BYTES + IV_BYTES
        if (data.size < headerSize + 16 || !data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            throw BackupException("This is not an Orbit backup.")
        }
        var offset = MAGIC.size
        val iterations = ((data[offset].toInt() and 0xFF) shl 24) or ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or (data[offset + 3].toInt() and 0xFF)
        if (iterations !in 1..5_000_000) throw BackupException("This is not an Orbit backup.")
        offset += 4
        val salt = data.copyOfRange(offset, offset + SALT_BYTES)
        offset += SALT_BYTES
        val iv = data.copyOfRange(offset, offset + IV_BYTES)
        val key = pbkdf2(password.toByteArray(Charsets.UTF_8), salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(data.copyOfRange(0, headerSize))
        return try {
            cipher.doFinal(data, headerSize, data.size - headerSize)
        } catch (e: GeneralSecurityException) {
            throw BackupException("Wrong password, or the file is damaged.")
        }
    }
}
