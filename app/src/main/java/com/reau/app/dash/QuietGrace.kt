package com.reau.app.dash

import com.reau.app.util.MonotonicClock

/**
 * The wait that follows the loss of a dash that went quiet with its Wi-Fi joined, with the reaction to a quiet dash on (a test build's switch,
 * [com.reau.app.settings.REauSettings.quietReaction]): the app gets out of the dash's way, with no connection, no burst of authentication and no request or association to its Wi-Fi,
 * until [GRACE_MS] after the dash's last datagram, and only then tries it again.
 *
 * Why (measured in the dash's behaviour, rides of 04/12/2026): the dash has an internal watch that restarts the whole dash if the stall of its network stays that long, between about
 * 56 and 74 s; restarted, it comes back clean and takes the connection at the first try (16:22:04 last datagram, restart about 16:23:00, its Wi-Fi back and joined at 16:23:41). The morning
 * ride (08:56:59 last datagram) shows the other end: the dash's Wi-Fi came back after 49 s and refused every join for 4 min, until the ignition; the app had been joining and sending to it
 * all along (30 associations), which may be what kept it half alive and let the watch go without completing its window (an inference: it is what this wait puts to the test).
 *
 * What does NOT end the wait: the dash's Wi-Fi disappearing and coming back before [GRACE_MS]. The morning's came back after 49 s and was the one that refused; the afternoon's, a clean
 * restart, after 89 s. A Wi-Fi that is on the air again is no sign of a dash that has restarted, and the app has no age of the dash's heartbeat before it connects to tell it by.
 *
 * What ends it: the phone's USB power going out between [POWER_WINDOW_MS] before the last datagram and the end of the wait ([powerLost]): the ignition was switched off, the dash is
 * not hung but off, and nothing is waited for (a switch off and on is a restart as clean as any; the paced tries of the app find the dash when it is up, which takes about as long
 * as the wait anyway). The end of a ride is another path: the Wi-Fi goes away first and the quiet watchdog is not the one that ends the session, so no wait begins. The rider's own
 * Desligar ends it ([clear]), and so does turning the switch off ([reactionOn]).
 *
 * The clock is a parameter (the app's monotonic ms; the tests count their own). Process-wide ([shared]) because the dash session, the projection's retries and the Wi-Fi manager all ask
 * it. Only times are kept.
 */
internal class QuietGrace(private val clock: () -> Long) {
    /** What [begin] decided. */
    enum class Begin { WAIT, IGNITION, OVER }

    private var lastRxMs = 0L
    private var beganMs = 0L
    private var untilMs = 0L
    private var powerOutMs: Long? = null
    private var endSaid = true

    /** Whether the reaction is on now (the rider's switch, through the build): off, there is no wait whatever was begun. Set by the live sides. */
    @Volatile var reactionOn: () -> Boolean = { true }

    /**
     * The session was ended by the quiet watchdog, the dash having last spoken at [lastRxMs] (the clock's ms): the wait begins, unless the USB power went out around that last datagram
     * ([Begin.IGNITION]) or the wait would already be over ([Begin.OVER]).
     */
    @Synchronized
    fun begin(lastRxMs: Long): Begin {
        clearTimes()
        val now = clock()
        val until = lastRxMs + GRACE_MS
        val decided = when {
            powerWentOutSince(lastRxMs) -> Begin.IGNITION
            until <= now -> Begin.OVER
            else -> Begin.WAIT
        }
        if (decided == Begin.WAIT) {
            this.lastRxMs = lastRxMs
            beganMs = now
            untilMs = until
            endSaid = false
        }
        return decided
    }

    /** How long the app still has to stay out of the dash's way; 0 when there is no wait, it is over, the USB power went out, or the switch is off. */
    @Synchronized
    fun remainingMs(): Long {
        if (untilMs == 0L || !reactionOn() || powerWentOutSince(lastRxMs)) return 0L
        return (untilMs - clock()).coerceAtLeast(0L)
    }

    /** The phone's USB power went out now (the charger out): the bike's ignition, or the rider's hand. */
    @Synchronized
    fun powerLost() {
        powerOutMs = clock()
    }

    /** The projection ended or the rider turned it off: no wait is left. */
    @Synchronized
    fun clear() {
        clearTimes()
        endSaid = true
    }

    /** Once, after a wait began: how long it lasted ([beganMs] to now, at most [GRACE_MS]) when it is over, else null. The caller says it in the ride log. */
    @Synchronized
    fun takeEnded(): Long? {
        if (endSaid || untilMs == 0L || remainingMs() > 0L) return null
        endSaid = true
        val waited = (minOf(clock(), untilMs) - beganMs).coerceAtLeast(0L)
        untilMs = 0L
        return waited
    }

    private fun clearTimes() {
        untilMs = 0L
        lastRxMs = 0L
        beganMs = 0L
    }

    private fun powerWentOutSince(lastRxMs: Long): Boolean = powerOutMs?.let { it >= lastRxMs - POWER_WINDOW_MS } == true

    companion object {
        /**
         * From the dash's last datagram: 75 s, the end of the 56 to 74 s the dash's own watch takes to restart it (the restart of 04/12 afternoon came about 56 s after the last
         * datagram). A try before the end of that window is a try at a dash that may be about to restart, which is what the wait is to avoid.
         */
        const val GRACE_MS = 75_000L

        /** The USB power that went out this long before the dash's last datagram, or later, is the ignition (the dash and the charger lose their power at the same moment). */
        const val POWER_WINDOW_MS = 5_000L

        /** The one of the process: the session starts it, SystemEvents tells it of the USB, the projection's retries and the Wi-Fi manager ask it. */
        val shared = QuietGrace(MonotonicClock::nowMs)

        /** The ride log's line when the wait begins: [remainingMs] left of the [GRACE_MS] since the dash's last datagram. */
        fun beginLine(remainingMs: Long): String =
            "dash quiet: staying out of its way ${GRACE_MS / 1_000} s so it can restart itself " +
                "(no connection and no Wi-Fi request until ${GRACE_MS / 1_000} s after its last datagram, ${remainingMs / 1_000} s left)"

        /** The ride log's line when the wait does not begin because the USB power went out around the dash's last datagram. */
        const val IGNITION_LINE = "dash quiet: the phone's USB power went out around its last datagram (the ignition): no wait, it is off and not hung"

        /** The ride log's line for a try that was held back: [what] is held, [remainingMs] left. */
        fun heldLine(what: String, remainingMs: Long): String =
            "dash quiet: $what held back, ${(remainingMs + 999) / 1_000} s left of the wait for the dash to restart itself"

        /** The ride log's line when the wait is over after [waitedMs] since it began. */
        fun endLine(waitedMs: Long): String = "dash quiet: waited ${waitedMs / 1_000} s out of its way, the dash is tried again"
    }
}
