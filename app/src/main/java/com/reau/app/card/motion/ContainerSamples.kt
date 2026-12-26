package com.reau.app.card.motion

import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteBuffer

/** The samples of one video track, in the order they are decoded: the phone's extractor, or REau's own reading of an AVI or an FLV. */
internal interface VideoSamples {
    /** The time of the sample at hand; -1 past the last one. */
    val timeUs: Long

    /** The sample at hand into [into]; -1 past the last one. */
    fun read(into: ByteBuffer): Int

    fun advance()

    /** Goes to the whole picture at or before [timeUs] (the frames on the way are decoded and go past); false when it did not land on one. */
    fun seekToWhole(timeUs: Long): Boolean

    /**
     * For a container that says no time of showing (AVI): the times of the samples from the one at hand on, which the pictures out of the decoder take in turn, whatever their order
     * in the file. Null: the decoder's own times.
     */
    fun shownTimes(): LongIterator? = null
}

/** A video track that can be read from its start again and again. */
internal interface VideoTrack {
    /** A format of its own for each decoder: what one changes in it stays with it. */
    fun format(): MediaFormat

    fun <T> samples(block: (VideoSamples) -> T): T
}

/** The track [number] of [source] by the phone's extractor. */
internal class ExtractorTrack(private val source: File, private val number: Int) : VideoTrack {
    override fun format(): MediaFormat = VideoSource.extracting(source) { it.getTrackFormat(number) }

    override fun <T> samples(block: (VideoSamples) -> T): T = VideoSource.extracting(source) { x ->
        x.selectTrack(number)
        block(Extracted(x))
    }

    private class Extracted(private val extractor: MediaExtractor) : VideoSamples {
        override val timeUs: Long get() = extractor.sampleTime

        override fun read(into: ByteBuffer): Int = extractor.readSampleData(into, 0)

        override fun advance() {
            extractor.advance()
        }

        // Some containers (a transport stream) do not go back to a whole picture before the start: then the reading is from the beginning.
        override fun seekToWhole(timeUs: Long): Boolean {
            extractor.seekTo(timeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            return extractor.sampleTime in 0..timeUs && extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
        }
    }
}

/** The video of an AVI or an FLV ([ContainerVideo]) as a track for the decoders. */
internal class ContainerTrack(private val source: File, private val video: ContainerVideo) : VideoTrack {
    override fun format(): MediaFormat = MediaFormat.createVideoFormat(video.codec.mime, video.width, video.height).apply {
        setLong(MediaFormat.KEY_DURATION, video.durationUs)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, video.largestPayload)
        setInteger("sar-width", video.shape.first)
        setInteger("sar-height", video.shape.second)
        video.config.forEachIndexed { i, set -> setByteBuffer("csd-$i", ByteBuffer.wrap(set.copyOf())) }
    }

    override fun <T> samples(block: (VideoSamples) -> T): T = ByteFile(source).use { block(Indexed(it)) }

    private inner class Indexed(private val file: ByteFile) : VideoSamples {
        private val index = video.samples
        private var at = 0

        override val timeUs: Long get() = if (at < index.count) index.timeUs(at) else -1L

        override fun read(into: ByteBuffer): Int {
            val payload = if (at < index.count) video.payload(file, at) else null
            if (payload == null) return -1
            into.clear()
            into.put(payload)
            return payload.size
        }

        override fun advance() {
            at++
        }

        override fun seekToWhole(timeUs: Long): Boolean {
            val found = index.wholeBefore(timeUs)
            if (found >= 0) at = found
            return found >= 0
        }

        override fun shownTimes(): LongIterator? = if (!video.timesByOrder) {
            null
        } else {
            var next = at
            object : LongIterator() {
                override fun hasNext() = next < index.count
                override fun nextLong() = index.timeUs(next++)
            }
        }
    }
}

/** The video of an AVI or an FLV, read by REau; null for anything else, and for one of a codec REau does not read (the phone's extractor is then asked). */
internal fun readContainer(source: File): ContainerVideo? = try {
    ContainerVideo.read(source)
} catch (e: ContainerRefused) {
    VideoSource.log("not read by REau: ${e.what}")
    null
}

/** What [video] is, as its container says it. */
internal fun probeOf(video: ContainerVideo): MotionProbe {
    val sizes = MotionGeometry.sizes(video.width, video.height, video.shape)
    return MotionProbe(video.codec.mime, sizes.shownW, sizes.shownH, video.durationUs / 1000)
}
