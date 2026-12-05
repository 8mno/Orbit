package app.orbit.android.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.delay
import android.provider.Settings
import kotlin.math.roundToInt
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.orbit.android.link.DesktopDiscovery
import app.orbit.android.link.Identity
import app.orbit.android.link.LinkController
import app.orbit.android.link.LinkState
import app.orbit.android.link.PeerInfo
import app.orbit.android.ui.theme.OrbitColors

@Composable
fun ConnectScreen(controller: LinkController) {
    val state by controller.state.collectAsState()
    val incomingOffer by controller.incomingFileOffer.collectAsState()
    val clipboardStatus by controller.clipboardStatus.collectAsState()
    val transferStatus by controller.transferStatus.collectAsState()
    val remoteDeviceStatus by controller.remoteDeviceStatus.collectAsState()
    val remoteControlStatus by controller.remoteControlStatus.collectAsState()
    val sendFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        uris.forEach(controller::sendFile)
    }
    val pickPhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let(controller::setOwnPhoto)
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val context = LocalContext.current
    val discovery = remember { DesktopDiscovery(context) }
    val discovered by discovery.devices.collectAsState()
    DisposableEffect(discovery) {
        discovery.start()
        onDispose { discovery.stop() }
    }
    var identity by remember { mutableStateOf<Result<Identity>?>(null) }
    var host by rememberSaveable { mutableStateOf(controller.lastHost) }
    var port by rememberSaveable { mutableStateOf(controller.lastPort) }
    var remoteText by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) {
        identity = controller.identity()
    }
    // Reconnect to the paired desktop without the user typing an address.
    LaunchedEffect(Unit) { controller.autoConnect() }
    var setup by remember { mutableStateOf(readSetupStatus(context, controller.trust.all().isNotEmpty())) }
    LaunchedEffect(Unit) {
        // Permissions are granted on other screens, so check again while this one is open.
        while (true) {
            setup = readSetupStatus(context, controller.trust.all().isNotEmpty())
            delay(2_000L)
        }
    }
    var phoneName by rememberSaveable { mutableStateOf(controller.deviceName) }
    var savedName by rememberSaveable { mutableStateOf(controller.deviceName) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HomeSection(
            controller = controller,
            state = state,
            onPickPhoto = { pickPhotoLauncher.launch("image/*") },
            onSendFiles = { sendFileLauncher.launch("*/*") },
        )

        Panel("Setup") {
            SetupRow(setup.paired, "Pair with your desktop")
            SetupRow(setup.notificationsAllowed, "Allow Orbit notifications", "Allow") {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            SetupRow(setup.batteryUnrestricted, "Unrestricted battery use", "Open") {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
            SetupRow(setup.notificationAccess, "Notification sync (optional)", "Open") {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            SetupRow(setup.remoteControlEnabled, "Let the desktop control this phone (optional)", "Open") {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            Muted(
                if (setup.ready) "Ready. Orbit reconnects to your desktop automatically."
                else "Finish the unchecked items so the connection survives with the screen off.",
            )
        }

        Panel("This phone") {
            val result = identity
            when {
                result == null -> Muted("Creating device identity…")
                result.isFailure -> Muted("Identity error: ${result.exceptionOrNull()?.message}")
                else -> {
                    val own = result.getOrThrow()
                    OutlinedTextField(
                        value = phoneName,
                        onValueChange = { phoneName = it.take(64) },
                        label = { Text("Name shown on your desktop") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (phoneName.trim() != savedName) {
                        Button(
                            enabled = phoneName.isNotBlank(),
                            onClick = { if (controller.setDeviceName(phoneName)) savedName = phoneName.trim() },
                        ) { Text("Save name") }
                    }
                    var autoAccept by remember { mutableStateOf(controller.autoAcceptFiles) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Save files from your desktop automatically", color = OrbitColors.Text, modifier = Modifier.weight(1f))
                        Switch(checked = autoAccept, onCheckedChange = {
                            autoAccept = it
                            controller.autoAcceptFiles = it
                        })
                    }
                    Field("Model", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
                    Field("OS", "Android " + android.os.Build.VERSION.RELEASE)
                    Field("Device ID", own.deviceId)
                    Field("Fingerprint", own.fingerprint.chunked(32).joinToString("\n"))
                }
            }
        }

        val idle = state is LinkState.Idle || state is LinkState.Failed
        Panel("Nearby Orbit desktops") {
            if (discovered.isEmpty()) {
                Muted("Searching this Wi-Fi network for Orbit desktops…")
            } else {
                discovered.forEach { device ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(device.name, color = OrbitColors.Text)
                            Muted("${device.host}:${device.port}")
                        }
                        OutlinedButton(onClick = {
                            host = device.host
                            port = device.port.toString()
                        }) { Text("Select") }
                    }
                }
            }
        }

        Panel("Desktop") {
            OutlinedTextField(
                value = host,
                onValueChange = { host = it.trim() },
                label = { Text("IP address") },
                singleLine = true,
                enabled = idle,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = port,
                onValueChange = { port = it.filter(Char::isDigit).take(5) },
                label = { Text("Port") },
                singleLine = true,
                enabled = idle,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            val portNumber = port.toIntOrNull()
            if (idle) {
                Button(
                    enabled = identity?.isSuccess == true && host.isNotEmpty() && portNumber != null,
                    onClick = {
                        if (Build.VERSION.SDK_INT >= 33 &&
                            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        controller.connect(host, portNumber!!)
                    },
                ) {
                    Text("Connect")
                }
            } else {
                OutlinedButton(onClick = { controller.disconnect() }) {
                    Text(if (state is LinkState.Connecting) "Cancel" else "Disconnect")
                }
            }
        }

        when (val current = state) {
            LinkState.Idle -> Unit
            LinkState.Connecting -> Panel("Connecting") { Muted("Opening a secure connection…") }
            is LinkState.Reconnecting -> Panel("Reconnecting") {
                Muted("Connection interrupted. Retrying automatically (attempt ${current.attempt})…")
            }
            is LinkState.Failed -> Panel("Connection failed") { Muted(current.message) }

            is LinkState.NeedsPairing -> Panel("Desktop found") {
                PeerFields(current.peer)
                Muted("This desktop is not paired with this phone yet.")
                Button(onClick = { controller.requestPairing() }) { Text("Pair") }
            }

            is LinkState.Pairing -> Panel("Pair with ${current.peer.deviceName}") {
                Muted("Check that this code matches the one on your desktop. Orbit shows a notification there; open the Orbit window to accept.")
                Text(
                    current.code,
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = OrbitColors.AccentLight,
                )
                Muted(
                    when {
                        current.youAccepted && current.peerAccepted -> "Pairing…"
                        current.youAccepted -> "Waiting for the desktop to accept."
                        current.peerAccepted -> "The desktop accepted. Confirm here if the codes match."
                        else -> "Confirm here and on the desktop if the codes match."
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(enabled = !current.youAccepted, onClick = { controller.acceptPairing() }) {
                        Text("Codes match")
                    }
                    OutlinedButton(onClick = { controller.rejectPairing() }) { Text("Cancel") }
                }
            }

            is LinkState.Connected -> Panel("Paired with ${current.peer.deviceName}") {
                PeerFields(current.peer)
                current.lastPingMs?.let { Muted("Ping reply in $it ms") }
                clipboardStatus?.let { Muted(it) }
                transferStatus?.let { Muted(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { controller.ping() }) { Text("Ping") }
                    OutlinedButton(onClick = { sendFileLauncher.launch("*/*") }) { Text("Send file") }
                    OutlinedButton(onClick = { controller.sendClipboard() }) { Text("Send clipboard") }
                    OutlinedButton(onClick = { controller.forget(current.peer.deviceId) }) { Text("Forget") }
                }
            }
        }

        Panel("Notification sync") {
            Muted("Forward phone notifications to your paired desktop. Android requires you to grant notification access explicitly.")
            OutlinedButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }) { Text("Manage notification access") }
            OutlinedButton(onClick = {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }) { Text("Allow Orbit notifications on this phone") }
        }

        UpdatePanel()

        Panel("Remote control") {
            Muted("Enable Orbit under Android Accessibility settings to allow your paired desktop to control this phone. Enable remote input on Linux separately to control the desktop from here.")
            OutlinedButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }) { Text("Open Accessibility settings") }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .background(OrbitColors.Surface, RoundedCornerShape(18.dp))
                    .pointerInput(controller) {
                        detectTapGestures { controller.sendRemoteInput("click", button = 1) }
                    }
                    .pointerInput(controller) {
                        // The desktop accepts at most 30 input events per second, but touch
                        // events arrive faster. Sum the movement and send it every 40 ms
                        // instead of dropping the excess.
                        var pendingX = 0f
                        var pendingY = 0f
                        var lastSent = 0L
                        fun flush() {
                            val dx = pendingX.roundToInt()
                            val dy = pendingY.roundToInt()
                            if (dx != 0 || dy != 0) {
                                controller.sendRemoteInput("move", dx, dy)
                                pendingX -= dx
                                pendingY -= dy
                            }
                            lastSent = SystemClock.uptimeMillis()
                        }
                        detectDragGestures(
                            onDragEnd = { flush() },
                            onDragCancel = { flush() },
                        ) { change, dragAmount ->
                            change.consume()
                            // Faster finger movement travels further, like a real touchpad.
                            val speed = kotlin.math.hypot(dragAmount.x, dragAmount.y)
                            val gain = (1.2f + speed / 25f).coerceAtMost(3f)
                            pendingX += dragAmount.x * gain
                            pendingY += dragAmount.y * gain
                            if (SystemClock.uptimeMillis() - lastSent >= 25L) flush()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("Touchpad · drag to move · tap to click", color = OrbitColors.TextMuted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { controller.sendRemoteInput("click", button = 3) }) {
                    Text("Right click")
                }
                OutlinedButton(onClick = { controller.sendRemoteScroll("up", 2) }) { Text("Scroll up") }
                OutlinedButton(onClick = { controller.sendRemoteScroll("down", 2) }) { Text("Scroll down") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { controller.sendRemoteKey("Return") }) { Text("Enter") }
                OutlinedButton(onClick = { controller.sendRemoteKey("Escape") }) { Text("Esc") }
                OutlinedButton(onClick = { controller.sendRemoteKey("BackSpace") }) { Text("Backspace") }
            }
            OutlinedTextField(
                value = remoteText,
                onValueChange = { remoteText = it.take(512) },
                label = { Text("Type on desktop") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedButton(
                enabled = remoteText.isNotEmpty(),
                onClick = {
                    controller.sendRemoteText(remoteText)
                    remoteText = ""
                },
            ) { Text("Send text") }
            remoteControlStatus?.let { Muted(it) }
        }

        remoteDeviceStatus?.let { status ->
            Panel("Desktop device information") {
                Field("Device", status.deviceName)
                Field("Platform", status.platform)
                Field("OS", status.osVersion)
                status.batteryPercent?.let { Field("Battery", "$it%" + (if (status.charging == true) " · Charging" else "")) }
                if (status.storageTotalBytes != null && status.storageFreeBytes != null) {
                    val used = (status.storageTotalBytes - status.storageFreeBytes).coerceAtLeast(0) / (1024 * 1024 * 1024)
                    val total = status.storageTotalBytes / (1024 * 1024 * 1024)
                    Field("Storage", "$used GB used / $total GB")
                }
            }
        }

        incomingOffer?.let { offer ->
            Panel("Incoming file") {
                Text(offer.name, color = OrbitColors.Text, fontWeight = FontWeight.SemiBold)
                Muted("${offer.size} bytes · SHA-256 verified after transfer")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { controller.acceptIncomingFileToDownloads() }) { Text("Save to Downloads/Orbit") }
                    OutlinedButton(onClick = { controller.rejectIncomingFile() }) { Text("Reject") }
                }
            }
        }
    }
}

@Composable
private fun PeerFields(peer: PeerInfo) {
    Field("Name", peer.deviceName)
    Field("Device ID", peer.deviceId)
    Field("Fingerprint", peer.fingerprint.chunked(32).joinToString("\n"))
}

@Composable
private fun Panel(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = OrbitColors.SurfaceRaised),
        border = BorderStroke(1.dp, OrbitColors.Border),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = OrbitColors.AccentLight)
            content()
        }
    }
}

