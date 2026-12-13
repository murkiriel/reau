package com.reau.app.ui

import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.service.ScreenLock

/** Which of the two buttons under the bridge card are there, for the dash mode and for the pod mode ([PodLook.podSide]): no JVM test reads a Compose screen, so the rule is here. */
internal object ModeButtonsLook {
    /** "Mandar o wallpaper": with the projection stopped, in the dash mode only (the pod gets no picture: the owner's decision of 11/12/2026). */
    fun cardShown(p: Projection, pod: Boolean): Boolean = p.phase == Phase.STOPPED && !p.stopping && !pod

    /** "Bloquear a tela": what [ScreenLock.buttonShown] says, in the dash mode only (the lock mode is hidden in the pod mode: the owner's decision of 13/12/2026). */
    fun lockShown(p: Projection, lockModeOn: Boolean, pod: Boolean): Boolean = !pod && ScreenLock.buttonShown(lockModeOn, p.phase, p.dash)
}
