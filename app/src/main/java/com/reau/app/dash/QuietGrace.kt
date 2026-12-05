package com.reau.app.dash

import com.reau.app.util.MonotonicClock

/**
 * The wait that follows the loss of a dash that went quiet with its Wi-Fi joined, with the reaction to a quiet dash on (a test build's switch,
 * [com.reau.app.settings.REauSettings.quietReaction]): the app gets out of the dash's way, with no connection, no burst of authentication, no request of its own for the dash's
 * Wi-Fi (the request it held is let go, and the phone's auto-join suggestion for the dash is taken away meanwhile), until [GRACE_MS] after the dash's last datagram, and only then
 * tries it again. Android may still join by itself while it lasts (a saved network of the phone's); the ride log says how many associations began meanwhile.
 *
 * Why: the dash can restart itself when its network gets stuck (seen once in the field, 04/12/2026 afternoon: the last datagram at 16:22:04, the restart about 56 s later, its Wi-Fi
 * back and joined at the first request at 16:23:41). The morning of the same day shows the other end: the dash's Wi-Fi came back 49 s after the last datagram and refused every join
 * for 4 min, until the ignition, while the app joined and sent to it all along (30 associations); that may have kept it half alive (an inference: this wait puts it to the test).
 *
 * What does NOT end the wait: the dash's Wi-Fi disappearing and coming back before [GRACE_MS]. The morning's came back after 49 s and was the one that refused; the afternoon's, a clean
 * restart, after 89 s. A Wi-Fi that is on the air again is no sign of a dash that has restarted, and the app has no age of the dash's heartbeat before it connects to tell it by.
 *
 * What ends it: the phone's USB power going out for good ([powerLost], [powerBack]) between [POWER_WINDOW_MS] before the last datagram and the end of the wait: the ignition was switched
 * off, the dash is not hung but off, and nothing is waited for. "For good" is power that does not come back within [POWER_DEBOUNCE_MS]: the USB of the bike jumps (charger in, out,
 * in within a second: 16:22:39 of that afternoon, with the ignition untouched, and 09:02:55 of the morning), and that jump is no ignition. The end of a ride is another path: the Wi-Fi
 * goes away first and the quiet watchdog is not the one that ends the session, so no wait begins. The rider's own Desligar ends it ([clear]), and so does turning the switch off
 * ([reactionOn]). The ones who hold something for the wait look again every few seconds ([remainingMs]), so an early end is noticed within seconds.
 *
 * The clock is a parameter (the app's monotonic ms; the tests count their own). Process-wide ([shared]) because the dash session, the projection's retries and the Wi-Fi manager all ask
 * it. Only times are kept.
 */
internal class QuietGrace(private val clock: () -> Long, private val joinsStarted: () -> Long = { 0L }) {
    /** What [begin] decided. */
    enum class Begin { WAIT, IGNITION, OVER }

    /**
     * How a wait ended: how long it lasted and how many associations of the phone's Wi-Fi began meanwhile; [byStop] when it was cut short by the end of the projection
     * ([clear]: the rider's Desligar) and not by its own end (the 80 s, the ignition, the switch).
     */
    data class Ended(val waitedMs: Long, val joins: Long, val byStop: Boolean = false)

    private var lastRxMs = 0L
    private var beganMs = 0L
    private var untilMs = 0L
    private var joinsAtBegin = 0L
    private var powerOutMs: Long? = null
    private var powerBackMs: Long? = null
    private var endSaid = true

    /** What [clear] cut short, until [takeEnded] says it: the projection's end must still tell how the wait went. */
    private var stoppedWait: Ended? = null

    /** Whether the reaction is on now (the rider's switch, through the build): off, there is no wait whatever was begun. Set by the live sides; a release never turns it on. */
    @Volatile var reactionOn: () -> Boolean = { false }

    /** Told, outside the lock, when a wait begins, with what is left of it: whoever steps aside for the dash (the request, the suggestion) does it. Set by the live sides. */
    @Volatile var onBegan: ((remainingMs: Long) -> Unit)? = null

    /**
     * The session was ended by the quiet watchdog, the dash having last spoken at [lastRxMs] (the clock's ms): the wait begins, unless the USB power went out for good around that
     * last datagram ([Begin.IGNITION]) or the wait would already be over ([Begin.OVER]).
     */
    @Synchronized
    fun begin(lastRxMs: Long): Begin {
        clearTimes()
        stoppedWait = null
        val now = clock()
        val until = lastRxMs + GRACE_MS
        val decided = when {
            powerCutSince(lastRxMs, now) -> Begin.IGNITION
            until <= now -> Begin.OVER
            else -> Begin.WAIT
        }
        if (decided == Begin.WAIT) {
            this.lastRxMs = lastRxMs
            beganMs = now
            untilMs = until
            joinsAtBegin = joinsStarted()
            endSaid = false
        }
        return decided
    }

    /** How long the app still has to stay out of the dash's way; 0 when there is no wait, it is over, the USB power went out, or the switch is off. */
    @Synchronized
    fun remainingMs(): Long {
        if (untilMs == 0L || !reactionOn()) return 0L
        val now = clock()
        if (powerCutSince(lastRxMs, now)) return 0L
        return (untilMs - now).coerceAtLeast(0L)
    }