@Composable
private fun Field(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = OrbitColors.TextMuted)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            color = OrbitColors.Text,
        )
    }
}

@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = OrbitColors.TextMuted)
}

@Composable
private fun SetupRow(done: Boolean, title: String, actionLabel: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (if (done) "\u2713 " else "\u25CB ") + title,
            color = if (done) OrbitColors.AccentLight else OrbitColors.Text,
            modifier = Modifier.weight(1f),
        )
        if (!done && actionLabel != null) OutlinedButton(onClick = onAction) { Text(actionLabel) }
    }
}

@Composable
private fun UpdatePanel() {
    val context = LocalContext.current
    val updater = remember { app.orbit.android.update.Updater(context) }
    val prefs = remember { context.getSharedPreferences("orbit", android.content.Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var available by remember { mutableStateOf<app.orbit.android.update.UpdateInfo?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var automatic by remember { mutableStateOf(prefs.getBoolean("autoUpdateCheck", true)) }

    fun check(manual: Boolean) {
        if (busy) return
        busy = true
        if (manual) message = "Checking…"
        scope.launch {
            try {
                available = updater.check()
                prefs.edit().putLong("lastUpdateCheck", System.currentTimeMillis()).apply()
                message = if (available != null) "Version ${available!!.version} is available." else if (manual) "Orbit is up to date." else ""
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                message = if (manual) "Could not check for updates: ${e.message ?: "no connection"}" else ""
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        val last = prefs.getLong("lastUpdateCheck", 0L)
        if (automatic && System.currentTimeMillis() - last > 24L * 3600 * 1000) check(false)
    }

    Panel("Updates") {
        Muted("Installed version ${updater.installedVersion}. Updates come from this project's GitHub releases; Android asks you to confirm each install.")
        if (message.isNotBlank()) Text(message, color = OrbitColors.AccentLight)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(enabled = !busy, onClick = { check(true) }) { Text("Check for updates") }
            available?.let { info ->
                Button(enabled = !busy, onClick = {
                    busy = true
                    message = "Downloading…"
                    scope.launch {
                        try {
                            val apk = updater.download(info) { percent -> message = "Downloading… $percent%" }
                            message = if (updater.install(apk)) "Confirm the install on the next screen." else "Allow installs from Orbit, then tap Update again."
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            message = "Update failed: ${e.message ?: "download error"}"
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Update") }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Check once a day", color = OrbitColors.Text, modifier = Modifier.weight(1f))
            Switch(checked = automatic, onCheckedChange = {
                automatic = it
                prefs.edit().putBoolean("autoUpdateCheck", it).apply()
            })
        }
    }
}
