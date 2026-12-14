package com.reau.app.devtools

import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.PodFailure
import com.reau.app.service.PodLink
import com.reau.app.service.ProjectionEvent
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Debug builds only: the Pod's cases of "Simulate failures" ([DebugTriggers]), the pair of [FaultInjection] for the Tripper Pod mode. A press arms a case; the pod's sides take it at their next tick ([take])
 * and tell the projection's machine what the pod's session would tell it ([ProjectionEvent.PodChanged]): the link lost and not coming back, the PIN refused, no PIN typed in time, no pod found. The
 * machine, the screen, the notification and the voice then go the ways they go for a real one; after [HOLD_MS] the sides tell the real state again. Nothing of the session or of the Bluetooth link
 * is touched, so a pod that is really connected stays so (a link the phone ended is one the pod does not answer until it is switched off and on). The release build has a [PodFaultInjection]
 * that answers none (`src/release`).
 */
object PodFaultInjection {
    /** The cases, in the order of the rows. */
    enum class Case(val event: ProjectionEvent.PodChanged) {
        /** The link that was up is gone and does not come back: the state the session is in while it searches again. */
        LOST(ProjectionEvent.PodChanged(PodLink.DROPPED)),
        PIN_REFUSED(ProjectionEvent.PodChanged(PodLink.GAVE_UP, PodFailure.PIN_REFUSED)),
        PIN_TIMEOUT(ProjectionEvent.PodChanged(PodLink.GAVE_UP, PodFailure.PIN_TIMEOUT)),
        NOT_FOUND(ProjectionEvent.PodChanged(PodLink.GAVE_UP, PodFailure.NOT_FOUND)),
    }

    /** How long the simulated state is kept before the real one is told again: longer than the window of the "Pod lost" phrase ([com.reau.app.service.PodLostWatch.WINDOW_MS]), so the voice can be heard. */
    const val HOLD_MS = 45_000L

    private val armed = ConcurrentLinkedQueue<Case>()

    /** Arms [case], and says so in the ride log. */
    fun arm(case: Case) {
        armed += case
        RideDiagnostics.warn("debug", "pod fault injection armed: $case (debug build only)")
    }

    /** What is armed now, for the tests. */
    fun armedNow(): List<Case> = armed.toList()

    /** Nothing armed: a new run or a test starts clean. */
    fun reset() = armed.clear()

    /** The event of the next armed case, once for each press; null when none. */
    fun take(): ProjectionEvent.PodChanged? = armed.poll()?.also {
        RideDiagnostics.log("debug", "pod fault injection served: $it, kept for ${HOLD_MS / 1_000} s (debug build only)")
    }?.event
}
