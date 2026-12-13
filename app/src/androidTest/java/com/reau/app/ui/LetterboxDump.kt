package com.reau.app.ui

/**
 * The letterbox windows of an app in what `dumpsys input` says. The system puts these input windows over the side of an activity that may not draw under the display's cutout; the lines on a phone read
 * `channelName='Letterbox_left_ActivityRecord{... com.reau.app.pod/com.reau.app.MainActivity t12} (server)'`: the word, the side, the activity's record and the package before its slash, all on one line.
 */
object LetterboxDump {
    fun linesOf(dump: String, pkg: String): List<String> {
        val own = Regex("""Letterbox_\w+_ActivityRecord\{[^}]*\b${Regex.escape(pkg)}/""")
        return dump.lineSequence().filter { own.containsMatchIn(it) }.toList()
    }
}
