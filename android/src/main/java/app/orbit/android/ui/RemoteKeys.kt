package app.orbit.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.orbit.android.link.LinkController

private data class KeyButton(val label: String, val key: String? = null, val combo: String? = null)

private val NavigationKeys = listOf(
    listOf(KeyButton("Esc", "Escape"), KeyButton("Tab", "Tab"), KeyButton("Enter", "Return"), KeyButton("Bksp", "BackSpace"), KeyButton("Del", "Delete")),
    listOf(KeyButton("◀", "Left"), KeyButton("▲", "Up"), KeyButton("▼", "Down"), KeyButton("▶", "Right"), KeyButton("Space", "space")),
    listOf(KeyButton("Home", "Home"), KeyButton("End", "End"), KeyButton("PgUp", "Page_Up"), KeyButton("PgDn", "Page_Down"), KeyButton("F5", "F5")),
)

private val ShortcutKeys = listOf(
    listOf(KeyButton("Copy", combo = "ctrl+c"), KeyButton("Paste", combo = "ctrl+v"), KeyButton("Cut", combo = "ctrl+x"), KeyButton("All", combo = "ctrl+a")),
    listOf(KeyButton("Undo", combo = "ctrl+z"), KeyButton("Redo", combo = "ctrl+y"), KeyButton("Find", combo = "ctrl+f"), KeyButton("Save", combo = "ctrl+s")),
    listOf(KeyButton("Alt+Tab", combo = "alt+Tab"), KeyButton("Back", combo = "alt+Left"), KeyButton("Forward", combo = "alt+Right"), KeyButton("F11", "F11")),
    listOf(KeyButton("New tab", combo = "ctrl+t"), KeyButton("Close tab", combo = "ctrl+w"), KeyButton("Reopen", combo = "ctrl+shift+t"), KeyButton("Address", combo = "ctrl+l")),
)

private val MediaKeys = listOf(
    listOf(KeyButton("Previous", "XF86AudioPrev"), KeyButton("Play/Pause", "XF86AudioPlay"), KeyButton("Next", "XF86AudioNext")),
    listOf(KeyButton("Vol −", "XF86AudioLowerVolume"), KeyButton("Mute", "XF86AudioMute"), KeyButton("Vol +", "XF86AudioRaiseVolume")),
)

/** A grid of keyboard buttons that the phone sends to the PC. */
@Composable
private fun KeyGrid(controller: LinkController, rows: List<List<KeyButton>>, enabled: Boolean) {
    for (row in rows) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (button in row) {
                OutlinedButton(
                    onClick = {
                        if (button.combo != null) controller.sendRemoteCombo(button.combo) else controller.sendRemoteKey(button.key.orEmpty())
                    },
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 8.dp),
                ) {
                    Text(button.label, maxLines = 1, fontSize = 12.sp)
                }
            }
        }
    }
}

/** Arrow keys, Escape, Tab and friends. */
@Composable
fun NavigationKeyGrid(controller: LinkController, enabled: Boolean) = KeyGrid(controller, NavigationKeys, enabled)

/** Copy, paste, window switching and browser shortcuts. */
@Composable
fun ShortcutKeyGrid(controller: LinkController, enabled: Boolean) = KeyGrid(controller, ShortcutKeys, enabled)

/** Play, skip and volume. */
@Composable
fun MediaKeyGrid(controller: LinkController, enabled: Boolean) = KeyGrid(controller, MediaKeys, enabled)
