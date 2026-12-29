package com.reau.app.trips

import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/** A video being written by one encoder: [shoot] each frame in its order, then [finish]; [close] lets go of the encoder, however it went. */
internal interface TripTake : AutoCloseable {
    /** Draws the frame and hands it over; [wanted] is asked while the encoder is waited for. */
    fun shoot(frame: Int, wanted: () -> Unit)

    fun finish()
}

/** The file of the video could not be written: another size, or another encoder, would do no better. */
internal class TripFileFailed(cause: Throwable) : Exception(cause)

/** One encoder of the phone that may make the video, [wide] pixels of standing picture. */
internal interface TripCamera {
    val wide: Int

    fun open(file: File): TripTake
}

/**
 * No more than so many frames of a video are made in a second of the clock: the phone is left with room for the projection, and the encoder sees times near the ones that the file says. The wait is in short
 * [sleep]s, so that a video that is not wanted any more is left at once.
 *
 * While REau projects, the video has the same size and the same encoders, and only goes slower. The sum, in blocks of 16 by 16 pixels a second, against the 244800 that a modest chip declares for its video
 * core: Android Auto's picture (800x480, 1500 blocks, 30 a second) is encoded and then decoded on the phone, 90000; the dash's (528x304, 627 blocks, 8 a second at the most) is 5016. The video is given at most
 * about a quarter of the whole: 720x1280 (3600 blocks) at 15 frames a second is 54000, 149016 in all (61%); Full HD (8160 blocks, its 1080 counted as 68 blocks) at 7 is 57120, 152136 in all (62%). What is
 * not in the sum takes more: the page that a browser watches (45000 at the most). A declared limit is not a measure of what a phone does with the projection on: that is still to be measured.
 */
internal class TripTempo(private val nanos: () -> Long = System::nanoTime, private val sleep: (Long) -> Unit = Thread::sleep) {
    private var last: Long? = null

    /** Waits until the next frame may be made, asking [wanted] on the way; [large] is a video in Full HD. */
    fun await(projecting: Boolean, large: Boolean = false, wanted: () -> Unit) {
        val fps = when {
            !projecting -> FPS_ALONE
            large -> FPS_PROJECTING_LARGE
            else -> FPS_PROJECTING
        }
        val apart = TimeUnit.SECONDS.toNanos(1) / fps
        val due = last?.plus(apart)
        while (due != null && nanos() < due) {
            // The time may have come while [wanted] was asked: a sleep of less than nothing throws, and would pass for an encoder that failed.
            wanted()
            sleep((TimeUnit.NANOSECONDS.toMillis(due - nanos()) + 1).coerceIn(1, SLICE_MS))
        }
        last = nanos()
    }

    private companion object {
        const val FPS_ALONE = 30
        const val FPS_PROJECTING = 15
        const val FPS_PROJECTING_LARGE = 7
        const val SLICE_MS = 10L
    }
}

/**
 * With more than [room] pictures still in the encoder, what it has ready is taken ([drain], which waits a little for it) before another is drawn: with no room left for one more, the phone's own call that hands it
 * over does not come back, and a video could not be given up there.
 *
 * An encoder may keep more than [MOST_BEHIND] pictures until it is given more, or lose one: after [PATIENCE_NS] with nothing out, what it has is taken for what it keeps, and one more is drawn. It fails, for the next
 * encoder to be tried, when [MOST_DRY] such waits go by with nothing out in between.
 */
internal class TripBacklog(private val behind: () -> Int, private val drain: () -> Unit, private val nanos: () -> Long = System::nanoTime) {
    private var room = MOST_BEHIND
    private var dry = 0

    fun catchUp(wanted: () -> Unit) {
        var left = behind()
        // With no more in it than there was room for, something came out since the last wait that brought nothing.
        if (left <= room) dry = 0
        var since = nanos()
        while (left > room) {
            wanted()
            drain()
            val now = behind()
            if (now < left) {
                since = nanos()
                dry = 0
            }
            left = now
            if (left > room && nanos() - since >= PATIENCE_NS) {
                check(++dry < MOST_DRY)
                room = left
            }
        }
    }

