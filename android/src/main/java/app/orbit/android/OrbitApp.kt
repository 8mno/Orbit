package app.orbit.android

import android.app.Application
import app.orbit.android.link.LinkController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class OrbitApp : Application() {
    val controller: LinkController by lazy {
        LinkController(this, CoroutineScope(SupervisorJob() + Dispatchers.Default))
    }
}
