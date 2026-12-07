package com.reau.app.card

import com.reau.app.video.DashGlass
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The numbers of the wallpaper's picture, with no Android in them: how large the copy of the rider's photo is kept, how many pixels and bytes REau takes
 * before it refuses, how often a large picture is halved on its way down to the frame, and what of the frame is black because the glass hides it.
 */
object WallpaperFrame {
    /** The longest side of the kept copy of the photo (enough for the frame's 526 px with room to spare). */
    const val ORIGINAL_MAX_SIDE = 2048

    /** The most pixels a source may have before REau refuses it: a photo of this size is decoded at a fraction of it, but a file larger than this is not a photo. */
    const val MAX_SOURCE_PIXELS = 120_000_000L

    /** The most bytes copied from the rider's picture: a phone photo, even a raw-sized HEIC, is far below it. */
    const val MAX_SOURCE_BYTES = 100L * 1024 * 1024

    /**
     * What is kept black beyond the glass's rim: the glass was measured within about 3 px, so the picture stays up to this many pixels past the circle and only
     * what is clearly out of sight goes black (it takes no bytes of the video).
     */
    const val GLASS_MARGIN = 4

    data class Size(val w: Int, val h: Int)

    /** The size the copy of a [width]×[height] photo is kept at: as it is when its longer side fits [ORIGINAL_MAX_SIDE], else reduced in its proportion; null for no pixels or more than [MAX_SOURCE_PIXELS]. */
    fun reducedSize(width: Int, height: Int): Size? {
        if (width <= 0 || height <= 0 || width.toLong() * height > MAX_SOURCE_PIXELS) return null
        val longer = max(width, height)
        if (longer <= ORIGINAL_MAX_SIDE) return Size(width, height)
        val scale = ORIGINAL_MAX_SIDE.toDouble() / longer
        return Size((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
    }

    /** How many times a [srcW]×[srcH] picture is halved before it is drawn at [dstW]×[dstH]: while the half still has at least the destination's size, so the last step is never a reduction of more than 2. */
    fun halvings(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Int {
        var n = 0
        var w = srcW
        var h = srcH
        while (w / 2 >= dstW && h / 2 >= dstH) {
            w /= 2
            h /= 2
            n++
        }
        return n
    }

    private const val OUT_OF_SIGHT = (DashGlass.RADIUS + GLASS_MARGIN) * (DashGlass.RADIUS + GLASS_MARGIN)

    /** Whether the pixel ([x], [y]) of the frame is past the glass's rim by more than [GLASS_MARGIN], by its centre: nobody sees it. */
    fun outsideGlass(x: Int, y: Int): Boolean {
        val dx = x + 0.5 - DashGlass.CENTER_X
        val dy = y + 0.5 - DashGlass.CENTER_Y
        return dx * dx + dy * dy > OUT_OF_SIGHT
    }

    /** Paints black what the glass hides in [frame] (a 526×300 picture, row after row, ARGB): the two top corners; the video that follows is lighter by it. */
    fun blackOutsideGlass(frame: IntArray) {
        require(frame.size == DashGlass.FRAME_W * DashGlass.FRAME_H) { "not a frame of the dash: ${frame.size} pixels" }
        for (y in 0 until DashGlass.FRAME_H) {
            for (x in 0 until DashGlass.FRAME_W) {
                if (outsideGlass(x, y)) frame[y * DashGlass.FRAME_W + x] = BLACK
            }
        }
    }

    const val BLACK = 0xFF000000.toInt()
}
