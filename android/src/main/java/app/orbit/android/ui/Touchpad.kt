package app.orbit.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import app.orbit.android.link.LinkController
import app.orbit.android.ui.theme.OrbitColors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val SCROLL_STEP_PX = 28f
private const val TAP_MAX_MS = 280L
private const val DRAG_WINDOW_MS = 320L
private const val SEND_INTERVAL_MS = 25L

/**
 * A laptop-style touchpad.
 *
 * One finger moves the pointer and a tap clicks (two quick taps double-click; a quick tap followed by a
 * touch that moves drags). Two fingers scroll in both directions and a two-finger tap right-clicks;
 * a three-finger tap is a middle click.
 */
@Composable
fun Touchpad(controller: LinkController, enabled: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(220.dp)
            .background(OrbitColors.SurfaceRaised, RoundedCornerShape(14.dp))
            .pointerInput(controller, enabled) {
                if (!enabled) return@pointerInput
                var lastTapUp = 0L
                var pendingX = 0f
                var pendingY = 0f
                var lastSent = 0L

                fun flush(now: Long) {
                    val dx = pendingX.roundToInt()
                    val dy = pendingY.roundToInt()
                    if (dx != 0 || dy != 0) {
                        controller.sendRemoteInput("move", dx, dy)
                        pendingX -= dx
                        pendingY -= dy
                    }
                    lastSent = now
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val slop = viewConfiguration.touchSlop
                    val startTime = down.uptimeMillis
                    val followsTap = startTime - lastTapUp < DRAG_WINDOW_MS
                    var maxPointers = 1
                    var moved = 0f
                    var dragging = false
                    var lastTime = startTime
                    var scrollX = 0f
                    var scrollY = 0f
                    pendingX = 0f
                    pendingY = 0f

                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size > maxPointers) maxPointers = pressed.size
                        lastTime = event.changes.maxOf { it.uptimeMillis }

                        if (pressed.size >= 2) {
                            var sx = 0f
                            var sy = 0f
                            for (change in pressed) {
                                val delta = change.positionChange()
                                sx += delta.x
                                sy += delta.y
                            }
                            sx /= pressed.size
                            sy /= pressed.size
                            moved += hypot(sx, sy)
                            scrollX += sx
                            scrollY += sy
                            if (abs(scrollY) >= abs(scrollX)) {
                                val steps = minOf((abs(scrollY) / SCROLL_STEP_PX).toInt(), 5)
                                if (steps > 0) {
                                    // Natural scrolling: fingers moving up bring later content into view.
                                    controller.sendRemoteScroll(if (scrollY < 0) "down" else "up", steps)
                                    scrollY -= steps * SCROLL_STEP_PX * (if (scrollY < 0) -1 else 1)
                                }
                            } else {
                                val steps = minOf((abs(scrollX) / SCROLL_STEP_PX).toInt(), 5)
                                if (steps > 0) {
                                    controller.sendRemoteScroll(if (scrollX < 0) "right" else "left", steps)
                                    scrollX -= steps * SCROLL_STEP_PX * (if (scrollX < 0) -1 else 1)
                                }
                            }
                        } else if (pressed.size == 1 && maxPointers == 1) {
                            val delta = pressed[0].positionChange()
                            moved += hypot(delta.x, delta.y)
                            if (followsTap && !dragging && moved > slop) {
                                controller.sendRemoteInput("down", button = 1)
                                dragging = true
                            }
                            if (moved > slop || dragging) {
                                // Faster finger movement travels further, like a real touchpad.
                                val speed = hypot(delta.x, delta.y)
                                val gain = (1.3f + speed / 22f).coerceAtMost(3.2f)
                                pendingX += delta.x * gain
                                pendingY += delta.y * gain
                                if (lastTime - lastSent >= SEND_INTERVAL_MS) flush(lastTime)
                            }
                        }
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })

                    flush(lastTime)
                    if (dragging) {
                        controller.sendRemoteInput("up", button = 1)
                        lastTapUp = 0L
                    } else if (moved <= slop * 1.5f && lastTime - startTime < TAP_MAX_MS) {
                        when (maxPointers) {
                            1 -> {
                                controller.sendRemoteInput("click", button = 1)
                                lastTapUp = lastTime
                            }
                            2 -> controller.sendRemoteInput("click", button = 3)
                            else -> controller.sendRemoteInput("click", button = 2)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "One finger moves · tap clicks\nTwo fingers scroll · two-finger tap right-clicks",
            color = OrbitColors.TextMuted,
        )
    }
}
