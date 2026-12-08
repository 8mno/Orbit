package app.orbit.android

import android.content.Context
import java.util.Calendar

/** Holds back Orbit's own alerts: always while switched on, or every day between two hours. */
class QuietMode(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("orbit", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean("quietMode", false)
        set(value) = prefs.edit().putBoolean("quietMode", value).apply()

    var hoursEnabled: Boolean
        get() = prefs.getBoolean("quietHoursOn", false)
        set(value) = prefs.edit().putBoolean("quietHoursOn", value).apply()

    var startHour: Int
        get() = prefs.getInt("quietStart", 22).coerceIn(0, 23)
        set(value) = prefs.edit().putInt("quietStart", value.coerceIn(0, 23)).apply()

    var endHour: Int
        get() = prefs.getInt("quietEnd", 7).coerceIn(0, 23)
        set(value) = prefs.edit().putInt("quietEnd", value.coerceIn(0, 23)).apply()

    fun isQuiet(hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Boolean =
        enabled || (hoursEnabled && inWindow(hour, startHour, endHour))

    companion object {
        /** Whether [hour] is inside the window; it may wrap past midnight (22 to 7). Equal ends mean never. */
        fun inWindow(hour: Int, start: Int, end: Int): Boolean = when {
            start == end -> false
            start < end -> hour in start until end
            else -> hour >= start || hour < end
        }
    }
}