    /** The phone's USB power went out now (the charger out): the bike's ignition, or a jump of its USB, or the rider's hand. It counts only if it does not come back ([powerBack]). */
    @Synchronized
    fun powerLost() {
        powerOutMs = clock()
    }

    /** The phone's USB power is there again (the charger in). */
    @Synchronized
    fun powerBack() {
        powerBackMs = clock()
    }

    /** The projection ended or the rider turned it off: no wait is left. A wait that was on is kept as ended by the stop, for [takeEnded] to say once. */
    @Synchronized
    fun clear() {
        // Only a wait that is on is recorded: a second clear (the service's and the live sides' both come) must not wipe what the first one kept.
        if (!endSaid && untilMs != 0L) stoppedWait = endedNow(byStop = remainingMs() > 0L)
        clearTimes()
        endSaid = true
    }

    /** Once, after a wait began: how long it lasted ([beganMs] to now, at most [GRACE_MS]) and how many joins began meanwhile, when it is over, else null; also, once, a wait that [clear] cut short ([Ended.byStop]). The caller says it in the ride log. */
    @Synchronized
    fun takeEnded(): Ended? {
        if (endSaid) return stoppedWait.also { stoppedWait = null }
        if (untilMs == 0L || remainingMs() > 0L) return null
        endSaid = true
        return endedNow(byStop = false).also { untilMs = 0L }
    }

    private fun endedNow(byStop: Boolean): Ended =
        Ended((minOf(clock(), untilMs) - beganMs).coerceAtLeast(0L), (joinsStarted() - joinsAtBegin).coerceAtLeast(0L), byStop)

    private fun clearTimes() {
        untilMs = 0L
        lastRxMs = 0L
        beganMs = 0L
    }

    /**
     * The USB power went out for good, around the dash's last datagram: the last time it went out was not before the window and it did not come back within [POWER_DEBOUNCE_MS]
     * (and those seconds have passed, so that a jump that is still under way is not taken for the ignition).
     */
    private fun powerCutSince(lastRxMs: Long, now: Long): Boolean {
        val out = powerOutMs ?: return false
        if (out < lastRxMs - POWER_WINDOW_MS || now - out < POWER_DEBOUNCE_MS) return false
        val back = powerBackMs
        return back == null || back < out || back - out > POWER_DEBOUNCE_MS
    }

    companion object {
        /**
         * From the dash's last datagram: 80 s. The one restart seen in the field came about 56 s after the last datagram and the measure was a single one, with a second of slack;
         * 80 s leaves room for a restart a little later. A try before the end is a try at a dash that may be about to restart, which is what the wait is to avoid.
         */
        const val GRACE_MS = 80_000L

        /** The USB power that went out this long before the dash's last datagram, or later, is the ignition (the dash and the charger lose their power at the same moment). */
        const val POWER_WINDOW_MS = 5_000L

        /** The USB power out counts as the ignition only if it does not come back within this long: the bike's USB jumps (in, out, in in under a second) and that is no ignition. */
        const val POWER_DEBOUNCE_MS = 3_000L

        /** Who holds something for the wait looks again at least this often, so that a wait that ends early (the ignition, the rider's end, the switch) is noticed within it. */
        const val POLL_MS = 5_000L

        /** The one of the process: the session starts it, SystemEvents tells it of the USB, the projection's retries and the Wi-Fi manager ask it. */
        val shared = QuietGrace(MonotonicClock::nowMs, { JoinTries.shared.totalStarted() })

        /** The ride log's line when the wait begins: [remainingMs] left of the [GRACE_MS] since the dash's last datagram. */
        fun beginLine(remainingMs: Long): String =
            "dash quiet: staying out of its way ${GRACE_MS / 1_000} s so it can restart itself " +
                "(no connection and no request of the app for its Wi-Fi until ${GRACE_MS / 1_000} s after its last datagram, ${remainingMs / 1_000} s left)"

        /** The ride log's line when the wait does not begin because the USB power went out for good around the dash's last datagram. */
        const val IGNITION_LINE = "dash quiet: the phone's USB power went out around its last datagram (the ignition): no wait, it is off and not hung"

        /** The ride log's line for a try that was held back: [what] is held, [remainingMs] left. */
        fun heldLine(what: String, remainingMs: Long): String =
            "dash quiet: $what held back, ${(remainingMs + 999) / 1_000} s left of the wait for the dash to restart itself"

        /** The ride log's line when the wait is over after [waitedMs] since it began. */
        fun endLine(waitedMs: Long): String = "dash quiet: waited ${waitedMs / 1_000} s out of its way, the dash is tried again"

        /** The ride log's line when the rider's stop (Desligar) cut the wait short after [waitedMs]: the dash is not tried again by it. */
        fun stoppedLine(waitedMs: Long): String = "dash quiet: waited ${waitedMs / 1_000} s out of its way, ended by the rider's stop"

        /** The ride log's line for the associations of the phone's Wi-Fi that began while the wait lasted: Android may join by itself, and this says how often it tried. */
        fun joinsLine(joins: Long): String = "dash quiet: $joins ${if (joins == 1L) "association" else "associations"} started while waiting"
    }
}
