package app.orbit.android.link

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

data class DiscoveredDesktop(val name: String, val host: String, val port: Int, val deviceId: String? = null, val pairing: Boolean = false)

/** Discovers Orbit desktop daemons advertised as _orbit._tcp on the local network. */
class DesktopDiscovery(context: Context) {
    private val manager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val mutableDevices = MutableStateFlow<List<DiscoveredDesktop>>(emptyList())
    val devices: StateFlow<List<DiscoveredDesktop>> = mutableDevices.asStateFlow()
    private var listener: NsdManager.DiscoveryListener? = null
    private val resolving = mutableSetOf<String>()

    @Synchronized
    fun start() {
        if (listener != null) return
        val active = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = stop()
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = stop()
            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType != SERVICE_TYPE) return
                synchronized(this@DesktopDiscovery) {
                    if (!resolving.add(serviceInfo.serviceName)) return
                }
                @Suppress("DEPRECATION")
                manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                        synchronized(this@DesktopDiscovery) { resolving.remove(info.serviceName) }
                    }

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        val address = info.host
                        if (address != null && info.port in 1..65535) {
                            val id = info.attributes["id"]?.toString(Charsets.UTF_8)
                            val ready = info.attributes["pair"]?.toString(Charsets.UTF_8) == "1"
                            val item = DiscoveredDesktop(info.serviceName, address.hostAddress ?: return, info.port, id, ready)
                            mutableDevices.value = (mutableDevices.value.filterNot { it.name == item.name } + item)
                        }
                        synchronized(this@DesktopDiscovery) { resolving.remove(info.serviceName) }
                    }
                })
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                mutableDevices.value = mutableDevices.value.filterNot { it.name == serviceInfo.serviceName }
            }
        }
        listener = active
        manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, active)
    }

    /**
     * Looks for the desktop with [deviceId] on the network and returns its current address, or
     * null after [timeoutMs]. Starts and stops its own discovery, so do not call it while the
     * same instance is used to list nearby desktops.
     */
    suspend fun find(deviceId: String, timeoutMs: Long): DiscoveredDesktop? {
        start()
        return try {
            withTimeoutOrNull(timeoutMs) {
                devices.first { list -> list.any { it.deviceId == deviceId } }
                    .first { it.deviceId == deviceId }
            }
        } finally {
            stop()
        }
    }

    @Synchronized
    fun stop() {
        val active = listener ?: return
        listener = null
        try {
            manager.stopServiceDiscovery(active)
        } catch (_: IllegalArgumentException) {
        }
        resolving.clear()
        mutableDevices.value = emptyList()
    }

    companion object {
        const val SERVICE_TYPE = "_orbit._tcp."
    }
}
