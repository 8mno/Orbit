package app.orbit.android.link

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What a restore brought back, so the screen can say it plainly. */
class RestoreResult(val settings: Int, val pairedPcs: Int, val identityRestored: Boolean)

/** Exports and imports this phone's settings, paired PCs and (when it is portable) its identity. */
object BackupManager {
    private const val FORMAT = 1

    /** Preference keys that describe the moment (a half-received file) rather than a setting. */
    private fun skipped(key: String) = key.startsWith("partial.")

    fun prefsToJson(all: Map<String, *>): JSONObject {
        val out = JSONObject()
        for ((key, value) in all) {
            if (skipped(key)) continue
            val entry = JSONObject()
            when (value) {
                is String -> entry.put("t", "s").put("v", value)
                is Boolean -> entry.put("t", "b").put("v", value)
                is Int -> entry.put("t", "i").put("v", value)
                is Long -> entry.put("t", "l").put("v", value)
                is Float -> entry.put("t", "f").put("v", value.toDouble())
                is Set<*> -> entry.put("t", "set").put("v", JSONArray(value.map { it.toString() }))
                else -> continue
            }
            out.put(key, entry)
        }
        return out
    }

    fun applyPrefs(json: JSONObject, editor: SharedPreferences.Editor): Int {
        var count = 0
        for (key in json.keys()) {
            val entry = json.getJSONObject(key)
            when (entry.getString("t")) {
                "s" -> editor.putString(key, entry.getString("v"))
                "b" -> editor.putBoolean(key, entry.getBoolean("v"))
                "i" -> editor.putInt(key, entry.getInt("v"))
                "l" -> editor.putLong(key, entry.getLong("v"))
                "f" -> editor.putFloat(key, entry.getDouble("v").toFloat())
                "set" -> {
                    val array = entry.getJSONArray("v")
                    editor.putStringSet(key, (0 until array.length()).map { array.getString(it) }.toSet())
                }
                else -> continue
            }
            count++
        }
        return count
    }

    fun export(context: Context, password: String): ByteArray {
        val prefs = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
        val trustFile = File(context.filesDir, "trusted.json")
        val json = JSONObject()
            .put("format", FORMAT)
            .put("kind", "android")
            .put("prefs", prefsToJson(prefs.all))
            .put("trust", if (trustFile.exists()) trustFile.readText() else "[]")
        Identity.exportPortable(context)?.let { json.put("identity", it) }
        return BackupCrypto.encrypt(json.toString().toByteArray(Charsets.UTF_8), password)
    }

    /** Replaces this phone's settings, paired PCs and identity with the backup's. Orbit must be restarted afterwards. */
    fun restore(context: Context, data: ByteArray, password: String): RestoreResult {
        val json = try {
            JSONObject(String(BackupCrypto.decrypt(data, password), Charsets.UTF_8))
        } catch (e: JSONException) {
            throw BackupException("This is not an Orbit backup.")
        }
        if (json.optString("kind") != "android" || json.optInt("format") != FORMAT) {
            throw BackupException("This backup was not made by the Orbit phone app.")
        }
        val trust = try {
            JSONArray(json.getString("trust"))
        } catch (e: JSONException) {
            throw BackupException("The backup is damaged.")
        }
        val identity = json.optJSONObject("identity")
        if (identity != null) Identity.importPortable(context, identity)
        File(context.filesDir, "trusted.json").writeText(trust.toString())
        val prefs = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
        val editor = prefs.edit().clear()
        val settings = applyPrefs(json.getJSONObject("prefs"), editor)
        editor.commit()
        return RestoreResult(settings, trust.length(), identity != null)
    }
}
