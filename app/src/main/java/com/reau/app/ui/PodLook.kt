package com.reau.app.ui

import androidx.annotation.StringRes
import com.reau.app.R
import com.reau.app.pod.PodFacts
import com.reau.app.settings.PanelType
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

    /** The panel whose approved drawing stands on the bridge's panel side: the Pod's on the pod side, the Dash's on the other ([podSide]). */
    fun panelType(p: Projection, podInUse: Boolean): PanelType = if (podSide(p, podInUse)) PanelType.POD else PanelType.DASH

    /**
     * Whether the network server's badge (the corner of the Android Auto side, which opens the server's screen) is drawn: everywhere but the card mode, which has no server. The pod mode has the server
     * too (a browser sees the pod's own picture), so the pod side shows it as the dash's does.
     */
    fun serverBadgeShown(p: Projection): Boolean = !p.card

    /**
     * The card of the phone's Bluetooth off ([bluetoothOff]), on the pod side only ([podSide]: the run's mode while it goes on, the chosen one while stopped): the Bluetooth is what the pod's link lives on;
     * the dash mode never says it.
     */
    fun bluetoothWarnings(p: Projection, podInUse: Boolean, bluetoothOff: Boolean): List<MainLook.Warning> =
        listOfNotNull(MainLook.Warning.POD_BLUETOOTH_OFF.takeIf { bluetoothOff && podSide(p, podInUse) })

    /**
     * The card of the nearby devices permission not given ([permissionMissing], [com.reau.app.settings.PodNearbyAsk.cardWanted]), on the pod side only, above the Bluetooth's: without it the scan for the pod never
     * starts, whatever the Bluetooth.
     */
    fun permissionWarnings(p: Projection, podInUse: Boolean, permissionMissing: Boolean): List<MainLook.Warning> =
        listOfNotNull(MainLook.Warning.POD_PERMISSION.takeIf { permissionMissing && podSide(p, podInUse) })

    /**
     * The headline's line while the pod is searched for or was not found ([normal] is what it says): with the permission missing on the pod side ([pod], [permissionMissing]) it asks for "Dispositivos por perto"
     * instead, as "switch the Pod on" cannot help. The Bluetooth being off keeps its own headline, which comes before.
     */
    fun searchSub(pod: Boolean, permissionMissing: Boolean, @StringRes normal: Int): Int =
        if (pod && permissionMissing) R.string.sub_pod_permission else normal

    /** The pod side's colour: the PIN is the rider's to type, a ready link is good, the rest is on its way or off. */
    fun podKind(p: Projection): StatusKind = if (p.phase == Phase.PREPARING) {
        StatusKind.CONNECTING
    } else {
        when (p.pod) {
            PodLink.OFF -> StatusKind.IDLE
            PodLink.SCANNING, PodLink.CONNECTING, PodLink.DROPPED -> StatusKind.CONNECTING
            PodLink.PIN_NEEDED, PodLink.GAVE_UP -> StatusKind.ERROR
            PodLink.BLUETOOTH_OFF -> StatusKind.ERROR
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
