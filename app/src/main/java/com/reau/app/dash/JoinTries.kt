package com.reau.app.dash

import android.os.SystemClock

/**
 * The joins of the phone's Wi-Fi that began and never reached the handshake, for [StuckDashWatch]'s second evidence of a hung dash. Ride log of
 * 04/12/2026: the dash's Wi-Fi was on the air at -48 to -60 dBm for 3 min 50 s and the phone's supplicant went ASSOCIATING (and at most ASSOCIATED) and then
 * DISCONNECTED 30 times, never once reaching the four-way handshake; a dash that is only coming back (ride of 29/11/2026) fails a few joins and then
 * reaches the handshake. Fed by SystemEvents with the supplicant's state names, as the broadcast gives them (no network name is in it: a join of another
 * network is told too, which the count cannot tell from the dash's; the dash being in sight in the scan is what [StuckDashWatch] adds to it).
 *
 * A join begins at ASSOCIATING (the same state twice in a row is one); FOUR_WAY_HANDSHAKE, GROUP_HANDSHAKE or COMPLETED, any join that got that far,
 * starts the count over. The clock is a parameter: elapsed realtime in the app, a counter in the tests. Only times are kept, no name and no address.
 */
internal class JoinTries(private val clock: () -> Long) {
    private val starts = ArrayDeque<Long>()
    private var last: String? = null

    /** How many joins have begun since the process started, whatever cleared the list: the difference between two readings is what began between them ([QuietGrace]). */
    private var began = 0L

    /** When the last join began, on [clock]; kept when the list is cleared (for [DashWindowLines.joined]). */
    private var lastBeganAt = 0L

    /** The supplicant went to [state] (its name; null when the broadcast does not say). */
    @Synchronized
    fun state(state: String?) {
        if (state == ASSOCIATING && last != ASSOCIATING) {
            starts.addLast(clock())
            began++
            lastBeganAt = clock()
            if (starts.size > KEPT) starts.removeFirst()
        } else if (state in HANDSHAKE) {
            starts.clear()
        }
        last = state
    }

    /** How long after [sinceMs] the last join began; null when none began since. */
    @Synchronized
    fun beganAfter(sinceMs: Long): Long? = lastBeganAt.takeIf { began > 0L && it >= sinceMs }?.let { it - sinceMs }

    /** The joins that have begun since the process started ([began]). */
    @Synchronized
    fun totalStarted(): Long = began

    /** The dash was away (a switched-off one that comes back): the joins counted so far were a dash that is no longer there, and the count starts over. */
    @Synchronized
    fun clear() {
        starts.clear()
    }

    /** How many joins began in the last [withinMs] ms and, with none of them (or of any join since) reaching the handshake, have not worked. */
    @Synchronized
    fun unfinished(withinMs: Long): Int {
        val now = clock()
        return starts.count { now - it <= withinMs }
    }

    companion object {
        private const val ASSOCIATING = "ASSOCIATING"

        /** The states of a join that got past the association: the dash answered the key exchange. */
        private val HANDSHAKE = setOf("FOUR_WAY_HANDSHAKE", "GROUP_HANDSHAKE", "COMPLETED")

        /** More than any window of the watch needs: the oldest are let go. */
        private const val KEPT = 64

        /** The one in the app, fed by SystemEvents and read by the Wi-Fi manager's judgement of a failed try. */
        val shared = JoinTries { SystemClock.elapsedRealtime() }
    }
}

/**
 * The joins that began under one request, as the rider's tap on Connect makes one begin. The broadcast names no network, and when the dash goes the phone returns to another
 * saved Wi-Fi in range, as the one that gives it the internet: seen on that network, or joining it, by its name, what has begun by then is not counted.
 */
internal class RequestJoins(private val started: () -> Long) {
    private var before = started()
    private var ofTheDash = false

    /** How many have begun. [whose] is asked only when one did: whether the network the phone is on, or is joining, is the dash's; null when nothing says. */
    @Synchronized
    fun begun(whose: () -> Boolean?): Long {
        val now = started() // before the look: one that begins in between is for the next
        if (now != before && !ofTheDash) {
            val dash = whose()
            if (dash == false) before = now
            ofTheDash = dash == true
        }
        return now - before
    }

    /** The request is over: what is counted by now stays so, whatever network the phone goes to next. */
    @Synchronized
    fun over() {
        ofTheDash = ofTheDash || started() != before
    }
}
