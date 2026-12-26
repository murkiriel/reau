package com.reau.app.card.motion

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import androidx.core.graphics.scale
import java.io.Closeable
import java.io.File

/** Single pictures out of one file, for the screen where the excerpt is chosen: what was opened stays open for the next one. Null when the picture did not come. */
internal interface MotionPeek : Closeable {
    fun at(atMs: Long, maxSide: Int): Bitmap?
}

/** A GIF, an animated WebP or an animated PNG: composed on from where it was, or again from the start when the instant asked is behind. */
internal class AnimationPeek(private val open: () -> MotionScreen) : MotionPeek {
    private var screen: MotionScreen? = null
    private var shown = 0L to 0L

    override fun at(atMs: Long, maxSide: Int): Bitmap {
        val now = screen?.takeIf { atMs >= shown.first } ?: open().also {
            close()
            screen = it
        }
        shown = Animations.advance(now, shown, atMs.coerceAtLeast(0L))
        val sizes = MotionGeometry.sizes(now.width, now.height, maxSide = maxSide)
        val pixels = MotionGeometry.overBlack(now.canvas, now.width, now.height, sizes.keptW, sizes.keptH)
        return MotionPlacer.bitmapOf(pixels, sizes.keptW, sizes.keptH)
    }

    override fun close() {
        screen?.close()
        screen = null
        shown = 0L to 0L
    }
}

/** A video, by the retriever: the frame at the instant, or the nearest one that needs no other once that has proved slow in this file. */
internal class VideoPeek(source: File, private val width: Int, private val height: Int) : MotionPeek {
    private val retriever = MediaMetadataRetriever()
    private var slow = false

    init {
        retriever.setDataSource(source.absolutePath)
    }

    override fun at(atMs: Long, maxSide: Int): Bitmap? {
        val sizes = MotionGeometry.sizes(width, height, maxSide = maxSide)
        val option = if (slow) MediaMetadataRetriever.OPTION_CLOSEST_SYNC else MediaMetadataRetriever.OPTION_CLOSEST
        val start = SystemClock.elapsedRealtime()
        val frame = retriever.getScaledFrameAtTime(atMs.coerceAtLeast(0L) * 1000, option, sizes.keptW, sizes.keptH)
        if (SystemClock.elapsedRealtime() - start > SLOW_MS) slow = true
        return frame?.let { exact(it, sizes.keptW, sizes.keptH) }
    }

    override fun close() = retriever.release()

    companion object {
        private const val SLOW_MS = 300L

        /** [frame] at exactly [w]×[h], in a layout that can be drawn on. */
        fun exact(frame: Bitmap, w: Int, h: Int): Bitmap {
            val sized = frame.scale(w, h)
            if (sized !== frame) frame.recycle()
            if (sized.config == Bitmap.Config.ARGB_8888 && sized.isMutable) return sized
            return checkNotNull(sized.copy(Bitmap.Config.ARGB_8888, true)).also { sized.recycle() }
        }
    }
}
