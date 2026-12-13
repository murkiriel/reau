package com.reau.app.ui

import com.reau.app.pod.PodFacts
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

    /**
     * Whether the network server's badge (the corner of the Android Auto side, which opens the server's screen) is drawn: not in the card mode, which has no server, and not where the pod
     * has the dash's place ([podSide]): the network server is the dash mode's. With the switch off, and in a release, [podSide] is false: the badge is where it always was.
     */
    fun serverBadgeShown(p: Projection, podInUse: Boolean): Boolean = !p.card && !podSide(p, podInUse)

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

    /** What the shortcut "Dados da moto" says in the pod mode ([dataTile]). */
    enum class DataTile {
        /** The pod answered nothing and none is kept: the shortcut is dimmed and says so. */
        SILENT,

        /** On, with no version to say yet: a pod is kept (it can be forgotten). */
        KEPT,

        /** On, with no pod kept and no version, only its serial came: the pod answered. */
        ANSWERED,

        /** On, and the subtitle is the version the pod said. */
        VERSION,
    }

    /** The state of the pod mode's shortcut "Dados da moto" for what the pod [facts] say; the dash mode's is not drawn from this (it keeps its own, the dash's name). */
    fun dataTile(facts: PodFacts): DataTile = when {
        facts.version != null -> DataTile.VERSION
        facts.saved -> DataTile.KEPT
        facts.answered -> DataTile.ANSWERED
        else -> DataTile.SILENT
    }
}
