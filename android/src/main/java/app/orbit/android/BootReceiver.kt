package app.orbit.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Reconnects to paired desktops after the phone restarts or Orbit is updated. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val controller = (context.applicationContext as OrbitApp).controller
        if (controller.startOnBoot) controller.autoConnect()
    }
}
