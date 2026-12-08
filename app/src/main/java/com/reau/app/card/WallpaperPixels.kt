package com.reau.app.card

import com.reau.app.video.DashGlass
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/** A photo as pixels, row after row, ARGB: the copy REau keeps of the rider's photo once decoded. */
class WallpaperPhoto(val w: Int, val h: Int, val argb: IntArray) {
    init {
        require(w > 0 && h > 0 && argb.size == w * h) { "not a photo: ${w}x$h with ${argb.size} pixels" }
    }
}

/**
 * The pixels of the wallpaper's frame, with no Android in them (so the editor's result, the frame the dash is sent and the tests are one and the same function): the photo placed on
 * the 526×300 frame by [WallpaperTransform] (a large photo halved on the way down, then bilinear), brightness and contrast, the light blur that keeps the keyframe small, and the
 * black the glass hides ([WallpaperFrame.blackOutsideGlass]).
 */
@Suppress("TooManyFunctions") // one small pure function for each step of the frame (turn, halve, tone, place, blur, weigh), each tested alone
object WallpaperPixels {
    /** The keyframe the dash is meant to be sent for the wallpaper: with a picture that is only repeated, every keyframe of every second weighs the same (the cap of the video is [CEILING_BYTES]). */
    const val TARGET_BYTES = 16_000

    /** The video's own cap on a keyframe; the picture is never to come near it. */
    const val CEILING_BYTES = 50_000

    /** The blurs "Auto" tries, one after another, until the frame is under [TARGET_BYTES] (a picture that is under it with none is left sharp). */
    val AUTO_SIGMAS = doubleArrayOf(0.8, 1.0, 1.2)

    /** The frame, the blur it got (0.0 for none) and its estimated keyframe in bytes ([estimateBytes]). */
    class Rendered(val frame: IntArray, val sigma: Double, val bytes: Int)

    private const val W = DashGlass.FRAME_W
    private const val H = DashGlass.FRAME_H
    private const val OPAQUE = 0xFF000000.toInt()
    private const val BRIGHTNESS_STOPS = 1.0
    private const val CONTRAST_SPAN = 0.5

    // The estimate of a keyframe's bytes: the sum of the luma's steps (to the right and below) over the glass the rider sees, times a slope, plus what an empty frame costs. Fitted to
    // a baseline intra frame of 528×304 at a quantiser of 26 over the ten pictures made for the dash (with 0, 0.8, 1.2 and 1.8 of blur): it is within a fifth either way, and
    // it is high for the heaviest picture, which is the safe side for the one question it answers (is the frame under the target?). The dash's own encoder is not this one.
    private const val BYTES_PER_STEP = 0.017
    private const val BYTES_EMPTY = 1_500

    // Which pixels of the frame the rider sees, by the centre of the pixel.
    private val seen: BooleanArray by lazy {
        BooleanArray(W * H) { DashGlass.isVisible(it % W + 0.5, it / W + 0.5) }
    }

    /** [photo] turned [turns] quarter turns clockwise (the same photo for 0). */
    fun turned(photo: WallpaperPhoto, turns: Int): WallpaperPhoto {
        val quarter = Math.floorMod(turns, WallpaperParams.TURNS)
        if (quarter == 0) return photo
        val w = photo.w
        val h = photo.h
        val sideways = quarter != 2
        val out = IntArray(w * h)
        val outW = if (sideways) h else w
        for (y in 0 until h) {
            for (x in 0 until w) {
                val at = when (quarter) {
                    1 -> x * outW + (h - 1 - y)
                    2 -> (h - 1 - y) * outW + (w - 1 - x)
                    else -> (w - 1 - x) * outW + y
                }
                out[at] = photo.argb[y * w + x]
            }
        }
        return if (sideways) WallpaperPhoto(h, w, out) else WallpaperPhoto(w, h, out)
    }

