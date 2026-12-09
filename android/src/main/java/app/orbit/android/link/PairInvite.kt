package app.orbit.android.link

import java.net.URLDecoder

/** What a PC's pairing QR code carries: where it is, which certificate it must present and a one-time token. */
class PairInvite(val host: String, val port: Int, val fingerprint: String, val token: String, val name: String) {
    companion object {
        private val HOST = Regex("^[A-Za-z0-9.:\\-\\[\\]]{1,253}$")
        private val FINGERPRINT = Regex("^[0-9a-fA-F]{64}$")
        private val TOKEN = Regex("^[0-9a-fA-F]{16}$")

        /** Reads an `orbit://pair?h=..&p=..&f=..&t=..&n=..` link, or returns null if it is not a well-formed one. */
        fun parse(link: String): PairInvite? {
            val text = link.trim()
            val prefix = "orbit://pair?"
            if (!text.startsWith(prefix, ignoreCase = true)) return null
            val values = HashMap<String, String>()
            for (pair in text.substring(prefix.length).split('&')) {
                val index = pair.indexOf('=')
                if (index <= 0) continue
                try {
                    values[pair.substring(0, index)] = URLDecoder.decode(pair.substring(index + 1), "UTF-8")
                } catch (e: IllegalArgumentException) {
                    return null
                }
            }
            val host = values["h"] ?: return null
            val port = values["p"]?.toIntOrNull() ?: return null
            val fingerprint = values["f"] ?: return null
            val token = values["t"] ?: return null
            if (!HOST.matches(host) || port !in 1..65535) return null
            if (!FINGERPRINT.matches(fingerprint) || !TOKEN.matches(token)) return null
            return PairInvite(host, port, fingerprint.lowercase(), token.lowercase(), values["n"].orEmpty().take(64).ifBlank { "your PC" })
        }
    }
}
