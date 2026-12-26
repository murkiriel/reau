package com.reau.app.card.motion

import java.io.File

/** An animated PNG, composed frame after frame as [Animations] does a WebP; only the decoding of its still pictures is the phone's. */
internal object PngAnimation {
    /** Null when the PNG is a still picture. */
    fun times(source: File, watch: MotionWatch? = null): Animations.Times? = ApngContainer(source).use { png ->
        val delays = Animations.delays(watch) { png.next()?.delayMs }
        if (delays.size < 2) null else Animations.Times(png.width, png.height, delays)
    }

    fun screen(source: File, pixels: Animations.WebpPixels): MotionScreen = PngScreen(ApngContainer(source), pixels)

    fun read(source: File, encoder: MotionEncoder, run: MotionRun, pixels: Animations.WebpPixels): MotionInfo? {
        val times = times(source, run.watch) ?: return null
        return screen(source, pixels).use { Animations.pack(it, "apng", times, encoder, run) }
    }
}

private class PngScreen(private val png: ApngContainer, private val pixels: Animations.WebpPixels) : MotionScreen {
    override val width = png.width
    override val height = png.height
    override val canvas = IntArray(png.width * png.height)
    private var last: ApngContainer.Frame? = null

    /** What was under the last frame, when it asked to be taken back off. */
    private var under: IntArray? = null

    override fun next(): Int? {
        val frame = png.next()
        // A frame that does not open ends the reading: what came before it stands.
        val drawn = frame?.let { pixels.of(it.png, it.area.width, it.area.height) }
        if (frame == null || drawn == null) return null
        leave()
        // On the first frame there is nothing to take back to: it is cleared.
        under = if (frame.dispose != ApngContainer.RESTORE || last == null) null else saved(frame.area)
        paint(canvas, width, frame.area, drawn, frame.blend)
        last = frame
        return frame.delayMs
    }

    /** Leaves the last frame as it asked, only now that there is another to draw: the last one stays. */
    private fun leave() {
        val frame = last?.takeIf { it.dispose != ApngContainer.KEEP } ?: return
        val area = frame.area
        val before = under
        for (row in 0 until area.height) {
            val from = (area.y + row) * width + area.x
            if (before == null) canvas.fill(0, from, from + area.width) else before.copyInto(canvas, from, row * area.width, (row + 1) * area.width)
        }
    }

    private fun saved(area: MotionArea): IntArray = IntArray(area.width * area.height).also { copy ->
        for (row in 0 until area.height) {
            val from = (area.y + row) * width + area.x
            canvas.copyInto(copy, row * area.width, from, from + area.width)
        }
    }

    override fun close() = png.close()
}
