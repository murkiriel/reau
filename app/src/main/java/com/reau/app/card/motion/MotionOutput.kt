package com.reau.app.card.motion

import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException

/** An opaque picture ([w]×[h], ARGB) as the bytes of a JPEG of [quality]. */
fun interface MotionEncoder {
    fun jpeg(pixels: IntArray, w: Int, h: Int, quality: Int): ByteArray
}

/** Who is waiting for the pictures: whether it gave up, and how far it is (0 to 100, never backwards). */
class MotionWatch(private val cancelled: () -> Boolean, private val progress: (Int) -> Unit) {
    private var said = -1

    fun check() {
        if (cancelled()) throw CancellationException("the reading of the moving picture was cancelled")
    }

    fun at(percent: Int) {
        val p = percent.coerceIn(0, 100)
        if (p > said) {
            said = p
            progress(p)
        }
    }
}

/** The step of a pack: the source's own pace, up to [MotionLimits.FPS] pictures a second and down to one. */
object MotionPace {
    private const val SLOWEST_MS = 1000

    /** The step for a source whose pictures usually stay [sourceUs] microseconds (0 or less: not known). Rounded up, so a source slower than the most does not come out doubled. */
    fun frameMs(sourceUs: Long): Int = ((sourceUs.coerceIn(0L, SLOWEST_MS * 1000L) + 999) / 1000).toInt().coerceIn(MotionLimits.FRAME_MS, SLOWEST_MS)

    /** The usual time between the pictures whose times are [timesUs], in any order (a video's come in the order they are decoded); 0 with fewer than two. */
    fun usualUs(timesUs: List<Long>): Long {
        val gaps = timesUs.sorted().zipWithNext { a, b -> b - a }.filter { it > 0 }.sorted()
        return if (gaps.isEmpty()) 0L else gaps[gaps.size / 2]
    }
}

/** One try at reading a moving picture: [part] is the file it writes, its pictures at most [maxSide] long; with [mayShrink] there is a smaller size left to try. */
internal class MotionRun(val part: File, val watch: MotionWatch, val maxSide: Int = MotionLimits.MAX_SIDE, val mayShrink: Boolean = false) {
    fun sink(frameMs: Int, expected: Int, file: File = part) = MotionSink(file, frameMs, expected, mayShrink)

    companion object {
        private val SIDES = intArrayOf(MotionLimits.MAX_SIDE, 788, 592)

        /** [read] at the largest size, then smaller while its pictures do not fit the pack's room. */
        fun <T> atSizes(part: File, watch: MotionWatch, read: (MotionRun) -> T): T {
            for (i in 0 until SIDES.lastIndex) {
                try {
                    return read(MotionRun(part, watch, SIDES[i], mayShrink = true))
                } catch (_: MotionTooHeavy) {
                    // Again, smaller.
                }
            }
            return read(MotionRun(part, watch, SIDES.last()))
        }
    }
}

/** The pictures grew past the pack's room: they are read again, smaller. */
internal class MotionTooHeavy : RuntimeException()

/**
 * The pack being written, sampled by time: the picture number k is the one on the screen at k × [frameMs] after the first. Written in [file], a file of this class's own; only [keep]
 * leaves it there. [expected] pictures share [MotionSink.BUDGET_BYTES]: a heavy one loses quality, and with [mayShrink] a pack that still grows past it is given up ([MotionTooHeavy]).
 */
internal class MotionSink(val file: File, val frameMs: Int, expected: Int = 0, private val mayShrink: Boolean = false) : Closeable {
    private var writer: MotionPack.Writer? = null
    private var kept = false
    private var bytes = 0L
    private var step = 0
    private val frameUs = frameMs * 1000L

    /** The most pictures of this pace that start before [MotionLimits.MAX_MS]. */
    private val most = minOf(MotionLimits.MAX_FRAMES.toLong(), (MAX_US + frameUs - 1) / frameUs).toInt()
    private val wanted = if (expected in 1..most) expected else most
    private val share = BUDGET_BYTES / wanted

    var count = 0
        private set

    /** No more pictures go in: what is left of the file is past [MotionLimits.MAX_MS]. */
    val full: Boolean get() = count >= most

    /** How far the pack is, 0 to 99. */
    val percent: Int get() = minOf(99, count * 99 / wanted)

    /** A picture is on the screen until [endUs] (microseconds after the first one): it goes in for each instant it covers, and is only made if it covers one. */
    fun until(endUs: Long, picture: (quality: Int) -> ByteArray) {
        if (full || count * frameUs >= endUs) return
        var jpeg = picture(QUALITIES[step])
        while (jpeg.size > share && step < QUALITIES.lastIndex) jpeg = picture(QUALITIES[++step])
        try {
            val out = writer ?: MotionPack.Writer(file, frameMs).also { writer = it }
            while (!full && count * frameUs < endUs) {
                out.add(jpeg)
                count++
                bytes += jpeg.size
            }
        } catch (e: IOException) {
            throw WallpaperFailure(WallpaperProblem.NO_ROOM, e)
        }
        if (mayShrink && bytes > BUDGET_BYTES) throw MotionTooHeavy()
    }

    /** Makes the file whole; false, and no file, with fewer than two pictures. */
    fun keep(): Boolean {
        if (count < 2) return false
        try {
            writer?.run {
                finish()
                close()
            }
        } catch (e: IOException) {
            throw WallpaperFailure(WallpaperProblem.NO_ROOM, e)
        }
        kept = true
        return true
    }

    override fun close() {
        if (kept) return
        runCatching { writer?.close() }
        file.delete()
    }

    companion object {
        const val MAX_US = MotionLimits.MAX_MS * 1000L
        const val BUDGET_BYTES = 40L * 1024 * 1024
        private val QUALITIES = intArrayOf(88, 80, 70, 60, 50)
    }
}
