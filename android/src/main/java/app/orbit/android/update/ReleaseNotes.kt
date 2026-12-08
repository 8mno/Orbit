package app.orbit.android.update

/** The user-facing lines of a release description: bullets become dots; headings and the footer are dropped. */
fun releaseNoteLines(notes: String, limit: Int = 12): List<String> =
    notes.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("Commit ") && !it.startsWith("SHA256") }
        .map { if (it.startsWith("- ") || it.startsWith("* ")) "\u2022 " + it.drop(2).trim() else it }
        .take(limit)
        .toList()
