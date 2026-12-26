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
    private val placer: MotionPlacer,
) {
    private val format = VideoSource.extracting(source) { it.getTrackFormat(track) }
    private val durationUs = VideoSource.durationUs(format, said)
    private val rotation = if (format.containsKey(ROTATION)) format.getInteger(ROTATION) else said.rotation

    /** Reads into [file]. A decoder that fails leaves what it got, not [VideoTry.whole] ([VideoSource.passUp] says what goes on up). */
    @Suppress("TooGenericExceptionCaught") // a decoder fails by many kinds of exception: the next one is tried
    fun attempt(file: File, pace: VideoPace): VideoTry = run.sink(pace.frameMs, durationUs, file).use { sink ->
        val frames = Frames(sink, pace)
        val whole = try {
            // Some containers (a transport stream) do not go back to a whole picture before the start: then the reading is from the beginning.
            val sought = run.startUs > 0 && VideoSource.extracting(source) { x -> atWholeBefore(x, frames.originUs).also { if (it) decode(x, frames) } }
            if (!sought) VideoSource.extracting(source) { x -> decode(x.apply { selectTrack(track) }, frames) }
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
            MotionInfo(mime, kept.shownW, kept.shownH, sink.width, sink.height, sink.count, run.startUs > 0 || frames.cut, "codec:$name")
        }
        VideoTry(file, info, whole)
    }

    /** Takes [extractor] to the whole picture before the excerpt's start (the frames on the way are decoded and go past); false when it did not land on one. */
    private fun atWholeBefore(extractor: MediaExtractor, originUs: Long): Boolean {
        extractor.selectTrack(track)
        val wanted = originUs + run.startUs
        extractor.seekTo(wanted, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        return extractor.sampleTime in 0..wanted && extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
    }

    private fun decode(extractor: MediaExtractor, frames: Frames) {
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
    private inner class Frames(private val sink: MotionSink, pace: VideoPace) {
        val originUs = pace.originUs
        var sizes: MotionGeometry.Sizes? = null
            private set
        var cut = false
            private set
        var ended = false
            private set
        private var storedW = 0
        private var storedH = 0
        private var lastUs = 0L
        private var gapUs = pace.frameMs * 1000L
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
                val made = MotionGeometry.sizes(storedW, storedH, number("sar-width", 1) to number("sar-height", 1), rotation)
                sizes = made
                gl.sizeTo(made.keptW, made.keptH, MotionGeometry.quarter(rotation))
            }
        }

        /** One buffer out of the decoder. The frame still on the surface is the one on the screen until this one's time: it is read first, if an instant falls in it. */
        fun take(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo, gl: GlPictures) {
            val last = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            if (info.size > 0) {
                if (sizes == null) measure(codec.outputFormat, gl)
                val now = maxOf(info.presentationTimeUs - originUs, lastUs)
                if (count > 0) show(now, gl)
                cut = sink.full || ++count > MAX_SOURCE_FRAMES
                if (cut) {
                    ended = true
                    codec.releaseOutputBuffer(index, false)
                    return
                }
                if (count > 1 && now > lastUs) gapUs = now - lastUs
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
            cut = end > run.startUs + run.lengthUs
        }

        /** The frame on the surface is on the screen until [untilUs] of the video. */
        private fun show(untilUs: Long, gl: GlPictures) {
            sink.until(untilUs - run.startUs) { placer.picture(gl.read(storedW, storedH)) }
            run.watch.at(sink.percent)
        }
    }

    private companion object {
        const val ROTATION = "rotation-degrees"
        const val MAX_SOURCE_FRAMES = 20_000
        const val WAIT_US = 10_000L
        const val STALL_MS = 5_000L
        const val PICTURE_MS = 2_500L
        const val LAST_MOST_US = 5_000_000L
    }
}
