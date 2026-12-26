package com.reau.app.card

import com.reau.app.card.motion.MotionCut
import com.reau.app.card.motion.MotionLimits

/**
 * The piece of a video of [totalMs] the rider is choosing, from [startMs] to [endMs]: never shorter than [MIN_MS] nor longer than [MotionLimits.MAX_MS], and always inside the video. A
 * video no longer than the least is taken whole, and one whose length is not told ([totalMs] not above zero) from its beginning.
 */
data class WallpaperTrim(val startMs: Long, val endMs: Long, val totalMs: Long) {
    val lengthMs: Long get() = endMs - startMs

    /** Whether there is anything to choose. */
    val choosable: Boolean get() = totalMs > MIN_MS

    /** The start moved to [ms]: the end stays, unless the piece would get too short or too long, when it goes along. */
    fun withStart(ms: Long): WallpaperTrim {
        if (!choosable) return this
        val start = ms.coerceIn(0L, totalMs - MIN_MS)
        return copy(startMs = start, endMs = endMs.coerceIn(start + MIN_MS, minOf(totalMs, start + MotionLimits.MAX_MS)))
    }

    /** The end moved to [ms], as [withStart]. */
    fun withEnd(ms: Long): WallpaperTrim {
        if (!choosable) return this
        val end = ms.coerceIn(MIN_MS, totalMs)
        return copy(startMs = startMs.coerceIn(maxOf(0L, end - MotionLimits.MAX_MS), end - MIN_MS), endMs = end)
    }

    /** What a two-handled slider says: whichever handle moved. */
    fun ranged(start: Long, end: Long): WallpaperTrim = if (start != startMs) withStart(start) else withEnd(end)

    /** The whole piece moved to begin at [ms], its length kept. */
    fun movedTo(ms: Long): WallpaperTrim {
        if (!choosable) return this
        val start = ms.coerceIn(0L, totalMs - lengthMs)
        return copy(startMs = start, endMs = start + lengthMs)
    }

    fun cut(): MotionCut = if (totalMs <= 0L) MotionCut() else MotionCut(startMs, lengthMs)

    companion object {
        const val MIN_MS = 1_000L

        /** What a cut begun again opens with: the piece chosen the last time, brought inside what the video is now ([totalMs] long). */
        fun restored(totalMs: Long, startMs: Long, lengthMs: Long): WallpaperTrim {
            if (totalMs <= MIN_MS) return of(totalMs)
            val length = lengthMs.coerceIn(MIN_MS, minOf(totalMs, MotionLimits.MAX_MS))
            val start = startMs.coerceIn(0L, totalMs - length)
            return WallpaperTrim(start, start + length, totalMs)
        }

        /** What the cut opens with: the whole video, or its first minute. */
        fun of(totalMs: Long): WallpaperTrim = WallpaperTrim(0L, totalMs.coerceIn(0L, MotionLimits.MAX_MS), totalMs)
    }
}
