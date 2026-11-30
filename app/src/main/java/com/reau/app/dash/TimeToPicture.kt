package com.reau.app.dash

import java.util.Locale

/**
 * How long a connection took to put the picture on the dash, written on one line when the first keyframe of the stream has gone out (plan 32, C14).
 * Four marks of the monotonic clock, one stage between each pair: the request for the dash's network, the network up, the dash authenticated, the
 * stream started (the first keyframe goes out right after). Only a log line: nothing reads it, nothing is done differently for it.
 *
 * A connection is whatever lies between two lines: the first request of it is the one kept (a request that is let go and asked for again counts
 * from the first), the network and the authentication are the last of them (a network that came back, a session that began again). A mark that
 * was not made (the network was up when the session began, so no request) shows as `?` in its stages, with the reason, and the total counts from
 * the first mark there is. After the line every mark is cleared: the next connection starts over.
 *
 * The time the dash showed its analog screen with the video held for it ([analogHold], a debug build's tool) is NOT waiting: it is the rider's choice, and the
 * picture cannot come until the dash is digital again (30/11/2026: 108.5 s of analog made a "time to picture: 115.1 s" that was 6.6 s of the app's). The
 * measure PAUSES then: each stage and the total lose the time of the held analog screen that fell inside them, and the line says how much it left out
 * ("analog screen N s not counted"), so the number is the app's own and the pause is told apart, not lost.
 */
internal class TimeToPictureMarks {
    private var requestMs: Long? = null
    private var networkMs: Long? = null
    private var authMs: Long? = null
    private var streamingMs: Long? = null

    private val analog = HeldSpans()

    /** The dash's network was asked for at [nowMs]; only the first request of a connection counts. */
    @Synchronized
    fun requested(nowMs: Long) {
        if (requestMs == null) requestMs = nowMs
    }

    /** The dash's network is up (asked for, or found already up) at [nowMs]. */
    @Synchronized
    fun networkUp(nowMs: Long) {
        networkMs = nowMs
    }

    /** The dash accepted the session at [nowMs]; a stream that had begun and not shown a keyframe is forgotten. */
    @Synchronized
    fun authenticated(nowMs: Long) {
        authMs = nowMs
        streamingMs = null
    }

    /** The session went to STREAMING at [nowMs]: the next keyframe sent is the one the line waits for. */
    @Synchronized
    fun streaming(nowMs: Long) {
        streamingMs = nowMs
    }

    /**
     * The dash's analog screen holds the video ([on]) or lets it go again, at [nowMs]: the time held is left out of the stages it falls in (and of the total). A hold
     * that goes on over the line of a connection is kept for the next one, from the moment of the line.
     */
    @Synchronized
    fun analogHold(on: Boolean, nowMs: Long) = analog.hold(on, nowMs)

    /** A keyframe went out at [nowMs]: the line of the connection if it is the first one of a stream, else null (and nothing changes). */
    @Synchronized
    fun keyframeSent(nowMs: Long): String? {
        if (streamingMs == null) return null
        val line = lineAt(nowMs)
        val stillHeld = analog.isHeld
        forget()
        if (stillHeld) analog.hold(true, nowMs)
        return line
    }

    /** A new projection starts over, and so does an unfinished connection. */
    @Synchronized
    fun forget() {
        requestMs = null
        networkMs = null
        authMs = null
        streamingMs = null
        analog.clear()
    }

    private fun lineAt(keyframeMs: Long): String {
        val marks = listOf(requestMs, networkMs, authMs, keyframeMs)
        val start = marks.firstNotNullOfOrNull { it }
        val stages = listOf(
            "request→network" to stage(requestMs, networkMs),
            "network→auth" to stage(networkMs, authMs),
            "auth→first keyframe" to stage(authMs, keyframeMs),
        )
        val analogMs = if (start == null) 0L else analog.within(start, keyframeMs)
        val total = if (start == null) "?" else seconds(keyframeMs - start - analogMs)
        val from = when {
            requestMs != null || start == null -> ""
            networkMs != null -> " from the network"
            else -> " from the authentication"
        }
        val why = listOfNotNull(
            "no request in this connection, the network was already up".takeIf { requestMs == null },
            "no mark when the network came up".takeIf { networkMs == null && requestMs != null },
            "no mark of the authentication".takeIf { authMs == null },
        ).joinToString(", ").ifEmpty { "the marks came out of order" }
        val unknown = if (stages.any { it.second == UNKNOWN }) "; ?: $why" else ""
        val paused = if (analogMs > 0L) "; analog screen ${seconds(analogMs)} not counted" else ""
        return "time to picture: $total$from (" + stages.joinToString(", ") { "${it.first} ${it.second}" } + unknown + paused + ")"
    }

    private fun stage(from: Long?, to: Long?): String =
        if (from == null || to == null || to < from) UNKNOWN else seconds(to - from - analog.within(from, to))

    private fun seconds(ms: Long) = String.format(Locale.US, "%.1f s", ms / MS_PER_S.toDouble())

    private companion object {
        const val UNKNOWN = "?"
        const val MS_PER_S = 1_000L
    }
}

/** The stretches the dash's analog screen held the video: the ones that ended, and the start of the one going on (none when it is not held). */
internal class HeldSpans {
    private val ended = ArrayList<LongArray>()
    private var sinceMs: Long? = null

    val isHeld: Boolean get() = sinceMs != null

    /** Held ([on]) or let go at [nowMs]; a second "held" while one goes on changes nothing. */
    fun hold(on: Boolean, nowMs: Long) {
        if (on) {
            if (sinceMs == null) sinceMs = nowMs
        } else {
            sinceMs?.let { ended.add(longArrayOf(it, nowMs)) }
            sinceMs = null
        }
    }

    fun clear() {
        ended.clear()
        sinceMs = null
    }

    /** The time held inside [fromMs, toMs]; [toMs] also closes the one going on. */
    fun within(fromMs: Long, toMs: Long): Long {
        if (toMs <= fromMs) return 0L
        val open = sinceMs?.let { longArrayOf(it, toMs) }
        return (ended + listOfNotNull(open)).sumOf { (it[1].coerceAtMost(toMs) - it[0].coerceAtLeast(fromMs)).coerceAtLeast(0L) }
    }
}

/** The one set of marks of the process (one projection at a time; [ImageGap] is the same). */
internal object TimeToPicture {
    val marks = TimeToPictureMarks()
}
