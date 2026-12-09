package com.reau.app.card

import com.reau.app.video.DashGlass
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * The geometry of the editor, with no Android in it: where the rider's photo (after its quarter turns) sits on the dash's 526×300 frame for some [WallpaperParams], what the gestures
 * do to the parameters, and what the limits are.
 *
 * The rule of the limits: the part of the glass the rider sees reaches the four sides of the frame (the circle touches the top at x = 263 and both sides at y = 263), so a photo
 * that covers all of the visible glass covers the frame. Where the photo is larger than the frame on an axis it can never leave the frame's edge uncovered; where the photo is smaller
 * (the whole photo, or a tall one fitted by its height) it stays centred on that axis, and the rider chose the band. The frame's two top corners, which the glass hides, are the
 * black that [WallpaperFrame.blackOutsideGlass] paints anyway.
 */
@Suppress("TooManyFunctions") // the editor's geometry, one small pure function for each gesture, fit and limit, each tested alone
object WallpaperTransform {
    private const val W = DashGlass.FRAME_W.toDouble()
    private const val H = DashGlass.FRAME_H.toDouble()

    /** One photo pixel is at most one frame pixel (more is only a blur), or this many times the photo as it covers the frame, whichever is the larger. */
    private const val MAX_PHOTO_PIXEL = 1.0
    private const val MAX_OVER_COVER = 4.0

    /** A photo that is too small to be zoomed to a pixel still takes this much zoom over the frame-filling fit. */
    private const val MIN_ROOM = 2.0

    /** How near (in the logarithm of the zoom) a zoom has to be to a one-touch fit to be called it, and the same for the magnet. */
    private const val FIT_TOLERANCE = 0.002
    private const val ZOOM_MAGNET = 0.03

    /** How near (in frame pixels) to the middle of an axis the magnet takes the photo to it. */
    const val CENTRE_MAGNET_PX = 6.0

    /** The photo as it lies on the frame: its size and where its top-left corner is, in frame pixels (the corner may be above or left of the frame). */
    data class Placement(val scale: Double, val left: Double, val top: Double, val width: Double, val height: Double) {
        val right: Double get() = left + width
        val bottom: Double get() = top + height
    }

    /** The size of a [w]×[h] photo after [turns] quarter turns. */
    fun turnedSize(w: Int, h: Int, turns: Int): WallpaperFrame.Size = if (Math.floorMod(turns, 2) == 1) WallpaperFrame.Size(h, w) else WallpaperFrame.Size(w, h)

    /** The photo's pixels per frame pixel when the whole photo is shown. */
    fun wholeScale(pw: Int, ph: Int): Double = min(W / pw, H / ph)

    /** The scale at which the photo covers the frame, with nothing left over on the axis it fits. */
    fun coverScale(pw: Int, ph: Int): Double = max(W / pw, H / ph)

    /** The scale at which the photo is as tall as the frame. */
    fun heightScale(ph: Int): Double = H / ph

    private fun maxScale(pw: Int, ph: Int): Double {
        val cover = coverScale(pw, ph)
        return max(MIN_ROOM * cover, min(MAX_PHOTO_PIXEL, MAX_OVER_COVER * cover))
    }

    /** The largest zoom (the whole photo is 1.0) the photo [pw]×[ph] allows. */
    fun maxZoom(pw: Int, ph: Int): Double = maxScale(pw, ph) / wholeScale(pw, ph)

    /** The zoom of the one-touch [fit] for the photo [pw]×[ph]; null for [WallpaperFit.FREE]. */
    fun zoomOf(fit: WallpaperFit, pw: Int, ph: Int): Double? = when (fit) {
        WallpaperFit.WHOLE -> 1.0
        WallpaperFit.HEIGHT -> heightScale(ph) / wholeScale(pw, ph)
        WallpaperFit.COVER -> coverScale(pw, ph) / wholeScale(pw, ph)
        WallpaperFit.FREE -> null
    }

    /** [params] with the zoom within what the photo allows and the middle point where the limits let it be; [pw]×[ph] is the photo after its turns. */
    fun clamp(params: WallpaperParams, pw: Int, ph: Int): WallpaperParams {
        val p = params.sanitized()
        val zoom = p.zoom.coerceIn(1.0, max(1.0, maxZoom(pw, ph)))
        val scale = zoom * wholeScale(pw, ph)
        return p.copy(zoom = zoom, cx = clampAxis(p.cx, pw * scale, W), cy = clampAxis(p.cy, ph * scale, H))
    }

    // The point of the photo (a fraction of it) at the middle of the frame: free while the photo is larger than the frame, between the two edges; the photo's middle when it is not.
    private fun clampAxis(centre: Double, shown: Double, frame: Double): Double =
        if (shown <= frame) 0.5 else centre.coerceIn(frame / 2 / shown, 1 - frame / 2 / shown)

