package com.reau.app.card.motion

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import com.reau.app.data.RideDiagnostics
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.CancellationException

/** What the container says of the video; 0 where it says nothing. */
internal class VideoSaid(val width: Int = 0, val height: Int = 0, val rotation: Int = 0, val durationUs: Long = 0)

/** A try that left [info]'s pictures in [file]: [whole] when it reached the end. */
internal class VideoTry(val file: File, val info: MotionInfo?, val whole: Boolean)

/** The time of a track's first picture, and the step of its pack. */
internal class VideoPace(val originUs: Long, val frameMs: Int)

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

    /** The pace of [track], from the times of its first samples. */
    fun pace(track: VideoTrack): VideoPace = track.samples { x ->
        val times = mutableListOf<Long>()
        while (times.size < PACE_SAMPLES && x.timeUs >= 0) {
            times += x.timeUs
            x.advance()
        }
        VideoPace(times.minOrNull() ?: 0L, MotionPace.frameMs(MotionPace.usualUs(times)))
    }

    fun durationUs(format: MediaFormat, said: VideoSaid): Long =
        if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else said.durationUs

    /** The video tracks (their number and format); null when the phone's extractor does not open the file. */
    fun tracks(source: File): List<Pair<Int, MediaFormat>>? = try {
        extracting(source) { x ->
            (0 until x.trackCount).map { it to x.getTrackFormat(it) }.filter { it.second.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
        }
    } catch (e: IOException) {
        log("the extractor refused the file (${e.javaClass.simpleName})")
        null
    }

    /** A container that was recognised says it cannot be read; anything else goes on as a photo. */
    fun <T> refused(kind: MotionKind): T? = if (kind == MotionKind.VIDEO) throw WallpaperFailure(WallpaperProblem.UNSUPPORTED) else null

    /** What the video is, without decoding any of it; null when there is no video in it. */
    fun probe(source: File, kind: MotionKind): MotionProbe? = readContainer(source)?.let(::probeOf) ?: probeTracks(source, kind)

    private fun probeTracks(source: File, kind: MotionKind): MotionProbe? {
        val tracks = tracks(source) ?: return refused(kind)
        val format = tracks.firstOrNull()?.second ?: return null
        val said = said(source)
        fun number(key: String, or: Int): Int = if (format.containsKey(key)) format.getInteger(key) else or
        val sizes = MotionGeometry.sizes(
            number(MediaFormat.KEY_WIDTH, said.width), number(MediaFormat.KEY_HEIGHT, said.height), number("sar-width", 1) to number("sar-height", 1),
            number("rotation-degrees", said.rotation),
        )
        return MotionProbe(format.getString(MediaFormat.KEY_MIME) ?: "video", sizes.shownW, sizes.shownH, durationUs(format, said) / 1000)
    }

    /** Rethrows what is not a failure of the way of reading: a cancellation, a failure that already says what it is, a pack too heavy. */
    fun passUp(e: Exception) {
        if (e is CancellationException || e is WallpaperFailure) throw e
    }

    fun log(line: String) = RideDiagnostics.log("wallpaper", "video: $line")
}
