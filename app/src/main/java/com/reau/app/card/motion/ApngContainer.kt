package com.reau.app.card.motion

import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.util.zip.CRC32

/**
 * The chunks of an animated PNG (acTL, fcTL, fdAT: the PNG specification, third edition), with no Android in them: each frame comes out as a still PNG of its own, which the phone
 * opens, with where and how it goes on the screen. A default picture that is not one of the frames is passed over. A file that stops in the middle gives the frames before the cut.
 */
internal class ApngContainer(file: File) : Closeable {
    /** [dispose]: what is done with its area before the next one ([KEEP], [CLEAR], [RESTORE]). [blend]: it goes over what is there, not in its place. */
    class Frame(val area: MotionArea, val delayMs: Int, val dispose: Int, val blend: Boolean, val png: ByteArray)

    /** A frame being gathered: its control, and the data that has come. */
    private class Pending(val control: ByteArray) {
        val data = ByteArrayOutputStream()
    }

    private val input = ByteFile(file)
    var width = 0
        private set
    var height = 0
        private set

    /** Whether the file says it is an animation. */
    var animated = false
        private set
    private var at = SIGNATURE.size.toLong()
    private var head = ByteArray(0)

    /** The chunks before the picture data that say how every frame's data is read (the palette, the transparency, the colour space). */
    private val shared = ByteArrayOutputStream()
    private var pending: Pending? = null

    init {
        if (input.bytes(0, SIGNATURE.size)?.contentEquals(SIGNATURE) == true) before()
        val pixels = width.toLong() * height
        if (animated && (minOf(width, height) <= 0 || pixels > MotionGeometry.MAX_CANVAS_PIXELS)) {
            input.close()
            throw WallpaperFailure(WallpaperProblem.TOO_BIG)
        }
    }

    /** Reads up to the first frame or picture data. */
    private fun before() {
        var control = false
        while (true) {
            val chunk = chunkHead() ?: return
            val (name, size) = chunk
            if (name == "IDAT" || name == "fcTL") break
            when {
                name == "IHDR" && size == IHDR_BYTES -> input.bytes(at + CHUNK_HEAD, IHDR_BYTES)?.let {
                    head = it
                    width = it.big(0, 4).toInt()
                    height = it.big(4, 4).toInt()
                }
                name == "acTL" -> control = true
                name in SHARED && shared.size() + size <= MAX_SHARED_BYTES -> input.bytes(at + CHUNK_HEAD, size)?.let { chunk(shared, name, it) }
            }
            pass(size)
        }
        animated = control && head.isNotEmpty()
    }

    /** The next whole frame; null when there is no more. */
    fun next(): Frame? {
        while (animated) {
            val chunk = chunkHead()
            val (name, size) = chunk ?: return finish()
            when (name) {
                "IEND" -> return finish()
                "fcTL" -> {
                    val control = if (size == CONTROL_BYTES) input.bytes(at + CHUNK_HEAD, size) else null
                    pass(size)
                    if (control == null) return finish()
                    val done = pending?.takeIf { it.data.size() > 0 }
                    pending = Pending(control)
                    if (done != null) return made(done)
                    continue
                }
                "IDAT" -> gather(at + CHUNK_HEAD, size)
                // The four first bytes are the chunk's place in the sequence.
                "fdAT" -> if (size > 4) gather(at + CHUNK_HEAD + 4, size - 4)
            }
            pass(size)
        }
        return null
    }

    /** The last frame, at the end of the file. */
    private fun finish(): Frame? {
        val done = pending?.takeIf { it.data.size() > 0 }
        pending = null
        animated = false
        return done?.let(::made)
    }

    private fun gather(from: Long, size: Int) {
        val frame = pending ?: return // the default picture, not one of the frames
        if (frame.data.size() + size > MAX_FRAME_BYTES) throw WallpaperFailure(WallpaperProblem.TOO_BIG)
        frame.data.write(checkNotNull(input.bytes(from, size)))
    }

    /** The name and size of the chunk at [at]; null when the file does not hold it whole. */
    private fun chunkHead(): Pair<String, Int>? {
        val bytes = input.bytes(at, CHUNK_HEAD) ?: return null
        val size = bytes.big(0, 4)
        if (size > input.length - at - CHUNK_HEAD - CRC_BYTES) return null
        return bytes.fourcc(4) to size.toInt()
    }

    private fun pass(size: Int) {
        at += CHUNK_HEAD + size.toLong() + CRC_BYTES
    }

    /** The frame as a PNG; null (the end of the reading) when its control says a place outside the screen. */
    private fun made(frame: Pending): Frame? {
        val c = frame.control
        val w = c.big(4, 4)
        val h = c.big(8, 4)
        val x = c.big(12, 4)
        val y = c.big(16, 4)
        if (minOf(w, h) <= 0 || x + w > width || y + h > height) {
            animated = false
            return null
        }
        val out = ByteArrayOutputStream()
        out.write(SIGNATURE)
        chunk(out, "IHDR", c.copyOfRange(4, 12) + head.copyOfRange(8, IHDR_BYTES))
        shared.writeTo(out)
        chunk(out, "IDAT", frame.data.toByteArray())
        chunk(out, "IEND", ByteArray(0))
        val per = c.big(22, 2).toInt().takeIf { it > 0 } ?: HUNDREDTHS
        val delay = (c.big(20, 2) * 1000 / per).toInt()
        val dispose = c[24].toInt()
        return Frame(
            MotionArea(x.toInt(), y.toInt(), w.toInt(), h.toInt()), if (delay <= MIN_DELAY_MS) DEFAULT_DELAY_MS else delay,
            if (dispose == CLEAR || dispose == RESTORE) dispose else KEEP, c[25].toInt() == OVER, out.toByteArray(),
        )
    }

    private fun chunk(out: ByteArrayOutputStream, name: String, body: ByteArray) {
        val type = name.toByteArray(Charsets.ISO_8859_1)
        val crc = CRC32().apply {
            update(type)
            update(body)
        }.value
        fun number(n: Long) {
            for (i in 3 downTo 0) out.write((n shr 8 * i).toInt())
        }
        number(body.size.toLong())
        out.write(type)
        out.write(body)
        number(crc)
    }

    override fun close() = input.close()

    companion object {
        const val KEEP = 0
        const val CLEAR = 1
        const val RESTORE = 2
        private const val OVER = 1
        private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        private val SHARED = setOf("PLTE", "tRNS", "gAMA", "cHRM", "sRGB", "iCCP", "sBIT", "cICP")
        private const val CHUNK_HEAD = 8
        private const val CRC_BYTES = 4
        private const val IHDR_BYTES = 13
        private const val CONTROL_BYTES = 26
        private const val HUNDREDTHS = 100
        private const val MIN_DELAY_MS = 10
        private const val DEFAULT_DELAY_MS = 100
        private const val MAX_SHARED_BYTES = 4 * 1024 * 1024
        private const val MAX_FRAME_BYTES = 64 * 1024 * 1024
    }
}
