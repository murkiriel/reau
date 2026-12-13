package com.reau.app.service

/**
 * The plan B of the Tripper Pod's upright picture, as a decision with no Android in it: if Android Auto does not take the upright size asked (a session that opens and ends without ever sending
 * a picture, or that stays open and silent), the failures are counted, and after [limit] in a row in the same run the pod asks for the dash's landscape 800x480 from the next session on.
 * A session that sends a picture proves the size is taken and starts the count again. Called from one thread (the pod's handler).
 *
 * A session that ends because the pod was asked to stop ([stopAsked]: the rider stopped, the run ended) says nothing of the size. Nor does ONE that lived less than [MIN_SESSION_MS] with no picture
 * (an ignition's change of USB, a cable that is moved): isolated drops are left out. But [limit] of those, never stopped by the pod and with no picture between them, ending within
 * [QUICK_WINDOW_MS] of the first, are Android Auto refusing the size over and over (a refusal ends a session in a second or two, again and again): that is the plan B, with no 10 s of silence to wait.
 * A picture proves the size is taken for the whole run: no later quick end counts as one.
 */
internal class PodVideoFallback(private val limit: Int = LIMIT, upright: Boolean = true) {
    /** One failure of the upright size: [count] in a row, and whether it is the last one that is borne ([fallBack]). */
    data class Failure(val count: Int, val fallBack: Boolean)

    private var asking = upright
    private var failures = 0
    private var open = false
    private var pictured = false
    private var counted = false
    private var openedAtMs = 0L
    private var stopAsked = false

    /** A picture came in this run: the size is proven, and a quick end of a session can no longer be a refusal of it. */
    private var provenInRun = false

    /** When the sessions that ended quickly with no picture and no stop asked ended, the last [QUICK_WINDOW_MS] of them. */
    private val quick = ArrayDeque<Long>()

    /** Whether the landscape size is the one asked for now (the plan B is in force, or the upright size was never asked). */
    val landscape: Boolean get() = !asking

    /** The pod was asked to stop Android Auto: the session that ends from now on (until the next one comes up) ends by that and is no failure of the size. */
    fun stopAsked() {
        stopAsked = true
    }

    /** A session came up ([active] true) or ended (false), at [nowMs]. The failure of one that ended with no picture, or null. */
    fun link(active: Boolean, nowMs: Long): Failure? {
        if (active == open) return null
        open = active
        if (active) {
            pictured = false
            counted = false
            stopAsked = false
            openedAtMs = nowMs
            return null
        }
        val short = nowMs - openedAtMs < MIN_SESSION_MS
        val settled = pictured || counted
        return when {
            settled || stopAsked -> null
            short -> quickRefusal(nowMs)
            else -> failed()
        }
    }

    /** A session that ended in [MIN_SESSION_MS] with no picture, nobody asking: [limit] of them within [QUICK_WINDOW_MS] are a refusal of the size, the last one the failure that falls back. */
    private fun quickRefusal(nowMs: Long): Failure? {
        if (!asking || provenInRun) return null
        quick.addLast(nowMs)
        while (quick.isNotEmpty() && nowMs - quick.first() > QUICK_WINDOW_MS) quick.removeFirst()
        if (quick.size < limit) return null
        asking = false
        return Failure(quick.size, true)
    }

    /** The decoder knows the size of a picture: the session has one. */
    fun picture() {
        pictured = true
        provenInRun = true
        failures = 0
    }

    /** The session open has had no picture for too long: one failure, counted once for the session. */
    fun silent(): Failure? {
        if (!open || pictured || counted) return null
        counted = true
        return failed()
    }

    private fun failed(): Failure? {
        if (!asking) return null
        failures++
        val last = failures >= limit
        if (last) asking = false
        return Failure(failures, last)
    }

    companion object {
        /** Three sessions in a row without a picture. */
        const val LIMIT = 3

        /** A session shorter than this (5 s) is no test of the size. */
        const val MIN_SESSION_MS = 5_000L

        /** Short sessions with no picture that count together as a refusal: [LIMIT] of them within a minute. */
        const val QUICK_WINDOW_MS = 60_000L
    }
}
