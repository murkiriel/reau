package com.reau.app.card.motion

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/*
 * The video of the containers the phone's extractor does not open (AVI and FLV), read by REau, with no Android in it. The file comes from outside: every size read from it is bounded
 * before anything is allocated, every loop goes forward, and a file cut in the middle gives the whole samples before the cut.
 */

/** The codecs read out of those containers. */
internal enum class ContainerCodec(val mime: String) { AVC("video/avc"), HEVC("video/hevc"), MPEG4("video/mp4v-es"), MJPEG("video/mjpeg") }

/** A container that was read and holds a video REau does not decode: [what] says which, for the ride log. */
internal class ContainerRefused(val what: String) : Exception(what)

/** Positional reads of a file: nothing past its end, and a small window kept for the many short reads of the headers. */
internal class ByteFile(file: File) : Closeable {
    private val input = RandomAccessFile(file, "r")
    val length = input.length()
    private val window = ByteArray(WINDOW)
    private var from = 0L
    private var held = 0

    /** [n] bytes at [at], or null when the file does not hold them all. */
    fun bytes(at: Long, n: Int): ByteArray? {
        if (at < 0 || n < 0 || at > length - n) return null
        if (n > WINDOW) {
            val out = ByteArray(n)
            input.seek(at)
            input.readFully(out)
            return out
        }
        if (at < from || at + n > from + held) {
            held = 0
            val size = minOf(WINDOW.toLong(), length - at).toInt()
            input.seek(at)
            input.readFully(window, 0, size)
            from = at
            held = size
        }
        val start = (at - from).toInt()
        return window.copyOfRange(start, start + n)
    }

    override fun close() = input.close()

    private companion object {
        const val WINDOW = 16 * 1024
    }
}

/** An unsigned number of [n] bytes, the first the lowest. */
internal fun ByteArray.little(at: Int, n: Int): Long = (0 until n).fold(0L) { value, i -> value or (this[at + i].toLong() and 0xFF shl 8 * i) }

/** An unsigned number of [n] bytes, the first the highest. */
internal fun ByteArray.big(at: Int, n: Int): Long = (0 until n).fold(0L) { value, i -> value shl 8 or (this[at + i].toLong() and 0xFF) }

internal fun ByteArray.fourcc(at: Int): String = String(this, at, 4, Charsets.ISO_8859_1)

/** Where each sample of the video is in the file, in the order they are decoded. Bounded: past [MOST] the rest of the file is left out. */
internal class SampleIndex {
    private var offsets = LongArray(FIRST)
    private var sizes = IntArray(FIRST)
    private var times = LongArray(FIRST)
    private var syncs = BooleanArray(FIRST)
    var count = 0
        private set
    var largest = 0
        private set
    val full: Boolean get() = count >= MOST

    fun add(offset: Long, size: Int, timeUs: Long, sync: Boolean) {
        if (full) return
        if (count == offsets.size) {
            offsets = offsets.copyOf(count * 2)
            sizes = sizes.copyOf(count * 2)
            times = times.copyOf(count * 2)
            syncs = syncs.copyOf(count * 2)
        }
        offsets[count] = offset
        sizes[count] = size
        times[count] = timeUs
        syncs[count] = sync
        largest = maxOf(largest, size)
        count++
    }

    fun offset(i: Int): Long = offsets[i]
    fun size(i: Int): Int = sizes[i]
    fun timeUs(i: Int): Long = times[i]
    fun sync(i: Int): Boolean = syncs[i]

    /** The time of sample [i] made later by [us]. */
    fun delay(i: Int, us: Long) {
        times[i] += us
    }

    /** Every time [us] earlier. */
    fun rebase(us: Long) {
        for (i in 0 until count) times[i] -= us
    }

    /** The last whole picture shown at or before [timeUs]; -1 when there is none. */
    fun wholeBefore(timeUs: Long): Int {
        var found = -1
        for (i in 0 until count) if (syncs[i] && times[i] <= timeUs) found = i
        return found
    }

    /** The last sample shown at or before [timeUs], the first one when all are later. */
    fun shownAt(timeUs: Long): Int {
        var found = 0
        for (i in 0 until count) if (times[i] <= timeUs && (times[found] > timeUs || times[i] >= times[found])) found = i
        return found
    }

    val lastUs: Long get() = (0 until count).maxOfOrNull { times[it] } ?: 0L

    companion object {
        /** Far more than any video within the size taken: nine hours at 30 pictures a second. */
        const val MOST = 1_000_000

        /** No picture of a video is this large: past it the number is damaged. */
        const val MAX_SAMPLE_BYTES = 16L * 1024 * 1024
        private const val FIRST = 1024
    }
}

/** The video of an AVI or an FLV: what a decoder is told of it, and where its samples are. */
@Suppress("LongParameterList") // what a container says of its video
internal class ContainerVideo(
    val codec: ContainerCodec,
    val width: Int,
    val height: Int,
    /** The width and height of a pixel. */
    val shape: Pair<Int, Int>,
    /** The decoder's configuration ("csd-0", "csd-1"), in Annex B. */
    val config: List<ByteArray>,
    /** The bytes of the length before each NAL unit; 0 when the samples go to the decoder as they are. */
    private val lengthSize: Int,
    val samples: SampleIndex,
    val durationUs: Long,
    /** AVI says no time of showing: with B frames the pictures out of the decoder take the samples' times in turn. */
    val timesByOrder: Boolean,
) {
    /** The most bytes [payload] gives: a length shorter than a start code makes a sample grow. */
    val largestPayload: Int get() = samples.largest * (if (lengthSize in 1..3) 3 else 1) + 64

    /** Sample [i] of [file] as the decoder takes it; null when the file no longer holds it. */
    fun payload(file: ByteFile, i: Int): ByteArray? {
        val raw = file.bytes(samples.offset(i), samples.size(i)) ?: return null
        return when {
            lengthSize > 0 -> NalUnits.annexB(raw, lengthSize)
            // Two pictures packed in one chunk (DivX, Xvid): the second is a B picture, left out.
            codec == ContainerCodec.MPEG4 -> Mpeg4Bits.firstPicture(raw)
            else -> raw
        }
    }

    companion object {
        /** A side past this is a damaged number. */
        const val MAX_SIDE = 16_384

        /** The video of [source] when it is an AVI or an FLV with a video in it; null when it is neither, or holds none. */
        fun read(source: File): ContainerVideo? = ByteFile(source).use { file ->
            val head = file.bytes(0, 12) ?: return null
            val video = try {
                when {
                    head.fourcc(0) == "RIFF" && head.fourcc(8) == "AVI " -> AviReader(file).read()
                    head.fourcc(0).startsWith("FLV") -> FlvReader(file).read()
                    else -> null
                }
            } catch (_: IndexOutOfBoundsException) {
                null // a configuration cut short
            } catch (_: IllegalArgumentException) {
                null
            }
            video?.takeIf { it.samples.count > 0 && it.width in 1..MAX_SIDE && it.height in 1..MAX_SIDE }
        }
    }
}
