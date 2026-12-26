package com.reau.app.card.motion

import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperFrame
import com.reau.app.card.WallpaperProblem
import kotlin.math.max
import kotlin.math.roundToInt

/** A rectangle of pixels on a screen: its top left corner and its sides. */
internal class MotionArea(val x: Int, val y: Int, val width: Int, val height: Int)

/** The sizes of a moving picture, with no Android in them. */
object MotionGeometry {
    /** The most pixels of a GIF's or an animated WebP's screen: its frames are composed whole, four bytes a pixel, so far fewer than a photo's ([WallpaperFrame.MAX_SOURCE_PIXELS]). */
    const val MAX_CANVAS_PIXELS = 12_000_000L

    /** The most pixels composed out of one file, frame after frame: past them the file's beginning is what is kept. */
    const val MAX_DECODED_PIXELS = 1_500_000_000L

    private const val MAX_ASPECT = 8.0
    private val SQUARE = 1 to 1

    /** [shownW]×[shownH]: the size the picture is seen at (upright, square pixels); [keptW]×[keptH]: the size of the pictures of the pack. */
    data class Sizes(val shownW: Int, val shownH: Int, val keptW: Int, val keptH: Int)

    /**
     * The sizes for a picture of [width]×[height] stored pixels, each [shape] (width, height) wide, turned [rotation] degrees clockwise to be upright. Pixels that are not square
     * shrink one side, never stretch the other; the longest kept side is [maxSide] at most, and nothing is enlarged.
     */
    fun sizes(width: Int, height: Int, shape: Pair<Int, Int> = SQUARE, rotation: Int = 0, maxSide: Int = MotionLimits.MAX_SIDE): Sizes {
        if (width <= 0 || height <= 0) throw WallpaperFailure(WallpaperProblem.UNSUPPORTED)
        if (width.toLong() * height > WallpaperFrame.MAX_SOURCE_PIXELS) throw WallpaperFailure(WallpaperProblem.TOO_BIG)
        var w = width.toDouble()
        var h = height.toDouble()
        // A pixel shape past 8 to 1 is a damaged number, not a picture.
        val (sarW, sarH) = shape
        val aspect = if (sarW > 0 && sarH > 0) sarW.toDouble() / sarH else 1.0
        if (aspect > 1.0 && aspect <= MAX_ASPECT) h /= aspect
        if (aspect < 1.0 && aspect >= 1.0 / MAX_ASPECT) w *= aspect
        if (quarter(rotation) % 2 == 1) w = h.also { h = w }
        val scale = minOf(1.0, maxSide / max(w, h))
        return Sizes(atLeastOne(w), atLeastOne(h), atLeastOne(w * scale), atLeastOne(h * scale))
    }

    private fun atLeastOne(side: Double): Int = side.roundToInt().coerceAtLeast(1)

    /** The quarter turns clockwise (0 to 3) of a rotation in degrees; anything that is not a right angle is none. */
    fun quarter(rotation: Int): Int = if (rotation % 90 == 0) ((rotation / 90) % 4 + 4) % 4 else 0

    /** How many taps a side each kept pixel takes from a picture still to be reduced: the chip's filter covers a reduction of two by itself. */
    fun taps(storedW: Int, storedH: Int, keptW: Int, keptH: Int): Int = ((max(storedW / keptW, storedH / keptH) + 1) / 2).coerceIn(1, 4)

    /** The canvas ([w]×[h], ARGB, not premultiplied) at [dw]×[dh] (never larger), each pixel the average of the ones it covers, over black: opaque. */
    fun overBlack(canvas: IntArray, w: Int, h: Int, dw: Int, dh: Int): IntArray {
        val out = IntArray(dw * dh)
        for (y in 0 until dh) {
            val y0 = (y.toLong() * h / dh).toInt()
            val y1 = max(y0 + 1, ((y + 1L) * h / dh).toInt())
            for (x in 0 until dw) {
                val x0 = (x.toLong() * w / dw).toInt()
                out[y * dw + x] = average(canvas, w, x0 until max(x0 + 1, ((x + 1L) * w / dw).toInt()), y0 until y1)
            }
        }
        return out
    }

    private fun average(canvas: IntArray, w: Int, xs: IntRange, ys: IntRange): Int {
        var r = 0L
        var g = 0L
        var b = 0L
        for (y in ys) {
            for (x in xs) {
                val c = canvas[y * w + x]
                val a = c ushr 24
                r += (c shr 16 and 0xFF) * a
                g += (c shr 8 and 0xFF) * a
                b += (c and 0xFF) * a
            }
        }
        val n = (xs.last - xs.first + 1L) * (ys.last - ys.first + 1L) * 255
        return WallpaperFrame.BLACK or (((r + n / 2) / n).toInt() shl 16) or (((g + n / 2) / n).toInt() shl 8) or ((b + n / 2) / n).toInt()
    }
}
