package com.reau.app.dash

/**
 * The dash's `09 04` and `09 06` notices, told in the ride log in every build. Measured in the dash's behaviour: `09 04` is the dash's echo of the navigation latch REau
 * sends (`06 05`). `09 04 AA` comes at once after REau sends `06 05 AA` (the rider leaves the navigation, or the link starts again); `09 04 55` comes now and then
 * while `06 05` is `55` (27 times in the ride logs of 13/10 to 30/11/2026, with a route and without one, mostly in a pair 0.4 to 1 s apart; what makes the dash send it
 * is not known), and is answered `06 12 55` as it always was. Neither asks REau to stop the video, and the
 * video goes on. `09 06 55` is a pair 5 to 10 s after the stream began. None is the receipt of a decoded frame, so no counter of frames takes them. Any other value is told
 * as it is. One instance per connection ([reset] at the start of each); pure, so the JVM tests cover it.
 */
internal class PanelNoticeWatch {
    private var stops = 0
    private var others = 0
    private var lastKey = ""
    private var lastAtMs = NEVER

    /** A new connection: the count and the last notice begin again. */
    fun reset() {
        stops = 0
        others = 0
        lastAtMs = NEVER
    }

    /**
     * One `09 04` with [value] at [nowMs] (monotonic): the ride log's line, with [where] (how long into the stream, in which state) at the end. The second of a pair, less than
     * [REPEAT_MS] after another with the same value, says "(repeat)".
     */
    fun latchEcho(value: ByteArray, nowMs: Long, where: String): String {
        val text = hex(value)
        val repeat = repeated("0904:$text", nowMs)
        val again = if (repeat) " (repeat)" else ""
        val head = when {
            isFiftyFive(value) -> "dash echoed the navigation latch on (0904:55)$again, answered 0612:55"
            isAa(value) -> "dash echoed the navigation latch off (0904:AA)$again"
            else -> "dash sent 0904:$text (unknown value)$again"
        }
        return "$head [#${++stops}, $where]"
    }

    /** One `09 06` whose value is not `55` (the `55` has its own line in the session): the ride log's line. */
    fun unknownIdr(value: ByteArray, nowMs: Long, where: String): String {
        val text = hex(value)
        val repeat = repeated("0906:$text", nowMs)
        return "dash sent 0906:$text (unknown value)${if (repeat) " (repeat)" else ""} [#${++others}, $where]"
    }

    private fun repeated(key: String, nowMs: Long): Boolean {
        val repeat = key == lastKey && lastAtMs != NEVER && nowMs - lastAtMs in 0 until REPEAT_MS
        lastKey = key
        lastAtMs = nowMs
        return repeat
    }

    companion object {
        /** A second notice this soon after the first with the same value is the other half of the pair. */
        const val REPEAT_MS = 1_000L
        private const val NEVER = Long.MIN_VALUE
        private const val FIFTY_FIVE = 0x55
        private const val DOUBLE_A = 0xAA
        private const val BYTE = 0xFF
        private const val SHOWN_BYTES = 8

        /** The notice's first byte is `55`: the latch on (what the session answers, as it always did). */
        fun isFiftyFive(value: ByteArray): Boolean = value.firstOrNull()?.toInt() == FIFTY_FIVE

        /** The notice's first byte is `AA`: the latch off (told, not answered). */
        fun isAa(value: ByteArray): Boolean = (value.firstOrNull()?.toInt() ?: 0) and BYTE == DOUBLE_A

        /** The value in hexadecimal, at most [SHOWN_BYTES] bytes; "(empty)" for none. */
        fun hex(value: ByteArray): String =
            if (value.isEmpty()) "(empty)" else value.take(SHOWN_BYTES).joinToString("") { "%02X".format(it.toInt() and BYTE) }
    }
}
