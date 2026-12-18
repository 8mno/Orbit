package app.orbit.android.link

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.util.Base64
import android.content.ContentValues
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import app.orbit.android.ActivityNotifier
import app.orbit.android.QuietMode
import app.orbit.android.notifications.ReplyActions
import app.orbit.android.phone.FindNotification
import app.orbit.android.phone.FindPhone
import app.orbit.android.phone.MediaMonitor
import android.provider.OpenableColumns
import app.orbit.android.core.Packet
import app.orbit.android.core.Pairing
import app.orbit.android.core.CLIPBOARD_IMAGE
import app.orbit.android.core.CLIPBOARD_TEXT
import app.orbit.android.core.MAX_CLIPBOARD_PAYLOAD
import app.orbit.android.core.SCREEN_FRAME
import app.orbit.android.remote.OrbitRemoteControlService
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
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

data class IncomingFileOffer(val transferId: String, val name: String, val size: Long, val sha256: String, val fileKey: String = "")
data class RemoteDeviceStatus(
    val deviceId: String,
    val deviceName: String,
    val platform: String,
    val osVersion: String,
    val batteryPercent: Int?,
    val charging: Boolean?,
    val storageTotalBytes: Long?,
    val storageFreeBytes: Long?,
    val updatedAt: Long,
)
/** The PC screen shown on this phone (Remote Control > PC screen). */
data class PcScreenState(
    val state: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
    val message: String = "",
)

/** A screen-sharing request from the desktop that is waiting for the user's permission. */
typealias MirrorRequest = app.orbit.android.mirror.MirrorParams

/** Live progress of the running transfer, shown as a bar on the Transfer screen. */
data class TransferInfo(val name: String, val sending: Boolean, val done: Long, val total: Long, val bytesPerSecond: Long)

private data class OutgoingFile(val transferId: String, val uri: Uri, val name: String, val size: Long, val fileKey: String)
private data class ReceivingFile(
    val offer: IncomingFileOffer,
    val uri: Uri,
    val output: OutputStream,
    val digest: MessageDigest = MessageDigest.getInstance("SHA-256"),
    var received: Long = 0,
    val startedAt: Long = System.currentTimeMillis(),
    var lastStatusAt: Long = 0,
)
private const val FILE_CHUNK_SIZE = 128 * 1024
private const val STATUS_INTERVAL_MS = 500L
private val SHA256_PATTERN = Regex("[0-9a-fA-F]{64}")
private const val MAX_CLIPBOARD_BYTES = 128 * 1024
private const val KEEPALIVE_INTERVAL_MS = 20_000L
private const val REPLY_TIMEOUT_MS = 40_000L
private const val STATUS_EVERY_N_KEEPALIVES = 3

enum class ActivityKind { Connection, FileSent, FileReceived, Failure }

data class ActivityEntry(val kind: ActivityKind, val text: String, val at: Long)

private sealed interface Command {
    data object SendPhoto : Command
    data object SendStatus : Command
    data object RequestPairing : Command
    data object Accept : Command
    data object Reject : Command
    data object Ping : Command
    data object Disconnect : Command
    data object PairingTimeout : Command
    data class SendFile(val uri: Uri) : Command
    /** A null [uri] saves into Downloads/Orbit, resuming an earlier partial copy when there is one. */
    data class AcceptIncomingFile(val uri: Uri?) : Command
    data object RejectIncomingFile : Command
    data object SendClipboard : Command
    data object SendClipboardIfChanged : Command
    data class SendText(val text: String) : Command
    data class SendRemoteInput(val body: JSONObject) : Command
    data class StartPcScreen(val maxSize: Int, val fps: Int, val kbps: Int) : Command
    data object StopPcScreen : Command
    data class SendNotification(val packageName: String, val title: String, val text: String, val postedAt: Long, val replyId: String? = null) : Command
    /** Any packet from the phone that carries a small JSON body. */
    data class SendRaw(val type: String, val body: JSONObject) : Command
    data class FileSendFailed(val transferId: String, val message: String) : Command
    data class ConnectionLost(val message: String) : Command
}

private sealed interface Event {
    class Incoming(val result: ChannelResult<Packet>) : Event
    class Cmd(val command: Command) : Event
}

private const val PAIRING_TIMEOUT_MS = 60_000L
private const val DEFAULT_PORT = 17160
private const val FIRST_LOOKUP_MS = 3_000L
private const val RETRY_LOOKUP_MS = 2_500L

