package app.orbit.android

import android.app.Application
import android.util.Log
import app.orbit.android.link.LinkController
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class OrbitApp : Application() {
    /**
     * An exception that escapes a background coroutine would otherwise reach the thread's
     * uncaught-exception handler and kill the app, taking the desktop connection with it.
     */
    private val failureHandler = CoroutineExceptionHandler { _, error ->
        Log.e("Orbit", "Background task failed", error)
    }

    val updates: app.orbit.android.update.UpdateManager by lazy {
        app.orbit.android.update.UpdateManager(this, CoroutineScope(SupervisorJob() + Dispatchers.Default + failureHandler))
    }

    val controller: LinkController by lazy {
        LinkController(this, CoroutineScope(SupervisorJob() + Dispatchers.Default + failureHandler))
    }
}
