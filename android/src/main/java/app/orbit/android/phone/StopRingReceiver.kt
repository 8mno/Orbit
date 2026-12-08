package app.orbit.android.phone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.orbit.android.OrbitApp

/** The "Stop" button on the ringing notification. */
class StopRingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as? OrbitApp)?.controller?.stopRinging()
    }
}
