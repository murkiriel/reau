package com.reau.app.card.motion

import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/**
 * The boxes of an animated WebP (RIFF: VP8X, ANIM, ANMF), with no Android in them: each frame comes out as a still WebP of its own, which the phone opens, with where and how it goes on
 * the screen. A file that stops in the middle gives the whole frames before the cut.
 */
internal class WebpContainer(file: File) : Closeable {
    /** [dispose]: its area is cleared before the next one. [blend]: it goes over what is there, not in its place. */
    class Frame(val area: MotionArea, val delayMs: Int, val dispose: Boolean, val blend: Boolean, val webp: ByteArray)

    private val input = RandomAccessFile(file, "r")
    var width = 0
        private set
    var height = 0
        private set

    /** Whether the file says it is an animation. */
    var animated = false
        private set
    private var at = HEADER

    init {
        val head = bytes(0, HEADER.toInt() + CHUNK_HEAD + VP8X_BYTES)
        if (head != null && text(head, 12) == "VP8X" && head[20].toInt() and ANIMATION != 0) {
            animated = true
            width = little(head, 24, 3) + 1
            height = little(head, 27, 3) + 1
            if (width.toLong() * height > MotionGeometry.MAX_CANVAS_PIXELS) {
                input.close()
                throw WallpaperFailure(WallpaperProblem.TOO_BIG)
            }
        }
    }

    /** The next whole frame; null when there is no more. */
    fun next(): Frame? {
        var found: Frame? = null
        while (found == null) {
            val data = nextBox() ?: break
            found = frame(data)
        }
        return found
    }

    /** The contents of the next ANMF box; null at the end of the file, or where it was cut. */
    private fun nextBox(): ByteArray? {
        var box = if (animated) chunkHead() else null
        while (box != null && box.first != "ANMF") box = chunkHead()
        val size = box?.second ?: return null
        if (size > MAX_FRAME_BYTES) throw WallpaperFailure(WallpaperProblem.TOO_BIG)
        return bytes(at - size - (size and 1), size.toInt())
    }

    /** The name and size of the next chunk, gone past; null when the file does not hold it whole. */
    private fun chunkHead(): Pair<String, Long>? {
        val head = bytes(at, CHUNK_HEAD) ?: return null
        val size = little(head, 4, 4).toLong() and 0xFFFFFFFFL
        if (at + CHUNK_HEAD + size > input.length()) return null
        at += CHUNK_HEAD + size + (size and 1)
        return text(head, 0) to size
    }

    /** One frame of an ANMF box; null when it is damaged. */
    private fun frame(data: ByteArray): Frame? {
        if (data.size < ANMF_HEAD) return null
        val area = MotionArea(little(data, 0, 3) * 2, little(data, 3, 3) * 2, little(data, 6, 3) + 1, little(data, 9, 3) + 1)
        // A frame is inside the screen by the format: one that is not is damaged, and would ask for memory the screen's limit does not cover.
        val still = if (area.x + area.width > width || area.y + area.height > height) null else still(data, area.width, area.height)
        return still?.let {
            val duration = little(data, 12, 3)
            val flags = data[15].toInt()
            Frame(area, if (duration <= MIN_DELAY_MS) DEFAULT_DELAY_MS else duration, flags and DISPOSE != 0, flags and NO_BLEND == 0, it)
        }
    }

    /** A still WebP of one frame: its bitstream alone, or with the extended header when its transparency is in a box of its own; null when there is no bitstream. */
    private fun still(data: ByteArray, w: Int, h: Int): ByteArray? {
        var alpha: ByteArray? = null
        var i = ANMF_HEAD
        while (i + CHUNK_HEAD <= data.size) {
            val name = text(data, i)
            val size = little(data, i + 4, 4)
            if (size < 0 || size > data.size - i - CHUNK_HEAD) break
            val body = data.copyOfRange(i + CHUNK_HEAD, i + CHUNK_HEAD + size)
            if (name == "ALPH") alpha = body
            if (name == "VP8 " || name == "VP8L") return wrap(alpha.takeIf { name == "VP8 " }, name, body, w, h)
            i += CHUNK_HEAD + size + (size and 1)
        }
        return null
    }

    private fun wrap(alpha: ByteArray?, name: String, body: ByteArray, w: Int, h: Int): ByteArray {
        val inside = ByteArrayOutputStream()
        inside.write("WEBP".toByteArray(Charsets.ISO_8859_1))
        if (alpha != null) {
            val header = ByteArray(VP8X_BYTES)
            header[0] = HAS_ALPHA.toByte()
            for (i in 0 until 3) {
                header[4 + i] = (w - 1 shr 8 * i).toByte()
                header[7 + i] = (h - 1 shr 8 * i).toByte()
            }
            chunk(inside, "VP8X", header)
            chunk(inside, "ALPH", alpha)
        }
        chunk(inside, name, body)
        return ByteArrayOutputStream().also { chunk(it, "RIFF", inside.toByteArray()) }.toByteArray()
    }

    /** [n] bytes at [position], or null when the file ends before them. */
    private fun bytes(position: Long, n: Int): ByteArray? {
        if (position + n > input.length()) return null
        val out = ByteArray(n)
        input.seek(position)
        input.readFully(out)
        return out
    }

    private fun text(data: ByteArray, at: Int): String = String(data, at, 4, Charsets.ISO_8859_1)

    private fun little(data: ByteArray, at: Int, n: Int): Int = (0 until n).fold(0) { value, i -> value or (data[at + i].toInt() and 0xFF shl 8 * i) }

    override fun close() = input.close()

    private companion object {
        const val HEADER = 12L
        const val CHUNK_HEAD = 8
        const val VP8X_BYTES = 10
        const val ANMF_HEAD = 16
        const val ANIMATION = 0x02
        const val HAS_ALPHA = 0x10
        const val DISPOSE = 0x01
        const val NO_BLEND = 0x02
        const val MIN_DELAY_MS = 10
        const val DEFAULT_DELAY_MS = 100
        const val MAX_FRAME_BYTES = 64L * 1024 * 1024
    }
}

/** A RIFF chunk: its name, its size and its contents, padded to an even length. */
private fun chunk(out: ByteArrayOutputStream, name: String, body: ByteArray) {
    out.write(name.toByteArray(Charsets.ISO_8859_1))
    for (i in 0 until 4) out.write(body.size shr 8 * i)
    out.write(body)
    if (body.size % 2 == 1) out.write(0)
}
