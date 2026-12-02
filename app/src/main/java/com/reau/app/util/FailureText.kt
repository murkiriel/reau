package com.reau.app.util

/**
 * What the ride log says of an exception that ended something (a start refused, a release that failed): the class, the message with
 * anything personal taken out, and where it was thrown, so a failure seen once in a rider's log can be found without the rider's phone
 * (report of 02/12/2026: `the sides could not be built: IllegalStateException`, and nothing else).
 *
 * Privacy: the message is the system's or the code's own words, but it may carry what the code was working on, so [clean] takes out anything
 * quoted (double, single, typographic or backtick quotes), any address (link, hardware, IPv4 and IPv6, e-mail), a phone number, a position (any number
 * with four decimals or more, two after "lat"/"lng"), and what follows a label (ssid, name, password, token...) up to the end of its phrase. The stack is class and method names and line numbers only; of the frames, the ones of this app and the first three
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

    // Anything between a pair of quotes: double, typographic, backtick, and single (an apostrophe inside a word is no quote, so "Maria's iPhone"
    // is whole inside its double quotes, and 'Maria's iPhone' inside its single ones). One pass, so the first quote that opens is the one that wins.
    private val quoted = Regex(
        """(?:"[^"\n]{1,200}"|“[^”\n]{1,200}”|`[^`\n]{1,200}`|""" +
            """(?<![\p{L}\p{N}])'(?:[^'\n]|(?<=\p{L})'(?=\p{L})){1,200}'(?![\p{L}\p{N}]))""",
    )
    private val link = Regex("""\b[A-Za-z][A-Za-z0-9+.-]*://\S+""")
    private val mail = Regex("""\S+@\S+\.\S+""")
    private val hardware = Regex("""\b[0-9A-Fa-f]{2}([:-][0-9A-Fa-f]{2}){5}\b""")
    private val network = Regex("""\b\d{1,3}(\.\d{1,3}){3}\b""")

    // Full (eight groups) or abbreviated with "::", with the scope after a "%"; a clock ("12:30:45") or "Foo::bar" is neither.
    private const val H = "[0-9A-Fa-f]{1,4}"
    private val network6 = Regex(
        """(?<![\w:])(?:(?:$H:){7}$H|(?:$H:){1,7}:(?:$H(?::$H){0,6})?|::$H(?::$H){0,6})(?:%\w+)?(?![\w:])""",
    )

    // A phone: with its "+", or in the groups of one written by hand ("(11) 99999-8888", "11 99999-8888", "555-123-4567"), or ten digits or more
    // in a row. A few plain digits apart by spaces ("2000 2002 5000", the dash's ports) are not one.
    private val phone = Regex(
        """\+\d[\d ()-]{6,}\d|\(\d{2,3}\)\s?\d{4,5}-?\d{4}|\b\d{2,3}[ -]?\d{4,5}-\d{4}\b|\b\d{3}[-.]\d{3,4}[-.]\d{4}\b|\b\d{10,}\b""",
    )

    // A position: two decimals or more after its label; four or more on any number.
    private val labelledPosition = Regex("""(?i)\b(lat|lng|lon|latitude|longitude)\b\s*[:=]?\s*-?\d{1,3}\.\d{2,}""")
    private val position = Regex("""-?\d+\.\d{4,}""")

    // What a label says goes up to the end of its phrase: a comma, a semicolon, a closing parenthesis, a full stop that ends a sentence, or the end.
    // A name may hold spaces and dots ("Casa do Joao", "Casa.5G"), so one word is not enough. The first labels are said so by themselves ("ssid Home");
    // the others only with their ":" or "=", so that "network unreachable" stays as it is.
    private const val PHRASE = """(?:[^,;)\n.]|\.(?!\s|$))+"""
    private val named = Regex("""(?i)\b(ssid|bssid|essid|name|password|passwd|pwd|token|secret)\b\s*[:=]?\s*$PHRASE""")
    private val labelled = Regex(
        """(?i)\b(network|device|user|username|account|email|phone|serial|imei|key|host|hostname)\b\s*[:=]\s*$PHRASE""",
    )

    /** [text] with what could identify anyone taken out, on one line and no longer than [MAX_MESSAGE]. */
    fun clean(text: String?): String {
        if (text.isNullOrBlank()) return ""
        val one = text.replace(Regex("""\s+"""), " ").trim()
        val cleaned = one
            .replace(link, "<link>")
            .replace(mail, "<mail>")
            .replace(hardware, "<hw>")
            .replace(network6, "<ip>")
            .replace(network, "<ip>")
            .replace(phone, "<phone>")
            .replace(labelledPosition) { "${it.groupValues[1]} <num>" }
            .replace(position, "<num>")
            .replace(quoted, "'…'")
            .replace(named) { "${it.groupValues[1]} <hidden>" }
            .replace(labelled) { "${it.groupValues[1]} <hidden>" }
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
