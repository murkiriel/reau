package com.reau.app.service

import com.reau.app.pod.PodFailure
import com.reau.app.pod.PodState

/** The pod session's states as the links the machine knows ([PodLink]). */
internal object PodLinks {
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

    /** [state] as the machine is told it: the link it is ([of]), why it gave up, and whether the ready one is in fact no link at all. */
    fun change(state: PodState, failure: PodFailure?): ProjectionEvent.PodChanged =
        ProjectionEvent.PodChanged(of(state), failure.takeIf { state == PodState.GAVE_UP }, onClock = state == PodState.STANDBY)
}
