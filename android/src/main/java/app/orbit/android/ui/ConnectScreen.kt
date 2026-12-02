package app.orbit.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.orbit.android.link.Identity
import app.orbit.android.link.OrbitLink
import app.orbit.android.link.PeerInfo
import app.orbit.android.ui.theme.OrbitColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface LinkState {
    data object Idle : LinkState
    data object Connecting : LinkState
    data class Identified(val peer: PeerInfo) : LinkState
    data class Failed(val message: String) : LinkState
}

private const val DEFAULT_PORT = "17160"

@Composable
fun ConnectScreen() {
    val scope = rememberCoroutineScope()
    var identity by remember { mutableStateOf<Result<Identity>?>(null) }
    var host by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf(DEFAULT_PORT) }
    var link by remember { mutableStateOf<LinkState>(LinkState.Idle) }

    LaunchedEffect(Unit) {
        identity = withContext(Dispatchers.IO) { runCatching { Identity.loadOrCreate() } }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Orbit", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground)

        Panel("This phone") {
            val result = identity
            when {
                result == null -> Muted("Creating device identity…")
                result.isFailure -> Muted("Identity error: ${result.exceptionOrNull()?.message}")
                else -> {
                    val own = result.getOrThrow()
                    Field("Device ID", own.deviceId)
                    Field("Fingerprint", own.fingerprint.chunked(32).joinToString("\n"))
                }
            }
        }

        Panel("Desktop") {
            OutlinedTextField(
                value = host,
                onValueChange = { host = it.trim() },
                label = { Text("IP address") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = port,
                onValueChange = { port = it.filter(Char::isDigit).take(5) },
                label = { Text("Port") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            val own = identity?.getOrNull()
            val portNumber = port.toIntOrNull()
            Button(
                enabled = own != null && host.isNotEmpty() && portNumber != null && link != LinkState.Connecting,
                onClick = {
                    link = LinkState.Connecting
                    scope.launch {
                        link = withContext(Dispatchers.IO) {
                            try {
                                LinkState.Identified(OrbitLink.connect(own!!, host, portNumber!!))
                            } catch (e: Exception) {
                                LinkState.Failed(e.message ?: e.javaClass.simpleName)
                            }
                        }
                    }
                },
            ) {
                Text(if (link == LinkState.Connecting) "Connecting…" else "Connect")
            }
        }

        when (val state = link) {
            LinkState.Idle, LinkState.Connecting -> Unit
            is LinkState.Identified -> Panel("Connected") {
                Field("Name", state.peer.deviceName)
                Field("Device ID", state.peer.deviceId)
                Field("Protocol", state.peer.protocolVersion.toString())
                Field("Fingerprint", state.peer.fingerprint.chunked(32).joinToString("\n"))
                Muted("The desktop will close this connection until pairing exists.")
            }
            is LinkState.Failed -> Panel("Connection failed") { Muted(state.message) }
        }
    }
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
        Row { Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), color = OrbitColors.Text) }
    }
}

@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = OrbitColors.TextMuted)
}
