package com.reau.app.card.motion

import android.graphics.Bitmap
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import androidx.core.graphics.scale
import java.io.File

/** The second way of reading a video: [MediaMetadataRetriever], one seek for each picture. Slow, so it gives up after [RETRIEVER_MS] and keeps what it has. */
internal class SoughtPictures(private val source: File, private val run: MotionRun, private val format: MediaFormat, private val said: VideoSaid) {
    /** Reads into [file]; null when fewer than two pictures came. */
    @Suppress("TooGenericExceptionCaught") // the retriever fails by several kinds of exception: the file cannot be read this way
    fun read(file: File): VideoTry? {
        if (said.width <= 0 || said.height <= 0 || said.durationUs <= 0) return null
        val sizes = MotionGeometry.sizes(said.width, said.height, rotation = said.rotation, maxSide = run.maxSide)
        val rate = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0)
        val frameMs = MotionPace.frameMs(if (rate > 0) 1_000_000L / rate else 0L)
        val count = VideoSource.expected(said.durationUs, frameMs)
        return run.sink(frameMs, count, file).use { sink ->
            try {
                seek(sink, sizes, count, frameMs)
            } catch (e: Exception) {
                VideoSource.passUp(e)
                VideoSource.log("the retriever failed (${e.javaClass.simpleName}) after ${sink.count} pictures")
            }
            if (!sink.keep()) return@use null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: "video"
            val long = said.durationUs > MotionSink.MAX_US
            VideoTry(file, MotionInfo(mime, sizes.shownW, sizes.shownH, sizes.keptW, sizes.keptH, sink.count, long, "retriever"), true)
        }
    }

    private fun seek(sink: MotionSink, sizes: MotionGeometry.Sizes, count: Int, frameMs: Int) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(source.absolutePath)
            val start = SystemClock.elapsedRealtime()
            var k = 0
            while (k < count && !sink.full && SystemClock.elapsedRealtime() - start < RETRIEVER_MS) {
                run.watch.check()
                val frame = retriever.getScaledFrameAtTime(k * frameMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST, sizes.keptW, sizes.keptH) ?: break
                sink.until((k + 1) * frameMs * 1000L) { jpeg(frame, sizes, it) }
                frame.recycle()
                run.watch.at(sink.percent)
                k++
            }
        } finally {
            retriever.release()
        }
    }

    private fun jpeg(frame: Bitmap, sizes: MotionGeometry.Sizes, quality: Int): ByteArray {
        val exact = frame.scale(sizes.keptW, sizes.keptH)
        return MotionReaders.jpegOf(exact, quality).also { if (exact !== frame) exact.recycle() }
    }

    private companion object {
        const val RETRIEVER_MS = 120_000L
    }
}
