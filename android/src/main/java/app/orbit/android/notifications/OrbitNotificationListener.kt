package app.orbit.android.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.orbit.android.OrbitApp

/** Forwards notification content only after the user explicitly enables Orbit in Android settings. */
class OrbitNotificationListener : NotificationListenerService() {
    /** Last forwarded content per notification key, so progress updates do not repeat. */
    private val forwarded = HashMap<String, Int>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val signature = (title + "\u0000" + text).hashCode()
        val repeated = synchronized(forwarded) {
            if (forwarded[sbn.key] == signature) {
                true
            } else {
                if (forwarded.size >= MAX_TRACKED) forwarded.clear()
                forwarded[sbn.key] = signature
                false
            }
        }
        if (repeated) return
        (application as? OrbitApp)?.controller?.sendNotification(
            packageName = sbn.packageName,
            title = title,
            text = text,
            postedAt = sbn.postTime,
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        synchronized(forwarded) { forwarded.remove(sbn.key) }
    }

    private companion object {
        const val MAX_TRACKED = 256
    }
}