/** Owns the connection to the desktop and drives it through connect, pair and ping. */
class LinkController(context: Context, private val scope: CoroutineScope) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    val trust = TrustStore(File(appContext.filesDir, "trusted.json"))
    private val notifier = ActivityNotifier(appContext)
    val photos = PhotoStore(appContext)

    /** Bumped when any device picture changes so screens redraw. */
    private val mutablePhotoVersion = MutableStateFlow(0)
    val photoVersion: StateFlow<Int> = mutablePhotoVersion.asStateFlow()

    private val mutableActivity = MutableStateFlow<List<ActivityEntry>>(emptyList())
    val activity: StateFlow<List<ActivityEntry>> = mutableActivity.asStateFlow()

    private fun logActivity(kind: ActivityKind, text: String) {
        mutableActivity.value = (listOf(ActivityEntry(kind, text, System.currentTimeMillis())) + mutableActivity.value).take(30)
    }

    private val mutablePhotoStatus = MutableStateFlow<String?>(null)
    /** The outcome of the last picture change, for the settings screen. */
    val photoStatus: StateFlow<String?> = mutablePhotoStatus.asStateFlow()

    /** Sets this phone's picture and shares it with the connected desktop. */
    fun setOwnPhoto(uri: Uri) {
        mutablePhotoStatus.value = "Setting your picture..."
        scope.launch(Dispatchers.IO) {
            try {
                photos.setOwn(uri)
                mutablePhotoVersion.value += 1
                announcePhoto(if (mutableState.value is LinkState.Connected) "Picture updated." else "Picture saved. Your PC gets it when it connects.")
                post(Command.SendPhoto)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                mutablePhotoStatus.value = "Cannot use that picture: ${describe(e)}"
            }
        }
    }

    /** Shows a short confirmation and clears it again unless something newer replaced it. */
    private fun announcePhoto(message: String) {
        mutablePhotoStatus.value = message
        scope.launch {
            delay(4_000)
            mutablePhotoStatus.compareAndSet(message, null)
        }
    }

    fun clearPhotoStatus() {
        mutablePhotoStatus.value = null
    }

    fun removeOwnPhoto() {
        photos.clearOwn()
        mutablePhotoVersion.value += 1
        announcePhoto("Picture removed.")
        post(Command.SendPhoto)
    }

    init {
        (appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .addPrimaryClipChangedListener { syncClipboardIfChanged() }
        scope.launch {
            var wasConnected = false
            state.collect { current ->
                val connected = current is LinkState.Connected
                if (connected && !wasConnected) {
                    if (notifyConnection) notifier.notify("Orbit connected", "Linked to ${(current as LinkState.Connected).peer.deviceName}", ActivityNotifier.CONNECTION_SLOT)
                    logActivity(ActivityKind.Connection, "Connected to ${current.peer.deviceName}")
                    mediaMonitor.resend()
                    flushQueuedShares()
                    if (pcScreenWanted != null) resumePcScreen(500L)
                    mutableWakeStatus.value = null
                } else if (!connected && wasConnected) {
                    if (notifyConnection) notifier.notify("Orbit disconnected", "Reconnecting automatically when the desktop is reachable", ActivityNotifier.CONNECTION_SLOT)
                    logActivity(ActivityKind.Connection, "Disconnected")
                }
                wasConnected = connected
            }
        }
    }

    private val identityDeferred: Deferred<Result<Identity>> =
        scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) { runCatching { Identity.loadOrCreate(appContext) } }

    private val mutableState = MutableStateFlow<LinkState>(LinkState.Idle)
    val state: StateFlow<LinkState> = mutableState.asStateFlow()
    private val mutableIncomingFileOffer = MutableStateFlow<IncomingFileOffer?>(null)
    val incomingFileOffer: StateFlow<IncomingFileOffer?> = mutableIncomingFileOffer.asStateFlow()
    private val mutableTransferStatus = MutableStateFlow<String?>(null)
    val transferStatus: StateFlow<String?> = mutableTransferStatus.asStateFlow()
    private val mutableTransferProgress = MutableStateFlow<TransferInfo?>(null)
    val transferProgress: StateFlow<TransferInfo?> = mutableTransferProgress.asStateFlow()
    private var statusText: String?
        get() = mutableTransferStatus.value
        set(value) {
            mutableTransferStatus.value = value
            mutableTransferProgress.value = null
        }

    private fun showProgress(verb: String, name: String, done: Long, total: Long, startedAt: Long) {
        mutableTransferStatus.value = progressText(verb, name, done, total, startedAt)
        val seconds = maxOf((System.currentTimeMillis() - startedAt) / 1000.0, 0.001)
        mutableTransferProgress.value = TransferInfo(name, verb == "Sending", done, total, (done / seconds).toLong())
    }
    private val mutableClipboardStatus = MutableStateFlow<String?>(null)
    val clipboardStatus: StateFlow<String?> = mutableClipboardStatus.asStateFlow()
    private val mutableRemoteDeviceStatus = MutableStateFlow<RemoteDeviceStatus?>(null)
    val remoteDeviceStatus: StateFlow<RemoteDeviceStatus?> = mutableRemoteDeviceStatus.asStateFlow()
    private val mutableRemoteControlStatus = MutableStateFlow<String?>(null)
    val remoteControlStatus: StateFlow<String?> = mutableRemoteControlStatus.asStateFlow()

    /** Set once the first-run guide has been shown, so it only opens by itself the first time. */
    var guideDone: Boolean
        get() = prefs.getBoolean("guideDone", false)
        set(value) = prefs.edit().putBoolean("guideDone", value).apply()

    val lastHost: String get() = prefs.getString("host", "") ?: ""
    val lastPort: String get() = prefs.getString("port", "17160") ?: "17160"

    /** The name this phone shows on the desktop; defaults to the manufacturer and model. */
    val deviceName: String
        get() = prefs.getString("deviceName", null)?.trim()?.takeIf { it.isNotEmpty() }
            ?: (Build.MANUFACTURER + " " + Build.MODEL).trim()

    /** Returns false if [name] is empty, too long or contains control characters. */
    fun setDeviceName(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty() || clean.length > 64 || clean.any { it.isISOControl() }) return false
        prefs.edit().putString("deviceName", clean).apply()
        post(Command.SendStatus)
        return true
    }

    private val mutableMirrorRequest = MutableStateFlow<MirrorRequest?>(null)
    /** Set while the desktop wants to show this phone's screen and the user has not decided yet. */
    val mirrorRequest: StateFlow<MirrorRequest?> = mutableMirrorRequest.asStateFlow()
    private val mutableMirrorStatus = MutableStateFlow("")
    val mirrorStatus: StateFlow<String> = mutableMirrorStatus.asStateFlow()
    @Volatile private var mirrorSender: ((Packet) -> Unit)? = null

    /** Blocking socket write for the screen encoder; fails when the desktop is not connected. */
    fun sendMirrorPacket(packet: Packet) {
        val sender = mirrorSender ?: throw IOException("Not connected")
        sender(packet)
    }

    /** Called by the permission dialog result: starts the capture or tells the desktop it was declined. */
    fun mirrorConsent(resultCode: Int, data: Intent?) {
        val params = mutableMirrorRequest.value ?: return
        mutableMirrorRequest.value = null
        app.orbit.android.mirror.MirrorService.cancelRequestNotification(appContext)
        if (resultCode == android.app.Activity.RESULT_OK && data != null) {
            mutableMirrorStatus.value = "Starting screen sharing…"
            app.orbit.android.mirror.MirrorService.start(appContext, resultCode, data, params)
        } else {
            reportMirror("denied", message = "Screen sharing was declined on the phone")
        }
    }

    /** The user declined from the Orbit screen without opening the system dialog. */
    fun declineMirror() = mirrorConsent(android.app.Activity.RESULT_CANCELED, null)

    /** Ends sharing from the phone side (notification button or Stop) and tells the desktop. */
    fun stopMirrorFromPhone() {
        app.orbit.android.mirror.MirrorService.stop(appContext)
        reportMirror("stopped", message = "Screen sharing was stopped on the phone")
    }

    private fun stopMirror() {
        mutableMirrorRequest.value = null
        mutableMirrorStatus.value = ""
        app.orbit.android.mirror.MirrorService.stop(appContext)
    }

    fun reportMirror(state: String, width: Int = 0, height: Int = 0, screenWidth: Int = 0, screenHeight: Int = 0, message: String = "") {
        mutableMirrorStatus.value = when (state) {
            "started" -> "Sharing your screen with the PC"
            "denied" -> "Screen sharing was declined"
            "error" -> message.ifEmpty { "Screen sharing failed" }
            else -> ""
        }
        val sender = mirrorSender ?: return
        scope.launch(Dispatchers.IO) {
            runCatching {
                sender(Packet.create("orbit.mirror.state", JSONObject()
                    .put("state", state)
                    .put("width", width)
                    .put("height", height)
                    .put("screenWidth", screenWidth)
                    .put("screenHeight", screenHeight)
                    .put("message", message)))
            }
        }
    }

    /** Separate from the UI's list of nearby desktops, which runs while the screen is open. */
    private val finder = DesktopDiscovery(appContext)

    private var job: Job? = null
    private var commands: Channel<Command>? = null
    @Volatile private var reconnectRequested = false

    suspend fun identity(): Result<Identity> = identityDeferred.await()

    /** A scanned QR code waiting for its PC, and whether to ask for pairing as soon as a PC that is not yet paired answers. */
    @Volatile private var invite: PairInvite? = null
    @Volatile private var pairOnConnect = false

    /** Connects to the PC in a pairing QR code, checks its certificate against the code and pairs without further taps. */
    fun connectWithInvite(code: PairInvite) {
        scope.launch {
            if (job?.isActive == true) {
                stopAutoReconnect()
                withTimeoutOrNull(3_000L) { state.first { it is LinkState.Idle || it is LinkState.Failed } }
            }
            invite = code
            pairOnConnect = false
            connect(code.host, code.port)
        }
    }

    fun reportPairLinkProblem() {
        mutableState.value = LinkState.Failed("That pairing code is not valid. Start pairing again on the PC.")
    }

    /** Connects to a PC that says it is ready to pair and asks it to pair; both screens then show the matching code. */
    fun connectToPair(host: String, port: Int) {
        invite = null
        pairOnConnect = true
        connect(host, port)
    }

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
        val port = lastPort.toIntOrNull()?.takeIf { it in 1..65535 } ?: DEFAULT_PORT
        // With a paired desktop but no usable address, run() finds it by its device id.
        if (lastHost.isNotBlank() || trust.all().isNotEmpty()) startConnection(lastHost, port)
    }

    /** Connects to the paired desktop without the user typing anything. */
    fun autoConnect() {
        val current = mutableState.value
        if (current !is LinkState.Idle && current !is LinkState.Failed) return
        if (trust.all().isEmpty()) return
        reconnectRequested = true
        resumeAutoReconnect()
        val service = Intent(appContext, app.orbit.android.OrbitConnectionService::class.java)
        if (Build.VERSION.SDK_INT >= 26) appContext.startForegroundService(service) else appContext.startService(service)
    }

    fun stopAutoReconnect() {
        reconnectRequested = false
        if (job?.isActive == true) post(Command.Disconnect) else mutableState.value = LinkState.Idle
    }

    fun requestPairing() = post(Command.RequestPairing)

    fun acceptPairing() = post(Command.Accept)

    fun rejectPairing() = post(Command.Reject)

    fun ping() = post(Command.Ping)
    fun sendFile(uri: Uri) = post(Command.SendFile(uri))
    fun acceptIncomingFile(uri: Uri) = post(Command.AcceptIncomingFile(uri))

    /** Saves the offered file into Downloads/Orbit without asking where to put it. */
    fun acceptIncomingFileToDownloads() = post(Command.AcceptIncomingFile(null))

    /** Files offered by a paired desktop are saved without asking. */
    private fun flag(key: String) = prefs.getBoolean(key, true)
    private fun setFlag(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()

    /** Feature switches (Settings > Features). Everything is on until the user turns it off. */
    var allowClipboardFromPc: Boolean
        get() = flag("allowClipboardFromPc")
        set(value) = setFlag("allowClipboardFromPc", value)
    /** Send text copied on this phone to the PC by itself (only works while Orbit is on screen). */
    var autoClipboardSync: Boolean
        get() = flag("autoClipboardSync")
        set(value) = setFlag("autoClipboardSync", value)
    var allowTextFromPc: Boolean
        get() = flag("allowTextFromPc")
        set(value) = setFlag("allowTextFromPc", value)
    var allowFilesFromPc: Boolean
        get() = flag("allowFilesFromPc")
        set(value) = setFlag("allowFilesFromPc", value)
    var forwardNotifications: Boolean
        get() = flag("forwardNotifications")
        set(value) = setFlag("forwardNotifications", value)
    var shareDeviceStatus: Boolean
        get() = flag("shareDeviceStatus")
        set(value) {
            setFlag("shareDeviceStatus", value)
            post(Command.SendStatus)
        }
    var sharePhoto: Boolean
        get() = flag("sharePhoto")
        set(value) {
            setFlag("sharePhoto", value)
            post(Command.SendPhoto)
        }
    var allowScreenRequests: Boolean
        get() = flag("allowScreenRequests")
        set(value) = setFlag("allowScreenRequests", value)
    var allowRemoteControl: Boolean
        get() = flag("allowRemoteControl")
        set(value) = setFlag("allowRemoteControl", value)

    var notifyConnection: Boolean
        get() = flag("notifyConnection")
        set(value) = setFlag("notifyConnection", value)
    var notifyFiles: Boolean
        get() = flag("notifyFiles")
        set(value) = setFlag("notifyFiles", value)
    var notifyText: Boolean
        get() = flag("notifyText")
        set(value) = setFlag("notifyText", value)

    /** When on, the PC is told that a notification arrived but not what it says. */
    var hideNotificationContent: Boolean
        get() = prefs.getBoolean("hideNotificationContent", false)
        set(value) = prefs.edit().putBoolean("hideNotificationContent", value).apply()

    var allowFindPhone: Boolean
        get() = flag("allowFindPhone")
        set(value) = setFlag("allowFindPhone", value)
    var shareMedia: Boolean
        get() = flag("shareMedia")
        set(value) {
            setFlag("shareMedia", value)
            if (value) mediaMonitor.resend() else post(Command.SendRaw("orbit.media.state", JSONObject().put("title", "")))
        }
    var allowMediaControl: Boolean
        get() = flag("allowMediaControl")
        set(value) = setFlag("allowMediaControl", value)
    var allowReplies: Boolean
        get() = flag("allowReplies")
        set(value) = setFlag("allowReplies", value)

    val quiet = QuietMode(appContext)

    private val mutableCanWake = MutableStateFlow(!prefs.getString("wolMacs", "").isNullOrEmpty())
    /** True once the PC has told this phone its network card addresses, which Wake-on-LAN needs. */
    val canWake: StateFlow<Boolean> = mutableCanWake.asStateFlow()
    private val mutableWakeStatus = MutableStateFlow<String?>(null)
    val wakeStatus: StateFlow<String?> = mutableWakeStatus.asStateFlow()

    /** Sends the Wake-on-LAN signal to the paired PC. */
    fun wakePc() {
        val macs = (prefs.getString("wolMacs", "") ?: "").split(',').filter(WakeOnLan::isValidMac)
        if (macs.isEmpty()) {
            mutableWakeStatus.value = "Connect to your PC once first, so Orbit learns how to wake it."
            return
        }
        mutableWakeStatus.value = "Sending the wake signal…"
        scope.launch(Dispatchers.IO) {
            val sent = runCatching { WakeOnLan.send(appContext, macs) }.getOrDefault(0)
            mutableWakeStatus.value = if (sent > 0) {
                "Wake signal sent. If Wake-on-LAN is on in the PC's BIOS and in Orbit's settings, it starts in a few seconds."
            } else {
                "Could not send the wake signal. Check that this phone is on the same Wi-Fi as the PC."
            }
        }
    }

    private val mutableRinging = MutableStateFlow(false)
    /** True while this phone rings because the PC asked to find it. */
    val ringing: StateFlow<Boolean> = mutableRinging.asStateFlow()

    private val findPhone = FindPhone(appContext) { isRinging ->
        mutableRinging.value = isRinging
        if (isRinging) FindNotification.show(appContext) else FindNotification.hide(appContext)
        post(Command.SendRaw("orbit.find.state", JSONObject().put("ringing", isRinging)))
    }

    fun stopRinging() = findPhone.stop()

    val mediaMonitor = MediaMonitor(appContext) { info ->
        if (shareMedia) {
            post(Command.SendRaw("orbit.media.state", JSONObject()
                .put("title", info?.title.orEmpty())
                .put("artist", info?.artist.orEmpty())
                .put("app", info?.app.orEmpty())
                .put("playing", info?.playing ?: false)))
        }
    }

    private val queuedShares = ArrayList<Uri>()
    private val mutableShareNotice = MutableStateFlow<String?>(null)
    /** Progress line for files that came in through the Android share sheet. */
    val shareNotice: StateFlow<String?> = mutableShareNotice.asStateFlow()
    private val mutableOpenFiles = MutableStateFlow(false)
    val openFilesRequest: StateFlow<Boolean> = mutableOpenFiles.asStateFlow()
    fun consumeOpenFilesRequest() { mutableOpenFiles.value = false }

    /** Files from the share sheet: sent now when connected, otherwise sent as soon as the PC connects. */
    fun shareFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val count = if (uris.size == 1) "1 file" else "${uris.size} files"
        if (mutableState.value is LinkState.Connected) {
            uris.forEach(::sendFile)
            mutableShareNotice.value = "Sending $count to your PC."
        } else {
            synchronized(queuedShares) { queuedShares.addAll(uris) }
            mutableShareNotice.value = "Your PC is not connected. $count will be sent when it connects; keep Orbit open until then."
        }
        mutableOpenFiles.value = true
    }

    private fun flushQueuedShares() {
        val pending = synchronized(queuedShares) { queuedShares.toList().also { queuedShares.clear() } }
        if (pending.isEmpty()) return
        pending.forEach(::sendFile)
        mutableShareNotice.value = "Sending ${if (pending.size == 1) "1 file" else "${pending.size} files"} to your PC."
    }

    var startOnBoot: Boolean
        get() = prefs.getBoolean("startOnBoot", true)
        set(value) = prefs.edit().putBoolean("startOnBoot", value).apply()

    var autoAcceptFiles: Boolean
        get() = prefs.getBoolean("autoAcceptFiles", true)
        set(value) = prefs.edit().putBoolean("autoAcceptFiles", value).apply()

    private fun partialUri(fileKey: String): Uri? =
        prefs.getString("partial.$fileKey", null)?.let(Uri::parse)

    private fun rememberPartial(fileKey: String, uri: Uri) {
        if (fileKey.isNotEmpty()) prefs.edit().putString("partial.$fileKey", uri.toString()).apply()
    }

    private fun forgetPartial(fileKey: String) {
        if (fileKey.isNotEmpty()) prefs.edit().remove("partial.$fileKey").apply()
    }

    /** Throws away a half-received file and the note that it could be resumed. */
    private fun dropPartial(file: ReceivingFile) {
        runCatching { file.output.close() }
        discardPartialFile(file.uri)
        forgetPartial(file.offer.fileKey)
    }

    private fun storedSize(uri: Uri): Long =
        runCatching { appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L }
            .getOrDefault(-1L)

    /** Opens where [offer] will be written: a resumed partial copy when one exists, otherwise a new file. */
    private fun openReceiveTarget(offer: IncomingFileOffer, chosen: Uri?): ReceivingFile {
        val resolver = appContext.contentResolver
        if (chosen != null) {
            val output = resolver.openOutputStream(chosen, "w") ?: throw IOException("Cannot open destination")
            return ReceivingFile(offer, chosen, output)
        }
        val partial = offer.fileKey.takeIf { it.isNotEmpty() }?.let(::partialUri)
        if (partial != null) {
            val have = storedSize(partial)
            if (have in 1 until offer.size) {
                try {
                    val digest = MessageDigest.getInstance("SHA-256")
                    resolver.openInputStream(partial)?.use { input ->
                        val buffer = ByteArray(FILE_CHUNK_SIZE)
                        var remaining = have
                        while (remaining > 0) {
                            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            if (n < 0) throw IOException("Partial file is shorter than expected")
                            digest.update(buffer, 0, n)
                            remaining -= n
                        }
                    } ?: throw IOException("Cannot read the partial file")
                    val output = resolver.openOutputStream(partial, "wa") ?: throw IOException("Cannot reopen the partial file")
                    return ReceivingFile(offer, partial, output, digest, received = have)
                } catch (e: IOException) {
                    // Fall through and start again from zero.
                }
            }
            discardPartialFile(partial)
            forgetPartial(offer.fileKey)
        }
        val uri = createDownloadsEntry(offer.name)
        val output = resolver.openOutputStream(uri, "w") ?: throw IOException("Cannot open destination")
        rememberPartial(offer.fileKey, uri)
        return ReceivingFile(offer, uri, output)
    }

    /** Android 7-9 has no MediaStore.Downloads; files go to the app's own Download/Orbit folder, which needs no permission. */
    private fun createLegacyDownloadsEntry(name: String): Uri {
        val dir = File(appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: appContext.filesDir, "Orbit")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create the Orbit download folder")
        val base = name.substringBeforeLast('.', name)
        val extension = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        var target = File(dir, name)
        var counter = 1
        while (target.exists()) {
            target = File(dir, "$base ($counter)$extension")
            counter++
        }
        if (!target.createNewFile()) throw IOException("Cannot create ${target.name}")
        return Uri.fromFile(target)
    }

    private fun createDownloadsEntry(name: String): Uri {
        if (Build.VERSION.SDK_INT < 29) return createLegacyDownloadsEntry(name)
        val extension = name.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Orbit")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        return appContext.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Cannot create a file in Downloads/Orbit")
    }

    private fun markDownloadComplete(uri: Uri) {
        runCatching {
            appContext.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        }
    }
    fun rejectIncomingFile() = post(Command.RejectIncomingFile)
    fun sendClipboard() = post(Command.SendClipboard)

    /** Sends the clipboard text if it changed since the last sync. Android only lets this succeed while Orbit has focus. */
    fun syncClipboardIfChanged() = post(Command.SendClipboardIfChanged)

    /** Last clipboard text sent to or received from the PC, so it is never sent back. */
    @Volatile
    private var lastSyncedClipboard: String? = null

    private val mutableShareStatus = MutableStateFlow<String?>(null)
    val shareStatus: StateFlow<String?> = mutableShareStatus.asStateFlow()

    /** Text handed to Orbit from the Android share sheet, waiting for the user to confirm sending. */
    private val mutableSharedText = MutableStateFlow<String?>(null)
    val sharedText: StateFlow<String?> = mutableSharedText.asStateFlow()

    fun offerSharedText(text: String?) {
        mutableSharedText.value = text?.take(MAX_CLIPBOARD_BYTES)
    }

    fun sendText(text: String) {
        mutableShareStatus.value = null
        post(Command.SendText(text))
    }
    fun sendRemoteInput(action: String, dx: Int = 0, dy: Int = 0, button: Int = 1) =
        post(Command.SendRemoteInput(JSONObject().put("action", action).put("dx", dx).put("dy", dy).put("button", button)))

    private val mutablePcScreen = MutableStateFlow(PcScreenState())
    val pcScreen: StateFlow<PcScreenState> = mutablePcScreen.asStateFlow()
    val screenDecoder = app.orbit.android.pcscreen.ScreenDecoder()

    /** Asks the PC to start showing its screen; the answer arrives in [pcScreen]. */
    fun startPcScreen(maxSize: Int, fps: Int, kbps: Int) {
        pcScreenWanted = Triple(maxSize, fps, kbps)
        pcScreenRetries = 0
        mutablePcScreen.value = PcScreenState(state = "requested")
        post(Command.StartPcScreen(maxSize, fps, kbps))
    }

    /** The settings of a PC screen session the user has not ended, so it can resume after a dropped connection. */
    private var pcScreenWanted: Triple<Int, Int, Int>? = null
    private var pcScreenRetries = 0

    private fun resumePcScreen(delayMs: Long) {
        val wanted = pcScreenWanted ?: return
        scope.launch {
            delay(delayMs)
            if (pcScreenWanted == wanted && mutableState.value is LinkState.Connected) {
                mutablePcScreen.value = PcScreenState(state = "requested")
                post(Command.StartPcScreen(wanted.first, wanted.second, wanted.third))
            }
        }
    }

    fun stopPcScreen() {
        pcScreenWanted = null
        post(Command.StopPcScreen)
        mutablePcScreen.value = PcScreenState()
        screenDecoder.reset()
    }

    /** Pointer input in PC screen pixels: "clickat", "downat", "upat" or "moveto". */
    fun sendPointer(action: String, x: Int, y: Int, button: Int = 1) =
        post(Command.SendRemoteInput(JSONObject().put("action", action).put("x", x).put("y", y).put("button", button)))

    fun sendRemoteScroll(direction: String, amount: Int = 1) =
        post(Command.SendRemoteInput(JSONObject().put("action", "scroll").put("direction", direction).put("amount", amount)))

    fun sendRemoteText(text: String) =
        post(Command.SendRemoteInput(JSONObject().put("action", "type").put("text", text)))

    fun sendRemoteCombo(combo: String) =
        post(Command.SendRemoteInput(JSONObject().put("action", "combo").put("combo", combo)))

    fun sendRemoteDoubleClick() =
        post(Command.SendRemoteInput(JSONObject().put("action", "dblclick").put("button", 1)))

    fun sendRemoteKey(key: String) =
        post(Command.SendRemoteInput(JSONObject().put("action", "key").put("key", key)))
    fun sendNotification(packageName: String, title: String, text: String, postedAt: Long, replyId: String? = null) {
        if (!forwardNotifications) return
        rememberNotificationApp(packageName)
        if (packageName in blockedNotificationApps()) return
        if (hideNotificationContent) {
            post(Command.SendNotification(packageName, "New notification", "", postedAt))
        } else {
            post(Command.SendNotification(packageName, title, text, postedAt, replyId))
        }
    }

    /** Apps that posted a notification since Orbit started tracking, for the per-app filter. */
    fun notificationApps(): List<String> =
        (prefs.getStringSet("notificationApps", emptySet()) ?: emptySet()).toList().sorted()

    fun blockedNotificationApps(): Set<String> =
        prefs.getStringSet("blockedNotificationApps", emptySet()) ?: emptySet()

    fun setNotificationAppBlocked(packageName: String, blocked: Boolean) {
        val next = blockedNotificationApps().toMutableSet()
        if (blocked) next.add(packageName) else next.remove(packageName)
        prefs.edit().putStringSet("blockedNotificationApps", next).apply()
    }

    private fun rememberNotificationApp(packageName: String) {
        synchronized(prefs) {
            val known = prefs.getStringSet("notificationApps", emptySet()) ?: emptySet()
            if (packageName in known || known.size >= 200) return
            prefs.edit().putStringSet("notificationApps", known + packageName).apply()
        }
    }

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
        var currentHost = host
        var currentPort = port

        /** Asks the network where the paired desktop is now; its IP address can change. */
        suspend fun locate(timeoutMs: Long): Boolean {
            val target = trust.all().firstOrNull() ?: return false
            val found = finder.find(target.deviceId, timeoutMs) ?: return false
            currentHost = found.host
            currentPort = found.port
            prefs.edit().putString("host", found.host).putString("port", found.port.toString()).apply()
            return true
        }

        if (currentHost.isBlank()) locate(FIRST_LOOKUP_MS)
        var attempt = 0
        while (reconnectRequested) {
            mutableState.value = if (attempt == 0) LinkState.Connecting else LinkState.Reconnecting(attempt)
            try {
                if (currentHost.isBlank()) throw IOException("Looking for your desktop on this network")
                val session = withContext(Dispatchers.IO) { OrbitLink.connect(identity, currentHost, currentPort) }
                attempt = 0
                session.use { handle(identity, it, queue) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                fail(describe(e))
            }
            if (!reconnectRequested) break
            attempt += 1
            mutableState.value = LinkState.Reconnecting(attempt)
            // The first retry goes straight to the last known address. If that fails, look for the
            // desktop (its address may have changed); the lookup doubles as the pause between attempts.
            if (attempt >= 2) {
                val started = System.currentTimeMillis()
                if (!locate(RETRY_LOOKUP_MS)) {
                    val backoff = (500L shl (attempt - 2).coerceAtMost(4)).coerceAtMost(8_000L)
                    delay((backoff - (System.currentTimeMillis() - started)).coerceAtLeast(0L))
                }
            }
        }
        if (!reconnectRequested) mutableState.value = LinkState.Idle
    }

    private suspend fun prepareOutgoingFile(uri: Uri): OutgoingFile = withContext(Dispatchers.IO) {
        val resolver = appContext.contentResolver
        var name = "file"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) name = cursor.getString(0) ?: name
        }
        name = name.substringAfterLast('/').substringAfterLast('\\').filterNot { it.isISOControl() }.take(128)
        if (name.isBlank()) throw IOException("Invalid filename")
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) size = cursor.getLong(0)
        }
        if (size < 0) {
            // The provider did not report a size; count the bytes once.
            size = 0
            resolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(FILE_CHUNK_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                }
            } ?: throw IOException("Cannot open selected file")
        }
        val fileKey = MessageDigest.getInstance("SHA-256").digest("$name:$size".toByteArray()).joinToString("") { "%02x".format(it) }
        OutgoingFile(UUID.randomUUID().toString(), uri, name, size, fileKey)
    }

    /** Reads until [buffer] is full or the stream ends, so every data frame except the last is full size. */
    private fun readFully(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = input.read(buffer, total, buffer.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private fun progressText(verb: String, name: String, done: Long, total: Long, startedAt: Long): String {
        val seconds = maxOf((System.currentTimeMillis() - startedAt) / 1000.0, 0.001)
        val speed = done / seconds
        val remaining = if (speed > 0) ((total - done) / speed).toLong() else 0L
        return "$verb $name… ${done * 100 / total}% · ${"%.1f".format(speed / 1_000_000)} MB/s · ${remaining}s left"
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
        var timer: Job? = null
        var keepAliveJob: Job? = null
        val awaitingReplySince = AtomicLong(0L)
        val remoteCommandTimes = java.util.ArrayDeque<Long>()
        var outgoingFile: OutgoingFile? = null
        var receivingFile: ReceivingFile? = null
        val sendQueue = ArrayDeque<Uri>()

        mutableState.value =
            if (trust.isTrusted(peer.fingerprint)) LinkState.Connected(peer, null) else LinkState.NeedsPairing(peer)
        if (mutableState.value is LinkState.NeedsPairing) {
            val expected = invite
            if (expected != null) {
                if (expected.fingerprint.equals(peer.fingerprint, ignoreCase = true)) {
                    queue.trySend(Command.RequestPairing)
                    queue.trySend(Command.Accept)
                } else {
                    invite = null
                    fail("The PC at that address is not the one in the code. Nothing was paired.")
                    return
                }
            } else if (pairOnConnect) {
                pairOnConnect = false
                queue.trySend(Command.RequestPairing)
            }
        } else {
            invite = null
            pairOnConnect = false
        }

        suspend fun send(packet: Packet) = withContext(Dispatchers.IO) { session.send(packet) }
        mirrorSender = { packet -> session.send(packet) }

        /** Offers the next queued file; files that cannot be read are skipped so the rest still go out. */
        suspend fun startNextSend() {
            while (outgoingFile == null) {
                val uri = sendQueue.removeFirstOrNull() ?: return
                val more = if (sendQueue.isEmpty()) "" else " (${sendQueue.size} more waiting)"
                statusText = "Preparing file…$more"
                // A file that cannot be read must not tear down the connection.
                val outgoing = try {
                    prepareOutgoingFile(uri)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    statusText = "Cannot send file: ${describe(e)}"
                    null
                } ?: continue
                outgoingFile = outgoing
                send(Packet.create("orbit.file.offer", JSONObject()
                    .put("transferId", outgoing.transferId)
                    .put("name", outgoing.name)
                    .put("size", outgoing.size)
                    .put("fileKey", outgoing.fileKey)))
                statusText = "Waiting for the desktop to accept ${outgoing.name}…$more"
            }
        }

        suspend fun sendDeviceStatus() {
            if (!shareDeviceStatus) return
            send(Packet.create("orbit.device.status", localDeviceStatus(identity)))
        }

        suspend fun sendOwnPhoto() {
            val bytes = if (sharePhoto) withContext(Dispatchers.IO) { photos.ownBytes() } else null
            if (bytes == null) {
                send(Packet.create("orbit.device.photo", JSONObject().put("removed", true)))
            } else {
                send(Packet.create("orbit.device.photo", JSONObject().put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))))
            }
        }

        fun startKeepAlive() {
            if (keepAliveJob != null) return
            keepAliveJob = scope.launch {
                var rounds = 0
                while (isActive) {
                    delay(KEEPALIVE_INTERVAL_MS)
                    try {
                        val now = System.currentTimeMillis()
                        val waitingSince = awaitingReplySince.get()
                        if (waitingSince != 0L && now - waitingSince > REPLY_TIMEOUT_MS) {
                            queue.trySend(Command.ConnectionLost("The desktop stopped responding"))
                            return@launch
                        }
                        if (mutableState.value is LinkState.Connected) {
                            awaitingReplySince.compareAndSet(0L, now)
                            send(Packet.create("orbit.ping", JSONObject().put("heartbeat", true)))
                            rounds += 1
                            if (rounds % STATUS_EVERY_N_KEEPALIVES == 0) sendDeviceStatus()
                        }
                    } catch (e: IOException) {
                        queue.trySend(Command.ConnectionLost("Connection error: ${describe(e)}"))
                        return@launch
                    }
                }
            }
        }

        suspend fun finishIfBothAccepted() {
            if (!youAccepted || !peerAccepted) return
            trust.add(PairedDesktop(peer.deviceId, peer.deviceName, peer.fingerprint))
            timer?.cancel()
            mutableState.value = LinkState.Connected(peer, null)
            sendDeviceStatus()
            sendOwnPhoto()
            startKeepAlive()
        }

        if (mutableState.value is LinkState.Connected) {
            sendDeviceStatus()
            sendOwnPhoto()
            startKeepAlive()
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
                        awaitingReplySince.set(0L)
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
                                val sentAt = packet.body.optLong("sentAt", 0L)
                                if (current is LinkState.Connected && sentAt > 0) {
                                    mutableState.value =
                                        LinkState.Connected(current.peer, System.currentTimeMillis() - sentAt)
                                }
                            }
                            "orbit.device.photo" -> if (trust.isTrusted(peer.fingerprint) && packet.body.optBoolean("removed")) {
                                withContext(Dispatchers.IO) { photos.clearPeer(peer.deviceId) }
                                mutablePhotoVersion.value += 1
                            } else if (trust.isTrusted(peer.fingerprint)) {
                                val bytes = runCatching { Base64.decode(packet.body.optString("data"), Base64.NO_WRAP) }.getOrNull()
                                if (bytes != null && withContext(Dispatchers.IO) { photos.savePeer(peer.deviceId, bytes) }) {
                                    mutablePhotoVersion.value += 1
                                }
                            }
                            "orbit.device.status" -> {
                                val battery = packet.body.optInt("batteryPercent", -1).takeIf { it in 0..100 }
                                val charging = if (packet.body.isNull("charging")) null else packet.body.optBoolean("charging")
                                val total = packet.body.optLong("storageTotalBytes", -1).takeIf { it >= 0 }
                                val free = packet.body.optLong("storageFreeBytes", -1).takeIf { it >= 0 }
                                val macs = packet.body.optJSONArray("macAddresses")?.let { array ->
                                    (0 until array.length()).map { array.optString(it) }.filter(WakeOnLan::isValidMac)
                                }.orEmpty()
                                if (macs.isNotEmpty() && trust.isTrusted(peer.fingerprint)) {
                                    prefs.edit().putString("wolMacs", macs.take(4).joinToString(",")).apply()
                                    mutableCanWake.value = true
                                }
                                mutableRemoteDeviceStatus.value = RemoteDeviceStatus(
                                    deviceId = packet.body.optString("deviceId"),
                                    deviceName = packet.body.optString("deviceName"),
                                    platform = packet.body.optString("platform"),
                                    osVersion = packet.body.optString("osVersion"),
                                    batteryPercent = battery,
                                    charging = charging,
                                    storageTotalBytes = total,
                                    storageFreeBytes = free,
                                    updatedAt = packet.body.optLong("updatedAt"),
                                )
                            }
                            "orbit.find.start" -> if (allowFindPhone) findPhone.start()
                            "orbit.find.stop" -> findPhone.stop()
                            "orbit.media.command" -> if (allowMediaControl) mediaMonitor.command(packet.body.optString("action"))
                            "orbit.notification.reply" -> if (allowReplies) {
                                ReplyActions.reply(appContext, packet.body.optString("replyId"), packet.body.optString("text").take(2048))
                            }
                            "orbit.remote.command" -> {
                                val now = System.currentTimeMillis()
                                while (remoteCommandTimes.peekFirst()?.let { now - it >= 1_000 } == true) {
                                    remoteCommandTimes.removeFirst()
                                }
                                val rateLimited = remoteCommandTimes.size >= 30
                                if (!rateLimited) remoteCommandTimes.addLast(now)
                                val service = OrbitRemoteControlService.instance
                                val error = when {
                                    !allowRemoteControl -> "Remote control is turned off in Orbit's settings on the phone"
                                    rateLimited -> "Remote command rate limit exceeded"
                                    service == null -> "Enable Orbit remote input in Android Accessibility settings"
                                    else -> service.executeRemoteCommand(packet.body)
                                }
                                val ok = !rateLimited && service != null && error == null
                                mutableRemoteControlStatus.value = if (ok) "Remote action executed" else error.orEmpty()
                                send(Packet.create("orbit.remote.result", JSONObject()
                                    .put("ok", ok)
                                    .put("reason", error ?: "")))
                            }
                            "orbit.mirror.start" -> {
                                if (!allowScreenRequests) {
                                    reportMirror("denied", message = "Screen sharing is turned off in Orbit's settings on the phone")
                                } else if (mutableState.value is LinkState.Connected) {
                                    mutableMirrorRequest.value = app.orbit.android.mirror.MirrorParams(
                                        maxSize = packet.body.optInt("maxSize", 1280).coerceIn(240, 2560),
                                        fps = packet.body.optInt("fps", 30).coerceIn(5, 60),
                                        bitrate = packet.body.optInt("bitrate", 4_000_000).coerceIn(200_000, 12_000_000),
                                    )
                                    mutableMirrorStatus.value = "Your PC wants to show this screen"
                                    app.orbit.android.mirror.MirrorService.showRequestNotification(appContext)
                                }
                            }
                            "orbit.screen.state" -> {
                                val state = PcScreenState(
                                    state = packet.body.optString("state"),
                                    width = packet.body.optInt("width"),
                                    height = packet.body.optInt("height"),
                                    screenWidth = packet.body.optInt("screenWidth"),
                                    screenHeight = packet.body.optInt("screenHeight"),
                                    message = packet.body.optString("message").take(200),
                                )
                                if (state.state == "started") screenDecoder.configure(state.width, state.height) else screenDecoder.reset()
                                when (state.state) {
                                    "started" -> pcScreenRetries = 0
                                    "denied" -> pcScreenWanted = null
                                    "stopped", "error" -> if (pcScreenWanted != null && pcScreenRetries < 3) {
                                        pcScreenRetries++
                                        resumePcScreen(2_000L)
                                    }
                                }
                                mutablePcScreen.value = state
                            }
                            SCREEN_FRAME -> packet.payload?.let { screenDecoder.feed(it, packet.body.optBoolean("key")) }
                            "orbit.mirror.stop" -> stopMirror()
                            "orbit.mirror.keyframe" -> app.orbit.android.mirror.MirrorService.requestKeyFrame()
                            "orbit.remote.result" -> {
                                mutableRemoteControlStatus.value = if (packet.body.optBoolean("ok")) {
                                    "Desktop remote action completed"
                                } else {
                                    packet.body.optString("reason", "Remote action failed")
                                }
                            }
                            "orbit.notification.display" -> {
                                val title = packet.body.optString("title").take(512)
                                val text = packet.body.optString("text").take(8 * 1024)
                                val ok = showForwardedNotification(title, text)
                                send(Packet.create("orbit.notification.result", JSONObject()
                                    .put("ok", ok)
                                    .put("reason", if (ok) "" else "Notification permission is not granted")))
                            }
                            "orbit.clipboard.update" -> {
                                val text = packet.body.optString("text")
                                if (!allowClipboardFromPc) {
                                    send(Packet.create("orbit.clipboard.result", JSONObject()
                                        .put("ok", false)
                                        .put("reason", "Clipboard from the PC is turned off on the phone")))
                                } else if (text.toByteArray(Charsets.UTF_8).size <= MAX_CLIPBOARD_BYTES) {
                                    val manager = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    lastSyncedClipboard = text
                                    manager.setPrimaryClip(ClipData.newPlainText("Orbit", text))
                                    mutableClipboardStatus.value = "Clipboard received from desktop"
                                    send(Packet.create("orbit.clipboard.result", JSONObject().put("ok", true)))
                                } else {
                                    mutableClipboardStatus.value = "Desktop clipboard is too large"
                                    send(Packet.create("orbit.clipboard.result", JSONObject()
                                        .put("ok", false)
                                        .put("reason", "Clipboard exceeds 128 KiB")))
                                }
                            }
                            CLIPBOARD_TEXT -> {
                                val data = packet.payload
                                val reason = when {
                                    !allowClipboardFromPc -> "Clipboard from the PC is turned off on the phone"
                                    data == null -> "The text could not be read"
                                    else -> try {
                                        val manager = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        manager.setPrimaryClip(ClipData.newPlainText("Orbit", String(data, Charsets.UTF_8)))
                                        null
                                    } catch (e: RuntimeException) {
                                        "Android could not hold that much text on its clipboard. Send it as a file instead"
                                    }
                                }
                                mutableClipboardStatus.value = reason ?: "Long text received from desktop"
                                send(Packet.create("orbit.clipboard.result", JSONObject().put("ok", reason == null).apply {
                                    if (reason != null) put("reason", reason)
                                }))
                            }
                            CLIPBOARD_IMAGE -> {
                                val data = packet.payload
                                val uri = if (allowClipboardFromPc && data != null) ClipboardImages.saveReceived(appContext, data) else null
                                if (uri != null) {
                                    val manager = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    manager.setPrimaryClip(ClipData.newUri(appContext.contentResolver, "Orbit picture", uri))
                                    mutableClipboardStatus.value = "Picture received from desktop"
                                    send(Packet.create("orbit.clipboard.result", JSONObject().put("ok", true)))
                                } else {
                                    mutableClipboardStatus.value = "Could not take the desktop picture"
                                    send(Packet.create("orbit.clipboard.result", JSONObject()
                                        .put("ok", false)
                                        .put("reason", if (allowClipboardFromPc) "The picture could not be read" else "Clipboard from the PC is turned off on the phone")))
                                }
                            }
                            "orbit.share.text" -> {
                                val text = packet.body.optString("text")
                                val peerName = (mutableState.value as? LinkState.Connected)?.peer?.deviceName ?: "your PC"
                                if (!allowTextFromPc) {
                                    send(Packet.create("orbit.share.result", JSONObject()
                                        .put("ok", false)
                                        .put("reason", "Receiving text is turned off on the phone")))
                                } else if (text.isNotEmpty() && text.toByteArray(Charsets.UTF_8).size <= MAX_CLIPBOARD_BYTES) {
                                    val manager = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    lastSyncedClipboard = text
                                    manager.setPrimaryClip(ClipData.newPlainText("Orbit", text))
                                    val link = text.trim().takeIf {
                                        (it.startsWith("https://") || it.startsWith("http://")) && it.none(Char::isWhitespace)
                                    }
                                    if (notifyText) notifier.notify(
                                        if (link != null) "Link from $peerName" else "Text from $peerName",
                                        if (link != null) "Tap to open. Also copied to the clipboard." else text.take(200),
                                        link = link,
                                    )
                                    logActivity(ActivityKind.FileReceived, if (link != null) "Received a link" else "Received text")
                                    send(Packet.create("orbit.share.result", JSONObject().put("ok", true)))
                                } else {
                                    send(Packet.create("orbit.share.result", JSONObject()
                                        .put("ok", false)
                                        .put("reason", "Text is empty or exceeds 128 KiB")))
                                }
                            }
                            "orbit.share.result" -> {
                                mutableShareStatus.value = if (packet.body.optBoolean("ok")) {
                                    "Sent to your PC."
                                } else {
                                    packet.body.optString("reason", "Could not send")
                                }
                                if (packet.body.optBoolean("ok")) logActivity(ActivityKind.FileSent, "Sent text")
                            }
                            "orbit.clipboard.result" -> {
                                mutableClipboardStatus.value = if (packet.body.optBoolean("ok")) {
                                    "Clipboard sent to desktop"
                                } else {
                                    packet.body.optString("reason", "Clipboard sync failed")
                                }
                            }
                            "orbit.file.offer" -> {
                                if (!allowFilesFromPc) {
                                    send(Packet.create("orbit.file.reject", JSONObject()
                                        .put("transferId", packet.body.optString("transferId"))
                                        .put("reason", "Receiving files is turned off on the phone")))
                                } else if (mutableState.value !is LinkState.Connected || mutableIncomingFileOffer.value != null || receivingFile != null) {
                                    send(Packet.create("orbit.file.reject", JSONObject()
                                        .put("transferId", packet.body.optString("transferId"))
                                        .put("reason", "Another file transfer is active")))
                                } else {
                                    val offer = IncomingFileOffer(
                                        transferId = packet.body.optString("transferId"),
                                        name = packet.body.optString("name"),
                                        size = packet.body.optLong("size", -1),
                                        sha256 = packet.body.optString("sha256"),
                                        fileKey = packet.body.optString("fileKey").takeIf { it.matches(SHA256_PATTERN) } ?: "",
                                    )
                                    if (offer.transferId.isBlank() || offer.transferId.length > 64 ||
                                        offer.name.isBlank() || offer.name.length > 128 ||
                                        offer.size < 0 ||
                                        (offer.sha256.isNotEmpty() && !offer.sha256.matches(SHA256_PATTERN))) {
                                        send(Packet.create("orbit.file.reject", JSONObject()
                                            .put("transferId", offer.transferId)
                                            .put("reason", "Invalid file offer")))
                                    } else {
                                        mutableIncomingFileOffer.value = offer
                                        if (autoAcceptFiles) queue.trySend(Command.AcceptIncomingFile(null))
                                    }
                                }
                            }
                            "orbit.file.chunk", "orbit.file.data" -> {
                                val active = receivingFile
                                val transferId = packet.body.optString("transferId")
                                val offset = packet.body.optLong("offset", -1)
                                if (active == null || active.offer.transferId != transferId || offset != active.received) {
                                    send(Packet.create("orbit.file.reject", JSONObject()
                                        .put("transferId", transferId)
                                        .put("reason", "Unexpected file chunk")))
                                } else {
                                    try {
                                        val bytes = packet.payload
                                            ?: Base64.decode(packet.body.optString("data"), Base64.NO_WRAP)
                                        if (bytes.isEmpty() || bytes.size > FILE_CHUNK_SIZE ||
                                            active.received + bytes.size > active.offer.size) {
                                            throw IOException("Invalid file chunk size")
                                        }
                                        active.output.write(bytes)
                                        active.digest.update(bytes)
                                        active.received += bytes.size
                                        val now = System.currentTimeMillis()
                                        if (active.offer.size > 0 &&
                                            (active.received == active.offer.size || now - active.lastStatusAt >= STATUS_INTERVAL_MS)
                                        ) {
                                            active.lastStatusAt = now
                                            showProgress(
                                                "Receiving", active.offer.name, active.received, active.offer.size, active.startedAt,
                                            )
                                        }
                                    } catch (e: Exception) {
                                        dropPartial(active)
                                        receivingFile = null
                                        statusText =
                                            "Could not receive ${active.offer.name}: ${e.message ?: "file write failed"}"
                                        send(Packet.create("orbit.file.reject", JSONObject()
                                            .put("transferId", transferId)
                                            .put("reason", e.message ?: "File write failed")))
                                    }
                                }
                            }
                            "orbit.file.complete" -> {
                                val transferId = packet.body.optString("transferId")
                                val active = receivingFile
                                if (active != null && active.offer.transferId == transferId) {
                                    val actualHash = active.digest.digest().joinToString("") { "%02x".format(it) }
                                    val closeOk = runCatching { active.output.close() }.isSuccess
                                    val expectedHash = active.offer.sha256.ifEmpty {
                                        packet.body.optString("sha256").takeIf { it.matches(SHA256_PATTERN) } ?: ""
                                    }
                                    val ok = active.received == active.offer.size &&
                                        expectedHash.isNotEmpty() && actualHash.equals(expectedHash, true) && closeOk
                                    if (ok) {
                                        runCatching { active.output.close() }
                                        markDownloadComplete(active.uri)
                                        forgetPartial(active.offer.fileKey)
                                    } else {
                                        dropPartial(active)
                                    }
                                    receivingFile = null
                                    statusText =
                                        if (ok) "Saved ${active.offer.name} to ${receiveFolderLabel()}" else "Could not verify ${active.offer.name}; the partial file was removed"
                                    logActivity(
                                        if (ok) ActivityKind.FileReceived else ActivityKind.Failure,
                                        if (ok) "Received ${active.offer.name}" else "Could not verify ${active.offer.name}",
                                    )
                                    if (notifyFiles || !ok) notifier.notify(
                                        if (ok) "File received" else "File transfer failed",
                                        if (ok) "${active.offer.name} is in ${receiveFolderLabel()}" else "Could not verify ${active.offer.name}",
                                    )

                                    send(Packet.create("orbit.file.result", JSONObject()
                                        .put("transferId", transferId)
                                        .put("ok", ok)
                                        .put("reason", if (ok) "" else "File size or SHA-256 verification failed")))
                                }
                            }
                            "orbit.file.accept" -> {
                                val outgoing = outgoingFile
                                val resumeFrom = packet.body.optLong("resumeFrom", 0)
                                if (outgoing != null && outgoing.transferId == packet.body.optString("transferId")) {
                                    if (resumeFrom < 0 || resumeFrom > outgoing.size) {
                                        send(Packet.create("orbit.file.cancel", JSONObject().put("transferId", outgoing.transferId)))
                                        outgoingFile = null
                                        statusText = "The desktop asked for an invalid resume position"
                                    } else scope.launch(Dispatchers.IO) {
                                        try {
                                            val digest = MessageDigest.getInstance("SHA-256")
                                            val startedAt = System.currentTimeMillis()
                                            var lastStatusAt = 0L
                                            appContext.contentResolver.openInputStream(outgoing.uri)?.use { input ->
                                                val buffer = ByteArray(FILE_CHUNK_SIZE)
                                                var offset = 0L
                                                // The desktop kept the first bytes from an interrupted attempt; they still count toward the digest.
                                                while (offset < resumeFrom) {
                                                    val n = input.read(buffer, 0, minOf(buffer.size.toLong(), resumeFrom - offset).toInt())
                                                    if (n < 0) throw IOException("File is shorter than the desktop's partial copy")
                                                    digest.update(buffer, 0, n)
                                                    offset += n
                                                }
                                                while (true) {
                                                    val count = readFully(input, buffer)
                                                    if (count <= 0) break
                                                    if (offset + count > outgoing.size) throw IOException("Selected file changed during transfer")
                                                    digest.update(buffer, 0, count)
                                                    session.send(Packet.data(outgoing.transferId, offset, buffer, count))
                                                    offset += count
                                                    val now = System.currentTimeMillis()
                                                    if (outgoing.size > 0 && now - lastStatusAt >= STATUS_INTERVAL_MS) {
                                                        lastStatusAt = now
                                                        showProgress("Sending", outgoing.name, offset, outgoing.size, startedAt)
                                                    }
                                                }
                                                if (offset != outgoing.size) throw IOException("Selected file changed during transfer")
                                            } ?: throw IOException("Cannot open selected file")
                                            session.send(Packet.create("orbit.file.complete", JSONObject()
                                                .put("transferId", outgoing.transferId)
                                                .put("sha256", digest.digest().joinToString("") { "%02x".format(it) })))
                                            statusText = "Waiting for the desktop to verify ${outgoing.name}…"
                                        } catch (e: Exception) {
                                            runCatching { session.send(Packet.create("orbit.file.cancel", JSONObject()
                                                .put("transferId", outgoing.transferId))) }
                                            queue.trySend(
                                                Command.FileSendFailed(
                                                    outgoing.transferId,
                                                    "Could not send ${outgoing.name}: ${describe(e)}",
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                            "orbit.file.reject", "orbit.file.result" -> {
                                val transferId = packet.body.optString("transferId")
                                val outgoing = outgoingFile
                                if (outgoing != null && outgoing.transferId == transferId) {
                                    val failed = packet.type == "orbit.file.reject" || !packet.body.optBoolean("ok")
                                    val reason = packet.body.optString("reason").ifBlank { "unknown error" }
                                    statusText =
                                        if (failed) "The desktop could not receive ${outgoing.name}: $reason" else "Sent ${outgoing.name}"
                                    logActivity(
                                        if (failed) ActivityKind.Failure else ActivityKind.FileSent,
                                        if (failed) "Could not send ${outgoing.name}" else "Sent ${outgoing.name}",
                                    )
                                    if (notifyFiles || failed) notifier.notify(
                                        if (failed) "File transfer failed" else "File sent",
                                        if (failed) "${outgoing.name}: $reason" else "${outgoing.name} reached your desktop",
                                    )
                                    outgoingFile = null
                                    startNextSend()
                                    startNextSend()
                                }
                                if (receivingFile?.offer?.transferId == transferId) {
                                    receivingFile?.let(::dropPartial)
                                    receivingFile = null
                                    statusText = "The desktop cancelled the transfer"
                                }
                            }
                            "orbit.file.cancel" -> {
                                val transferId = packet.body.optString("transferId")
                                if (receivingFile?.offer?.transferId == transferId) {
                                    receivingFile?.let(::dropPartial)
                                    receivingFile = null
                                    statusText = "The desktop cancelled the transfer"
                                }
                                if (outgoingFile?.transferId == transferId) {
                                    outgoingFile = null
                                    startNextSend()
                                    statusText = "The desktop cancelled the transfer"
                                }
                                if (mutableIncomingFileOffer.value?.transferId == transferId) {
                                    mutableIncomingFileOffer.value = null
                                }
                            }
                        }
                    }

                    is Event.Cmd -> when (event.command) {
                        Command.RequestPairing -> if (mutableState.value is LinkState.NeedsPairing) {
                            val body = JSONObject().put("action", "request").put("deviceName", deviceName)
                            invite?.let {
                                body.put("token", it.token)
                                invite = null
                            }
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

                        Command.SendPhoto -> if (mutableState.value is LinkState.Connected) sendOwnPhoto()
                        is Command.StartPcScreen -> if (mutableState.value is LinkState.Connected) {
                            send(Packet.create("orbit.screen.start", JSONObject()
                                .put("maxSize", event.command.maxSize)
                                .put("fps", event.command.fps)
                                .put("kbps", event.command.kbps)))
                        }

                        Command.StopPcScreen -> if (mutableState.value is LinkState.Connected) {
                            send(Packet.create("orbit.screen.stop", JSONObject()))
                        }

                        Command.SendStatus -> if (mutableState.value is LinkState.Connected) sendDeviceStatus()

                        Command.Ping -> if (mutableState.value is LinkState.Connected) {
                            send(Packet.create("orbit.ping", JSONObject().put("sentAt", System.currentTimeMillis())))
                        }

                        Command.Disconnect -> {
                            mutableState.value = LinkState.Idle
                            return
                        }

                        Command.PairingTimeout -> if (mutableState.value is LinkState.Pairing) {
                            fail("Pairing timed out")
                            return
                        }
                        is Command.SendFile -> if (mutableState.value is LinkState.Connected) {
                            sendQueue.add(event.command.uri)
                            if (outgoingFile == null) startNextSend()
                        }

                        is Command.AcceptIncomingFile -> {
                            val offer = mutableIncomingFileOffer.value
                            if (offer != null && receivingFile == null) {
                                try {
                                    val target = withContext(Dispatchers.IO) { openReceiveTarget(offer, event.command.uri) }
                                    receivingFile = target
                                    mutableIncomingFileOffer.value = null
                                    send(Packet.create("orbit.file.accept", JSONObject()
                                        .put("transferId", offer.transferId)
                                        .put("resumeFrom", target.received)))
                                    statusText =
                                        if (target.received > 0) "Resuming ${offer.name} from ${target.received / 1024} KB…" else "Receiving ${offer.name}…"
                                } catch (e: Exception) {
                                    if (e is CancellationException) throw e
                                    send(Packet.create("orbit.file.reject", JSONObject()
                                        .put("transferId", offer.transferId)
                                        .put("reason", describe(e))))
                                    statusText = "Cannot save ${offer.name}: ${describe(e)}"
                                    mutableIncomingFileOffer.value = null
                                }
                            }
                        }

                        Command.RejectIncomingFile -> {
                            val offer = mutableIncomingFileOffer.value
                            if (offer != null) {
                                send(Packet.create("orbit.file.reject", JSONObject()
                                    .put("transferId", offer.transferId)
                                    .put("reason", "Rejected by user")))
                                mutableIncomingFileOffer.value = null
                                statusText = "Rejected ${offer.name}"
                            }
                        }
                        is Command.SendNotification -> if (mutableState.value is LinkState.Connected) {
                            val packageName = event.command.packageName.take(256)
                            val title = event.command.title.take(512)
                            val text = event.command.text.toByteArray(Charsets.UTF_8).take(7 * 1024).toByteArray().toString(Charsets.UTF_8)
                            if (packageName.isNotBlank() && (title.isNotBlank() || text.isNotBlank())) {
                                send(Packet.create("orbit.notification.post", JSONObject()
                                    .put("packageName", packageName)
                                    .put("title", title)
                                    .put("text", text)
                                    .put("postedAt", event.command.postedAt)
                                    .apply { event.command.replyId?.let { put("replyId", it) } }))
                            }
                        }

                        is Command.SendRaw -> if (mutableState.value is LinkState.Connected) {
                            send(Packet.create(event.command.type, event.command.body))
                        }

                        is Command.SendRemoteInput -> if (mutableState.value is LinkState.Connected) {
                            send(Packet.create("orbit.remote.input", event.command.body))
                        }

                        Command.SendClipboard -> if (mutableState.value is LinkState.Connected) {
                            val manager = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = manager.primaryClip?.takeIf { it.itemCount > 0 }
                            val pictureUri = clip?.takeIf { it.description.hasMimeType("image/*") }?.getItemAt(0)?.uri
                            val picture = pictureUri?.let { ClipboardImages.prepare(appContext, it) }
                            val text = if (pictureUri == null) clip?.getItemAt(0)?.coerceToText(appContext)?.toString() else null
                            if (pictureUri != null) {
                                if (picture == null) {
                                    mutableClipboardStatus.value = "This picture could not be read or shrunk below 1 MiB"
                                } else {
                                    send(Packet.clipboardImage(picture.bytes, picture.mime))
                                    mutableClipboardStatus.value = "Sending picture…"
                                }
                            } else if (text == null) {
                                mutableClipboardStatus.value = "Clipboard is empty"
                            } else {
                                val bytes = text.toByteArray(Charsets.UTF_8)
                                if (bytes.size > MAX_CLIPBOARD_PAYLOAD) {
                                    mutableClipboardStatus.value = "Clipboard exceeds the 10 MiB limit"
                                } else if (bytes.size > MAX_CLIPBOARD_BYTES) {
                                    send(Packet.clipboardText(bytes))
                                    mutableClipboardStatus.value = "Sending long text…"
                                } else {
                                    send(Packet.create("orbit.clipboard.set", JSONObject().put("text", text)))
                                    mutableClipboardStatus.value = "Sending clipboard…"
                                }
                            }
                        }

                        Command.SendClipboardIfChanged -> if (mutableState.value is LinkState.Connected && autoClipboardSync) {
                            val manager = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = manager.primaryClip?.takeIf { it.itemCount > 0 && !it.description.hasMimeType("image/*") }
                            val text = clip?.getItemAt(0)?.coerceToText(appContext)?.toString()
                            if (!text.isNullOrBlank() && text != lastSyncedClipboard &&
                                text.toByteArray(Charsets.UTF_8).size <= MAX_CLIPBOARD_BYTES
                            ) {
                                lastSyncedClipboard = text
                                send(Packet.create("orbit.clipboard.set", JSONObject().put("text", text)))
                            }
                        }

                        is Command.SendText -> if (mutableState.value is LinkState.Connected) {
                            val text = event.command.text
                            if (text.isBlank()) {
                                mutableShareStatus.value = "Nothing to send"
                            } else if (text.toByteArray(Charsets.UTF_8).size > MAX_CLIPBOARD_BYTES) {
                                mutableShareStatus.value = "Text exceeds the 128 KiB limit"
                            } else {
                                send(Packet.create("orbit.share.text", JSONObject().put("text", text)))
                                mutableShareStatus.value = "Sending…"
                            }
                        } else {
                            mutableShareStatus.value = "Connect to your PC first"
                        }

                        is Command.FileSendFailed -> {
                            if (outgoingFile?.transferId == event.command.transferId) {
                                outgoingFile = null
                                startNextSend()
                                statusText = event.command.message
                            }
                        }

                        is Command.ConnectionLost -> {
                            fail(event.command.message)
                            return
                        }
                    }
                }
            }
        } catch (e: IOException) {
            fail("Connection error: ${describe(e)}")
        } finally {
            mirrorSender = null
            stopMirror()
            mutablePcScreen.value = PcScreenState()
            screenDecoder.reset()
            timer?.cancel()
            keepAliveJob?.cancel()
            if (outgoingFile != null || receivingFile != null) {
                statusText = "File transfer interrupted"
            }
            receivingFile?.let {
                runCatching { it.output.close() }
                // A tracked partial copy stays so the desktop can resume it after we reconnect.
                if (it.offer.fileKey.isEmpty() || partialUri(it.offer.fileKey) != it.uri) discardPartialFile(it.uri)
            }
            receivingFile = null
            mutableIncomingFileOffer.value = null
            outgoingFile = null
        }
    }

    private fun showForwardedNotification(title: String, text: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "orbit-forwarded"
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "Orbit notifications", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(appContext, channelId)
        } else {
            Notification.Builder(appContext)
        }
        val notification = builder
            .setSmallIcon(appContext.applicationInfo.icon)
            .setContentTitle(title.ifBlank { "Notification from desktop" })
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        manager.notify(System.nanoTime().toInt(), notification)
        return true
    }

    private fun localDeviceStatus(identity: Identity): JSONObject {
        val batteryManager = appContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val battery = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val batteryIntent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val batteryState = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = when (batteryState) {
            BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL -> true
            BatteryManager.BATTERY_STATUS_DISCHARGING, BatteryManager.BATTERY_STATUS_NOT_CHARGING -> false
            else -> null
        }
        val storage = StatFs(Environment.getDataDirectory().path)
        val batteryValue: Any = if (battery in 0..100) battery else JSONObject.NULL
        val chargingValue: Any = charging ?: JSONObject.NULL
        return JSONObject()
            .put("deviceId", identity.deviceId)
            .put("deviceName", deviceName)
            .put("platform", "Android")
            .put("osVersion", "Android " + Build.VERSION.RELEASE)
            .put("batteryPercent", batteryValue)
            .put("charging", chargingValue)
            .put("storageTotalBytes", storage.totalBytes)
            .put("storageFreeBytes", storage.availableBytes)
            .put("updatedAt", System.currentTimeMillis())
    }

    private fun discardPartialFile(uri: Uri) {
        if (uri.scheme == "file") {
            runCatching { uri.path?.let { File(it).delete() } }
            return
        }
        val removed = runCatching { appContext.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
        if (!removed) runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, uri) }
    }
}
