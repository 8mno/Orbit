package app.orbit.android.link

import java.io.File
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class PairedDesktop(val deviceId: String, val name: String, val fingerprint: String)

/** Paired desktops, persisted as JSON. A missing or unreadable file is an empty store. */
class TrustStore(private val file: File) {
    private val desktops = mutableListOf<PairedDesktop>()

    init {
        load()
    }

    @Synchronized
    fun all(): List<PairedDesktop> = desktops.toList()

    @Synchronized
    fun isTrusted(fingerprint: String): Boolean = desktops.any { it.fingerprint == fingerprint }

    /** Adds a desktop, replacing any existing entry with the same device id. */
    @Synchronized
    fun add(desktop: PairedDesktop) {
        desktops.removeAll { it.deviceId == desktop.deviceId }
        desktops.add(desktop)
        save()
    }

    @Synchronized
    fun remove(deviceId: String): Boolean {
        val removed = desktops.removeAll { it.deviceId == deviceId }
        if (removed) save()
        return removed
    }

    private fun load() {
        if (!file.exists()) return
        try {
            val array = JSONArray(file.readText())
            for (i in 0 until array.length()) {
                val entry = array.getJSONObject(i)
                desktops.add(
                    PairedDesktop(
                        deviceId = entry.getString("deviceId"),
                        name = entry.getString("name"),
                        fingerprint = entry.getString("fingerprint"),
                    ),
                )
            }
        } catch (e: JSONException) {
            desktops.clear()
        }
    }

    private fun save() {
        val array = JSONArray()
        for (d in desktops) {
            array.put(
                JSONObject()
                    .put("deviceId", d.deviceId)
                    .put("name", d.name)
                    .put("fingerprint", d.fingerprint),
            )
        }
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(array.toString(2))
        if (!temp.renameTo(file)) {
            file.writeText(array.toString(2))
            temp.delete()
        }
    }
}
