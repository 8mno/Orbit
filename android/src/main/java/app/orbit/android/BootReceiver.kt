package app.orbit.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Reconnects to paired desktops after the phone restarts or Orbit is updated, and says when an update finished. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED) app.orbit.android.update.announceUpdated(context)
        val controller = (context.applicationContext as OrbitApp).controller
        if (controller.startOnBoot) controller.autoConnect()
    }
}
