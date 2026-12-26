package com.reau.app.card.motion

import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import com.reau.app.card.WallpaperFailure
import com.reau.app.data.RideDiagnostics
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.CancellationException

/** What the container says of the video; 0 where it says nothing. */
internal class VideoSaid(val width: Int = 0, val height: Int = 0, val rotation: Int = 0, val durationUs: Long = 0)

/** A try that left [info]'s pictures in [file]: [whole] when it reached the end. */
internal class VideoTry(val file: File, val info: MotionInfo?, val whole: Boolean)

/** What both ways of reading a video ask of the file. */
internal object VideoSource {
    private const val PACE_SAMPLES = 90

    fun <T> extracting(source: File, block: (MediaExtractor) -> T): T = FileInputStream(source).use { stream ->
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(stream.fd)
            block(extractor)
        } finally {
            extractor.release()
        }
    }

    @Suppress("TooGenericExceptionCaught") // the retriever fails by several kinds of exception
    fun said(source: File): VideoSaid {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(source.absolutePath)
            fun number(key: Int): Long = retriever.extractMetadata(key)?.toLongOrNull() ?: 0L
            VideoSaid(
                number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt(), number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt(),
                number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt(), number(MediaMetadataRetriever.METADATA_KEY_DURATION) * 1000,
            )
        } catch (e: RuntimeException) {
            log("no metadata (${e.javaClass.simpleName})")
            VideoSaid()
        } finally {
            retriever.release()
        }
    }

    /** The usual time between the frames of [track], from the times of its first ones. */
    fun usualUs(source: File, track: Int): Long = extracting(source) { x ->
        x.selectTrack(track)
        val times = mutableListOf<Long>()
        while (times.size < PACE_SAMPLES && x.sampleTime >= 0) {
            times += x.sampleTime
            if (!x.advance()) break
        }
        MotionPace.usualUs(times)
    }

    /** How many pictures [frameMs] apart a video of [durationUs] gives. */
    fun expected(durationUs: Long, frameMs: Int): Int = ((minOf(durationUs, MotionSink.MAX_US) + frameMs * 1000L - 1) / (frameMs * 1000L)).toInt()

    /** Rethrows what is not a failure of the way of reading: a cancellation, a failure that already says what it is, a pack too heavy. */
    fun passUp(e: Exception) {
        if (e is CancellationException || e is WallpaperFailure || e is MotionTooHeavy) throw e
    }

    fun log(line: String) = RideDiagnostics.log("wallpaper", "video: $line")
}
