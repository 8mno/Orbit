package app.orbit.android.core

import org.json.JSONException
import org.json.JSONObject

const val PROTOCOL_VERSION = 1
const val MAX_PACKET_SIZE = 256 * 1024

class PacketException(message: String) : Exception(message)

data class Packet(val id: Long, val type: String, val body: JSONObject) {

    /** One JSON line terminated by `\n`. */
    fun encode(): ByteArray {
        val json = JSONObject().put("id", id).put("type", type).put("body", body)
        return (json.toString() + "\n").toByteArray(Charsets.UTF_8)
    }

    companion object {
        fun create(type: String, body: JSONObject = JSONObject()): Packet =
            Packet(System.currentTimeMillis(), type, body)

        fun parse(line: String): Packet {
            val json = try {
                JSONObject(line)
            } catch (e: JSONException) {
                throw PacketException("invalid packet: ${e.message}")
            }
            val type = json.optString("type")
            if (type.isEmpty()) throw PacketException("invalid packet: missing type")
            return Packet(json.optLong("id"), type, json.optJSONObject("body") ?: JSONObject())
        }
    }
}
