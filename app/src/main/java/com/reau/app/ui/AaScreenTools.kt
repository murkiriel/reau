package com.reau.app.ui

/**
 * Which of the screen "Tela do Android Auto"'s tools there are in each mode. The dash's mode has the mask, the fit (and its assistant) and the texts laid over the picture, all for the cut that
 * the dash's glass needs, and the finger when the rider switched it on. The Tripper Pod mode shows the whole of Android Auto's upright frame, as it arrives: none of those, and no finger until the
 * touch is made for it.
 */
internal object AaScreenTools {
    /** Whether the mask, the fit and the overlays of the dash are on this screen: the dash's mode only. */
    fun dashTools(podInUse: Boolean): Boolean = !podInUse

    /** Whether a finger on the picture goes to Android Auto: the rider's switch, with the dash's tools (the pod mode does not announce a touch screen yet). */
    fun touch(phoneTouch: Boolean, dashTools: Boolean): Boolean = phoneTouch && dashTools
}
