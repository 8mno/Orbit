package app.orbit.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object OrbitColors {
    val Background = Color(0xFF07060D)
    val Surface = Color(0xFF100D1C)
    val SurfaceRaised = Color(0xFF181428)
    val Border = Color(0xFF2A2342)
    val Accent = Color(0xFF8B5CF6)
    val AccentLight = Color(0xFFB794FA)
    val AccentDeep = Color(0xFF4F46E5)
    val Text = Color(0xFFEDEAF7)
    val TextMuted = Color(0xFF9B96B3)
    val Online = Color(0xFF34D399)
    val Warning = Color(0xFFFBBF24)
}

private val OrbitColorScheme = darkColorScheme(
    primary = OrbitColors.Accent,
    onPrimary = OrbitColors.Text,
    secondary = OrbitColors.AccentLight,
    tertiary = OrbitColors.AccentDeep,
    background = OrbitColors.Background,
    onBackground = OrbitColors.Text,
    surface = OrbitColors.Surface,
    onSurface = OrbitColors.Text,
    surfaceVariant = OrbitColors.SurfaceRaised,
    onSurfaceVariant = OrbitColors.TextMuted,
    outline = OrbitColors.Border,
)

@Composable
fun OrbitTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = OrbitColorScheme, content = content)
}
