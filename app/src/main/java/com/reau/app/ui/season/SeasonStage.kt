package com.reau.app.ui.season

/**
 * The bar as the scenes see it, in units of the name: at 1 unit = 1 dp the name is 28 sp, begins at [NAME_X] and stands on [BASE], as on a phone of 360 dp. Another width or
 * another font size only moves [left], [right] and [bottom], so the hat always fits the R.
 */
class SeasonStage(val left: Float, val right: Float, val bottom: Float, val nameWidth: Float, iconsLeft: Float) {
    val width: Float get() = right - left

    /** The room between the name and the bar's icons, where one half of the year goes. */
    private val room = iconsLeft - (NAME_X + nameWidth)

    /** How large the halves of the year are: whole when they fit, smaller in a narrow bar or with a big font, never under a third. */
    val digitScale: Float = ((room - 4f) / DIGITS_ROOM).coerceIn(0.33f, 1f)

    /** From the name's middle to the middle of each half of the year. */
    private val digitGap = nameWidth / 2f + (room / 2f).coerceIn(8f, 35f)
    val digitsLeft: Float = NAME_X + nameWidth / 2f - digitGap
    val digitsRight: Float = NAME_X + nameWidth / 2f + digitGap

    /** Where the motorcycle is [t] seconds into a pass, and when it is at [x]. */
    fun bikeAt(t: Float): Float = left - 34f + t * SPEED
    fun whenAt(x: Float): Float = (x - left + 34f) / SPEED

    /** A pass and the rest after it: twelve seconds, or as long as a wider bar needs. */
    val pass: Float = maxOf(12f, whenAt(right + 40f) + 3f)

    companion object {
        const val NAME_X = 150.6f
        const val BASE = 34.2f
        const val NAME_SIZE = 28f
        private const val SPEED = 88f
        private const val DIGITS_ROOM = 30f
    }
}