    /** Where the photo lies for [params] (clamped here; [pw]×[ph] is the photo after its turns). */
    fun placement(params: WallpaperParams, pw: Int, ph: Int): Placement {
        val p = clamp(params, pw, ph)
        val scale = p.zoom * wholeScale(pw, ph)
        val width = pw * scale
        val height = ph * scale
        return Placement(scale, W / 2 - p.cx * width, H / 2 - p.cy * height, width, height)
    }

    /** [params] after the finger moved the photo by ([dx], [dy]) frame pixels. */
    fun pannedBy(params: WallpaperParams, pw: Int, ph: Int, dx: Double, dy: Double): WallpaperParams {
        val at = placement(params, pw, ph)
        return clamp(params.copy(cx = params.cx - dx / at.width, cy = params.cy - dy / at.height), pw, ph)
    }

    /** [params] after a pinch of [factor] around ([fx], [fy]) in frame pixels: the point of the photo under the fingers stays under them, as far as the limits let it. */
    @Suppress("LongParameterList") // a pinch is the parameters, the photo's size, the factor and the point
    fun zoomedAround(params: WallpaperParams, pw: Int, ph: Int, factor: Double, fx: Double, fy: Double): WallpaperParams {
        if (!factor.isFinite() || factor <= 0.0) return clamp(params, pw, ph)
        val at = placement(params, pw, ph)
        val whole = wholeScale(pw, ph)
        val zoom = (at.scale * factor / whole).coerceIn(1.0, max(1.0, maxZoom(pw, ph)))
        val scale = zoom * whole
        // The photo point under the fingers, kept there: the new corner puts it at (fx, fy), and the new middle follows from the corner.
        val u = (fx - at.left) / at.scale
        val v = (fy - at.top) / at.scale
        val left = fx - u * scale
        val top = fy - v * scale
        return clamp(params.copy(zoom = zoom, cx = (W / 2 - left) / (pw * scale), cy = (H / 2 - top) / (ph * scale)), pw, ph)
    }

    /** [params] with the zoom and the middle point of the one-touch [fit] (the photo centred); the rest as it was. */
    fun fitted(params: WallpaperParams, fit: WallpaperFit, pw: Int, ph: Int): WallpaperParams {
        val zoom = zoomOf(fit, pw, ph) ?: return clamp(params, pw, ph)
        return clamp(params.copy(zoom = zoom, cx = WallpaperParams.CENTRE, cy = WallpaperParams.CENTRE), pw, ph)
    }

    // The photo as tall as the frame is the whole photo or the one that covers the frame, whichever of the two is the taller on the frame: the height shortcut never has a zoom of its own.
    private val DISTINCT_FITS = listOf(WallpaperFit.WHOLE, WallpaperFit.COVER)

    private fun reachableZoom(fit: WallpaperFit, pw: Int, ph: Int): Double = zoomOf(fit, pw, ph)!!.coerceIn(1.0, max(1.0, maxZoom(pw, ph)))

    /** Whether [params] is exactly the one-touch [fit] (the photo centred at its zoom); a free position matches none. */
    fun matches(params: WallpaperParams, fit: WallpaperFit, pw: Int, ph: Int): Boolean {
        if (fit == WallpaperFit.FREE) return fitOf(params, pw, ph) == WallpaperFit.FREE
        val p = clamp(params, pw, ph)
        val centred = abs(p.cx - WallpaperParams.CENTRE) < 1e-3 && abs(p.cy - WallpaperParams.CENTRE) < 1e-3
        return centred && abs(ln(p.zoom / reachableZoom(fit, pw, ph))) < FIT_TOLERANCE
    }

    /**
     * The one shortcut to mark for [params]. The height is the whole photo or the cover (by the photo's shape), so two of the shortcuts can be the very same picture: the one the rider
     * [picked] stays marked while the picture is still exactly it (whatever the shape of the photo), and without a pick (or after the picture moved) it is the first of Whole, Height and
     * Cover it is exactly, else [WallpaperFit.FREE].
     */
    fun highlighted(params: WallpaperParams, pw: Int, ph: Int, picked: WallpaperFit? = null): WallpaperFit {
        if (picked != null && picked != WallpaperFit.FREE && matches(params, picked, pw, ph)) return picked
        return listOf(WallpaperFit.WHOLE, WallpaperFit.HEIGHT, WallpaperFit.COVER).firstOrNull { matches(params, it, pw, ph) } ?: WallpaperFit.FREE
    }

    /** What the touch of a shortcut leaves on the editor: the parameters it gives and the shortcut that is kept as the one touched ([highlighted]). */
    class FitTouch(val params: WallpaperParams, val picked: WallpaperFit)

    /** The rider touched the one-touch [fit]: the photo takes its zoom, centred, and [fit] is the one marked for as long as the picture is still exactly it. */
    fun touched(params: WallpaperParams, fit: WallpaperFit, pw: Int, ph: Int): FitTouch = FitTouch(fitted(params, fit, pw, ph), fit)

