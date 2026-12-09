package app.orbit.android.core

import org.json.JSONException
import org.json.JSONObject

const val PROTOCOL_VERSION = 1
const val MAX_PACKET_SIZE = 256 * 1024

/** Packet type whose JSON line is followed by `body.size` raw bytes (file data, no base64). */
const val DATA_PACKET = "orbit.file.data"
/** Packet type carrying one chunk of the screen-mirroring H.264 stream as raw bytes. */
const val MIRROR_FRAME = "orbit.mirror.frame"
/** Packet type carrying one chunk of the PC's screen stream to the phone. */
const val SCREEN_FRAME = "orbit.screen.frame"
/** Packet type carrying one clipboard picture (PNG or JPEG) as raw bytes. */
const val CLIPBOARD_IMAGE = "orbit.clipboard.image"
/** Packet type carrying clipboard text too long for a JSON line, as raw UTF-8 bytes. */
const val CLIPBOARD_TEXT = "orbit.clipboard.text"
const val MAX_PAYLOAD_SIZE = 1024 * 1024
/** Largest clipboard picture or text that is synced. */
const val MAX_CLIPBOARD_PAYLOAD = 10 * 1024 * 1024

/** Whether packets of this type are followed by `body.size` raw bytes. */
fun hasPayload(type: String): Boolean =
    type == DATA_PACKET || type == MIRROR_FRAME || type == SCREEN_FRAME || type == CLIPBOARD_IMAGE || type == CLIPBOARD_TEXT

/** The payload limit for packets of this type. */
fun maxPayload(type: String): Int =
    if (type == CLIPBOARD_IMAGE || type == CLIPBOARD_TEXT) MAX_CLIPBOARD_PAYLOAD else MAX_PAYLOAD_SIZE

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

        /** A clipboard picture: a JSON header line followed by the encoded image bytes. */
        fun clipboardImage(data: ByteArray, mime: String): Packet =
            Packet(
                System.currentTimeMillis(),
                CLIPBOARD_IMAGE,
                JSONObject().put("size", data.size).put("mime", mime),
                data,
            )

        /** Long clipboard text: a JSON header line followed by the UTF-8 bytes. */
        fun clipboardText(data: ByteArray): Packet =
            Packet(System.currentTimeMillis(), CLIPBOARD_TEXT, JSONObject().put("size", data.size), data)

        /** One piece of the mirrored screen: [config] holds codec setup, otherwise a frame. */
        fun frame(data: ByteArray, key: Boolean, config: Boolean, presentationUs: Long): Packet =
            Packet(
                System.currentTimeMillis(),
                MIRROR_FRAME,
                JSONObject().put("size", data.size).put("key", key).put("config", config).put("pts", presentationUs),
                data,
            )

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
