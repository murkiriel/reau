package com.reau.app.trips

import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/** A video being written by one encoder: [shoot] each frame in its order, then [finish]; [close] lets go of the encoder, however it went. */
internal interface TripTake : AutoCloseable {
    fun shoot(frame: Int)

    fun finish()
}

/** The file of the video could not be written: another size, or another encoder, would do no better. */
internal class TripFileFailed(cause: Throwable) : Exception(cause)

/** One encoder of the phone that may make the video; [hardware] when it is one of those that the projection needs. */
internal interface TripCamera {
    val hardware: Boolean

    fun open(file: File): TripTake
}

/**
 * No more than so many frames of a video are made in a second of the clock: the phone is left with room for the projection, which on some phones encodes by software too, and the encoder sees times near the ones that the
 * file says. The wait is in short [sleep]s, so that a video that is not wanted any more is left at once.
 */
internal class TripTempo(private val nanos: () -> Long = System::nanoTime, private val sleep: (Long) -> Unit = Thread::sleep) {
    private var last: Long? = null

    /** Waits until the next frame may be made, asking [wanted] on the way. */
    fun await(projecting: Boolean, wanted: () -> Unit) {
        val apart = TimeUnit.SECONDS.toNanos(1) / if (projecting) FPS_PROJECTING else FPS_ALONE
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
        const val SLICE_MS = 10L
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
 * Has the [frames] of a video written by the first of the [cameras] that can, one frame at a time. While REau is [projecting], the hardware encoders are the projection's alone: none is opened, and one that was is let go
 * of as soon as the projection begins, and the video is begun again with the next.
 */
internal class TripVideoMaker(
    private val cameras: List<TripCamera>, private val projecting: () -> Boolean, private val frames: Int = TripReel.FRAMES,
    private val tempo: TripTempo = TripTempo(),
) {
    /**
     * Writes the video in [file] and says whether it did; when it did not, no file is left. What [alive] throws, for one that is not wanted any more, goes out of here. [progress] is told how much is made, in
     * hundredths.
     *
     * Each try that fails is followed by the next, but for two things: a video takes long, so no more than [MOST_LATE] tries may fail after pictures were written; and when it is the file that failed, at its end
     * or before, none follows.
     */
    fun make(file: File, alive: () -> Unit, progress: (Int) -> Unit): Boolean {
        var late = 0
        var end = TripTry.NEXT
        val left = cameras.iterator()
        while (end.goesOn && late < MOST_LATE && left.hasNext()) {
            val camera = left.next()
            if (camera.hardware && projecting()) continue
            end = made(camera, file, alive, progress)
            if (end == TripTry.LATE) late++
        }
        return end == TripTry.MADE
    }

    @Suppress("TooGenericExceptionCaught") // an encoder fails by many kinds of exception: the next one is tried
    private fun made(camera: TripCamera, file: File, alive: () -> Unit, progress: (Int) -> Unit): TripTry {
        var stopped: Throwable? = null
        fun wanted() = runCatching(alive).onFailure { stopped = it }.getOrThrow()
        val gone = TripGone()
        return try {
            val whole = camera.open(file).use { take -> shootAll(take, camera.hardware, gone, ::wanted, progress) }
            if (whole) TripTry.MADE else TripTry.NEXT.also { file.delete() }
        } catch (e: CancellationException) {
            file.delete()
            throw e
        } catch (ignored: TripFileFailed) {
            file.delete()
            TripTry.HOPELESS
        } catch (e: Exception) {
            file.delete()
            if (e === stopped) throw e
            when {
                gone.ending -> TripTry.HOPELESS
                gone.shot -> TripTry.LATE
                else -> TripTry.NEXT
            }
        }
    }

    /** False when it was left for the projection's sake. */
    private fun shootAll(take: TripTake, hardware: Boolean, gone: TripGone, wanted: () -> Unit, progress: (Int) -> Unit): Boolean {
        for (frame in 0 until frames) {
            wanted()
            tempo.await(projecting(), wanted)
            if (hardware && projecting()) return false
            take.shoot(frame)
            gone.shot = true
            progress(frame * WHOLE / frames)
        }
        gone.ending = true
        take.finish()
        wanted()
        return true
    }

    /** How far a try went: whether a picture was written, and whether the file was being ended. */
    private class TripGone(var shot: Boolean = false, var ending: Boolean = false)

    /** How a try ended: [LATE] failed with pictures already written, [HOPELESS] by the file. */
    private enum class TripTry(val goesOn: Boolean) { MADE(false), NEXT(true), LATE(true), HOPELESS(false) }

    private companion object {
        const val WHOLE = 100
        const val MOST_LATE = 3
    }
}
