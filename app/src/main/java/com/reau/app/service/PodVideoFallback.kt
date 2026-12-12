package com.reau.app.service

/**
 * The plan B of the Tripper Pod's upright picture, as a decision with no Android in it: if Android Auto does not take the upright size asked (a session that opens and ends without ever sending
 * a picture, or that stays open and silent), the failures are counted, and after [limit] in a row in the same run the pod asks for the dash's landscape 800x480 from the next session on.
 * A session that sends a picture proves the size is taken and starts the count again. Called from one thread (the pod's handler).
 */
internal class PodVideoFallback(private val limit: Int = LIMIT, upright: Boolean = true) {
    /** One failure of the upright size: [count] in a row, and whether it is the last one that is borne ([fallBack]). */
    data class Failure(val count: Int, val fallBack: Boolean)

    private var asking = upright
    private var failures = 0
    private var open = false
    private var pictured = false
    private var counted = false

    /** Whether the landscape size is the one asked for now (the plan B is in force, or the upright size was never asked). */
    val landscape: Boolean get() = !asking

    /** A session came up ([active] true) or ended (false). The failure of one that ended with no picture, or null. */
    fun link(active: Boolean): Failure? {
        if (active == open) return null
        open = active
        if (active) {
            pictured = false
            counted = false
            return null
        }
        return if (pictured || counted) null else failed()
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
    }
}
