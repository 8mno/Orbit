package app.orbit.android.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

data class PhoneBattery(val percent: Int, val charging: Boolean)

data class PhoneStorage(val totalBytes: Long, val freeBytes: Long)

fun readPhoneBattery(context: Context): PhoneBattery? {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (level < 0 || scale <= 0) return null
    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    return PhoneBattery(level * 100 / scale, charging)
}

fun readPhoneStorage(): PhoneStorage {
    val stat = StatFs(Environment.getDataDirectory().path)
    return PhoneStorage(stat.totalBytes, stat.availableBytes)
}

/** "42.7 GB", "512 MB": one decimal above 1 GB, whole megabytes below. */
fun formatBytes(bytes: Long): String {
    val gb = 1024.0 * 1024 * 1024
    val mb = 1024.0 * 1024
    return when {
        bytes >= gb -> String.format(java.util.Locale.US, "%.1f GB", bytes / gb)
        bytes >= mb -> String.format(java.util.Locale.US, "%d MB", (bytes / mb).toLong())
        else -> String.format(java.util.Locale.US, "%d KB", bytes / 1024)
    }
}

@Composable
fun rememberBattery(): PhoneBattery? {
    val context = LocalContext.current
    var battery by remember { mutableStateOf(readPhoneBattery(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            battery = readPhoneBattery(context)
        }
    }
    return battery
}
