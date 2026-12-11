package app.orbit.android.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import app.orbit.android.link.LinkController
import app.orbit.android.link.receiveFolderLabel
import app.orbit.android.link.LinkState
import app.orbit.android.ui.theme.OrbitColors
import app.orbit.android.ui.theme.OrbitIcons
import kotlinx.coroutines.delay

enum class OrbitTab(val label: String, val icon: ImageVector) {
    Home("Home", OrbitIcons.Home),
    Features("Features", OrbitIcons.Apps),
    Stats("Stats", OrbitIcons.Battery),
    Devices("Devices", OrbitIcons.Devices),
}

/** Navigation handle passed to screens. Pages are strings such as "files" or "settings/about" (docs/UI_SPEC.md section 2). */
class Nav(val open: (String) -> Unit, val back: () -> Unit, val goTab: (OrbitTab) -> Unit)

fun parentPage(page: String): String = when {
    page.startsWith("settings/") -> "settings"
    page == "pcscreen" -> "remote"
    else -> ""
}

@Composable
fun OrbitShell(controller: LinkController) {
    val context = LocalContext.current
    val state by controller.state.collectAsState()
    val incomingOffer by controller.incomingFileOffer.collectAsState()
    val sendFiles = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        uris.forEach(controller::sendFile)
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(controller::setOwnPhoto)
    }
    var tabName by rememberSaveable { mutableStateOf(OrbitTab.Home.name) }
    var page by rememberSaveable { mutableStateOf("") }
    val tab = OrbitTab.valueOf(tabName)

    LaunchedEffect(Unit) {
        controller.autoConnect()
        (context.applicationContext as app.orbit.android.OrbitApp).updates.checkIfDue()
    }
    LaunchedEffect(Unit) {
        if (!controller.guideDone && controller.trust.all().isEmpty()) page = "guide"
    }
    val sharedText by controller.sharedText.collectAsState()
    LaunchedEffect(sharedText) { if (sharedText != null) page = "share" }
    val openFiles by controller.openFilesRequest.collectAsState()
    LaunchedEffect(openFiles) {
        if (openFiles) {
            page = "files"
            controller.consumeOpenFilesRequest()
        }
    }
    var setup by remember { mutableStateOf(readSetupStatus(context, controller.trust.all().isNotEmpty())) }
    LaunchedEffect(Unit) {
        // Permissions are granted on other screens, so check again while this one is open.
        while (true) {
            setup = readSetupStatus(context, controller.trust.all().isNotEmpty())
            delay(2_000L)
        }
    }

    BackHandler(enabled = page.isNotEmpty() || tab != OrbitTab.Home) {
        if (page.isNotEmpty()) page = parentPage(page) else tabName = OrbitTab.Home.name
    }
    val nav = Nav(
        open = { page = it },
        back = { page = parentPage(page) },
        goTab = {
            tabName = it.name
            page = ""
        },
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (page.isEmpty()) {
                NavigationBar(containerColor = OrbitColors.Surface) {
                    OrbitTab.entries.forEach { entry ->
                        NavigationBarItem(
                            selected = entry == tab,
                            onClick = { tabName = entry.name },
                            icon = { Icon(entry.icon, contentDescription = null) },
                            label = { Text(entry.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = OrbitColors.Text,
                                selectedTextColor = OrbitColors.AccentLight,
                                indicatorColor = OrbitColors.AccentDeep,
                                unselectedIconColor = OrbitColors.TextMuted,
                                unselectedTextColor = OrbitColors.TextMuted,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val updates = (context.applicationContext as app.orbit.android.OrbitApp).updates
            val update by updates.available.collectAsState()
            var bannerDismissed by rememberSaveable(update?.version) { mutableStateOf(false) }
            val ringing by controller.ringing.collectAsState()
            if (ringing) ErrorBanner("Your PC is making this phone ring.", "Stop", { controller.stopRinging() }, warning = true)
            update?.let {
                if (!bannerDismissed && page != "settings/updates") {
                    UpdateBanner(it.version, app.orbit.android.update.releaseNoteLines(it.notes), { page = "settings/updates" }, { bannerDismissed = true })
                }
            }
            if (page.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (tab == OrbitTab.Home) Image(OrbitIcons.Mark, contentDescription = null, modifier = Modifier.size(44.dp))
                        Column {
                            Text(
                                if (tab == OrbitTab.Home) "Orbit" else tab.label,
                                style = MaterialTheme.typography.headlineMedium,
                                color = OrbitColors.Text,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.semantics { heading() },
                            )
                            if (tab == OrbitTab.Home) Text(stateSummary(state).first, color = OrbitColors.AccentLight)
                        }
                    }
                    IconButton(onClick = { page = "settings" }) {
                        Icon(OrbitIcons.Sliders, contentDescription = "Settings", tint = OrbitColors.Text)
                    }
                }
                when (tab) {
                    OrbitTab.Home -> HomeScreen(controller, state, setup, (context.applicationContext as app.orbit.android.OrbitApp).updates, nav, { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, { sendFiles.launch("*/*") })
                    OrbitTab.Features -> FeaturesScreen(state, nav)
                    OrbitTab.Stats -> StatsScreen(controller, state, nav)
                    OrbitTab.Devices -> DevicesScreen(controller, state, nav)
                }
            } else {
                when {
                    page == "files" -> TransferScreen(controller, state, nav) { sendFiles.launch("*/*") }
                    page == "clipboard" -> ClipboardScreen(controller, state, nav)
                    page == "notifications" -> NotificationsScreen(state, setup, nav)
                    page == "remote" -> RemoteScreen(controller, state, setup, nav)
                    page == "pcscreen" -> PcScreenScreen(controller, state, nav)
                    page == "guide" -> OnboardingScreen(controller, setup, nav)
                    page == "share" -> ShareScreen(controller, state, nav)
                    page.startsWith("device/") -> DeviceDetailScreen(controller, state, page.removePrefix("device/"), nav)
                    page == "settings" -> SettingsHomeScreen(nav)
                    page.startsWith("settings/") -> SettingsPageScreen(page.removePrefix("settings/"), controller, setup, nav)
                    else -> Unit
                }
            }
        }
    }

    incomingOffer?.takeIf { !controller.autoAcceptFiles }?.let { offer ->
        ConfirmDialog(
            title = "Incoming file",
            body = "${offer.name} (${formatBytes(offer.size)}) from your PC. It is saved to ${receiveFolderLabel()} and checked with SHA-256.",
            confirmLabel = "Accept",
            dismissLabel = "Decline",
            onConfirm = { controller.acceptIncomingFileToDownloads() },
            onDismiss = { controller.rejectIncomingFile() },
        )
    }

    (state as? LinkState.Pairing)?.let { pairing ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { controller.rejectPairing() },
            containerColor = OrbitColors.SurfaceRaised,
            title = { Text("Pair with ${pairing.peer.deviceName}", color = OrbitColors.Text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Muted("Check that this code matches the one on your PC.")
                    Text(
                        pairing.code,
                        style = MaterialTheme.typography.displaySmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                        color = OrbitColors.AccentLight,
                    )
                    Muted(
                        when {
                            pairing.youAccepted && pairing.peerAccepted -> "Pairing…"
                            pairing.youAccepted -> "Waiting for the PC to accept."
                            pairing.peerAccepted -> "The PC accepted. Confirm here if the codes match."
                            else -> "Confirm here and on the PC if the codes match."
                        },
                    )
                }
            },
            confirmButton = {
                androidx.compose.material3.Button(enabled = !pairing.youAccepted, onClick = { controller.acceptPairing() }) {
                    Text("Confirm match")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { controller.rejectPairing() }) { Text("Cancel") }
            },
        )
    }
}

internal fun stateSummary(state: LinkState): Pair<String, PillKind> = when (state) {
    is LinkState.Connected -> "Connected to ${state.peer.deviceName}" to PillKind.Online
    LinkState.Connecting -> "Connecting…" to PillKind.Connecting
    is LinkState.Reconnecting -> "Reconnecting…" to PillKind.Connecting
    is LinkState.NeedsPairing -> "Pairing needed" to PillKind.Warning
    is LinkState.Pairing -> "Pairing…" to PillKind.Connecting
    is LinkState.Failed -> "Connection failed" to PillKind.Error
    LinkState.Idle -> "Not connected" to PillKind.Offline
}
