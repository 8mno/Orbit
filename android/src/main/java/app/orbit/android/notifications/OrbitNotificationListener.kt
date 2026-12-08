package app.orbit.android.notifications

import android.app.Notification
import android.content.ComponentName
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
        val controller = (application as? OrbitApp)?.controller ?: return
        val replyId = if (controller.allowReplies) ReplyActions.register(sbn.key, sbn.notification) else null
        controller.sendNotification(
            packageName = sbn.packageName,
            title = title,
            text = text,
            postedAt = sbn.postTime,
            replyId = replyId,
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        synchronized(forwarded) { forwarded.remove(sbn.key) }
        ReplyActions.forget(sbn.key)
    }

    override fun onListenerConnected() {
        (application as? OrbitApp)?.controller?.mediaMonitor?.start(ComponentName(this, OrbitNotificationListener::class.java))
    }

    override fun onListenerDisconnected() {
        (application as? OrbitApp)?.controller?.mediaMonitor?.stop()
    }

    private companion object {
        const val MAX_TRACKED = 256
    }
}
