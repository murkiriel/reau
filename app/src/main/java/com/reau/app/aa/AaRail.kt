package com.reau.app.aa

/**
 * Android Auto's side bar in the video (800×480, 90 px at the left or at the right edge: the rider's setting in Android Auto): its two shortcuts
 * (the last navigation app, the last media app) sit above the other buttons, which are not shortcuts to an app. Measured
 * at 180 dpi with the bar at the left on Android Auto 18 (17/11/2026): the shortcuts' centres are at (45, 198) and (45, 275), the microphone's
 * at (45, 352) and the button of the apps' grid at (45, 430). With the floating bar of Android Auto 18.3 at the right (16/12/2026) they are at
 * (750, 191) and (750, 273), the grid's button at (750, 350) and the assistant's at (750, 426): the same zones hold them.
 */
object AaRail {
    /** Which of the two shortcuts: the navigation app's (the upper one) or the media app's. */
    enum class Slot { NAVIGATION, MEDIA }

    /** The bar's width: the video's x from 0 up to (not including) this with the bar at the left, the last [X_TO] columns with it at the right. */
    const val X_TO = 90
    const val Y_FROM = 150
    const val Y_SPLIT = 238
    const val Y_TO = 318

    /** The shortcut a tap at ([x], [y]) of the video lands on, the bar being at the right ([atRight]) or at the left; null when it lands on none. */
    fun slot(x: Int, y: Int, atRight: Boolean = false): Slot? {
        val inBar = x - if (atRight) AaVideo.WIDTH - X_TO else 0
        return when {
            inBar < 0 || inBar >= X_TO -> null
            y in Y_FROM until Y_SPLIT -> Slot.NAVIGATION
            y in Y_SPLIT until Y_TO -> Slot.MEDIA
            else -> null
        }
    }
}