    private companion object {
        const val MOST_BEHIND = 6
        const val MOST_DRY = 5
        val PATIENCE_NS = TimeUnit.SECONDS.toNanos(2)
    }
}

/** Runs [block] on a thread of its own and waits for it; [lower] is run there first, and what it gives, at the end. What [block] throws comes out here. */
internal fun <T> onOwnThread(lower: () -> () -> Unit, block: () -> T): T {
    var result: Result<T>? = null
    val work = Runnable {
        result = runCatching {
            val restore = lower()
            try {
                block()
            } finally {
                restore()
            }
        }
    }
    val thread = Thread(work, "trip-video")
    thread.start()
    thread.join()
    return checkNotNull(result).getOrThrow()
}

/**
 * Has the [frames] of a video written by the first of the [cameras] that can, one frame at a time. REau on changes nothing of which is used, nor does it begin the video again: it only has it made more slowly
 * ([TripTempo]), read anew for each frame.
 */
internal class TripVideoMaker(
    private val cameras: List<TripCamera>, private val projecting: () -> Boolean, private val frames: Int = TripReel.FRAMES,
    private val tempo: TripTempo = TripTempo(),
) {
    /**
     * Writes the video in [file] and gives the camera that did; null when none did, and no file is left. What [alive] throws, for one that is not wanted any more, goes out of here. [progress] is told how much
     * is made, in hundredths.
     *
     * Each try that fails is followed by the next, but for two things: a video takes long, so no more than [MOST_LATE] tries may fail after pictures were written, their end included, and no more than
     * [MOST_LATE_LARGE] of those in Full HD, which have a count of their own; and when it is the file that failed ([TripFileFailed]), none follows.
     */
    fun make(file: File, alive: () -> Unit, progress: (Int) -> Unit): TripCamera? {
        var late = 0
        var lateLarge = 0
        var end = TripTry.NEXT
        var by: TripCamera? = null
        val left = cameras.iterator()
        while (end.goesOn && late < MOST_LATE && left.hasNext()) {
            val camera = left.next()
            val large = camera.wide > TripEncoder.WIDE
            if (large && lateLarge == MOST_LATE_LARGE) continue
            end = made(camera, file, alive, progress)
            if (end == TripTry.LATE) {
                if (large) lateLarge++ else late++
            }
            by = camera
        }
        return by.takeIf { end == TripTry.MADE }
    }

    @Suppress("TooGenericExceptionCaught") // an encoder fails by many kinds of exception: the next one is tried
    private fun made(camera: TripCamera, file: File, alive: () -> Unit, progress: (Int) -> Unit): TripTry {
        var stopped: Throwable? = null
        fun wanted() = runCatching(alive).onFailure { stopped = it }.getOrThrow()
        val gone = TripGone()
        return try {
            camera.open(file).use { take -> shootAll(take, camera.wide > TripEncoder.WIDE, gone, ::wanted, progress) }
            TripTry.MADE
        } catch (e: CancellationException) {
            file.delete()
            throw e
        } catch (ignored: TripFileFailed) {
            file.delete()
            TripTry.HOPELESS
        } catch (e: Exception) {
            file.delete()
            if (e === stopped) throw e
            if (gone.shot) TripTry.LATE else TripTry.NEXT
        }
    }

    private fun shootAll(take: TripTake, large: Boolean, gone: TripGone, wanted: () -> Unit, progress: (Int) -> Unit) {
        for (frame in 0 until frames) {
            wanted()
            tempo.await(projecting(), large, wanted)
            take.shoot(frame, wanted)
            gone.shot = true
            progress(frame * WHOLE / frames)
        }
        take.finish()
        wanted()
    }

    /** How far a try went: whether a picture was written. */
    private class TripGone(var shot: Boolean = false)

    /** How a try ended: [LATE] failed with pictures already written, [HOPELESS] by the file. */
    private enum class TripTry(val goesOn: Boolean) { MADE(false), NEXT(true), LATE(true), HOPELESS(false) }

    private companion object {
        const val WHOLE = 100
        const val MOST_LATE = 3
        const val MOST_LATE_LARGE = 2
    }
}
