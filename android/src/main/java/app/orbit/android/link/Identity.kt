package app.orbit.android.link

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.security.auth.x500.X500Principal

/**
 * This phone's long-term self-signed certificate (EC P-256). The private key never leaves
 * the Android Keystore.
 */
class Identity(val certificate: X509Certificate, val privateKey: PrivateKey) {

    val fingerprint: String get() = fingerprintOf(certificate)

    /** First 32 hex digits of the fingerprint, matching the desktop's device id derivation. */
    val deviceId: String get() = fingerprint.substring(0, 32)

    companion object {
        const val ALIAS = "orbit-identity"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val YEAR_2100_MS = 4_102_444_800_000L

        fun loadOrCreate(): Identity {
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            if (!keyStore.containsAlias(ALIAS)) generate()
            val key = keyStore.getKey(ALIAS, null) as PrivateKey
            val certificate = keyStore.getCertificate(ALIAS) as X509Certificate
            return Identity(certificate, key)
        }

        private fun generate() {
            val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(
                    KeyProperties.DIGEST_NONE,
                    KeyProperties.DIGEST_SHA256,
                    KeyProperties.DIGEST_SHA384,
                    KeyProperties.DIGEST_SHA512,
                )
                .setCertificateSubject(X500Principal("CN=orbit"))
                .setCertificateSerialNumber(BigInteger.ONE)
                .setCertificateNotBefore(Date(System.currentTimeMillis() - DAY_MS))
                .setCertificateNotAfter(Date(YEAR_2100_MS))
                .build()
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE).run {
                initialize(spec)
                generateKeyPair()
            }
        }
    }
}

/** SHA-256 of the DER-encoded certificate as 64 lowercase hex digits. */
fun fingerprintOf(certificate: Certificate): String =
    MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
        .joinToString("") { "%02x".format(it) }
