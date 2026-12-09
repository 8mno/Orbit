package app.orbit.android.link

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import javax.security.auth.x500.X500Principal
import org.json.JSONObject

/**
 * This phone's long-term self-signed certificate (EC P-256). The private key never leaves
 * the Android Keystore.
 */
class Identity(val certificate: X509Certificate, val privateKey: PrivateKey, val portable: Boolean = false) {

    val fingerprint: String get() = fingerprintOf(certificate)

    /** First 32 hex digits of the fingerprint, matching the desktop's device id derivation. */
    val deviceId: String get() = fingerprint.substring(0, 32)

    companion object {
        const val ALIAS = "orbit-identity"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val YEAR_2100_MS = 4_102_444_800_000L

        private const val PORTABLE_FILE = "identity-portable.json"

        /**
         * A portable identity (a key kept in the app's own storage, so it can be backed up) wins when present.
         * Older installs keep their hardware-backed key; a fresh install gets a portable one.
         */
        fun loadOrCreate(context: Context): Identity {
            loadPortable(context)?.let { return it }
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            if (!keyStore.containsAlias(ALIAS)) {
                val created = createPortable()
                savePortable(context, created)
                return created
            }
            val key = keyStore.getKey(ALIAS, null) as PrivateKey
            val certificate = keyStore.getCertificate(ALIAS) as X509Certificate
            return Identity(certificate, key)
        }

        private fun createPortable(): Identity {
            val pair = KeyPairGenerator.getInstance("EC").run {
                initialize(ECGenParameterSpec("secp256r1"))
                generateKeyPair()
            }
            return Identity(SelfSignedCertificate.create(pair), pair.private, portable = true)
        }

        private fun toHex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

        private fun fromHex(text: String): ByteArray {
            require(text.length % 2 == 0) { "odd hex length" }
            return ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }

        private fun file(context: Context) = File(context.filesDir, PORTABLE_FILE)

        private fun loadPortable(context: Context): Identity? {
            val file = file(context)
            if (!file.exists()) return null
            return try {
                parsePortable(JSONObject(file.readText()))
            } catch (e: Exception) {
                null
            }
        }

        /** The stored form of a portable identity, or null for a hardware-backed one that cannot leave the phone. */
        fun exportPortable(context: Context): JSONObject? = try {
            file(context).takeIf { it.exists() }?.let { JSONObject(it.readText()) }
        } catch (e: Exception) {
            null
        }

        fun parsePortable(json: JSONObject): Identity {
            val key = KeyFactory.getInstance("EC")
                .generatePrivate(PKCS8EncodedKeySpec(fromHex(json.getString("key"))))
            val certificate = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(fromHex(json.getString("cert")))) as X509Certificate
            return Identity(certificate, key, portable = true)
        }

        private fun savePortable(context: Context, identity: Identity) {
            write(context, JSONObject()
                .put("key", toHex(identity.privateKey.encoded))
                .put("cert", toHex(identity.certificate.encoded)))
        }

        /** Stores [json] (from a backup) as this phone's identity; it is used from the next start. */
        fun importPortable(context: Context, json: JSONObject) {
            parsePortable(json)
            write(context, json)
        }

        private fun write(context: Context, json: JSONObject) {
            val target = file(context)
            val temporary = File(target.parentFile, "$PORTABLE_FILE.tmp")
            temporary.writeText(json.toString())
            temporary.renameTo(target)
        }

        /** Replaces a hardware-backed identity with a portable one. The PC has to pair with this phone again. */
        fun switchToPortable(context: Context) {
            savePortable(context, createPortable())
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(ALIAS)) keyStore.deleteEntry(ALIAS)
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
