package app.orbit.android.core

import org.json.JSONException
import org.json.JSONObject

const val PROTOCOL_VERSION = 1
const val MAX_PACKET_SIZE = 256 * 1024

/** Packet type whose JSON line is followed by `body.size` raw bytes (file data, no base64). */
const val DATA_PACKET = "orbit.file.data"
const val MAX_PAYLOAD_SIZE = 1024 * 1024

class PacketException(message: String) : Exception(message)

class Packet(val id: Long, val type: String, val body: JSONObject, val payload: ByteArray? = null) {

    /** One JSON line terminated by `\n`. */
    fun encode(): ByteArray {
        val json = JSONObject().put("id", id).put("type", type).put("body", body)
        val header = (json.toString() + "\n").toByteArray(Charsets.UTF_8)
        return if (payload == null) header else header + payload
    }

    companion object {
        fun create(type: String, body: JSONObject = JSONObject()): Packet =
            Packet(System.currentTimeMillis(), type, body)

        /** A file data packet: a JSON header line followed by [length] bytes of [data] as raw bytes. */
        fun data(transferId: String, offset: Long, data: ByteArray, length: Int = data.size): Packet {
            val bytes = if (length == data.size) data else data.copyOf(length)
            return Packet(
                System.currentTimeMillis(),
                DATA_PACKET,
                JSONObject().put("transferId", transferId).put("offset", offset).put("size", bytes.size),
                bytes,
            )
        }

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
