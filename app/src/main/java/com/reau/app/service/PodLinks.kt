package com.reau.app.service

import com.reau.app.pod.PodFailure
import com.reau.app.pod.PodRest
import com.reau.app.pod.PodState

/** The pod session's states as the links the machine knows ([PodLink]). */
internal object PodLinks {
    /** The states a pod at rest goes through to be linked to again with nothing sent on the link. */
    private val restful = setOf(PodState.STANDBY, PodState.SCANNING, PodState.CONNECTING, PodState.HANDSHAKE, PodState.READY)

    /**
     * [state] as a link. The pod that ended the link because nothing was to be shown ([PodState.STANDBY]: it is back on its clock and connects again when a screen is asked
     * for) is a pod that is fine, so it is ready; a link that is waiting for another try is dropped, and one the session gave up is that.
     */
    fun of(state: PodState): PodLink = when (state) {
        PodState.IDLE -> PodLink.OFF
        PodState.SCANNING -> PodLink.SCANNING
        PodState.CONNECTING, PodState.HANDSHAKE -> PodLink.CONNECTING
        PodState.PIN_NEEDED -> PodLink.PIN_NEEDED
        PodState.READY, PodState.STANDBY -> PodLink.READY
        PodState.RETRY_WAIT -> PodLink.DROPPED
        PodState.GAVE_UP -> PodLink.GAVE_UP
        PodState.BLUETOOTH_OFF -> PodLink.BLUETOOTH_OFF
    }

    /**
     * [state] as the machine is told it: the link it is ([of]), why it gave up, whether the ready one is a pod on its clock and not a link, and whether the one that is missing has nothing to show on it.
     * With nothing to show it is the pod that is told, not each step of the link made again meanwhile: on its clock it is ready and on its clock all along ([PodRest.CLOCK]), and of that link only whether
     * it is up goes with it; looked for and not there ([PodRest.GONE]) it is a link being searched for, and never the ready one of a standby.
     */
    fun change(state: PodState, failure: PodFailure?, rest: PodRest = PodRest.NONE): ProjectionEvent.PodChanged {
        val onClock = if (rest == PodRest.CLOCK) state in restful else state == PodState.STANDBY && rest == PodRest.NONE
        val link = when {
            onClock -> PodLink.READY
            state == PodState.STANDBY -> PodLink.SCANNING
            else -> of(state)
        }
        val goneAtRest = rest != PodRest.NONE && link != PodLink.READY && link != PodLink.OFF
        val quietLink = onClock && state == PodState.READY
        return ProjectionEvent.PodChanged(link, failure.takeIf { state == PodState.GAVE_UP }, onClock, goneAtRest, quietLink)
    }
}
