package com.reau.app.card.motion

import android.graphics.Bitmap
import java.io.File

/** Single pictures of an AVI or an FLV, which the retriever does not open: a JPEG by itself, anything else decoded from the whole picture before the instant. */
internal class ContainerPeek(private val source: File, private val video: ContainerVideo) : MotionPeek {
    private val jpegs = JpegPictures(source, video, MotionPlacer { it })
    private var decoder: String? = null

    override fun at(atMs: Long, maxSide: Int): Bitmap? {
        val atUs = atMs.coerceIn(0L, video.samples.lastUs / 1000) * 1000
        if (video.codec != ContainerCodec.MJPEG) return frameAt(atUs, maxSide)
        return ByteFile(source).use { jpegs.picture(it, video.samples.shownAt(atUs), maxSide) }
    }

    private fun frameAt(atUs: Long, maxSide: Int): Bitmap? {
        val frame = decoded(atUs) ?: return null
        val sizes = MotionGeometry.sizes(frame.width, frame.height, maxSide = maxSide)
        return VideoPeek.exact(frame, sizes.keptW, sizes.keptH)
    }

    /** The first picture a conversion that started at [atUs] would keep: the same way through the decoders, stopped there. */
    private fun decoded(atUs: Long): Bitmap? {
        val track = ContainerTrack(source, video)
        val pace = VideoSource.pace(track)
        val part = File(source.path + ".peek")
        var got: Bitmap? = null
        val placer = MotionPlacer { picture -> picture.also { if (got == null) got = it.copy(Bitmap.Config.ARGB_8888, true) } }
        val run = MotionRun(part, MotionWatch({ false }, {}), MotionCut(atUs / 1000, MotionLimits.FRAME_MS * 2L))
        val names = decoder?.let(::listOf) ?: VideoFrames.decodersFor(video.codec.mime)
        for (name in names) {
            CodecPictures(run, track, name, VideoSaid(video.width, video.height, 0, video.durationUs), placer).attempt(part, pace)
            part.delete()
            if (got != null) {
                decoder = name
                break
            }
        }
        return got
    }

    override fun close() = Unit

    companion object {
        fun of(source: File): MotionPeek? = readContainer(source)?.let { ContainerPeek(source, it) }
    }
}
