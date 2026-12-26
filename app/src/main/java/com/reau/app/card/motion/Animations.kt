package com.reau.app.card.motion

import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import java.io.Closeable
import java.io.File

/** The screen of an animation as its frames are composed: [next] composes the next one and gives its time in milliseconds, or null at the end. */
internal interface MotionScreen : Closeable {
    val width: Int
    val height: Int
    val canvas: IntArray
    fun next(): Int?
}

/** A GIF and an animated WebP (and, with [PngAnimation], an animated PNG), frame after frame; only the decoding of the still pictures of the last two is the phone's ([WebpPixels]). */
internal object Animations {
    /** The pixels (ARGB, not premultiplied) of a still WebP (or PNG) of [width]×[height]; null when it does not open. */
    fun interface WebpPixels {
        fun of(webp: ByteArray, width: Int, height: Int): IntArray?
    }

    /** The most frames counted: far more than any excerpt holds. */
    private const val MOST_COUNTED = 100_000

    /** An animation before it is composed: its size, and the time of each of its frames. */
    class Times(val width: Int, val height: Int, val delaysMs: List<Int>) {
        val totalMs = delaysMs.sumOf { it.toLong() }

        /** The step for the frames on the screen from [startMs] to [endMs]: it respects the shortest one. */
        fun frameMs(startMs: Long, endMs: Long): Int {
            var at = 0L
            var shortest = Int.MAX_VALUE
            for (delay in delaysMs) {
                if (at < endMs && at + delay > startMs) shortest = minOf(shortest, delay)
                at += delay
            }
            return MotionPace.frameMs(if (shortest == Int.MAX_VALUE) 0L else shortest * 1000L)
        }
    }

    fun delays(watch: MotionWatch?, next: () -> Int?): List<Int> {
        val out = mutableListOf<Int>()
        while (out.size < MOST_COUNTED) {
            watch?.check()
            out += next() ?: break
        }
        return out
    }

    /** Null when the GIF is a still picture. */
    fun gifTimes(source: File, watch: MotionWatch? = null): Times? = source.inputStream().buffered().use { input ->
        val gif = GifDecoder(input, timesOnly = true)
        val delays = delays(watch, gif::next)
        if (delays.size < 2) null else Times(gif.width, gif.height, delays)
    }

    /** Null when the WebP is a still picture. */
    fun webpTimes(source: File, watch: MotionWatch? = null): Times? = WebpContainer(source).use { webp ->
        val delays = delays(watch) { webp.next()?.delayMs }
        if (!webp.animated || delays.size < 2) null else Times(webp.width, webp.height, delays)
    }

    fun gifScreen(source: File): MotionScreen {
        val input = source.inputStream().buffered()
        val gif = try {
            GifDecoder(input)
        } catch (e: WallpaperFailure) {
            input.close()
            throw e
        }
        return object : MotionScreen {
            override val width get() = gif.width
            override val height get() = gif.height
            override val canvas get() = gif.canvas
            override fun next() = gif.next()
            override fun close() = input.close()
        }
    }

    fun webpScreen(source: File, pixels: WebpPixels): MotionScreen = WebpScreen(WebpContainer(source), pixels)

    fun gif(source: File, encoder: MotionEncoder, run: MotionRun): MotionInfo? {
        val times = gifTimes(source, run.watch) ?: return null
        return gifScreen(source).use { pack(it, "gif", times, encoder, run) }
    }

    fun webp(source: File, encoder: MotionEncoder, run: MotionRun, pixels: WebpPixels): MotionInfo? {
        val times = webpTimes(source, run.watch) ?: return null
        return webpScreen(source, pixels).use { pack(it, "webp", times, encoder, run) }
    }

    private class WebpScreen(private val webp: WebpContainer, private val pixels: WebpPixels) : MotionScreen {
        override val width = webp.width
        override val height = webp.height
        override val canvas = IntArray(webp.width * webp.height)
        private var last: WebpContainer.Frame? = null

        override fun next(): Int? {
            val frame = webp.next()
            // A frame that does not open ends the reading: what came before it stands.
            val drawn = frame?.let { pixels.of(it.webp, it.area.width, it.area.height) }
            return if (frame == null || drawn == null) {
                null
            } else {
                // The one before is only cleared when there is another to draw: the last one stays.
                last?.takeIf { it.dispose }?.let(::clear)
                paint(canvas, width, frame.area, drawn, frame.blend)
                last = frame
                frame.delayMs
            }
        }

        private fun clear(frame: WebpContainer.Frame) {
            val area = frame.area
            for (y in area.y until area.y + area.height) canvas.fill(0, y * width + area.x, y * width + area.x + area.width)
        }

        override fun close() = webp.close()
    }

    fun pack(screen: MotionScreen, format: String, times: Times, encoder: MotionEncoder, run: MotionRun): MotionInfo? {
        run.startsWithin(times.totalMs * 1000)
        val frameMs = times.frameMs(run.startUs / 1000, (run.startUs + run.lengthUs) / 1000)
        return run.sink(frameMs, times.totalMs * 1000).use { sink ->
            var endUs = 0L
            var decoded = 0L
            var cut = run.startUs > 0
            var sizes: MotionGeometry.Sizes? = null
            var delay = screen.next()
            while (delay != null) {
                run.watch.check()
                // Another frame, and no room or no work left for it: it is left out.
                if (sink.full || decoded > MotionGeometry.MAX_DECODED_PIXELS) {
                    cut = true
                    break
                }
                val canvas = screen.canvas
                decoded += canvas.size
                val fitted = sizes ?: MotionGeometry.sizes(screen.width, screen.height, maxSide = run.maxSide).also { sizes = it }
                endUs += delay * 1000L
                sink.until(endUs - run.startUs) {
                    encoder.picture(MotionGeometry.overBlack(canvas, screen.width, screen.height, fitted.keptW, fitted.keptH), fitted.keptW, fitted.keptH)
                }
                run.watch.at(sink.percent)
                delay = screen.next()
            }
            val fitted = sizes
            if (fitted == null || !sink.keep()) {
                null
            } else {
                val left = cut || endUs > run.startUs + run.lengthUs
                MotionInfo("image/$format", fitted.shownW, fitted.shownH, sink.width, sink.height, sink.count, left, format)
            }
        }
    }

    /**
     * Composes [screen] on, from the frame on it now ([shown]: its start and end, both 0 before the first), to the one on the screen [atMs] after the start; the last one when [atMs] is
     * past the end. Gives that frame's start and end.
     */
    fun advance(screen: MotionScreen, shown: Pair<Long, Long>, atMs: Long): Pair<Long, Long> {
        var (startMs, endMs) = shown
        var decoded = 0L
        while (endMs <= atMs && decoded <= MotionGeometry.MAX_DECODED_PIXELS) {
            val delay = screen.next() ?: break
            startMs = endMs
            endMs += delay
            decoded += screen.canvas.size
        }
        if (screen.canvas.isEmpty()) throw WallpaperFailure(WallpaperProblem.UNSUPPORTED)
        return startMs to endMs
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

/** The pixels [drawn] of a frame put on [canvas] at [area]; [blend]: over what is there, not in its place. */
internal fun paint(canvas: IntArray, width: Int, area: MotionArea, drawn: IntArray, blend: Boolean) {
    for (y in 0 until area.height) {
        for (x in 0 until area.width) {
            val i = (area.y + y) * width + area.x + x
            val top = drawn[y * area.width + x]
            canvas[i] = if (blend) Animations.over(top, canvas[i]) else top
        }
    }
}
