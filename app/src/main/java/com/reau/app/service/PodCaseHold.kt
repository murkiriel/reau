package com.reau.app.service

/**
 * A simulated state of the pod's link held for a while, and then the real one told again: what a debug build's "Simulate failures" does for the pod
 * ([com.reau.app.devtools.PodFaultInjection]). [serve] tells the machine the fake state through [report] and sets one timer, replacing the one of an earlier case; when it
 * runs, [real] (the session's own state at that moment) is told, if the run is [alive]; [cancel] drops the timer (the end of the run). Nothing of the session is touched.
 * Not for several threads: the pod's handler calls all of it, and so does the timer.
 */
internal class PodCaseHold(
    private val report: (ProjectionEvent.PodChanged) -> Unit,
    private val real: () -> ProjectionEvent.PodChanged,
    /** Runs the action once, after the delay, and returns what calls it off. */
    private val schedule: (delayMs: Long, action: () -> Unit) -> (() -> Unit),
    private val alive: () -> Boolean,
    private val holdMs: Long,
) {
    private var callOff: (() -> Unit)? = null

    fun serve(fake: ProjectionEvent.PodChanged) {
        report(fake)
        callOff?.invoke()
        callOff = schedule(holdMs) {
            callOff = null
            if (alive()) report(real())
        }
    }

    fun cancel() {
        callOff?.invoke()
        callOff = null
    }
}
