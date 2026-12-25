package com.reau.app.video

import kotlin.math.ceil

/**
 * Where and how big the millisecond clock ([MsClock]) is on the dash's video, and whether it is on: set on the "Tela do Android Auto" as the two other texts are
 * ([StatsOverlay], [ButtonOverlay]). [x] and [y] are the top-left corner of the box and [size] the height of the letters, in pixels of the dash's 526×300 frame.
 * No Android in it: tested on the JVM.
 */
data class MsClockOverlay(
    val on: Boolean = false,
    val x: Int = DEFAULT_X,
    val y: Int = DEFAULT_Y,
    val size: Int = DEFAULT_SIZE,
) {
    companion object {
        val X = StatsOverlay.X
        val Y = StatsOverlay.Y
        val SIZE = StatsOverlay.SIZE

        // Centred, under the two other texts at their default places, well inside the round glass, and ending where the "picture stuck" badge begins: the box is only a little
        // taller than the digits, so that it covers neither the badge nor, at a place saved before, more than a pixel of it. The digits are not made smaller: they are read in a film.
        const val DEFAULT_X = 154
        const val DEFAULT_Y = 224
        const val DEFAULT_SIZE = 28

        /** The box around the twelve characters for letters of [size]: a fixed-width face, so the width does not change with the digits. */
        fun box(size: Int): Pair<Int, Int> = ceil(size * WIDTH_PER_SIZE).toInt() to ceil(size * HEIGHT_PER_SIZE).toInt()

        private const val WIDTH_PER_SIZE = 7.8
        private const val HEIGHT_PER_SIZE = 1.07
    }
}
