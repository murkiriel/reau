package com.reau.app.card.motion

import java.io.File

/**
 * A moving wallpaper (a video, a GIF, an animated WebP) is turned, once, when the rider chooses it, into a [MotionPack]: still pictures at an even pace, sized for the editor. The ride only
 * shows pictures that are ready: no video decoder runs with the dash. The numbers here are what every part of it agrees on.
 */
object MotionLimits {
    /** The most pictures a second kept, and the most the dash is sent of a moving wallpaper (the owner's choice, 25/12/2026); a source with fewer keeps its own. */
    const val FPS = 12
    const val FRAME_MS = 1000 / FPS

    /** What is kept of a long video: its beginning. */
    const val MAX_MS = 30_000L
    const val MAX_FRAMES = (MAX_MS / FRAME_MS).toInt()

    /** The longest side of a kept picture: twice the frame's width, so the editor's zoom has something to show. */
    const val MAX_SIDE = 1052

    /** The most bytes copied from the rider's file. */
    const val MAX_SOURCE_BYTES = 2L * 1024 * 1024 * 1024
}

/** What was read and kept of a moving picture. [cut]: it was longer than [MotionLimits.MAX_MS] and only the beginning was kept. [route]: which reader did it, for the ride log. */
data class MotionInfo(val mime: String, val width: Int, val height: Int, val keptW: Int, val keptH: Int, val frames: Int, val cut: Boolean, val route: String)

/** Reads a moving picture. The only part that needs the phone's decoders; the store and its tests take a fake one. */
fun interface MotionDecoder {
    /**
     * Turns [source] (a file of REau's own, always seekable) into the pack [pack]: upright, no sound, transparency over black, [MotionLimits.FRAME_MS] apart, at most
     * [MotionLimits.MAX_FRAMES]. Null when it is a still picture (or fewer than two pictures come out), nothing written: the caller goes on as with a photo.
     * A [com.reau.app.card.WallpaperFailure] says why it cannot be read. [cancelled] is looked at between pictures; when it is true it stops and throws a
     * [java.util.concurrent.CancellationException]. [progress] goes from 0 to 100.
     */
    fun decode(source: File, pack: File, cancelled: () -> Boolean, progress: (Int) -> Unit): MotionInfo?
}
