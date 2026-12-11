package com.reau.app.ui

import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import com.reau.app.ui.components.StatusKind

/** How the main screen shows the Tripper Pod mode: which side is the pod's, and its colour. No Android in it: tested on the JVM. */
object PodLook {
    /**
     * Whether the main screen's second side is the Tripper Pod and not the dash: while the projection runs, when it was started in the pod mode; while it is stopped, when the
     * debug build's switch is on ([podInUse]), so the rider sees what the next start will use.
     */
    fun podSide(p: Projection, podInUse: Boolean): Boolean = if (p.phase == Phase.STOPPED) podInUse else p.podMode

    /** The pod side's colour: the PIN is the rider's to type, a ready link is good, the rest is on its way or off. */
    fun podKind(p: Projection): StatusKind = if (p.phase == Phase.PREPARING) {
        StatusKind.CONNECTING
    } else {
        when (p.pod) {
            PodLink.OFF -> StatusKind.IDLE
            PodLink.SCANNING, PodLink.CONNECTING, PodLink.DROPPED -> StatusKind.CONNECTING
            PodLink.PIN_NEEDED, PodLink.GAVE_UP -> StatusKind.ERROR
            PodLink.READY -> StatusKind.OK
        }
    }
}
