package com.reau.app.service

/**
 * The plan B of the Tripper Pod's upright picture, as a decision with no Android in it: if Android Auto does not take the upright size asked (a session that opens and ends without ever sending
 * a picture, or that stays open and silent), the failures are counted, and after [limit] in a row in the same run the pod asks for the dash's landscape 800x480 from the next session on.
 * A session that sends a picture proves the size is taken and starts the count again. Called from one thread (the pod's handler).
 *
 * A session that ends because the pod was asked to stop ([stopAsked]: the rider stopped, the run ended), or that lived less than [MIN_SESSION_MS] (an ignition's change of USB, a cable that
 * is moved), says nothing of the size: it is no failure, so three short ones in a row never take the run to the landscape size.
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
        val noTest = stopAsked || short
        return if (settled || noTest) null else failed()
    }

    /** The decoder knows the size of a picture: the session has one. */
    fun picture() {
        pictured = true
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
    }
}
