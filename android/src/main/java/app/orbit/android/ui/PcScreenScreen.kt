package app.orbit.android.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.orbit.android.link.LinkController
import app.orbit.android.link.LinkState
import app.orbit.android.ui.theme.OrbitColors

/** Name, longest side in pixels, frames per second, kilobits per second. */
private data class PcQuality(val name: String, val maxSize: Int, val fps: Int, val kbps: Int)

private val PcQualities = listOf(
    PcQuality("Light", 800, 12, 900),
    PcQuality("Balanced", 1024, 15, 1500),
    PcQuality("Sharp", 1366, 20, 3000),
)

/** The PC's screen on this phone, with touch turned into mouse input (docs/UI_SPEC.md 3.7). */
@Composable
fun PcScreenScreen(controller: LinkController, state: LinkState, nav: Nav) {
    val screen by controller.pcScreen.collectAsState()
    val connected = state is LinkState.Connected
    var quality by rememberSaveable { mutableStateOf(0) }
    var started by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var fullscreen by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { controller.stopPcScreen() }
    }

    ScreenHeader("PC screen", nav.back)
    if (!connected) ErrorBanner("Connect to your PC first.", "Find devices", { nav.goTab(OrbitTab.Devices) }, warning = true)

    if (!started) {
        OrbitCard {
            SectionTitle("See and control your PC")
            Muted("Shows this PC's screen here. Tap to click, hold to right-click, drag to drag. On the PC, turn on \"Phone controls this computer\" first. The PC needs ffmpeg installed.")
            SegmentedTabs(PcQualities.map { it.name }, quality) { quality = it }
            Muted("Light is the gentlest on an older PC. Use Sharp only on a fast one.")
            Button(
                onClick = {
                    started = true
                    val chosen = PcQualities[quality]
                    controller.startPcScreen(chosen.maxSize, chosen.fps, chosen.kbps)
                },
                enabled = connected,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Show PC screen") }
        }
        return
    }

    when (screen.state) {
        "started" -> {
            if (fullscreen) {
                OrbitCard { Muted("Showing full screen.") }
                FullscreenPcScreen(controller, screen.width, screen.height, screen.screenWidth, screen.screenHeight) { fullscreen = false }
            } else {
                PcScreenViewer(controller, screen.width, screen.height, screen.screenWidth, screen.screenHeight, Modifier.fillMaxWidth())
                SecondaryButton("Full screen", { fullscreen = true }, modifier = Modifier.fillMaxWidth())
            }
        }
        "denied", "stopped", "error" -> {
            ErrorBanner(screen.message.ifEmpty { "The PC stopped sharing its screen." }, "Try again", {
                val chosen = PcQualities[quality]
                controller.startPcScreen(chosen.maxSize, chosen.fps, chosen.kbps)
            })
        }
        else -> OrbitCard { Muted(if (connected) "Waiting for the PC to start sharing its screen…" else "Waiting for your PC to reconnect. The screen comes back by itself.") }
    }

    var keyTab by rememberSaveable { mutableStateOf(0) }
    OrbitCard {
        SegmentedTabs(listOf("Keys", "Shortcuts", "Media"), keyTab) { keyTab = it }
        when (keyTab) {
            0 -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Scroll up", { controller.sendRemoteScroll("up", 3) }, connected, Modifier.weight(1f))
                    SecondaryButton("Scroll down", { controller.sendRemoteScroll("down", 3) }, connected, Modifier.weight(1f))
                    SecondaryButton("Double click", { controller.sendRemoteDoubleClick() }, connected, Modifier.weight(1f))
                }
                NavigationKeyGrid(controller, connected)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(512) },
                    label = { Text("Type on PC") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                SecondaryButton("Send text", {
                    controller.sendRemoteText(text)
                    text = ""
                }, connected && text.isNotEmpty(), Modifier.fillMaxWidth())
            }
            1 -> ShortcutKeyGrid(controller, connected)
            else -> MediaKeyGrid(controller, connected)
        }
    }
    SecondaryButton("Stop", {
        controller.stopPcScreen()
        started = false
    }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun PcScreenViewer(controller: LinkController, width: Int, height: Int, screenWidth: Int, screenHeight: Int, modifier: Modifier) {
    if (width <= 0 || height <= 0 || screenWidth <= 0 || screenHeight <= 0) return
    var lastMove = 0L

    fun toPc(offset: Offset, size: IntSize): Pair<Int, Int> {
        val x = (offset.x / size.width.coerceAtLeast(1) * screenWidth).toInt().coerceIn(0, screenWidth - 1)
        val y = (offset.y / size.height.coerceAtLeast(1) * screenHeight).toInt().coerceIn(0, screenHeight - 1)
        return x to y
    }

    Box(
        modifier = modifier
            .aspectRatio(width.toFloat() / height)
            .background(OrbitColors.SurfaceRaised)
            .pointerInput(screenWidth, screenHeight) {
                detectTapGestures(
                    onTap = { offset ->
                        val (x, y) = toPc(offset, size)
                        controller.sendPointer("clickat", x, y, 1)
                    },
                    onLongPress = { offset ->
                        val (x, y) = toPc(offset, size)
                        controller.sendPointer("clickat", x, y, 3)
                    },
                )
            }
            .pointerInput(screenWidth, screenHeight) {
                var last = Offset.Zero
                detectDragGestures(
                    onDragStart = { offset ->
                        last = offset
                        val (x, y) = toPc(offset, size)
                        controller.sendPointer("downat", x, y)
                    },
                    onDragEnd = {
                        val (x, y) = toPc(last, size)
                        controller.sendPointer("upat", x, y)
                    },
                    onDragCancel = {
                        val (x, y) = toPc(last, size)
                        controller.sendPointer("upat", x, y)
                    },
                ) { change, _ ->
                    change.consume()
                    last = change.position
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - lastMove >= 40L) {
                        lastMove = now
                        val (x, y) = toPc(change.position, size)
                        controller.sendPointer("moveto", x, y)
                    }
                }
            },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                SurfaceView(context).apply {
                    keepScreenOn = true
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = controller.screenDecoder.attach(holder.surface)
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) = Unit
                        override fun surfaceDestroyed(holder: SurfaceHolder) = controller.screenDecoder.detach(holder.surface)
                    })
                }
            },
        )
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/** The PC screen on a black background that fills the display, turned to landscape, with the system bars hidden. */
@Composable
private fun FullscreenPcScreen(controller: LinkController, width: Int, height: Int, screenWidth: Int, screenHeight: Int, onExit: () -> Unit) {
    Dialog(
        onDismissRequest = onExit,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        val activity = view.context.findActivity()
        DisposableEffect(Unit) {
            val previous = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            if (width >= height) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            val window = (view.parent as? DialogWindowProvider)?.window
            val bars = window?.let { WindowInsetsControllerCompat(it, view) }
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                bars?.show(WindowInsetsCompat.Type.systemBars())
                activity?.requestedOrientation = previous
            }
        }
        Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            PcScreenViewer(controller, width, height, screenWidth, screenHeight, Modifier)
            TextButton(onClick = onExit, modifier = Modifier.align(Alignment.TopEnd)) { Text("Exit") }
        }
    }
}
