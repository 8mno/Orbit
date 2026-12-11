package app.orbit.android.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Orbit's own outline icon set: 24 dp grid, 1.5 stroke, round caps and joins, tinted by the caller (docs/UI_SPEC.md 1.5). */
object OrbitIcons {
    private fun outline(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            paths.forEach { data ->
                addPath(
                    pathData = addPathNodes(data),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.5f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val Home: ImageVector by lazy { outline("Home", "M4 10.5L12 4l8 6.5V19a1 1 0 0 1-1 1h-4v-5.5H9V20H5a1 1 0 0 1-1-1z") }
    val Apps: ImageVector by lazy { outline("Apps", "M5 5h5v5H5z M14 5h5v5h-5z M5 14h5v5H5z M14 14h5v5h-5z") }
    val Battery: ImageVector by lazy { outline("Battery", "M4 8h14a1 1 0 0 1 1 1v6a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1z M21 11v2 M6 11v2") }
    val Devices: ImageVector by lazy { outline("Devices", "M3 5h14v10H3z M8 19h4 M10 15v4 M19 9h2.5a.5.5 0 0 1 .5.5v8a.5.5 0 0 1-.5.5H19a.5.5 0 0 1-.5-.5v-8a.5.5 0 0 1 .5-.5z") }
    val Phone: ImageVector by lazy { outline("Phone", "M8 3h8a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z M11 18h2") }
    val Sliders: ImageVector by lazy { outline("Sliders", "M4 7h9 M17 7h3 M4 17h3 M11 17h9 M13 7a2 2 0 1 0 4 0a2 2 0 1 0-4 0z M7 17a2 2 0 1 0 4 0a2 2 0 1 0-4 0z") }
    val Upload: ImageVector by lazy { outline("Upload", "M12 15V4 M7.5 8.5L12 4l4.5 4.5 M4 15v4a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-4") }
    val Download: ImageVector by lazy { outline("Download", "M12 4v11 M7.5 11.5L12 16l4.5-4.5 M4 15v4a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-4") }
    val Clipboard: ImageVector by lazy { outline("Clipboard", "M8 5H6a1 1 0 0 0-1 1v14a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V6a1 1 0 0 0-1-1h-2 M9 3h6a1 1 0 0 1 1 1v2a1 1 0 0 1-1 1H9a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z M9 12h6 M9 16h4") }
    val Bell: ImageVector by lazy { outline("Bell", "M6 16v-5a6 6 0 0 1 12 0v5l1.5 2h-15z M10 21h4") }
    val Mouse: ImageVector by lazy { outline("Mouse", "M12 3a5.5 5.5 0 0 0-5.5 5.5v7a5.5 5.5 0 0 0 11 0v-7A5.5 5.5 0 0 0 12 3z M12 3v6.5 M6.5 9.5h11") }
    val Link: ImageVector by lazy { outline("Link", "M10 14a4 4 0 0 0 5.66 0l3-3a4 4 0 0 0-5.66-5.66l-1 1 M14 10a4 4 0 0 0-5.66 0l-3 3a4 4 0 0 0 5.66 5.66l1-1") }
    val Message: ImageVector by lazy { outline("Message", "M4 5h16a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1h-9.5L6 20v-4H4a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z M7 9.5h10 M7 12.5h6") }
    val Screen: ImageVector by lazy { outline("Screen", "M3 5h18v11H3z M9 20h6 M12 16v4") }
    val Moon: ImageVector by lazy { outline("Moon", "M20 14.5A8 8 0 0 1 9.5 4a8 8 0 1 0 10.5 10.5z") }
    val Lock: ImageVector by lazy { outline("Lock", "M6 11h12v9H6z M8.5 11V8a3.5 3.5 0 0 1 7 0v3") }
    val CheckCircle: ImageVector by lazy { outline("CheckCircle", "M12 3a9 9 0 1 0 0 18a9 9 0 0 0 0-18z M8 12.5l2.7 2.7L16 9.5") }
    val Check: ImageVector by lazy { outline("Check", "M5 12.5l4.5 4.5L19 7.5") }
    val Refresh: ImageVector by lazy { outline("Refresh", "M23 4v6h-6 M20.49 15a9 9 0 1 1-2.12-9.36L23 10") }
    val Info: ImageVector by lazy { outline("Info", "M12 3a9 9 0 1 0 0 18a9 9 0 0 0 0-18z M12 11v5.5 M12 7.5v.5") }
    val Alert: ImageVector by lazy { outline("Alert", "M12 4L2.8 19.5a1 1 0 0 0 .86 1.5h16.68a1 1 0 0 0 .86-1.5z M12 10v4.5 M12 17.5v.5") }
    val AlertCircle: ImageVector by lazy { outline("AlertCircle", "M12 3a9 9 0 1 0 0 18a9 9 0 0 0 0-18z M12 7.5v5 M12 16v.5") }
    val Wifi: ImageVector by lazy { outline("Wifi", "M3 9.5a13 13 0 0 1 18 0 M6 13a8.5 8.5 0 0 1 12 0 M9 16.5a4 4 0 0 1 6 0 M12 20h.01") }
    val Terminal: ImageVector by lazy { outline("Terminal", "M4 5h16a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z M7 10l3 2.5L7 15 M12 15h5") }
    val Folder: ImageVector by lazy { outline("Folder", "M3 7a1 1 0 0 1 1-1h5l2 2.5h9a1 1 0 0 1 1 1V18a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1z") }
    val Shield: ImageVector by lazy { outline("Shield", "M12 3l7.5 3v5.5c0 4.5-3.2 8-7.5 9.5c-4.3-1.5-7.5-5-7.5-9.5V6z M8.8 12l2.4 2.4L15.5 10") }
    val Archive: ImageVector by lazy { outline("Archive", "M4 5h16v4H4z M5.5 9v9a1 1 0 0 0 1 1h11a1 1 0 0 0 1-1V9 M10 13h4") }
    val Toggles: ImageVector by lazy { outline("Toggles", "M8 7h8a5 5 0 0 1 0 10H8A5 5 0 0 1 8 7z M8 14.2a2.2 2.2 0 1 0 0-4.4a2.2 2.2 0 0 0 0 4.4z") }
    val Search: ImageVector by lazy { outline("Search", "M11 4a7 7 0 1 0 0 14a7 7 0 0 0 0-14z M16 16l4.5 4.5") }

    /** The Orbit mark (ring, band, star) cropped to its own bounds; same geometry as branding/orbit-mark.svg. */
    val Mark: ImageVector by lazy {
        ImageVector.Builder(name = "OrbitMark", defaultWidth = 40.dp, defaultHeight = 40.dp, viewportWidth = 68f, viewportHeight = 68f).apply {
            addGroup(translationX = -20f, translationY = -20f)
            addPath(
                pathData = addPathNodes("M54 35a19 19 0 1 0 0 38a19 19 0 1 0 0-38z"),
                stroke = SolidColor(OrbitColors.Accent),
                strokeLineWidth = 6f,
            )
            addGroup(rotate = -25f, pivotX = 54f, pivotY = 54f)
            addPath(
                pathData = addPathNodes("M23 54a31 6.5 0 1 0 62 0a31 6.5 0 1 0-62 0z"),
                fill = SolidColor(OrbitColors.AccentLight),
                stroke = SolidColor(OrbitColors.Background),
                strokeLineWidth = 4f,
                strokeLineJoin = StrokeJoin.Round,
            )
            clearGroup()
            addPath(
                pathData = addPathNodes("M52 38Q52 42 56 42Q52 42 52 46Q52 42 48 42Q52 42 52 38z"),
                fill = SolidColor(OrbitColors.Accent),
            )
            clearGroup()
        }.build()
    }
}
