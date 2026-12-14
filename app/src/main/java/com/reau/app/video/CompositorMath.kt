package com.reau.app.video

/** What the compositor does at a tick of its clock. */
enum class TickAction {
    /** A new picture arrived since the last frame: draw it. */
    DRAW,

    /** Nothing new, and the idle interval is up: send the last picture (or black) again. */
    REPEAT,

    /** Nothing new and not time to repeat yet. */
    WAIT,
}

/**
 * The compositor's arithmetic, kept away from OpenGL so it runs in a plain JVM test: what to do at a tick, which
 * part of the source texture to sample, where on the encoder's frame to draw, and the time on each frame.
 */
@Suppress("TooManyFunctions") // one small pure function per sum the compositor makes, each with its own test
object CompositorMath {

    /**
     * The tick: a new picture is drawn at once; with nothing new, the last one is repeated at the tick NEAREST
     * to [idleMs] after the previous frame, so the idle rate is the one asked for and not the next tick after it
     * (at 16 ticks a second, 250 ms falls between the 4th tick, 248 ms, and the 5th, 310 ms).
     *
     * [sinceLastFrameMs] is the nominal time since the last frame went out: a whole number of [activeMs] ticks.
     */
    fun decide(newImage: Boolean, sinceLastFrameMs: Long, activeMs: Long, idleMs: Long): TickAction = when {
        newImage -> TickAction.DRAW
        2 * sinceLastFrameMs + activeMs >= 2 * idleMs -> TickAction.REPEAT
        else -> TickAction.WAIT
    }

    /**
     * How long to wait before drawing a new picture at once, outside the tick (the rider's input is fresh), or null for the tick to
     * do it: with no new picture, no frame drawn yet, or the burst off ([gapMs] 0). A frame is never closer than [gapMs] to the last.
     */
    fun burstWaitMs(newImage: Boolean, lastFrameAtMs: Long, nowMs: Long, gapMs: Long): Long? {
        if (!newImage || gapMs <= 0 || lastFrameAtMs <= 0) return null
        return (lastFrameAtMs + gapMs - nowMs).coerceIn(0, gapMs)
    }

    /**
     * How long to wait before drawing again at once because the info ring changed: what is left of [gapMs] since the last frame, none when no
     * frame has gone yet. The gap keeps a ring that flickers on and off from flooding the dash with frames.
     */
    fun redrawWaitMs(lastFrameAtMs: Long, nowMs: Long, gapMs: Long = RING_REDRAW_GAP_MS): Long =
        if (lastFrameAtMs <= 0) 0L else (lastFrameAtMs + gapMs - nowMs).coerceIn(0L, gapMs)

    /** The least time between two frames drawn because the info ring changed: the same as the rider's input burst. */
    const val RING_REDRAW_GAP_MS = 80L

    /** How often the compositor's clock looks at the picture to read the screen from it: every 50 ms while somebody listens and there is a picture. */
    const val LOOK_POLL_MS = 50L

    /** With nobody listening (the card mode) or no picture yet there is nothing to read; the clock wakes less often (audit of 26/10/2026). */
    const val LOOK_IDLE_POLL_MS = 250L

    fun lookPollMs(listening: Boolean, hasImage: Boolean): Long = if (listening && hasImage) LOOK_POLL_MS else LOOK_IDLE_POLL_MS

    /**
     * The black bands of [cover] as rectangles of the [w]×[h] composition area in GL pixels (the origin at the bottom left), empty bands left out.
     */
    fun coverRects(cover: FrameFit.Cover, w: Int = DashGlass.FRAME_W, h: Int = DashGlass.FRAME_H): List<RectPx> = buildList {
        if (cover.top > 0) add(RectPx(0, h - cover.top, w, cover.top))
        if (cover.bottom > 0) add(RectPx(0, 0, w, cover.bottom))
        if (cover.left > 0) add(RectPx(0, 0, cover.left, h))
        if (cover.right > 0) add(RectPx(w - cover.right, 0, cover.right, h))
    }

    /** The edges of an overlay on a [areaW]×[areaH] output in OpenGL's -1..1 coordinates (y up). */
    data class Quad(val left: Float, val right: Float, val top: Float, val bottom: Float)

    /**
     * An overlay [box] (pixels from the top left of the output, its size the overlay's) on a [areaW]×[areaH] output (1:1: the pixel is the output's own, so a
     * 528×304 keeps every overlay at the pixel it has in the dash's 526×300 frame).
     */
    fun overlayQuad(box: RectPx, areaW: Int, areaH: Int): Quad = Quad(
        left = box.x.toFloat() / areaW * 2f - 1f,
        right = box.right.toFloat() / areaW * 2f - 1f,
        top = 1f - box.y.toFloat() / areaH * 2f,
        bottom = 1f - box.bottom.toFloat() / areaH * 2f,
    )

    /**
     * A rectangle of the source picture in texture coordinates: `u = offsetU + s × scaleU`, `v = offsetV + t ×
     * scaleV`, for s and t running 0..1 across the drawn quad, left to right and BOTTOM to top.
     */
    data class TexWindow(val offsetU: Float, val offsetV: Float, val scaleU: Float, val scaleV: Float)

    /**
     * Where [source] (pixels, rows counted from the top) sits in a [frameW]×[frameH] picture, in texture
     * coordinates. Texture rows are counted from the bottom, hence the flip of the vertical offset.
     */
    fun texWindow(source: RectPx, frameW: Int, frameH: Int): TexWindow = TexWindow(
        offsetU = source.x.toFloat() / frameW,
        offsetV = (frameH - source.bottom).toFloat() / frameH,
        scaleU = source.w.toFloat() / frameW,
        scaleV = source.h.toFloat() / frameH,
    )

