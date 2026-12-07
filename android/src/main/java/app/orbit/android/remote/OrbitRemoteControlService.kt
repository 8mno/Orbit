package app.orbit.android.remote

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONObject

/** Opt-in, paired-session remote input. Does not capture or transmit screen contents. */
class OrbitRemoteControlService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun executeRemoteCommand(body: JSONObject): String? {
        return when (body.optString("action")) {
            "back" -> if (performGlobalAction(GLOBAL_ACTION_BACK)) null else "Back action failed"
            "home" -> if (performGlobalAction(GLOBAL_ACTION_HOME)) null else "Home action failed"
            "recents" -> if (performGlobalAction(GLOBAL_ACTION_RECENTS)) null else "Recents action failed"
            "tap" -> {
                val x = body.optInt("x", -1)
                val y = body.optInt("y", -1)
                if (!validPoint(x, y)) return "Tap coordinates are outside the screen"
                val metrics = resources.displayMetrics
                val endX = if (x < metrics.widthPixels - 1) x + 1f else x - 1f
                val endY = if (y < metrics.heightPixels - 1) y + 1f else y - 1f
                val hold = body.optLong("duration", 80).coerceIn(40, 1500)
                if (dispatchGesture(gesture(x.toFloat(), y.toFloat(), endX, endY, hold), null, null)) null
                else "Tap gesture could not be dispatched"
            }
            "swipe" -> {
                val x1 = body.optInt("x1", -1)
                val y1 = body.optInt("y1", -1)
                val x2 = body.optInt("x2", -1)
                val y2 = body.optInt("y2", -1)
                val duration = body.optLong("duration", 300).coerceIn(100, 1500)
                if (!validPoint(x1, y1) || !validPoint(x2, y2)) return "Swipe coordinates are outside the screen"
                if (dispatchGesture(gesture(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), duration), null, null)) null
                else "Swipe gesture could not be dispatched"
            }
            "text" -> {
                val text = body.optString("text")
                if (text.isEmpty() || text.length > 512) return "Text must be between 1 and 512 characters"
                val node = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    ?: return "No focused text field"
                val arguments = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                }
                if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) null
                else "Focused field rejected text input"
            }
            else -> "Unsupported remote command"
        }
    }

    private fun validPoint(x: Int, y: Int): Boolean {
        val metrics = resources.displayMetrics
        return x >= 0 && y >= 0 && x < metrics.widthPixels && y < metrics.heightPixels
    }

    private fun gesture(x1: Float, y1: Float, x2: Float, y2: Float, duration: Long): GestureDescription {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration))
            .build()
    }

    companion object {
        @Volatile
        var instance: OrbitRemoteControlService? = null
            private set
    }
}
