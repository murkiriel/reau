package com.reau.app.service

/**
 * When the silence of Android Auto's open session ([com.reau.app.aa.VideoSilence]: 10 s with no picture) is something the rider is told of in the Tripper Pod mode, as a decision with no Android in it.
 * In the dash's mode the dash is black and the rider is told at the 10 s. In the pod mode REau may still be solving it by itself (the plan B, [PodVideoFallback], asks for the landscape size after
 * sessions that failed), and the pod may be navigating well with no picture, so the card waits for one of two things: the plan B already in force at the moment of the silence ([landscape]: the pod
 * asks for the dash's own size, there is nothing left to try), or the silence still going [GRACE_MS] later. A silence that ends before that (the picture, the end of the session: [silent] false, or
 * [cancel]) tells nothing. Called from one thread (the pod's handler); [report] is told true once per silence.
 */
internal class PodSilenceGrace(
    private val landscape: () -> Boolean,
    /** Runs the action once, after the delay, and returns what calls it off. */
    private val schedule: (delayMs: Long, action: () -> Unit) -> (() -> Unit),
    private val report: (Boolean) -> Unit,
    private val graceMs: Long = GRACE_MS,
) {
    private var callOff: (() -> Unit)? = null

    /** The session's silence began ([on] true) or ended. */
    fun silent(on: Boolean) {
        cancel()
        if (!on) return
        if (landscape()) {
            report(true)
        } else {
            callOff = schedule(graceMs) {
                callOff = null
                report(true)
            }
        }
    }

    /** The run ends or the session is asked to stop: no timer outlives it. */
    fun cancel() {
        callOff?.invoke()
        callOff = null
    }

    companion object {
        /**
         * Half a minute more after the 10 s of silence: a session that is open and silent does not end by itself, so the plan B (which counts sessions) would never come, and the
         * rider is the only one who can solve it. Clearly longer than the dash's 10 s, which tells at once.
         */
        const val GRACE_MS = 30_000L
    }
}
