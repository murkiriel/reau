package com.reau.app.card.motion

import java.io.File

/** A GIF and an animated WebP into the pack, frame after frame; only the decoding of a WebP's still pictures is the phone's ([WebpPixels]). */
internal object Animations {
    /** The pixels (ARGB, not premultiplied) of a still WebP of [width]×[height]; null when it does not open. */
    fun interface WebpPixels {
        fun of(webp: ByteArray, width: Int, height: Int): IntArray?
    }

    /** The screen of an animation as its frames are composed; [next] composes the next one and gives its time in milliseconds, or null at the end. */
    private interface Screen {
        val width: Int
        val canvas: IntArray
        fun next(): Int?
    }

    /** The pace of an animation: the step respects its shortest frame, and [pictures] is how many it gives. */
    private class Pace(delaysMs: List<Int>) {
        val frameMs = MotionPace.frameMs((delaysMs.minOrNull() ?: 0) * 1000L)
        val pictures = ((minOf(delaysMs.sumOf { it.toLong() }, MotionLimits.MAX_MS) + frameMs - 1) / frameMs).toInt()
    }

    /** The times of the frames that start within what is kept. */
    private fun delays(watch: MotionWatch, next: () -> Int?): List<Int> {
        val out = mutableListOf<Int>()
        var total = 0L
        while (total < MotionLimits.MAX_MS) {
            watch.check()
            val delay = next() ?: break
            out += delay
            total += delay
        }
        return out
    }

    fun gif(source: File, encoder: MotionEncoder, run: MotionRun): MotionInfo? {
        val pace = Pace(source.inputStream().buffered().use { input -> delays(run.watch, GifDecoder(input, timesOnly = true)::next) })
        return source.inputStream().buffered().use { input ->
            val gif = GifDecoder(input)
            val screen = object : Screen {
                override val width get() = gif.width
                override val canvas get() = gif.canvas
                override fun next() = gif.next()
            }
            pack(screen, "gif", pace, encoder, run)
        }
    }

    fun webp(source: File, encoder: MotionEncoder, run: MotionRun, pixels: WebpPixels): MotionInfo? {
        val pace = Pace(WebpContainer(source).use { webp -> delays(run.watch) { webp.next()?.delayMs } })
        return WebpContainer(source).use { webp ->
            if (webp.animated) pack(WebpScreen(webp, pixels), "webp", pace, encoder, run) else null
        }
    }

    private class WebpScreen(private val webp: WebpContainer, private val pixels: WebpPixels) : Screen {
        override val width = webp.width
        override val canvas = IntArray(webp.width * webp.height)
        private var last: WebpContainer.Frame? = null

        override fun next(): Int? {
            last?.takeIf { it.dispose }?.let(::clear)
            val frame = webp.next()
            // A frame that does not open ends the reading: what came before it stands.
            val drawn = frame?.let { pixels.of(it.webp, it.area.width, it.area.height) }
            return if (frame == null || drawn == null) {
                null
            } else {
                draw(frame, drawn)
                last = frame
                frame.delayMs
            }
        }

        private fun draw(frame: WebpContainer.Frame, drawn: IntArray) {
            val area = frame.area
            for (y in 0 until area.height) {
                for (x in 0 until area.width) {
                    val i = (area.y + y) * width + area.x + x
                    val top = drawn[y * area.width + x]
                    canvas[i] = if (frame.blend) over(top, canvas[i]) else top
                }
            }
        }

        private fun clear(frame: WebpContainer.Frame) {
            val area = frame.area
            for (y in area.y until area.y + area.height) canvas.fill(0, y * width + area.x, y * width + area.x + area.width)
        }
    }

    private fun pack(screen: Screen, format: String, pace: Pace, encoder: MotionEncoder, run: MotionRun): MotionInfo? =
        run.sink(pace.frameMs, pace.pictures).use { sink ->
            var endUs = 0L
            var decoded = 0L
            var cut = false
            var kept: MotionGeometry.Sizes? = null
            while (!cut) {
                run.watch.check()
                val delay = screen.next() ?: break
                cut = sink.full || decoded > MotionGeometry.MAX_DECODED_PIXELS
                if (!cut) {
                    val canvas = screen.canvas
                    val height = canvas.size / screen.width
                    decoded += canvas.size
                    val sizes = kept ?: MotionGeometry.sizes(screen.width, height, maxSide = run.maxSide).also { kept = it }
                    endUs += delay * 1000L
                    sink.until(endUs) { quality ->
                        encoder.jpeg(MotionGeometry.overBlack(canvas, screen.width, height, sizes.keptW, sizes.keptH), sizes.keptW, sizes.keptH, quality)
                    }
                    run.watch.at(sink.percent)
                }
            }
            val sizes = kept
            if (sizes == null || !sink.keep()) {
                null
            } else {
                val long = cut || endUs > MotionSink.MAX_US
                MotionInfo("image/$format", sizes.shownW, sizes.shownH, sizes.keptW, sizes.keptH, sink.count, long, format)
            }
        }

    /** [top] over [bottom], both not premultiplied. */
    fun over(top: Int, bottom: Int): Int {
        val a = top ushr 24
        val below = (bottom ushr 24) * (255 - a) / 255
        val out = a + below
        fun mix(shift: Int): Int = ((top shr shift and 0xFF) * a + (bottom shr shift and 0xFF) * below) / out
        return when (a) {
            255 -> top
            0 -> bottom
            else -> (out shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
        }
    }
}
