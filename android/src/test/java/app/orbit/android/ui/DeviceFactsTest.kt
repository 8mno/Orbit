package app.orbit.android.ui

import app.orbit.android.link.LinkState
import kotlin.test.Test
import kotlin.test.assertEquals

class DeviceFactsTest {
    @Test
    fun formatsBytesForDisplay() {
        assertEquals("512 KB", formatBytes(512L * 1024))
        assertEquals("100 MB", formatBytes(100L * 1024 * 1024))
        assertEquals("42.7 GB", formatBytes((42.7 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun parentPageClimbsOneLevel() {
        assertEquals("settings", parentPage("settings/about"))
        assertEquals("", parentPage("settings"))
        assertEquals("", parentPage("device/abc"))
        assertEquals("", parentPage("files"))
    }

    @Test
    fun summarisesIdleState() {
        assertEquals("Not connected" to PillKind.Offline, stateSummary(LinkState.Idle))
    }
}
