package com.reau.app.trips

import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** A video being written by one encoder: [shoot] each frame in its order, then [finish]; [close] lets go of the encoder, however it went. */
internal interface TripTake : AutoCloseable {
    fun shoot(frame: Int)

    fun finish()
}

/** One encoder of the phone that may make the video; [hardware] when it is one of those that the projection needs. */
internal interface TripCamera {
    val hardware: Boolean

    fun open(file: File): TripTake
}

/**
 * Has the [frames] of a video written by the first of the [cameras] that can, one frame at a time. While REau is [projecting], the hardware encoders are the projection's alone: none is opened, and one that was is let go
 * of as soon as the projection begins, and the video is begun again with the next.
 */
internal class TripVideoMaker(private val cameras: List<TripCamera>, private val projecting: () -> Boolean, private val frames: Int = TripReel.FRAMES) {
    /**
     * Writes the video in [file] and says whether it did; when it did not, no file is left. What [alive] throws, for one that is not wanted any more, goes out of here. [progress] is told how much is made, in
     * hundredths.
     */
    fun make(file: File, alive: () -> Unit, progress: (Int) -> Unit): Boolean {
        for (camera in cameras) {
            if (camera.hardware && projecting()) continue
            if (made(camera, file, alive, progress)) return true
        }
        return false
    }

    @Suppress("TooGenericExceptionCaught") // an encoder fails by many kinds of exception: the next one is tried
    private fun made(camera: TripCamera, file: File, alive: () -> Unit, progress: (Int) -> Unit): Boolean {
        var stopped: Throwable? = null
        fun wanted() = runCatching(alive).onFailure { stopped = it }.getOrThrow()
        return try {
            camera.open(file).use { take -> shootAll(take, camera.hardware, ::wanted, progress) }
        } catch (e: CancellationException) {
            file.delete()
            throw e
        } catch (e: Exception) {
            file.delete()
            if (e === stopped) throw e
            false
        }.also { if (!it) file.delete() }
    }

    /** False when it was left for the projection's sake. */
    private fun shootAll(take: TripTake, hardware: Boolean, wanted: () -> Unit, progress: (Int) -> Unit): Boolean {
        for (frame in 0 until frames) {
            wanted()
            if (hardware && projecting()) return false
            take.shoot(frame)
            progress(frame * WHOLE / frames)
        }
        take.finish()
        wanted()
        return true
    }

    private companion object {
        const val WHOLE = 100
    }
}
