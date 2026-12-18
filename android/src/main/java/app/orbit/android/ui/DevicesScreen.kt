package app.orbit.android.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import app.orbit.android.ui.theme.OrbitIcons
import app.orbit.android.link.DesktopDiscovery
import app.orbit.android.link.LinkController
import app.orbit.android.link.LinkState
import app.orbit.android.ui.theme.OrbitColors
import kotlinx.coroutines.delay

private const val SEARCH_HELP_AFTER_MS = 15_000L

/** Devices tab: paired PCs, nearby PCs and manual connection (docs/UI_SPEC.md 3.2, 3.9). */
@Composable
fun DevicesScreen(controller: LinkController, state: LinkState, nav: Nav) {
    val context = LocalContext.current
    val version by controller.photoVersion.collectAsState()
    val discovery = remember { DesktopDiscovery(context) }
    val discovered by discovery.devices.collectAsState()
    DisposableEffect(discovery) {
        discovery.start()
        onDispose { discovery.stop() }
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var host by rememberSaveable { mutableStateOf(controller.lastHost) }
    var port by rememberSaveable { mutableStateOf(controller.lastPort) }
    var manual by rememberSaveable { mutableStateOf(false) }
    var searchedLong by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SEARCH_HELP_AFTER_MS)
        searchedLong = true
    }
    val paired = remember(state) { controller.trust.all() }
    val idle = state is LinkState.Idle || state is LinkState.Failed

    fun connect(targetHost: String, targetPort: Int) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        controller.connect(targetHost, targetPort)
    }

    when (val current = state) {
        is LinkState.Failed -> ErrorBanner(current.message, "Retry", { controller.autoConnect() })
        is LinkState.Reconnecting -> ErrorBanner("Connection interrupted. Retrying (attempt ${current.attempt})…", warning = true)
        is LinkState.Connecting -> Muted("Opening a secure connection…")
        is LinkState.NeedsPairing -> OrbitCard {
            SectionTitle("PC found")
            LabeledValue("Name", current.peer.deviceName)
            Muted("This PC is not paired with this phone yet.")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { controller.requestPairing() }) { Text("Pair") }
                SecondaryButton("Cancel", { controller.disconnect() })
            }
        }
        else -> Unit
    }

    var scanProblem by rememberSaveable { mutableStateOf<String?>(null) }
    OrbitCard {
        SectionTitle("Pair with a QR code")
        Muted("On your PC, open Orbit, go to Devices and tap Start pairing. Then scan the code here; no typing needed.")
        Button(
            enabled = idle,
            onClick = {
                scanProblem = null
                app.orbit.android.link.QrScanner.scan(
                    context,
                    onText = { text ->
                        val code = app.orbit.android.link.PairInvite.parse(text)
                        if (code != null) controller.connectWithInvite(code) else scanProblem = "That is not an Orbit pairing code."
                    },
                    onProblem = { scanProblem = it },
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Scan QR code") }
        scanProblem?.let { ErrorBanner(it, "Dismiss", { scanProblem = null }) }
    }

    discovered.filter { it.pairing }.forEach { device ->
        OrbitCard {
            SectionTitle("${device.name} is ready to pair")
            Muted("Someone opened pairing on this PC. Tap Pair, then confirm the matching code on both screens.")
            Button(enabled = idle, onClick = { controller.connectToPair(device.host, device.port) }, modifier = Modifier.fillMaxWidth()) { Text("Pair") }
        }
    }

    OrbitCard {
        SectionTitle("Paired devices")
        if (paired.isEmpty()) {
            EmptyState(OrbitIcons.Devices, "No devices paired yet.")
        } else {
            paired.forEach { device ->
                val isConnected = (state as? LinkState.Connected)?.peer?.deviceId == device.deviceId
                val photo = remember(version, device.deviceId) { controller.photos.peer(device.deviceId) }
                Row(
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { nav.open("device/${device.deviceId}") },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Avatar(photo?.asImageBitmap(), device.name, 48)
                    Text(device.name, color = OrbitColors.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    StatusPill(if (isConnected) PillKind.Online else PillKind.Offline)
                }
            }
        }
        if (state is LinkState.Connected) {
            SecondaryButton("Disconnect", { controller.disconnect() })
        } else if (paired.isNotEmpty() && idle) {
            Button(onClick = { controller.autoConnect() }) { Text("Reconnect") }
        }
    }

    OrbitCard {
        SectionTitle("Nearby PCs")
        if (discovered.isEmpty()) {
            if (searchedLong) {
                EmptyState(
                    OrbitIcons.Search,
                    "No Orbit PC found on this Wi-Fi network.",
                    if (manual) null else "Enter address manually",
                ) { manual = true }
                Muted("Check that both devices use the same Wi-Fi (not a guest network), that Orbit is running on the PC, and that the PC firewall allows port 17160.")
            } else {
                EmptyState(OrbitIcons.Search, "Searching this Wi-Fi network for Orbit PCs… Make sure both devices are on the same network.")
            }
        } else {
            discovered.forEach { device ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(device.name, color = OrbitColors.Text, modifier = Modifier.weight(1f))
                    SecondaryButton("Connect", { connect(device.host, device.port) }, idle)
                }
            }
        }
        var link by rememberSaveable { mutableStateOf("") }
        Muted("Pairing from the PC: scan the code in the PC's Orbit window with your camera, or paste its link here.")
        OutlinedTextField(
            value = link,
            onValueChange = { link = it },
            label = { Text("Pairing link") },
            singleLine = true,
            enabled = idle,
            modifier = Modifier.fillMaxWidth(),
        )
        val parsed = remember(link) { app.orbit.android.link.PairInvite.parse(link) }
        Button(enabled = idle && parsed != null, onClick = { parsed?.let(controller::connectWithInvite) }) { Text("Pair with this link") }
        TextButton(onClick = { manual = !manual }) { Text(if (manual) "Hide manual address" else "Enter address manually", color = OrbitColors.AccentLight) }
        if (manual) {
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
            Button(
                enabled = idle && host.isNotEmpty() && portNumber != null,
                onClick = { connect(host, portNumber!!) },
            ) { Text("Connect") }
        }
    }
}

/** One paired PC: identity, reconnect and unpair (docs/UI_SPEC.md 3.9). */
@Composable
fun DeviceDetailScreen(controller: LinkController, state: LinkState, deviceId: String, nav: Nav) {
    val version by controller.photoVersion.collectAsState()
    val device = remember(state, deviceId) { controller.trust.all().firstOrNull { it.deviceId == deviceId } }
    var confirmUnpair by rememberSaveable { mutableStateOf(false) }

    ScreenHeader("Device", nav.back)
    if (device == null) {
        EmptyState(OrbitIcons.Devices, "This device is no longer paired.", "Back to devices") { nav.goTab(OrbitTab.Devices) }
        return
    }
    val isConnected = (state as? LinkState.Connected)?.peer?.deviceId == deviceId
    val photo = remember(version, deviceId) { controller.photos.peer(deviceId) }
    OrbitCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Avatar(photo?.asImageBitmap(), device.name, 72)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(device.name, color = OrbitColors.Text, style = androidx.compose.material3.MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                StatusPill(if (isConnected) PillKind.Online else PillKind.Offline)
            }
        }
        LabeledValue("Device ID", device.deviceId, mono = true)
        LabeledValue("Fingerprint", device.fingerprint.chunked(32).joinToString("\n"), mono = true)
    }
    OrbitCard {
        if (!isConnected) {
            Button(onClick = { controller.autoConnect() }, modifier = Modifier.fillMaxWidth()) { Text("Reconnect") }
        } else {
            SecondaryButton("Disconnect", { controller.disconnect() }, modifier = Modifier.fillMaxWidth())
        }
        SecondaryButton("Unpair", { confirmUnpair = true }, modifier = Modifier.fillMaxWidth())
    }
    if (confirmUnpair) {
        ConfirmDialog(
            title = "Unpair ${device.name}?",
            body = "You will need to pair again to reconnect.",
            confirmLabel = "Unpair",
            destructive = true,
            onConfirm = {
                confirmUnpair = false
                controller.forget(device.deviceId)
                nav.goTab(OrbitTab.Devices)
            },
            onDismiss = { confirmUnpair = false },
        )
    }
}
