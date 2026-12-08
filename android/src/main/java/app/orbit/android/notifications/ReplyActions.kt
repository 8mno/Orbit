package app.orbit.android.notifications

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** Remembers the reply boxes of recent notifications so the PC can answer them. Kept in memory only. */
object ReplyActions {
    private class Entry(val action: PendingIntent, val inputs: Array<RemoteInput>, val resultKey: String)

    private const val MAX_ENTRIES = 64
    private val entries = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > MAX_ENTRIES
    }

    /** Stores the first free-text reply action of [notification] and returns its id, or null when it has none. */
    fun register(key: String, notification: Notification): String? {
        val actions = notification.actions ?: return null
        for (action in actions) {
            val inputs = action.remoteInputs ?: continue
            val input = inputs.firstOrNull { it.allowFreeFormInput } ?: continue
            val intent = action.actionIntent ?: continue
            val id = Integer.toHexString(key.hashCode()) + "-" + Integer.toHexString((notification.`when` and 0xffffff).toInt())
            synchronized(entries) { entries[id] = Entry(intent, inputs, input.resultKey) }
            return id
        }
        return null
    }

    fun forget(key: String) {
        val prefix = Integer.toHexString(key.hashCode()) + "-"
        synchronized(entries) { entries.keys.removeAll { it.startsWith(prefix) } }
    }

    /** Sends [text] to the app that posted the notification; false when it can no longer be answered. */
    fun reply(context: Context, id: String, text: String): Boolean {
        val entry = synchronized(entries) { entries[id] } ?: return false
        val results = Bundle().apply { putCharSequence(entry.resultKey, text) }
        val intent = Intent()
        RemoteInput.addResultsToIntent(entry.inputs, intent, results)
        return try {
            entry.action.send(context, 0, intent)
            true
        } catch (_: PendingIntent.CanceledException) {
            synchronized(entries) { entries.remove(id) }
            false
        }
    }
}
