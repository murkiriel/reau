package com.reau.app.aa

/**
 * Whether the Android Auto session now being made is still negotiating, and what to do with a request for a new session that comes meanwhile.
 *
 * A setting that needs a new session (the density, the resolution, the margins) ends the one there is with a bye, and the next is dialled at once ([SessionSettle.IN_USE_MS]:
 * the rider's choice of 28/10/2026, which stands). Seen on 29/11/2026: three density changes in 2.6 s opened three sessions, and the second got its bye 40 ms after its TLS,
 * in the middle of the service discovery; Android Auto then answered nothing for 5 min 40 s. So a session that is negotiating gets no bye: the request waits for the negotiation
 * to end (the first picture of Android Auto, [settled]), up to [ceilingMs] after the negotiation began, and then the session is ended once, with the values of the latest
 * request (what [end] reads is the receiver's latest configuration, so many requests are one). A request with no negotiation going on, or one that is past its ceiling, goes at once.
 *
 * [now] is a clock in ms, [later] runs an action after a delay and hands back how to cancel it (an executor in the receiver, a clock in tests), [say] writes the log line and
 * [end] ends the session in use for the new one (it may block: it runs outside the lock).
 */
internal class SessionNegotiation(
    private val ceilingMs: Long = CEILING_MS,
    private val now: () -> Long,
    private val later: (Long, () -> Unit) -> () -> Unit,
    private val say: (String) -> Unit,
    private val end: () -> Unit,
) {
    private var negotiating = false
    private var begunAt = 0L

    // A request is waiting: since when, and how to take back the ceiling's timer.
    private var waiting = false
    private var waitingSince = 0L
    private var cancelTimer: (() -> Unit)? = null

    /** A session begins negotiating (its socket was accepted); what a session before it left waiting is forgotten. */
    @Synchronized
    fun begin() {
        dropWaiting()
        negotiating = true
        begunAt = now()
    }

    /** A new session is wanted for the latest configuration: ended at once, or after the negotiation (or its ceiling). Many requests while waiting are one. */
    fun request() {
        synchronized(this) {
            if (negotiating && now() - begunAt < ceilingMs) {
                if (!waiting) {
                    waiting = true
                    waitingSince = now()
                    cancelTimer = later(ceilingMs - (now() - begunAt)) { ceilingReached() }
                }
                return
            }
        }
        end()
    }

    /** The negotiation is over ([why] says how: the first picture came); a request that waited goes now. */
    fun settled(why: String) {
        val waited = synchronized(this) {
            if (!negotiating) return
            negotiating = false
            takeWaited()
        } ?: return
        say("session change waits for the handshake ($waited ms, over with $why)")
        end()
    }

    /** The session is over by itself or by [end]: nothing is negotiating, and a request still waiting is dropped, the next session reading the latest configuration anyway. */
    fun over() {
        val dropped = synchronized(this) {
            negotiating = false
            takeWaited()
        } ?: return
        say("session change waits for the handshake ($dropped ms): the session ended first, the next one has the latest values")
    }

    private fun ceilingReached() {
        val waited = synchronized(this) {
            if (!waiting) return
            negotiating = false
            // The timer that is running is not cancelled: that would interrupt the end below.
            cancelTimer = null
            takeWaited()
        } ?: return
        say("session change waits for the handshake ($waited ms, the ceiling of $ceilingMs ms is reached): it goes on")
        end()
    }

    /** The ms a waiting request waited, with the wait over; null when none waited. */
    private fun takeWaited(): Long? {
        if (!waiting) return null
        val waited = now() - waitingSince
        dropWaiting()
        return waited
    }

    private fun dropWaiting() {
        waiting = false
        cancelTimer?.invoke()
        cancelTimer = null
    }

    companion object {
        /** The longest a request for a new session waits for the negotiation of the session in use, counted from where it began. */
        const val CEILING_MS = 5_000L
    }
}
