package com.reau.app.card.motion

import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException

/** A picture ready for the pack: the bytes of a JPEG of [width]×[height]. */
class MotionPicture(val jpeg: ByteArray, val width: Int, val height: Int)

/** An opaque picture ([w]×[h], ARGB) placed and made into a JPEG. */
fun interface MotionEncoder {
    fun picture(pixels: IntArray, w: Int, h: Int): MotionPicture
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
    fun frameMs(sourceUs: Long): Int = ((sourceUs.coerceIn(0L, SLOWEST_MS * 1000L) + 999) / 1000).toInt().coerceIn(MotionLimits.leastMs, SLOWEST_MS)

    /** The usual time between the pictures whose times are [timesUs], in any order (a video's come in the order they are decoded); 0 with fewer than two. */
    fun usualUs(timesUs: List<Long>): Long {
        val gaps = timesUs.sorted().zipWithNext { a, b -> b - a }.filter { it > 0 }.sorted()
        return if (gaps.isEmpty()) 0L else gaps[gaps.size / 2]
    }
}

/** One reading of a moving picture: it writes [part], the excerpt that starts [startUs] into the source and lasts [lengthUs]. */
internal class MotionRun(
    val part: File,
    val watch: MotionWatch,
    cut: MotionCut,
    /** The longest side of a picture on its way to being placed. */
    val maxSide: Int = MotionLimits.MAX_SIDE,
    /** Set when the piece is only watched: the pictures go here at their instants and nothing is written. */
    val live: LivePictures? = null,
) {
    val startUs = cut.startMs.coerceIn(0L, FAR_MS) * 1000
    val lengthUs = cut.lengthMs.coerceIn(0L, MotionLimits.MAX_MS) * 1000

    /**
     * The sink of a source [durationUs] long (0: not known), written in [file]. Its step is [frameMs], or half the excerpt when that is less: a short excerpt of a slow source still gives
     * the two pictures that make it a moving one, and is not taken for a photo.
     */
    fun sink(frameMs: Int, durationUs: Long, file: File = part): MotionSink {
        val expectedUs = if (durationUs > startUs) minOf(lengthUs, durationUs - startUs) else lengthUs
        val half = (expectedUs / 2000).toInt().coerceAtLeast(MotionLimits.leastMs)
        return MotionSink(file, minOf(frameMs, half), lengthUs, expectedUs, live)
    }

    /** Refuses an excerpt that starts where a source [durationUs] long (0: not known) has already ended. */
    fun startsWithin(durationUs: Long) {
        if (durationUs > 0 && startUs >= durationUs) throw WallpaperFailure(WallpaperProblem.UNSUPPORTED)
    }

    /**
     * Whether a reading that [stopped] on its way (a failure, not the end of the file) kept much less than a source [durationUs] long (0: not known) has of the excerpt: [kept] pictures,
     * [frameMs] apart. A source that ends before the excerpt does is not one that fell short, and neither is a reading that reached the end, however long its last picture stays.
     */
    fun fellShort(stopped: Boolean, durationUs: Long, kept: Int, frameMs: Int): Boolean =
        stopped && durationUs > startUs && minOf(lengthUs, durationUs - startUs) - kept * frameMs * 1000L > SHORT_BY_US

    private companion object {
        /** More than this missing is told. */
        const val SHORT_BY_US = 2_000_000L

        /** No source is this long: a start past it is only kept from running over. */
        const val FAR_MS = 1_000_000_000L
    }
}

/**
 * The pack being written, sampled by time: the picture number k is the one on the screen at k × [frameMs] after the excerpt's start, for [lengthUs]. Written in [file], a file of this
 * class's own; only [keep] leaves it there. [expectedUs] is how long it is thought to be, for the progress.
 */
internal class MotionSink(
    val file: File,
    val frameMs: Int,
    lengthUs: Long = MAX_US,
    expectedUs: Long = lengthUs,
    private val live: LivePictures? = null,
) : Closeable {
    private var writer: MotionPack.Writer? = null
    private var kept = false
    private val frameUs = frameMs * 1000L
    private val most = slots(lengthUs)
    private val wanted = slots(expectedUs).coerceAtLeast(1)

    var count = 0
        private set

    /** The size of the pictures kept: the one the first came with, which all the others must have. */
    var width = 0
        private set
    var height = 0
        private set

    /** No more pictures go in: the excerpt is covered. */
    val full: Boolean get() = count >= most

    /** How far the pack is, 0 to 99. */
    val percent: Int get() = minOf(99, count * 99 / wanted)

    /** Whether a picture on the screen until [endUs] would go in. */
    fun wants(endUs: Long): Boolean = !full && count * frameUs < endUs

    /** How many pictures start within [us]. */
    private fun slots(us: Long): Int = minOf(MotionLimits.maxFrames(frameMs).toLong(), (minOf(us, MAX_US).coerceAtLeast(0) + frameUs - 1) / frameUs).toInt()

    /**
     * A picture is on the screen until [endUs] (microseconds after the excerpt's start; before it, nothing goes in): it goes in for each instant it covers, and is only made if it
     * covers one.
     */
    fun until(endUs: Long, picture: () -> MotionPicture) {
        if (!wants(endUs) || skips(endUs)) return
        if (live != null) return watched(live, endUs, picture())
        val made = picture()
        if (count == 0) {
            width = made.width
            height = made.height
        }
        // Every picture of a pack has one size: a placing that gives another has not drawn what it should.
        if (made.width != width || made.height != height) throw WallpaperFailure(WallpaperProblem.DRAW_FAILED)
        try {
            val out = writer ?: MotionPack.Writer(file, frameMs).also { writer = it }
            while (!full && count * frameUs < endUs) {
                out.add(made.jpeg)
                count++
            }
        } catch (e: IOException) {
            throw WallpaperFailure(WallpaperProblem.NO_ROOM, e)
        }
    }

    /**
     * Only while watching ([LivePictures]): whether the picture on the screen until [endUs] is passed over because its time is over; its instants are counted all the same. For a reader that
     * has work to do before [until].
     */
    fun skips(endUs: Long): Boolean {
        if (live == null || !wants(endUs) || !live.drops(startedBy(endUs) * frameUs)) return false
        count = startedBy(endUs)
        return true
    }

    /** How many pictures of the pack start before [endUs]. */
    private fun startedBy(endUs: Long): Int = minOf(most.toLong(), (endUs + frameUs - 1) / frameUs).toInt()

    private fun watched(live: LivePictures, endUs: Long, made: MotionPicture) {
        val after = startedBy(endUs)
        live.show(count * frameUs, after * frameUs, made.jpeg)
        count = after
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
    }
}
