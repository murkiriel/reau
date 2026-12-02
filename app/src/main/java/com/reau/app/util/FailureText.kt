package com.reau.app.util

/**
 * What the ride log says of an exception that ended something (a start refused, a release that failed): the class, the message with
 * anything personal taken out, and where it was thrown, so a failure seen once in a rider's log can be found without the rider's phone
 * (report of 02/12/2026: `the sides could not be built: IllegalStateException`, and nothing else).
 *
 * Privacy: the message is the system's or the code's own words, but it may carry what the code was working on, so [clean] takes out anything
 * quoted, any address (link, hardware, network, e-mail), any network name after its label and any number with four decimals or more
 * (a position). The stack is class and method names and line numbers only; of the frames, the ones of this app and the first three
 * (where it was thrown, often the system's), at most [MAX_FRAMES] in all.
 */
object FailureText {
    /** How many frames are told, from the top. */
    const val MAX_FRAMES = 8

    /** How many of the very first frames are told whoever owns them: the place where it was thrown is mostly in the system's code. */
    private const val TOP_FRAMES = 3

    /** The longest message told, in characters. */
    const val MAX_MESSAGE = 160

    private const val APP_PACKAGE = "com.reau.app."
    private const val CAUSE_FRAMES = 3

    private val quoted = Regex("""(['"`])[^'"`\n]{1,200}\1""")
    private val link = Regex("""\b[A-Za-z][A-Za-z0-9+.-]*://\S+""")
    private val mail = Regex("""\S+@\S+\.\S+""")
    private val hardware = Regex("""\b[0-9A-Fa-f]{2}([:-][0-9A-Fa-f]{2}){5}\b""")
    private val network = Regex("""\b\d{1,3}(\.\d{1,3}){3}\b""")
    private val position = Regex("""-?\d{1,3}\.\d{4,}""")
    private val named = Regex("""(?i)\b(ssid|bssid|name|password|token)\b\s*[:=]?\s*\S+""")

    /** [text] with what could identify anyone taken out, on one line and no longer than [MAX_MESSAGE]. */
    fun clean(text: String?): String {
        if (text.isNullOrBlank()) return ""
        val one = text.replace(Regex("""\s+"""), " ").trim()
        val cleaned = one
            .replace(link, "<link>")
            .replace(mail, "<mail>")
            .replace(hardware, "<hw>")
            .replace(network, "<ip>")
            .replace(position, "<num>")
            .replace(quoted, "'…'")
            .replace(named) { "${it.groupValues[1]} <hidden>" }
        return if (cleaned.length <= MAX_MESSAGE) cleaned else cleaned.take(MAX_MESSAGE - 1) + "…"
    }

    /** `Class.method:line` of the frames told ([MAX_FRAMES] at most), the app's package left out, joined by ` < `, innermost first. */
    fun frames(frames: List<StackTraceElement>): String {
        val told = frames.withIndex()
            .filter { (i, f) -> i < TOP_FRAMES || f.className.startsWith(APP_PACKAGE) }
            .take(MAX_FRAMES)
            .map { (_, f) -> frameText(f) }
        return told.joinToString(" < ").ifEmpty { "no stack" }
    }

    private fun frameText(f: StackTraceElement): String {
        val name = f.className.removePrefix(APP_PACKAGE)
        val line = if (f.lineNumber > 0) ":${f.lineNumber}" else ""
        return "$name.${f.methodName}$line"
    }

    /** The class, the cleaned message, where it was thrown, and the first cause the same way (shorter); one line for the ride log. */
    fun of(e: Throwable): String = buildString {
        append(e.javaClass.simpleName)
        clean(e.message).takeIf { it.isNotEmpty() }?.let { append(": ").append(it) }
        append(" at ").append(frames(e.stackTrace.toList()))
        e.cause?.takeIf { it !== e }?.let { c ->
            append(" | caused by ").append(c.javaClass.simpleName)
            clean(c.message).takeIf { it.isNotEmpty() }?.let { append(": ").append(it) }
            append(" at ").append(frames(c.stackTrace.take(CAUSE_FRAMES + CAUSE_FRAMES)))
        }
    }
}
