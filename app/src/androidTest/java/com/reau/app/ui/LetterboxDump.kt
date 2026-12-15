package com.reau.app.ui

/**
 * The letterbox windows of an app in what `dumpsys input` says. The system puts these input windows over the side of an activity that may not draw under the display's cutout; the lines on a phone read
 * `channelName='Letterbox_left_ActivityRecord{... com.reau.app.pod/com.reau.app.MainActivity t12} (server)'`: the word, the side, the activity's record and the package before its slash, all on one line.
 * The package is the whole name: it comes after a space or a brace, so `app.pod` is not found inside `com.reau.app.pod`.
 */
object LetterboxDump {
    fun linesOf(dump: String, pkg: String): List<String> {
        val own = Regex("""Letterbox_\w+_ActivityRecord\{[^}]*(?<=[ {])${Regex.escape(pkg)}/""")
        return dump.lineSequence().filter { own.containsMatchIn(it) }.toList()
    }

    /** The input windows of the app, letterbox or not: the lines `channelName='...'` with the package before its slash. The window of the app's own activity is always among them while it is on the screen. */
    fun windowsOf(dump: String, pkg: String): List<String> {
        val own = Regex("""channelName='[^']*(?<=[ {])${Regex.escape(pkg)}/""")
        return dump.lineSequence().filter { own.containsMatchIn(it) }.toList()
    }

    /**
     * The proof that a dump without letterbox lines is a dump of the format this reads and not another one: it has at least one window of the app. Fails, with what the dump looks like, when it has none,
     * so a test that says "no letterbox" does not pass over a dump it cannot read.
     */
    fun requireReadable(dump: String, pkg: String) {
        if (windowsOf(dump, pkg).isEmpty()) {
            throw AssertionError("the dump of the input has no window of $pkg in the format channelName='...$pkg/...': the format changed or the app is not on the screen; ${dump.lines().size} lines, the ones with channelName: ${dump.lineSequence().filter { "channelName=" in it }.take(3).toList()}")
        }
    }

    /** The letterbox lines of the app, after the proof that the dump is readable. */
    fun linesOfReadable(dump: String, pkg: String): List<String> {
        requireReadable(dump, pkg)
        return linesOf(dump, pkg)
    }
}
