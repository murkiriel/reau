package com.reau.app.ui.components

/** How one button of the joystick cross is set: the icon's size (dp) and the label's font size (sp). */
internal data class PadFit(val iconDp: Int, val sizeSp: Float)

/**
 * The rule that makes a button's words fit it, whatever the language and the system's font size (1.0 to 2.0, the nonlinear scale of Android 14 included).
 * Two tiers, each from 12 sp (the app's usual size) down in half-sp steps, the first that fits wins: the big icon with the words down to 10 sp; then the
 * small icon (more room for the words) with the words down to 6 sp, which only a big system font and long words ever reach (6 sp at a font scale of 2.0 is
 * on the screen as big as a 12 sp text at 1.0). The measuring is the caller's ([fits]: do the words take their area with this icon and this size).
 * What fits in no tier gets the last one, the smallest, and is cut at its end.
 */
internal object PadLabelFit {
    const val ICON_BIG_DP = 30
    const val ICON_SMALL_DP = 20
    const val MAX_SP = 12f
    const val BIG_ICON_MIN_SP = 10f
    const val FLOOR_SP = 6f
    private const val STEP_SP = 0.5f

    fun choose(fits: (iconDp: Int, sizeSp: Float) -> Boolean): PadFit {
        for ((icon, floor) in listOf(ICON_BIG_DP to BIG_ICON_MIN_SP, ICON_SMALL_DP to FLOOR_SP)) {
            var size = MAX_SP
            while (size >= floor) {
                if (fits(icon, size)) return PadFit(icon, size)
                size -= STEP_SP
            }
        }
        return PadFit(ICON_SMALL_DP, FLOOR_SP)
    }

    /** The line height that goes with a font size: the 14 sp of a 12 sp text, in the same proportion. */
    fun lineHeightSp(sizeSp: Float): Float = sizeSp * 14f / 12f
}
