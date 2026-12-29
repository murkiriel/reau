package com.reau.app.card.motion

import android.graphics.Bitmap
import com.reau.app.dash.DashConfig
import com.reau.app.dash.DashTrial
import com.reau.app.dash.DashTrials
import java.io.File

/**
 * A moving wallpaper (a video, a GIF, an animated WebP or PNG) is turned, once, when the rider chooses it, into a [MotionPack]: still pictures at an even pace, already placed on the dash's
 * picture. The ride only shows pictures that are ready: no video decoder runs with the dash. The numbers here are what every part of it agrees on.
 */
object MotionLimits {
    /** The most pictures a second kept of a moving wallpaper: the pace of its stream to the dash (the owner's choice, 26/12/2026); a source with fewer keeps its own. */
    const val FPS = DashConfig.PROFILE_FULL_FPS
    const val FRAME_MS = 1000 / FPS

    /** The longest excerpt kept of a video. */
    const val MAX_MS = 60_000L
    const val MAX_FRAMES = (MAX_MS / FRAME_MS).toInt()

    /** The least step of now: [FRAME_MS], or 125 ms (8 pictures a second) while the Dev build's trial [DashTrial.FPS_8] is on. */
    val leastMs: Int get() = if (DashTrials.on(DashTrial.FPS_8)) 1000 / DashConfig.TRIAL_FULL_FPS else FRAME_MS

    /** The most pictures of a pack whose step is [frameMs]: [MAX_FRAMES], or a whole minute of a quicker one. */
    fun maxFrames(frameMs: Int): Int = (MAX_MS / minOf(frameMs, FRAME_MS)).toInt()

    /** The step of the packs made before, at 12 pictures a second: they are on riders' phones and must go on opening. */
    private const val EARLIER_FRAME_MS = 1000 / 12

    /** The most pictures a pack may have and still be read: a whole minute of an earlier one. */
    const val MAX_READ_FRAMES = (MAX_MS / EARLIER_FRAME_MS).toInt()

    /** The longest side of a picture on its way through memory, before it is placed: twice the frame's width. What is kept is what the placing gives, at its size. */
    const val MAX_SIDE = 1052

    /** The most bytes copied from the rider's file. */
    const val MAX_SOURCE_BYTES = 2L * 1024 * 1024 * 1024
}

/** The excerpt the rider chose: from [startMs], [lengthMs] long. One that runs past the end is shortened. */
data class MotionCut(val startMs: Long = 0L, val lengthMs: Long = MotionLimits.MAX_MS)

/** A moving picture before it is turned into a pack: [width] and [height] upright, with square pixels. [durationMs]: 0 when the file does not say. */
data class MotionProbe(val mime: String, val width: Int, val height: Int, val durationMs: Long)

/** What was read and kept of a moving picture. [cut]: some of it was left out of the excerpt. [route]: which reader did it, for the ride log.
 * [shorter]: the reading stopped on its way and kept much less than the file has of the excerpt ([MotionRun.fellShort]), which the rider is told. */
data class MotionInfo(
    val mime: String, val width: Int, val height: Int, val keptW: Int, val keptH: Int, val frames: Int, val cut: Boolean, val route: String,
    val shorter: Boolean = false,
)

/**
 * Reads a moving picture. The only part that needs the phone's decoders; the store and its tests take a fake one. [source] is a file of REau's own, always seekable. A
 * [com.reau.app.card.WallpaperFailure] says why it cannot be read.
 */
interface MotionDecoder {
    /** What [source] is; null when it is a still picture. Quick. */
    fun probe(source: File): MotionProbe?

    /** The picture on the screen [atMs] after the start, upright, its longest side [maxSide] at most; the caller's own. Null when it did not come. Quick. */
    fun picture(source: File, atMs: Long, maxSide: Int): Bitmap?

    /**
     * Turns the excerpt [cut] of [source] into the pack [pack]: upright, no sound, transparency over black, [MotionLimits.FRAME_MS] or more apart, at most
     * [MotionLimits.MAX_FRAMES]. Each picture to be kept goes, upright and at most [MotionLimits.MAX_SIDE] long, to [place], and what it gives back is what is kept, all of one
     * size (it may give back the same bitmap). Null when it is a still picture (or fewer than two pictures come out), nothing written: the caller goes on as with a photo. [cancelled] is looked at
     * between pictures; when it is true it stops and throws a [java.util.concurrent.CancellationException]. [progress] goes from 0 to 100.
     */
    @Suppress("LongParameterList") // the file, where to, what of it and how, and who is waiting: each is its own thing
    fun decode(source: File, pack: File, cut: MotionCut, place: (Bitmap) -> Bitmap, cancelled: () -> Boolean, progress: (Int) -> Unit): MotionInfo?
}
