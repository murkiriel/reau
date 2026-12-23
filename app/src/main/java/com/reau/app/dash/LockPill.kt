package com.reau.app.dash

import com.reau.app.util.MonotonicClock

/**
 * The dash's notice that the rider locked the phone with its own lock instead of REau's: when it shows. Who is eligible is [com.reau.app.service.LockPillRule]'s;
 * the drawing is the call card's ([CallCards.lockNotice]); the place in the queue (a call card, the low battery's pill and the volume card all go first) and the timer are
 * [BatteryPill]'s, which asks [offer] what goes under all of them.
 *
 * After [AFTER_MS] eligible without a break the notice shows for [SHOW_MS], and again [PERIOD_MS] after the start of the last one while it stays eligible. The minute runs by
 * the clock from the moment it shows: covered, it comes back only for what is left of it. One that is due while something is in front waits, and its minute starts when it
 * shows. Not eligible: it goes at once, its minute is lost and the [AFTER_MS] start again, but the [PERIOD_MS] since the last start still hold. [reset] ends a projection.
 *
 * It never comes onto the glass on an eligibility read a while ago: each time it is about to (the first of a minute, or back after being covered) it calls [ask], which must not
 * block, and shows only at the [offer] that follows [confirmed] ([LockPillGate] does both).
 *
 * No Android in it and no thread of its own: the clock is a parameter.
 */
class LockPill(
    private val nowMs: () -> Long = MonotonicClock::nowMs,
    private val log: (String) -> Unit = {},
    private val ask: () -> Unit = {},
) {
    /** What goes on the glass now if the lock's notice is the one to draw, and in how long that changes by itself (0: it does not). */
    data class Offer(val notice: CallNotice?, val wakeInMs: Long)

    private var notice: CallNotice? = null
    private var sinceMs = 0L
    private var startedMs: Long? = null
    private var minuteUntilMs: Long? = null
    private var onGlass = false
    private var fresh = false
    private var count = 0

    /** The words while the rider is eligible, or null with why not ([reason], for the log). True when the eligibility changed, so the glass has to be looked at again. */
    @Synchronized
    fun set(words: CallNotice?, reason: String): Boolean {
        val changed = (words == null) != (notice == null)
        if (changed) {
            if (words == null) {
                minuteUntilMs = null
                leave(reason)
            } else {
                sinceMs = nowMs()
            }
        }
        notice = words
        return changed
    }

    /** The eligibility was read again just now and holds: the next [offer] may bring the notice onto the glass. */
    @Synchronized
    fun confirmed() {
        fresh = true
    }

    /** What goes on the glass when nothing else wants it ([clear]) or while something is in front (not [clear]). */
    @Synchronized
    fun offer(clear: Boolean): Offer {
        val read = fresh
        fresh = false
        val words = notice ?: return NOTHING
        val now = nowMs()
        val until = minuteUntilMs?.takeIf { now < it }
        if (until == null && minuteUntilMs != null) {
            minuteUntilMs = null
            leave(TIME)
        }
        return if (until != null) running(words, until - now, clear, read) else next(words, now, clear, read)
    }

    /** Inside the minute, with [leftMs] of it to go. */
    private fun running(words: CallNotice, leftMs: Long, clear: Boolean, read: Boolean): Offer {
        val shows = clear && (onGlass || read)
        when {
            !clear -> leave(COVERED)
            shows -> enter()
            else -> ask()
        }
        return Offer(words.takeIf { shows }, leftMs)
    }

    /** Between minutes: waiting for the next one's time, pending behind something, or beginning it. */
    private fun next(words: CallNotice, now: Long, clear: Boolean, read: Boolean): Offer {
        val dueMs = maxOf(sinceMs + AFTER_MS, startedMs?.let { it + PERIOD_MS } ?: 0L)
        return when {
            now < dueMs -> Offer(null, dueMs - now)
            !clear -> NOTHING
            !read -> {
                ask()
                NOTHING
            }
            else -> {
                startedMs = now
                minuteUntilMs = now + SHOW_MS
                count++
                enter()
                Offer(words, SHOW_MS)
            }
        }
    }

    /** The projection is over: everything is forgotten, the period too. True when the glass has to be looked at again. */
    @Synchronized
    fun reset(reason: String): Boolean {
        val changed = set(null, reason)
        startedMs = null
        count = 0
        return changed
    }

    private fun enter() {
        if (onGlass) return
        onGlass = true
        log("shown n=$count")
    }

    private fun leave(reason: String) {
        if (!onGlass) return
        onGlass = false
        log("gone reason=$reason")
    }

    companion object {
        /** How long the rider has to be eligible without a break before the first notice. */
        const val AFTER_MS = 10_000L

        /** How long a notice stays, counted by the clock from the moment it shows. */
        const val SHOW_MS = 60_000L

        /** From the start of one notice to the start of the next. */
        const val PERIOD_MS = 600_000L

        private const val COVERED = "covered"
        private const val TIME = "time"
        private val NOTHING = Offer(null, 0L)
    }
}