    /**
     * Where Android Auto's whole [sourceW]×[sourceH] picture goes on the phone's preview, a [canvasW]×[canvasH]
     * surface: as big as fits, centred, on black. Centred, so the same rectangle in
     * OpenGL coordinates. Nothing with no surface yet.
     */
    fun previewViewport(sourceW: Int, sourceH: Int, canvasW: Int, canvasH: Int): RectPx {
        if (minOf(sourceW, sourceH, canvasW, canvasH) <= 0) return RectPx(0, 0, 0, 0)
        val scale = minOf(canvasW.toDouble() / sourceW, canvasH.toDouble() / sourceH)
        val w = Math.round(sourceW * scale).toInt()
        val h = Math.round(sourceH * scale).toInt()
        return RectPx((canvasW - w) / 2, (canvasH - h) / 2, w, h)
    }

    /**
     * The canvas the preview is drawn for: the size the surface was told to be ([toldW]x[toldH], what the screen reported at its last change), or, for a picture with a usable rectangle of its own
     * ([withContent]: the full screen of the pod mode) and when the surface's own buffer says another size ([real]), that one. The screen's surface changes size in quick steps (a bar that comes and goes:
     * 1080x2295, 1080x2190, 1080x2295) and a picture laid out for a size the buffer no longer has is cut at the bottom, where Android Auto's row of icons is; laid out for the buffer it is whole, and the last
     * size always wins. The dash's preview (no usable rectangle) is as it always was.
     */
    fun previewCanvas(toldW: Int, toldH: Int, real: Pair<Int, Int>?, withContent: Boolean): Pair<Int, Int> {
        val known = real?.takeIf { minOf(it.first, it.second) > 0 }
        return if (withContent && known != null) known else toldW to toldH
    }

    /**
     * What the preview draws and on what canvas, for a picture of the [source] size on a surface told to be the [told] size. With no [content] (the dash's preview) it is what it always was, the told size and
     * the whole picture, and [probe] (the surface's own buffer size) is NEVER asked; with a [content] the canvas is the buffer's when [probe] knows it ([previewCanvas]).
     */
    fun previewLayout(source: Pair<Int, Int>, told: Pair<Int, Int>, content: RectPx?, probe: () -> Pair<Int, Int>?): PreviewLayout {
        if (content == null) return PreviewLayout(told.first, told.second, previewDraw(source.first, source.second, told.first, told.second, null))
        val canvas = previewCanvas(told.first, told.second, probe(), withContent = true)
        return PreviewLayout(canvas.first, canvas.second, previewDraw(source.first, source.second, canvas.first, canvas.second, content))
    }

    /** The canvas the preview is drawn for and what is drawn on it ([previewLayout]). */
    data class PreviewLayout(val canvasW: Int, val canvasH: Int, val draw: PreviewDraw)

    /** What the phone's preview draws: the [window] of the picture, into the [viewport] of the surface. */
    data class PreviewDraw(val window: TexWindow, val viewport: RectPx)

    /** The window of the whole picture: what the preview of the dash's mode always draws. */
    val WHOLE_WINDOW = TexWindow(0f, 0f, 1f, 1f)

    /**
     * What the phone's preview draws for a [sourceW]×[sourceH] picture on a [canvasW]×[canvasH] surface. With no [content] it is the whole picture, as big as fits, centred (the dash's mode, as it has always been).
     * With a [content] (the usable rectangle of the frame, in the frame's pixels: the Tripper Pod's full screen) it is only that rectangle, as big as fits and centred: the margin that Android Auto left
     * around its screen is cut off equally on both sides, so the screen fills the surface when the surface has the shape the margin was made for.
     */
    fun previewDraw(sourceW: Int, sourceH: Int, canvasW: Int, canvasH: Int, content: RectPx? = null): PreviewDraw {
        if (content == null) return PreviewDraw(WHOLE_WINDOW, previewViewport(sourceW, sourceH, canvasW, canvasH))
        return PreviewDraw(texWindow(content, sourceW, sourceH), previewViewport(content.w, content.h, canvasW, canvasH))
    }

    /**
     * What the web viewers' encoder is drawn from: the whole picture (the dash mode, as it always was) or, with a [content] (the usable rectangle of the frame, in the frame's pixels: the Tripper
     * Pod's picture), only that rectangle, so the browser shows what the full screen shows.
     */
    fun webWindow(sourceW: Int, sourceH: Int, content: RectPx?): TexWindow =
        if (content == null || minOf(sourceW, sourceH, content.w, content.h) <= 0) WHOLE_WINDOW else texWindow(content, sourceW, sourceH)

    /** [dest] (rows counted from the top of the dash's frame) as an OpenGL viewport: rows counted from the bottom. */
    fun viewport(dest: RectPx, frameH: Int = DashGlass.FRAME_H): RectPx = RectPx(dest.x, frameH - dest.bottom, dest.w, dest.h)

    /**
     * The time stamped on a frame: the video clock [ptsMs] in whole milliseconds, and always later than
     * [previousStampMs]. The encoder drops a frame whose time is not after the one before.
     */
    fun stamp(previousStampMs: Long, ptsMs: Double): Long = maxOf(previousStampMs + 1, ptsMs.toLong())
}
