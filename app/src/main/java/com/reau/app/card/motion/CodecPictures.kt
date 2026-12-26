package com.reau.app.card.motion

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.SystemClock
import java.io.File

/** One track of [source] through the decoder [name], its frames one after the other into [GlPictures]. Used once. */
internal class CodecPictures(
    private val source: File,
    private val run: MotionRun,
    private val track: Int,
    private val name: String,
    private val said: VideoSaid,
) {
    private val format = VideoSource.extracting(source) { it.getTrackFormat(track) }
    private val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else said.durationUs
    private val rotation = if (format.containsKey(ROTATION)) format.getInteger(ROTATION) else said.rotation

    /** Reads into [file]. A decoder that fails leaves what it got, not [VideoTry.whole] ([VideoSource.passUp] says what goes on up). */
    @Suppress("TooGenericExceptionCaught") // a decoder fails by many kinds of exception: the next one is tried
    fun attempt(file: File, frameMs: Int): VideoTry = run.sink(frameMs, VideoSource.expected(durationUs, frameMs), file).use { sink ->
        val frames = Frames(sink, frameMs)
        val whole = try {
            VideoSource.extracting(source) { decode(it, frames) }
            true
        } catch (e: Exception) {
            VideoSource.passUp(e)
            VideoSource.log("$name failed (${e.javaClass.simpleName}) after ${sink.count} pictures")
            false
        }
        val kept = frames.sizes
        val info = if (kept == null || !sink.keep()) {
            null
        } else {
            val mime = format.getString(MediaFormat.KEY_MIME) ?: "video"
            MotionInfo(mime, kept.shownW, kept.shownH, kept.keptW, kept.keptH, sink.count, frames.cut, "codec:$name")
        }
        VideoTry(file, info, whole)
    }

    private fun decode(extractor: MediaExtractor, frames: Frames) {
        extractor.selectTrack(track)
        val codec = MediaCodec.createByCodecName(name)
        val gl = GlPictures()
        try {
            gl.open()
            // The turning is done here, once: left in the format, the decoder would turn the surface too.
            format.setInteger(ROTATION, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                format.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
            codec.configure(format, gl.surface, null, 0)
            codec.start()
            pump(extractor, codec, gl, frames)
        } finally {
            codec.release()
            gl.close()
        }
    }

    private fun pump(extractor: MediaExtractor, codec: MediaCodec, gl: GlPictures, frames: Frames) {
        val info = MediaCodec.BufferInfo()
        var fed = false
        var progressMs = SystemClock.elapsedRealtime()
        while (!frames.ended) {
            run.watch.check()
            if (!fed) fed = feed(extractor, codec)
            val out = codec.dequeueOutputBuffer(info, WAIT_US)
            if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) frames.measure(codec.outputFormat, gl)
            if (out >= 0) {
                frames.take(codec, out, info, gl)
                progressMs = SystemClock.elapsedRealtime()
            }
            check(frames.ended || SystemClock.elapsedRealtime() - progressMs < STALL_MS) { "the decoder gives nothing" }
        }
    }

    /** Hands the decoder the next samples it has room for; true when the file has no more. */
    private fun feed(extractor: MediaExtractor, codec: MediaCodec): Boolean {
        while (true) {
            val index = codec.dequeueInputBuffer(0)
            if (index < 0) return false
            val size = extractor.readSampleData(checkNotNull(codec.getInputBuffer(index)), 0)
            if (size < 0) {
                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                return true
            }
            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
            extractor.advance()
        }
    }

    /** What comes out of the decoder, sampled by its times into [sink]. */
    private inner class Frames(private val sink: MotionSink, frameMs: Int) {
        var sizes: MotionGeometry.Sizes? = null
            private set
        var cut = false
            private set
        var ended = false
            private set
        private var storedW = 0
        private var storedH = 0
        private var firstUs: Long? = null
        private var lastUs = 0L
        private var gapUs = frameMs * 1000L
        private var count = 0

        /** The sizes of the frames, from what the decoder says it writes and what the container says of them. */
        fun measure(output: MediaFormat, gl: GlPictures) {
            fun number(key: String, or: Int): Int = listOf(output, format).firstOrNull { it.containsKey(key) }?.getInteger(key) ?: or
            fun side(low: String, high: String, key: String, or: Int): Int =
                if (output.containsKey(high)) output.getInteger(high) - output.getInteger(low) + 1 else number(key, or)
            storedW = side("crop-left", "crop-right", MediaFormat.KEY_WIDTH, said.width)
            storedH = side("crop-top", "crop-bottom", MediaFormat.KEY_HEIGHT, said.height)
            // A video that changes size on the way keeps the first one: every picture of a pack has one size.
            if (sizes == null) {
                val made = MotionGeometry.sizes(storedW, storedH, number("sar-width", 1) to number("sar-height", 1), rotation, run.maxSide)
                sizes = made
                gl.sizeTo(made.keptW, made.keptH, MotionGeometry.quarter(rotation))
            }
        }

        /** One buffer out of the decoder. The frame still on the surface is the one on the screen until this one's time: it is read first, if an instant falls in it. */
        fun take(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo, gl: GlPictures) {
            val last = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            if (info.size > 0) {
                if (sizes == null) measure(codec.outputFormat, gl)
                val first = firstUs ?: info.presentationTimeUs.also { firstUs = it }
                val now = maxOf(info.presentationTimeUs - first, lastUs)
                if (count > 0) show(now, gl)
                cut = sink.full || ++count > MAX_SOURCE_FRAMES
                if (cut) {
                    ended = true
                    codec.releaseOutputBuffer(index, false)
                    return
                }
                if (now > lastUs) gapUs = now - lastUs
                lastUs = now
                codec.releaseOutputBuffer(index, true)
                check(gl.awaitPicture(PICTURE_MS)) { "the picture never reached the surface" }
            } else {
                codec.releaseOutputBuffer(index, false)
            }
            if (last) finish(gl)
        }

        private fun finish(gl: GlPictures) {
            ended = true
            if (count == 0) return
            // The last frame stays as long as the file says, within reason: a file cut short still says its whole length.
            val end = if (durationUs > lastUs) minOf(durationUs, lastUs + LAST_MOST_US) else lastUs + gapUs
            show(end, gl)
            cut = end > MotionSink.MAX_US
        }

        private fun show(untilUs: Long, gl: GlPictures) {
            sink.until(untilUs) { quality ->
                val bitmap = gl.read(storedW, storedH)
                MotionReaders.jpegOf(bitmap, quality).also { bitmap.recycle() }
            }
            run.watch.at(sink.percent)
        }
    }

    private companion object {
        const val ROTATION = "rotation-degrees"
        const val MAX_SOURCE_FRAMES = 7_200
        const val WAIT_US = 10_000L
        const val STALL_MS = 5_000L
        const val PICTURE_MS = 2_500L
        const val LAST_MOST_US = 5_000_000L
    }
}