    /** [photo] at half its size, each pixel the mean of four (a last odd row or column is dropped); never less than one pixel. */
    fun halved(photo: WallpaperPhoto): WallpaperPhoto {
        val w = maxOf(1, photo.w / 2)
        val h = maxOf(1, photo.h / 2)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = minOf(2 * y, photo.h - 1)
            val y1 = minOf(2 * y + 1, photo.h - 1)
            for (x in 0 until w) {
                val x0 = minOf(2 * x, photo.w - 1)
                val x1 = minOf(2 * x + 1, photo.w - 1)
                val above = y0 * photo.w
                val below = y1 * photo.w
                out[y * w + x] = mean4(photo.argb[above + x0], photo.argb[above + x1], photo.argb[below + x0], photo.argb[below + x1])
            }
        }
        return WallpaperPhoto(w, h, out)
    }

    private fun mean4(a: Int, b: Int, c: Int, d: Int): Int {
        var out = OPAQUE
        for (shift in intArrayOf(0, 8, 16)) {
            val sum = ((a shr shift) and 0xFF) + ((b shr shift) and 0xFF) + ((c shr shift) and 0xFF) + ((d shr shift) and 0xFF)
            out = out or (((sum + 2) / 4) shl shift)
        }
        return out
    }

    /**
     * The tone table for [brightness] and [contrast] (each from -1 to 1): brightness lifts or lowers the middle tones and leaves black and white where they are (a lift that is no grey
     * veil, and no more detail to carry), contrast then spreads around the middle grey. null when both are 0 (the photo as it is).
     */
    fun toneTable(brightness: Double, contrast: Double): IntArray? {
        if (brightness == 0.0 && contrast == 0.0) return null
        val exponent = 2.0.pow(-brightness * BRIGHTNESS_STOPS)
        val factor = 1.0 + contrast * CONTRAST_SPAN
        return IntArray(256) { v ->
            val lifted = 255.0 * (v / 255.0).pow(exponent)
            ((lifted - 127.5) * factor + 127.5).roundToInt().coerceIn(0, 255)
        }
    }

    /**
     * A colour matrix (4×5, the rows red, green, blue, alpha; the translation in 0..255) that looks like [toneTable] for the editor's picture while it is moved: the contrast is the same
     * spread around the middle grey, and the brightness's lift is a plain offset (the table's own is a curve; the result under the picture is the exact one). null when both are 0.
     */
    fun liveTone(brightness: Double, contrast: Double): FloatArray? {
        if (brightness == 0.0 && contrast == 0.0) return null
        val factor = (1.0 + contrast * CONTRAST_SPAN).toFloat()
        val shift = (127.5 * (1.0 - factor) + brightness * LIVE_LIFT).toFloat()
        return floatArrayOf(
            factor, 0f, 0f, 0f, shift,
            0f, factor, 0f, 0f, shift,
            0f, 0f, factor, 0f, shift,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    private const val LIVE_LIFT = 60.0

    private fun toned(argb: Int, table: IntArray?): Int {
        if (table == null) return argb
        val r = table[(argb shr 16) and 0xFF]
        val g = table[(argb shr 8) and 0xFF]
        val b = table[argb and 0xFF]
        return OPAQUE or (r shl 16) or (g shl 8) or b
    }

    /**
     * The 526×300 frame with [photo] (already turned) on it as [at] says, black where it is not; [tone] (a [toneTable]) is applied to the photo's own pixels only, so that the black around
     * it stays black. A photo much larger than its place on the frame is halved first, so that the last step is a reduction of less than two.
     */
    fun place(photo: WallpaperPhoto, at: WallpaperTransform.Placement, tone: IntArray?): IntArray {
        val out = IntArray(W * H) { OPAQUE }
        var small = photo
        repeat(WallpaperFrame.halvings(photo.w, photo.h, ceil(at.width).toInt(), ceil(at.height).toInt())) { small = halved(small) }
        val scaleX = at.width / small.w
        val scaleY = at.height / small.h
        val across = Array(W) { x -> lerp(x + 0.5 - at.left, scaleX, small.w) }
        for (y in 0 until H) {
            val fy = y + 0.5
            if (fy < at.top || fy > at.bottom) continue
            val down = lerp(fy - at.top, scaleY, small.h)
            for (x in 0 until W) {
                val fx = x + 0.5
                if (fx < at.left || fx > at.right) continue
                out[y * W + x] = toned(bilinear(small, across[x], down), tone)
            }
        }
        return out
    }

    /** The two neighbours of a point and the share of the second: [at] is the distance from the photo's edge in frame pixels, [scale] frame pixels to a photo pixel, [size] the photo's pixels on the axis. */
    private class Lerp(val first: Int, val second: Int, val share: Double)

    private fun lerp(at: Double, scale: Double, size: Int): Lerp {
        val u = at / scale - 0.5
        val base = Math.floor(u).toInt()
        return Lerp(base.coerceIn(0, size - 1), (base + 1).coerceIn(0, size - 1), (u - base).coerceIn(0.0, 1.0))
    }

    private fun bilinear(p: WallpaperPhoto, across: Lerp, down: Lerp): Int {
        val a = p.argb[down.first * p.w + across.first]
        val b = p.argb[down.first * p.w + across.second]
        val c = p.argb[down.second * p.w + across.first]
        val d = p.argb[down.second * p.w + across.second]
        if (a == b && a == c && a == d) return a
        var out = OPAQUE
        for (shift in intArrayOf(0, 8, 16)) {
            val top = ((a shr shift) and 0xFF) * (1 - across.share) + ((b shr shift) and 0xFF) * across.share
            val bottom = ((c shr shift) and 0xFF) * (1 - across.share) + ((d shr shift) and 0xFF) * across.share
            out = out or ((top * (1 - down.share) + bottom * down.share).roundToInt().coerceIn(0, 255) shl shift)
        }
        return out
    }

    /** [frame] blurred by a Gaussian of [sigma] frame pixels (separable, the edges repeated); [frame] itself for no blur. */
    fun blur(frame: IntArray, sigma: Double): IntArray {
        if (sigma <= 0.0) return frame
        val radius = ceil(3 * sigma).toInt()
        val kernel = DoubleArray(2 * radius + 1) { exp(-((it - radius) * (it - radius)) / (2 * sigma * sigma)) }
        val total = kernel.sum()
        for (i in kernel.indices) kernel[i] /= total
        return convolve(convolve(frame, kernel, horizontal = true), kernel, horizontal = false)
    }

    private fun convolve(src: IntArray, kernel: DoubleArray, horizontal: Boolean): IntArray {
        val out = IntArray(src.size)
        for (y in 0 until H) {
            for (x in 0 until W) out[y * W + x] = weighted(src, kernel, x, y, horizontal)
        }
        return out
    }

    // The pixel ([x], [y]) of [src] as the mean of its neighbours along the axis, [kernel] the weights of -radius..radius around it.
    private fun weighted(src: IntArray, kernel: DoubleArray, x: Int, y: Int, horizontal: Boolean): Int {
        val radius = kernel.size / 2
        var r = 0.0
        var g = 0.0
        var b = 0.0
        for (k in -radius..radius) {
            val px = if (horizontal) src[y * W + (x + k).coerceIn(0, W - 1)] else src[(y + k).coerceIn(0, H - 1) * W + x]
            val weight = kernel[k + radius]
            r += ((px shr 16) and 0xFF) * weight
            g += ((px shr 8) and 0xFF) * weight
            b += (px and 0xFF) * weight
        }
        return OPAQUE or (r.roundToInt() shl 16) or (g.roundToInt() shl 8) or b.roundToInt()
    }

    /** The luma of a pixel, 0 to 255. */
    private fun luma(argb: Int): Int = (299 * ((argb shr 16) and 0xFF) + 587 * ((argb shr 8) and 0xFF) + 114 * (argb and 0xFF)) / 1000

    /** How many bytes the keyframe of [frame] is estimated to take, from the steps of its luma on the glass the rider sees ([BYTES_PER_STEP]). */
    fun estimateBytes(frame: IntArray): Int {
        require(frame.size == W * H) { "not a frame of the dash: ${frame.size} pixels" }
        var steps = 0L
        for (y in 0 until H - 1) {
            for (x in 0 until W - 1) {
                val i = y * W + x
                if (!seen[i]) continue
                val here = luma(frame[i])
                steps += kotlin.math.abs(luma(frame[i + 1]) - here) + kotlin.math.abs(luma(frame[i + W]) - here)
            }
        }
        return (steps * BYTES_PER_STEP).toLong().coerceAtMost(Int.MAX_VALUE.toLong() - BYTES_EMPTY).toInt() + BYTES_EMPTY
    }

    /** The frame for [photo] (as kept, upright) and [params]: the finished 526×300 frame the dash is sent, with the blur it needed and what it is estimated to weigh. */
    fun render(photo: WallpaperPhoto, params: WallpaperParams): Rendered {
        val p = params.sanitized()
        val turned = turned(photo, p.turns)
        val at = WallpaperTransform.placement(p, turned.w, turned.h)
        return softened(place(turned, at, toneTable(p.brightness, p.contrast)), p.softness)
    }

    /**
     * [placed] (the photo on the frame, not yet blurred nor blackened) with the blur [softness] says and the glass's corners black. "Auto" is the least blur of [AUTO_SIGMAS] that brings the
     * estimate under [TARGET_BYTES], none if it is already under it, and the last one if none does it; if that one leaves it over [CEILING_BYTES], the strong blur.
     */
    fun softened(placed: IntArray, softness: WallpaperSoftness): Rendered {
        val tries = softness.sigma?.let { doubleArrayOf(it) } ?: (doubleArrayOf(0.0) + AUTO_SIGMAS)
        var last: Rendered? = null
        for (sigma in tries) {
            val done = finished(placed, sigma)
            last = done
            if (softness != WallpaperSoftness.AUTO || done.bytes <= TARGET_BYTES) break
        }
        val best = last!!
        // Auto: if even the last of its blurs leaves the frame over the video's cap, the strong one is tried before giving up.
        return if (softness == WallpaperSoftness.AUTO && best.bytes > CEILING_BYTES) finished(placed, WallpaperSoftness.STRONG.sigma!!) else best
    }

    private fun finished(placed: IntArray, sigma: Double): Rendered {
        val frame = blur(placed, sigma).copyOf()
        WallpaperFrame.blackOutsideGlass(frame)
        return Rendered(frame, sigma, estimateBytes(frame))
    }
}
