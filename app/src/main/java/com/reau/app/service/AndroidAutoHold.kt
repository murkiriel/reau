package com.reau.app.service

import com.reau.app.dash.DashJoin

/**
 * The first time REau asks for a dash's Wi-Fi, Android stops to ask the rider in a window of its own ("connect to device"). Android Auto, started at the same
 * moment, opens its screens over that window: the rider does not see it and the projection sits on "connecting" until Android gives up and asks again. So with such
 * a window ahead ([ProjectionEvent.FirstApprovalAhead]) Android Auto's start is held back until the dash's Wi-Fi is joined, refused or out of the question, and for
 * [LIMIT_MS] at most; then everything goes on as usual. A window that only comes later (the dash not in the scan, the phone's Wi-Fi off, no name and no list:
 * [Projection.aaWindowLater]) is waited for too, within the same limit, counted from the switch-on; once it comes, the limit counts anew from there. Covered after
 * the rider's tap, the window never learns of the join and stays behind, and the next one asked for (another motorcycle) is that same window, with no Connect to
 * tap (seen on 02/01/2027). A dash already approved never gets here.
 */
internal object AndroidAutoHold {
    /**
     * The most Android Auto waits, a little past the request's own wait ([DashJoin.FIRST_APPROVAL_TIMEOUT_MS]): the window may be up for as long as the request is, and
     * an Android Auto started before that would cover it again. The answer, or the request running out, ends the wait; this is only the net under them.
     */
    const val LIMIT_MS = DashJoin.FIRST_APPROVAL_TIMEOUT_MS + 5_000L

    /** The ride log's line when the wait ends, or the projection does. */
    const val RELEASED_LINE = "projection: Android Auto is not held for Android's window any more"

    fun heldLine(delayMs: Long): String =
        "projection: the dash's Wi-Fi may have to be approved in Android's window: Android Auto waits, at most ${delayMs / 1_000}s from now"

    /** Only the dash mode holds: the card mode has no Android Auto and the pod mode no dash. */
    fun ahead(state: Projection): Projection =
        if (state.phase == Phase.PREPARING && !state.card && !state.podMode) state.copy(aaHeld = true) else state

    /** [step], with Android Auto started first if it was being held and [event] ends the wait. */
    fun after(step: Step, event: ProjectionEvent): Step {
        if (!step.state.aaHeld || step.state.phase != Phase.RUNNING || !ends(step.state, event)) return step
        val released = step.state.copy(aaHeld = false, aaWindowLater = false)
        return Step(released, listOf(ProjectionEffect.CancelAndroidAutoHold, ProjectionEffect.StartAndroidAuto) + step.effects)
    }

    /** Whether [event] says that no window of Android's is up or still to come. */
    private fun ends(state: Projection, event: ProjectionEvent): Boolean = when (event) {
        // The Wi-Fi is joined, or nothing is going to be asked any more.
        is ProjectionEvent.DashFirstJoin -> !event.on && !event.later
        // Refused, the window closed, no full name, the port taken, or joined: anything but the connection still going on, and the drop of a try that asked
        // Android for nothing.
        is ProjectionEvent.DashChanged -> event.link != DashLink.CONNECTING && !(event.link == DashLink.DROPPED && state.aaWindowLater)
        is ProjectionEvent.NetworkServer -> event.on
        ProjectionEvent.DashHeld, ProjectionEvent.BikeNetworkAvailable, ProjectionEvent.AndroidAutoHoldOver -> true
        else -> false
    }
}

/** One wait at a time for [over], with [schedule] as the ports give it: a wait called off that runs all the same finds it is not the current one. */
internal class CalledOffWait(private val schedule: (Long, () -> Unit) -> () -> Unit, private val over: () -> Unit) {
    private var calledOff: (() -> Unit)? = null
    @Volatile private var number = 0

    fun start(delayMs: Long) {
        drop()
        val mine = number
        calledOff = schedule(delayMs) { if (mine == number) over() }
    }

    fun drop() {
        number++
        calledOff?.invoke()
        calledOff = null
    }
}
