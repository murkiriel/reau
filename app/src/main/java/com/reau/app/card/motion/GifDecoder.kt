package com.reau.app.card.motion

import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import java.io.EOFException
import java.io.InputStream

/**
 * A GIF read as a browser shows it, one frame at a time composed on [canvas] (ARGB, 0 where nothing was drawn), with no Android in it. A file that stops in the middle gives what came:
 * the frame that was being read keeps the pixels that arrived. With [timesOnly] nothing is composed: only the frames' times are read.
 */
internal class GifDecoder(input: InputStream, private val timesOnly: Boolean = false) {
    var width = 0
        private set
    var height = 0
        private set
    var canvas = IntArray(0)
        private set

    private val stream = GifStream(input)
    private val lzw = GifLzw(stream)
    private var global: IntArray? = null
    private var ended = false
    private val screen = GifScreen()

    // The graphic control of the next frame.
    private var delayCs = 0
    private var transparent = -1
    private var disposal = 0

    init {
        try {
            val signature = String(ByteArray(6) { stream.byte().toByte() }, Charsets.ISO_8859_1)
            if (signature != "GIF89a" && signature != "GIF87a") throw WallpaperFailure(WallpaperProblem.UNSUPPORTED)
            width = stream.word()
            height = stream.word()
            val packed = stream.byte()
            stream.byte() // the background colour: a browser shows nothing there
            stream.byte() // the pixels' shape: a browser does not use it
            if (packed and 0x80 != 0) global = stream.palette(packed and 7)
        } catch (e: EOFException) {
            throw WallpaperFailure(WallpaperProblem.UNSUPPORTED, e)
        }
    }

    /** Composes the next frame on [canvas] and gives the time it stays, in milliseconds; null when there is no more. */
    fun next(): Int? {
        var delay: Int? = null
        try {
            while (delay == null && !ended) {
                when (stream.byte()) {
                    EXTENSION -> extension()
                    IMAGE -> delay = image()
                    else -> ended = true // the trailer, or bytes that are not a GIF's
                }
            }
        } catch (_: EOFException) {
            // Cut short between two frames: what was read stands.
            ended = true
        }
        return delay
    }

    private fun extension() {
        if (stream.byte() != GRAPHIC_CONTROL) return stream.skipBlocks()
        if (!stream.readBlock()) return
        if (stream.length >= 4) {
            val block = stream.block
            val packed = block[0].toInt() and 0xFF
            delayCs = (block[1].toInt() and 0xFF) or (block[2].toInt() and 0xFF shl 8)
            transparent = if (packed and 1 != 0) block[3].toInt() and 0xFF else -1
            disposal = packed shr 2 and 7
        }
        stream.skipBlocks()
    }

    /** One picture of the file; null when nothing of it came. */
    private fun image(): Int? {
        val area = MotionArea(stream.word(), stream.word(), stream.word(), stream.word())
        val packed = stream.byte()
        val colors = (if (packed and 0x80 != 0) stream.palette(packed and 7) else global) ?: IntArray(256) { GifStream.OPAQUE }
        val image = GifImage(area, packed and 0x40 != 0, colors, transparent)
        val delay = if (delayCs <= 1) DEFAULT_DELAY_MS else delayCs * 10
        val how = disposal
        delayCs = 0
        transparent = -1
        disposal = 0
        val minSize = stream.byte()
        return when {
            minSize !in 1..MAX_MIN_SIZE -> null.also { ended = true }
            timesOnly -> delay.also {
                open(area.width, area.height, pixels = false)
                stream.skipBlocks()
            }
            else -> delay.takeIf { compose(image, how, minSize) }
        }
    }

    /** Draws [image] on the screen; false when the file ended before any of its pixels. */
    private fun compose(image: GifImage, disposal: Int, minSize: Int): Boolean {
        open(image.area.width, image.area.height, pixels = true)
        if (image.area.width.toLong() * image.area.height > MotionGeometry.MAX_CANVAS_PIXELS) throw WallpaperFailure(WallpaperProblem.TOO_BIG)
        screen.next(canvas, width, height, image, disposal)
        val frame = GifFrame(image, canvas, width, height)
        return try {
            lzw.expand(minSize, frame)
            stream.skipBlocks()
            true
        } catch (_: EOFException) {
            ended = true
            frame.at > 0
        }
    }

    /** The screen is as large as the file says, or as its first picture when it says nothing. */
    private fun open(w: Int, h: Int, pixels: Boolean) {
        if (canvas.isNotEmpty()) return
        if (width == 0 || height == 0) {
            width = w
            height = h
        }
        if (width == 0 || height == 0) throw WallpaperFailure(WallpaperProblem.UNSUPPORTED)
        if (width.toLong() * height > MotionGeometry.MAX_CANVAS_PIXELS) throw WallpaperFailure(WallpaperProblem.TOO_BIG)
        if (pixels) canvas = IntArray(width * height)
    }

    private companion object {
        const val EXTENSION = 0x21
        const val IMAGE = 0x2C
        const val GRAPHIC_CONTROL = 0xF9
        /** The format's colours are bytes: a larger code size is a damaged picture, and the reading ends there as at a cut file, with the frames before it. */
        const val MAX_MIN_SIZE = 8
        const val DEFAULT_DELAY_MS = 100
    }
}

/** What a picture's disposal asks of the screen before the next one is drawn. */
private class GifScreen {
    private var how = 0
    private var left = 0
    private var top = 0
    private var right = 0
    private var bottom = 0
    private var saved: IntArray? = null

    /** Leaves the last picture as it asked, and keeps what [image] will need to be left in its turn. */
    fun next(canvas: IntArray, w: Int, h: Int, image: GifImage, disposal: Int) {
        val before = saved
        for (y in top until bottom) {
            if (how == CLEAR) canvas.fill(0, y * w + left, y * w + right)
            if (how == RESTORE && before != null) before.copyInto(canvas, y * w + left, (y - top) * (right - left), (y - top + 1) * (right - left))
        }
        how = disposal
        val area = image.area
        left = minOf(area.x, w)
        top = minOf(area.y, h)
        right = minOf(area.x + area.width, w)
        bottom = minOf(area.y + area.height, h)
        saved = if (how != RESTORE) null else IntArray((right - left) * (bottom - top)).also { copy ->
            for (y in top until bottom) canvas.copyInto(copy, (y - top) * (right - left), y * w + left, y * w + right)
        }
    }

    private companion object {
        const val CLEAR = 2
        const val RESTORE = 3
    }
}
