package app.orbit.android.update

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseNotesTest {
    @Test
    fun bulletsBecomeDotsAndHeadingsAndFooterAreDropped() {
        val notes = "## What's new\n\n- Quiet mode\n* Find my phone\n\n## Fixes\n- A fix\n\nCommit abc1234. Orbit 1.2.3 installs."
        assertEquals(listOf("\u2022 Quiet mode", "\u2022 Find my phone", "\u2022 A fix"), releaseNoteLines(notes))
    }

    @Test
    fun theListIsCapped() {
        val notes = (1..30).joinToString("\n") { "- item $it" }
        assertEquals(5, releaseNoteLines(notes, 5).size)
    }
}
