package app.orbit.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object OrbitColors {
    val Background = Color(0xFF07060D)
    val Surface = Color(0xFF100D1C)
    val SurfaceRaised = Color(0xFF181428)
    val Border = Color(0xFF2A2342)
    val Accent = Color(0xFF8B5CF6)

    /** Fill for buttons and selected tabs: white text on it is 5.7:1 (on [Accent] it is only 4.2:1). */
    val AccentStrong = Color(0xFF7C3AED)
    val AccentLight = Color(0xFFB794FA)
    val AccentDeep = Color(0xFF4F46E5)
    val Text = Color(0xFFEDEAF7)
    val TextMuted = Color(0xFF9B96B3)
    val Online = Color(0xFF34D399)
    val Warning = Color(0xFFFBBF24)
    val Error = Color(0xFFF87171)
}

private val OrbitColorScheme = darkColorScheme(
    primary = OrbitColors.AccentStrong,
    onPrimary = Color.White,
    secondary = OrbitColors.AccentLight,
    tertiary = OrbitColors.AccentDeep,
    background = OrbitColors.Background,
    onBackground = OrbitColors.Text,
    surface = OrbitColors.Surface,
    onSurface = OrbitColors.Text,
    surfaceVariant = OrbitColors.SurfaceRaised,
    onSurfaceVariant = OrbitColors.TextMuted,
    outline = OrbitColors.Border,
    error = OrbitColors.Error,
)

@Composable
fun OrbitTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = OrbitColorScheme, content = content)
}

/** 4-point spacing grid shared with the desktop design (docs/UI_SPEC.md section 1.4). */
object OrbitSpacing {
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 24.dp
}