    /** The row of shortcuts for [params]: Whole, Height and Cover, each with whether it is the one marked ([highlighted]); at most one is. */
    fun fitMarks(params: WallpaperParams, pw: Int, ph: Int, picked: WallpaperFit?): List<Pair<WallpaperFit, Boolean>> {
        val marked = highlighted(params, pw, ph, picked)
        return listOf(WallpaperFit.WHOLE, WallpaperFit.HEIGHT, WallpaperFit.COVER).map { it to (it == marked) }
    }

    /** Which of the whole photo and the cover [params] is exactly (the "height" is always one of them), else [WallpaperFit.FREE]. [pw]×[ph] is the photo after its turns. */
    fun fitOf(params: WallpaperParams, pw: Int, ph: Int): WallpaperFit =
        DISTINCT_FITS.firstOrNull { matches(params, it, pw, ph) } ?: WallpaperFit.FREE

    /**
     * The double tap: from the cover to the whole photo and from the whole photo to the cover (to twice the frame-sized photo when the two are the same); from anywhere else to the one-touch
     * fit whose zoom is the nearest, the photo centred.
     */
    fun doubleTapped(params: WallpaperParams, pw: Int, ph: Int): WallpaperParams = when (fitOf(params, pw, ph)) {
        WallpaperFit.COVER -> fitted(params, WallpaperFit.WHOLE, pw, ph)
        WallpaperFit.WHOLE -> if (reachableZoom(WallpaperFit.COVER, pw, ph) < 1.0 + FIT_TOLERANCE) {
            clamp(params.copy(zoom = MIN_ROOM), pw, ph)
        } else {
            fitted(params, WallpaperFit.COVER, pw, ph)
        }
        else -> fitted(params, nearestFit(params, pw, ph), pw, ph)
    }

    private fun nearestFit(params: WallpaperParams, pw: Int, ph: Int): WallpaperFit {
        val zoom = clamp(params, pw, ph).zoom
        return DISTINCT_FITS.minBy { fit -> abs(ln(zoom / reachableZoom(fit, pw, ph))) }
    }

    /** What the magnet took the photo to: the zoom of a one-touch fit and the middle of each axis. */
    data class Snap(val params: WallpaperParams, val zoomFit: WallpaperFit?, val centredX: Boolean, val centredY: Boolean)

    /** [params] with the zoom taken to a one-touch fit it is within 3 % of, and each axis taken to the photo's middle when it is within [CENTRE_MAGNET_PX] frame pixels of it. */
    fun snapped(params: WallpaperParams, pw: Int, ph: Int): Snap {
        val p = clamp(params, pw, ph)
        val fit = DISTINCT_FITS.firstOrNull { abs(ln(p.zoom / reachableZoom(it, pw, ph))) < ZOOM_MAGNET }
        val zoomed = fit?.let { p.copy(zoom = reachableZoom(it, pw, ph)) } ?: p
        val at = placement(zoomed, pw, ph)
        val centredX = abs((zoomed.cx - WallpaperParams.CENTRE) * at.width) <= CENTRE_MAGNET_PX
        val centredY = abs((zoomed.cy - WallpaperParams.CENTRE) * at.height) <= CENTRE_MAGNET_PX
        val moved = zoomed.copy(cx = if (centredX) WallpaperParams.CENTRE else zoomed.cx, cy = if (centredY) WallpaperParams.CENTRE else zoomed.cy)
        return Snap(clamp(moved, pw, ph), fit, centredX, centredY)
    }

    /**
     * [params] turned a quarter clockwise, for a photo of [w]×[h] before the turn (its size as kept, [params] counting from there): the point at the middle goes with the photo, the size
     * of the photo on the frame stays what it was as far as the new shape lets it.
     */
    fun turned(params: WallpaperParams, w: Int, h: Int): WallpaperParams {
        val before = turnedSize(w, h, params.turns)
        val after = turnedSize(w, h, params.turns + 1)
        val scale = clamp(params, before.w, before.h).zoom * wholeScale(before.w, before.h)
        val turned = params.copy(zoom = scale / wholeScale(after.w, after.h), cx = 1 - params.cy, cy = params.cx, turns = params.turns + 1)
        return clamp(turned, after.w, after.h)
    }

    /** Whether every pixel the rider sees of the glass lies on the photo placed by [at] (by the centre of the pixel): no hole on the visible glass. */
    fun coversGlass(at: Placement): Boolean {
        for (y in 0 until DashGlass.FRAME_H) {
            for (x in 0 until DashGlass.FRAME_W) {
                if (!DashGlass.isVisible(x + 0.5, y + 0.5)) continue
                val inside = x + 0.5 >= at.left && x + 0.5 <= at.right && y + 0.5 >= at.top && y + 0.5 <= at.bottom
                if (!inside) return false
            }
        }
        return true
    }
}
