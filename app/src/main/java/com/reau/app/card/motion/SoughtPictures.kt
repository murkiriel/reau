package com.reau.app.card.motion

import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import java.io.File

/** The second way of reading a video: [MediaMetadataRetriever], one seek for each picture. Slow, so it gives up after [RETRIEVER_MS] and keeps what it has. */
internal class SoughtPictures(
    private val source: File,
    private val run: MotionRun,
    private val format: MediaFormat,
    private val said: VideoSaid,
    private val placer: MotionPlacer,
    /** The file's video track, only looked at when the retriever gives no picture: when the file's last one is ([lastPictureUs]). */
    private val track: VideoTrack,
) {
    /** Reads into [file]; null when fewer than two pictures came. */
    @Suppress("TooGenericExceptionCaught") // the retriever fails by several kinds of exception: the file cannot be read this way
    fun read(file: File): VideoTry? {
        if (said.width <= 0 || said.height <= 0 || said.durationUs <= 0) return null
        val sizes = MotionGeometry.sizes(said.width, said.height, rotation = said.rotation, maxSide = run.maxSide)
        val rate = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0)
        val frameMs = MotionPace.frameMs(if (rate > 0) 1_000_000L / rate else 0L)
        return run.sink(frameMs, said.durationUs, file).use { sink ->
            var through = false
            try {
                through = seek(sink, sizes)
            } catch (e: Exception) {
                VideoSource.passUp(e)
                VideoSource.log("the retriever failed (${e.javaClass.simpleName}) after ${sink.count} pictures")
            }
            if (!sink.keep()) return@use null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: "video"
            val left = run.startUs > 0 || said.durationUs > run.startUs + run.lengthUs
            val shorter = run.fellShort(!through, said.durationUs, sink.count, sink.frameMs)
            VideoTry(file, MotionInfo(mime, sizes.shownW, sizes.shownH, sink.width, sink.height, sink.count, left, "retriever", shorter), true)
        }
    }

    /** True when it got to the end of the excerpt or of the file ([reachedEnd]). */
    private fun seek(sink: MotionSink, sizes: MotionGeometry.Sizes): Boolean {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(source.absolutePath)
            val start = SystemClock.elapsedRealtime()
            var k = 0
            var atUs = run.startUs
            while (!sink.full && atUs < said.durationUs && SystemClock.elapsedRealtime() - start < RETRIEVER_MS) {
                run.watch.check()
                val untilUs = ++k * sink.frameMs * 1000L
                // Watched and behind: the seek is not made at all.
                if (!sink.skips(untilUs)) {
                    val frame = retriever.getScaledFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST, sizes.keptW, sizes.keptH) ?: break
                    sink.until(untilUs) { placer.picture(VideoPeek.exact(frame, sizes.keptW, sizes.keptH)) }
                }
                run.watch.at(sink.percent)
                atUs = run.startUs + k * sink.frameMs * 1000L
            }
            return reachedEnd(sink.full, atUs, said.durationUs) { lastPictureUs(track, said.durationUs) }
        } finally {
            retriever.release()
        }
    }

    internal companion object {
        private const val RETRIEVER_MS = 180_000L

        /**
         * Whether the second way, stopped at [atUs], has nothing left to read: the excerpt is [full], the file's length is reached, or the file's last picture ([lastPictureUs]; null when
         * not known) is already on the screen. A last picture that stays very long leaves the retriever with nothing to give before the length is reached, which is not a reading cut short.
         */
        fun reachedEnd(full: Boolean, atUs: Long, durationUs: Long, lastPictureUs: () -> Long?): Boolean =
            full || atUs >= durationUs || lastPictureUs()?.let { atUs >= it } == true

        /** When the last picture of [track] comes, counted from its first; null when it has none to tell. */
        fun lastPictureUs(track: VideoTrack, durationUs: Long): Long? {
            val originUs = VideoSource.pace(track).originUs
            return track.samples { x ->
                // From the last whole picture on; a container that cannot seek is walked from wherever it lands. Frames come in the order they are decoded, so the latest of them counts.
                x.seekToWhole(originUs + durationUs)
                var last = -1L
                while (x.timeUs >= 0) {
                    last = maxOf(last, x.timeUs)
                    x.advance()
                }
                if (last < 0) null else last - originUs
            }
        }
    }
}
