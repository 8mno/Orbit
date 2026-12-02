package app.orbit.android.link

import android.content.Context
import android.content.Intent
import android.os.Build
import app.orbit.android.core.Packet
import app.orbit.android.core.Pairing
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import org.json.JSONObject

sealed interface LinkState {
    data object Idle : LinkState
    data object Connecting : LinkState
    data class Reconnecting(val attempt: Int) : LinkState
    data class NeedsPairing(val peer: PeerInfo) : LinkState
    data class Pairing(
        val peer: PeerInfo,
        val code: String,
        val youAccepted: Boolean,
        val peerAccepted: Boolean,
    ) : LinkState
    data class Connected(val peer: PeerInfo, val lastPingMs: Long?) : LinkState
    data class Failed(val message: String) : LinkState
}

private sealed interface Command {
    data object RequestPairing : Command
    data object Accept : Command
    data object Reject : Command
    data object Ping : Command
    data object Disconnect : Command
    data object PairingTimeout : Command
}

private sealed interface Event {
    class Incoming(val result: ChannelResult<Packet>) : Event
    class Cmd(val command: Command) : Event
}

private const val PAIRING_TIMEOUT_MS = 60_000L

/** Owns the connection to the desktop and drives it through connect, pair and ping. */
class LinkController(context: Context, private val scope: CoroutineScope) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    val trust = TrustStore(File(appContext.filesDir, "trusted.json"))

    private val identityDeferred: Deferred<Result<Identity>> =
        scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) { runCatching { Identity.loadOrCreate() } }

    private val mutableState = MutableStateFlow<LinkState>(LinkState.Idle)
    val state: StateFlow<LinkState> = mutableState.asStateFlow()

    val lastHost: String get() = prefs.getString("host", "") ?: ""
    val lastPort: String get() = prefs.getString("port", "17160") ?: "17160"

    private var job: Job? = null
    private var commands: Channel<Command>? = null
    @Volatile private var reconnectRequested = false

    suspend fun identity(): Result<Identity> = identityDeferred.await()

    fun connect(host: String, port: Int) {
        val current = mutableState.value
        if (current !is LinkState.Idle && current !is LinkState.Failed && current !is LinkState.Reconnecting) return
        prefs.edit().putString("host", host).putString("port", port.toString()).apply()
        reconnectRequested = true
        startConnection(host, port)
        val service = Intent(appContext, app.orbit.android.OrbitConnectionService::class.java)
        if (Build.VERSION.SDK_INT >= 26) appContext.startForegroundService(service) else appContext.startService(service)
    }

    private fun startConnection(host: String, port: Int) {
        if (job?.isActive == true) return
        val queue = Channel<Command>(Channel.UNLIMITED)
        commands = queue
        job = scope.launch { run(host, port, queue) }
    }

    fun resumeAutoReconnect() {
        reconnectRequested = true
        if (job?.isActive == true) return
        val host = lastHost
        val port = lastPort.toIntOrNull() ?: return
        if (host.isNotBlank() && port in 1..65535) startConnection(host, port)
    }

    fun stopAutoReconnect() {
        reconnectRequested = false
        if (job?.isActive == true) post(Command.Disconnect) else mutableState.value = LinkState.Idle
    }

    fun requestPairing() = post(Command.RequestPairing)

    fun acceptPairing() = post(Command.Accept)

    fun rejectPairing() = post(Command.Reject)

    fun ping() = post(Command.Ping)

    fun disconnect() {
        reconnectRequested = false
        if (job?.isActive == true) post(Command.Disconnect) else mutableState.value = LinkState.Idle
        appContext.stopService(Intent(appContext, app.orbit.android.OrbitConnectionService::class.java))
    }

    /** Removes a paired desktop and drops the connection. */
    fun forget(deviceId: String) {
        trust.remove(deviceId)
        disconnect()
    }

    private fun post(command: Command) {
        commands?.trySend(command)
    }

    private fun fail(message: String) {
        mutableState.value = LinkState.Failed(message)
    }

    private fun describe(e: Exception): String = e.message ?: e.javaClass.simpleName

    private suspend fun run(host: String, port: Int, queue: Channel<Command>) {
        val identity = identityDeferred.await().getOrElse {
            fail("Identity error: ${it.message}")
            return
        }
        var attempt = 0
        while (reconnectRequested) {
            mutableState.value = if (attempt == 0) LinkState.Connecting else LinkState.Reconnecting(attempt)
            try {
                val session = withContext(Dispatchers.IO) { OrbitLink.connect(identity, host, port) }
                session.use { handle(identity, it, queue) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                fail(describe(e))
            }
            if (!reconnectRequested) break
            attempt += 1
            mutableState.value = LinkState.Reconnecting(attempt)
            delay((1_000L shl (attempt - 1).coerceAtMost(5)).coerceAtMost(30_000L))
        }
        if (!reconnectRequested) mutableState.value = LinkState.Idle
    }

    private suspend fun handle(identity: Identity, session: OrbitSession, queue: Channel<Command>) {
        val peer = session.peer
        val incoming = session.startReading(scope)
        if (trust.isTrusted(peer.fingerprint) && !peer.paired) {
            trust.remove(peer.deviceId)
        }
        var youAccepted = false
        var peerAccepted = false
        var code = ""
        var pingSentAt = 0L
        var timer: Job? = null

        mutableState.value =
            if (trust.isTrusted(peer.fingerprint)) LinkState.Connected(peer, null) else LinkState.NeedsPairing(peer)

        suspend fun send(packet: Packet) = withContext(Dispatchers.IO) { session.send(packet) }

        fun finishIfBothAccepted() {
            if (!youAccepted || !peerAccepted) return
            trust.add(PairedDesktop(peer.deviceId, peer.deviceName, peer.fingerprint))
            timer?.cancel()
            mutableState.value = LinkState.Connected(peer, null)
        }

        try {
            while (true) {
                val event = select<Event> {
                    incoming.onReceiveCatching { Event.Incoming(it) }
                    queue.onReceive { Event.Cmd(it) }
                }
                when (event) {
                    is Event.Incoming -> {
                        val packet = event.result.getOrNull()
                        if (packet == null) {
                            val cause = event.result.exceptionOrNull()
                            val wasConnected = mutableState.value is LinkState.Connected
                            fail(
                                when {
                                    cause != null -> "Connection error: ${cause.message ?: cause.javaClass.simpleName}"
                                    wasConnected -> "The desktop closed the connection"
                                    else -> "The desktop closed the connection before pairing finished"
                                },
                            )
                            return
                        }
                        when (packet.type) {
                            "orbit.pair" -> when (packet.body.optString("action")) {
                                "accept" -> {
                                    if (mutableState.value is LinkState.Pairing) {
                                        peerAccepted = true
                                        mutableState.value = LinkState.Pairing(peer, code, youAccepted, peerAccepted)
                                        finishIfBothAccepted()
                                    }
                                }
                                "reject" -> {
                                    fail("Pairing was rejected on the desktop")
                                    return
                                }
                            }
                            "orbit.ping" -> {
                                val current = mutableState.value
                                if (current is LinkState.Connected && pingSentAt > 0) {
                                    mutableState.value =
                                        LinkState.Connected(current.peer, System.currentTimeMillis() - pingSentAt)
                                }
                            }
                        }
                    }

                    is Event.Cmd -> when (event.command) {
                        Command.RequestPairing -> if (mutableState.value is LinkState.NeedsPairing) {
                            val body = JSONObject().put("action", "request").put("deviceName", Build.MODEL)
                            send(Packet.create("orbit.pair", body))
                            code = Pairing.verificationCode(identity.fingerprint, peer.fingerprint)
                            mutableState.value = LinkState.Pairing(peer, code, youAccepted = false, peerAccepted = false)
                            timer = scope.launch {
                                delay(PAIRING_TIMEOUT_MS)
                                queue.trySend(Command.PairingTimeout)
                            }
                        }

                        Command.Accept -> if (mutableState.value is LinkState.Pairing && !youAccepted) {
                            send(Packet.create("orbit.pair", JSONObject().put("action", "accept")))
                            youAccepted = true
                            mutableState.value = LinkState.Pairing(peer, code, youAccepted, peerAccepted)
                            finishIfBothAccepted()
                        }

                        Command.Reject -> if (mutableState.value is LinkState.Pairing) {
                            try {
                                send(Packet.create("orbit.pair", JSONObject().put("action", "reject")))
                            } catch (_: IOException) {
                            }
                            fail("Pairing cancelled")
                            return
                        }

                        Command.Ping -> if (mutableState.value is LinkState.Connected) {
                            pingSentAt = System.currentTimeMillis()
                            send(Packet.create("orbit.ping", JSONObject().put("sentAt", pingSentAt)))
                        }

                        Command.Disconnect -> {
                            mutableState.value = LinkState.Idle
                            return
                        }

                        Command.PairingTimeout -> if (mutableState.value is LinkState.Pairing) {
                            fail("Pairing timed out")
                            return
                        }
                    }
                }
            }
        } catch (e: IOException) {
            fail("Connection error: ${describe(e)}")
        } finally {
            timer?.cancel()
        }
    }
}
