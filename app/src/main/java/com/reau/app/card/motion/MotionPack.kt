package com.reau.app.card.motion

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * The pictures of a moving wallpaper in one file, JPEG after JPEG, all of one size and the same time apart. The index and the count go at the end, and the mark that the file is whole is
 * written last: a process that died in the middle leaves a file that does not open.
 *
 * Layout (big endian): magic, 0 | the JPEGs | their offsets (8 bytes each, one more for the end) | count, frameMs | [WHOLE].
 */
object MotionPack {
    private const val MAGIC = 0x52454D31 // "REM1"
    private const val WHOLE = 0x454E4431 // "END1"
    private const val HEAD = 8L
    private const val TAIL = 12L
    private const val OFFSET_BYTES = 8L

    class Writer(file: File, private val frameMs: Int = MotionLimits.FRAME_MS) : Closeable {
        private val out = RandomAccessFile(file, "rw").apply {
            setLength(0L)
            writeInt(MAGIC)
            writeInt(0)
        }
        private val offsets = mutableListOf(HEAD)
        val count: Int get() = offsets.size - 1

        fun add(jpeg: ByteArray) {
            require(jpeg.isNotEmpty()) { "an empty picture" }
            check(count < MotionLimits.maxFrames(frameMs)) { "more than ${MotionLimits.maxFrames(frameMs)} pictures" }
            out.write(jpeg)
            offsets += offsets.last() + jpeg.size
        }

        /** The file is whole from here on; closing without it leaves one that does not open. */
        fun finish() {
            offsets.forEach(out::writeLong)
            out.writeInt(count)
            out.writeInt(frameMs)
            out.fd.sync()
            out.writeInt(WHOLE)
            out.fd.sync()
        }

        override fun close() = out.close()
    }

    /** The pictures of [file], read one at a time; an [IOException] when it is not a whole pack. Safe from more than one thread. */
    class Reader(file: File) : Closeable {
        private val input = RandomAccessFile(file, "r")
        private val offsets: LongArray
        val frameMs: Int
        val count: Int get() = offsets.size - 1

        init {
            try {
                val length = input.length()
                if (length < HEAD + TAIL || input.readInt() != MAGIC) throw IOException("not a pack")
                input.seek(length - TAIL)
                val n = input.readInt()
                frameMs = input.readInt()
                if (input.readInt() != WHOLE) throw IOException("the pack is not whole")
                val sound = n in 1..MotionLimits.MAX_READ_FRAMES && frameMs in 1..MotionLimits.MAX_MS.toInt()
                if (!sound) throw IOException("a pack of $n pictures, $frameMs ms apart")
                val index = length - TAIL - (n + 1) * OFFSET_BYTES
                if (index < HEAD) throw IOException("no room for the index")
                input.seek(index)
                offsets = LongArray(n + 1) { input.readLong() }
                val rising = (0 until n).all { offsets[it] < offsets[it + 1] }
                if (offsets.first() != HEAD || offsets.last() != index || !rising) throw IOException("the index is damaged")
            } catch (e: IOException) {
                input.close()
                throw e
            }
        }

        @Synchronized
        fun jpeg(i: Int): ByteArray {
            val bytes = ByteArray((offsets[i + 1] - offsets[i]).toInt())
            input.seek(offsets[i])
            input.readFully(bytes)
            return bytes
        }

        /** The picture to show [elapsedMs] after the first one: round and round. */
        fun indexAt(elapsedMs: Long): Int = (elapsedMs.coerceAtLeast(0L) / frameMs % count).toInt()

        override fun close() = input.close()
    }
}
