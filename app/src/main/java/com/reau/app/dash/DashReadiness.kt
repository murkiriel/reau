package com.reau.app.dash

/**
 * On which Wi-Fi link the dash's own 10 s mark (09 06 55) has been seen. The mark is the dash's clock since the link came up, not the
 * session's: a session made again on the same link (after a greeting the dash ignored) never gets it again. A new link is another
 * object, and what was seen on the old one is forgotten. Not thread-safe: the session's coroutines take turns.
 */
internal class LinkNotice {
    private var link: Any? = null

    /** The mark was seen on [onLink]. */
    fun seenOn(onLink: Any) {
        link = onLink
    }

    /** Whether the mark was seen on [onLink] (and on no other link since). */
    fun knownOn(onLink: Any): Boolean = link == onLink
}

/**
 * When the dash is ready to take REau's greeting, told by the dash's own heartbeat counter. The dash answers the Wi-Fi and sends its
 * telemetry some 25 s before its own application accepts the negotiation: in the logs of 19 and 20/10/2026 four of ten entries ended in
 * `Auth timed out`, the dash having sent no key, and the counter of its first heartbeat (`0101` = "K1G" and a counter that goes up by one
 * a second) was 17, 19, 12 and 22 in the four; in eight of the nine good entries it was 28 to 39 (the ninth, 13, was the exception).
 * The 15 s to authenticate count from the moment the counter reaches [READY_COUNT] (or from the entry, whichever is later), with a ceiling of [CAP_MS].
 * A dash whose counter was not seen keeps the old rules. Pure, so the JVM tests cover it.
 *
 * **The pace of the greeting does not look at the counter (0.4.1, the owner's decision of 28/11/2026).** It goes again every [RESEND_MS] (2 s, the pace of 0.3.x)
 * whatever the dash's age: the 1 s burst of 0.4.0 for a dash just switched on (C4-2), the 3 s pace once it was ready and the extra greeting at the moment it
 * became ready are gone.
 *
 * **The counter wraps at 256.** It is sent in two bytes, but the high one stays 0 (a log of 20/10/2026: `…E9`, then `…07` thirty seconds later,
 * and `0xD5` → `0x11` in 60 s), so it measures the dash's age only up to 255 s, and a dash on for 256 s or more reads as one just switched on. That made a
 * dash long on get the fast burst of a young one. With the pace no longer chosen by the age, the wrap changes no greeting; what is left of it is the longer
 * wait before the entry is given up ([deadlineMs], up to [CAP_MS]), which costs only time on an entry that fails anyway, and the age line says it may be a wrap.
 */
internal object DashReadiness {
    /** The counter from which the dash was seen to accept the greeting. */
    const val READY_COUNT = 26

    /** How often the greeting goes again, for every dash, young, ready or of unknown age: 2 s, as in 0.3.x (the 1 s of 0.4.0 is gone, 28/11/2026). */
    const val RESEND_MS = 2_000L

    /** The time to authenticate, counted from the entry or from the dash being ready, the later. */
    const val AUTH_WINDOW_MS = 15_000L

    /** The most the wait for the dash can stretch the time to authenticate, from the entry. */
    const val CAP_MS = 30_000L

    /** The most greetings sent again in one entry: as many as fit in the longest wait ([CAP_MS]) at [RESEND_MS], less the first (14, as 0.3.x waited a young dash). */
    const val MAX_RESENDS = (CAP_MS / RESEND_MS).toInt() - 1

    private const val MS_PER_S = 1_000L
    private val PREFIX = byteArrayOf('K'.code.toByte(), '1'.code.toByte(), 'G'.code.toByte())

    /** The counter of a `0101` heartbeat value ("K1G", then the counter in two bytes), or null for anything else. */
    fun counterOf(value: ByteArray): Int? {
        if (value.size < PREFIX.size + 2) return null
        if (PREFIX.indices.any { value[it] != PREFIX[it] }) return null
        return ((value[PREFIX.size].toInt() and 0xFF) shl 8) or (value[PREFIX.size + 1].toInt() and 0xFF)
    }

    /** The dash's counter at [nowMs], from the [first] one seen at [firstAtMs] (it goes up by one a second). */
    fun counterAt(first: Int, firstAtMs: Long, nowMs: Long): Int = first + ((nowMs - firstAtMs).coerceAtLeast(0) / MS_PER_S).toInt()

    /** Whether the dash is ready at [nowMs]; one whose counter was not seen ([first] null) counts as ready (the old rules). */
    fun ready(first: Int?, firstAtMs: Long, nowMs: Long): Boolean = first == null || counterAt(first, firstAtMs, nowMs) >= READY_COUNT

    /** When the dash is ready (its heartbeat counter reaches [READY_COUNT]), from the [first] counter seen at [firstAtMs]; null when no counter was seen. */
    fun readyAtMs(first: Int?, firstAtMs: Long): Long? = first?.let { firstAtMs + (READY_COUNT - it).coerceAtLeast(0) * MS_PER_S }

    /** When the time to authenticate ends: [AUTH_WINDOW_MS] from the later of the entry ([burstStartMs]) and the dash being ready. */
    fun deadlineMs(burstStartMs: Long, first: Int?, firstAtMs: Long): Long {
        if (first == null) return burstStartMs + AUTH_WINDOW_MS
        val readyAt = firstAtMs + (READY_COUNT - first).coerceAtLeast(0) * MS_PER_S
        return minOf(maxOf(burstStartMs, readyAt) + AUTH_WINDOW_MS, burstStartMs + CAP_MS)
    }

    /**
     * The greetings of one entry: again every [everyMs] since the last one, up to [max] times, and never once the dash has offered its key. The dash's age
     * plays no part (0.4.1). The caller tells [due] the time since the last greeting, its own included. Not thread-safe: one coroutine drives it.
     */
    class Greeting(private val everyMs: Long = RESEND_MS, private val max: Int = MAX_RESENDS) {
        /** How many greetings went again in all. */
        var total = 0
            private set

        /** Whether a greeting goes now; [sinceLastBurstMs] since the last one. */
        fun due(sinceLastBurstMs: Long, keySeen: Boolean): Boolean =
            (!keySeen && total < max && sinceLastBurstMs >= everyMs).also { if (it) total++ }

        /** Whether a greeting asked by something else (the dash's 10 s mark) may go now: never closer than [everyMs] to the one before. */
        fun spaced(sinceLastBurstMs: Long): Boolean = sinceLastBurstMs >= everyMs

        /** The greeting asked by something else went: it counts as one of the [max]. */
        fun sentAsked() {
            total++
        }
    }

    /** The line of the dash's age at its first heartbeat, always in the ride log (it used to show only in the detailed log). */
    fun ageLine(counter: Int): String {
        val base = "dash heartbeat age $counter s at the first packet"
        return if (counter < READY_COUNT) "$base (the counter wraps at 256: it may also be a dash on for 256 s or more)" else base
    }

    /** The line of the key arriving: [afterMs] after the first greeting, after [resends] greetings sent again. */
    fun keyLine(afterMs: Long, resends: Int): String {
        val times = if (resends == 1) "resend" else "resends"
        return String.format(java.util.Locale.US, "key arrived %.1f s after the first greeting, after %d %s", afterMs / MS_PER_S.toDouble(), resends, times)
    }

    /** Whether the greeting goes again: no key yet, [RESEND_MS] or more since the last, and not too many; the same rule for every dash, whatever its age. */
    fun resendDue(sinceLastBurstMs: Long, keySeen: Boolean, resends: Int): Boolean =
        !keySeen && resends < MAX_RESENDS && sinceLastBurstMs >= RESEND_MS
}
