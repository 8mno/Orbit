package app.orbit.android.core

import java.security.MessageDigest

object Pairing {
    /**
     * Short code both devices display during pairing so the user can confirm that they are
     * talking to each other. Derived from the two certificate fingerprints (lowercase hex),
     * order-independent, e.g. `DE95-0E1C`. Must match `orbit_net::pairing::verification_code`.
     */
    fun verificationCode(fingerprintA: String, fingerprintB: String): String {
        val (low, high) = if (fingerprintA <= fingerprintB) fingerprintA to fingerprintB else fingerprintB to fingerprintA
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("orbit-pair-v1:$low:$high".toByteArray(Charsets.UTF_8))
        val hex = digest.take(4).joinToString("") { "%02X".format(it) }
        return hex.substring(0, 4) + "-" + hex.substring(4)
    }
}
