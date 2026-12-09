package app.orbit.android.link

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Builds the certificate for a software key: self-signed, EC P-256, ecdsa-with-SHA256, subject CN=orbit. */
object SelfSignedCertificate {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    private fun der(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val length = content.size
        when {
            length < 0x80 -> out.write(length)
            length < 0x100 -> { out.write(0x81); out.write(length) }
            length < 0x10000 -> { out.write(0x82); out.write(length shr 8); out.write(length and 0xFF) }
            else -> throw IllegalArgumentException("certificate part too large")
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun sequence(vararg parts: ByteArray) = der(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })

    private fun time(millis: Long): ByteArray {
        val format = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val text = format.format(Date(millis))
        return der(0x18, text.toByteArray(Charsets.US_ASCII))
    }

    fun create(pair: KeyPair, now: Long = System.currentTimeMillis()): X509Certificate {
        val ecdsaSha256 = sequence(der(0x06, byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D, 0x04, 0x03, 0x02)))
        val name = sequence(der(0x31, sequence(der(0x06, byteArrayOf(0x55, 0x04, 0x03)), der(0x0C, "orbit".toByteArray()))))
        val validity = sequence(time(now - DAY_MS), time(4_102_444_800_000L))
        val tbs = sequence(
            der(0xA0, der(0x02, byteArrayOf(2))),
            der(0x02, BigInteger.ONE.toByteArray()),
            ecdsaSha256,
            name,
            validity,
            name,
            pair.public.encoded,
        )
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(pair.private)
            update(tbs)
            sign()
        }
        val certificate = sequence(tbs, ecdsaSha256, der(0x03, byteArrayOf(0) + signature))
        return CertificateFactory.getInstance("X.509").generateCertificate(certificate.inputStream()) as X509Certificate
    }
}
