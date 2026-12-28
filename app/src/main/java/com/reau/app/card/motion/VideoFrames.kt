package com.reau.app.card.motion

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import java.io.File
import java.io.IOException

/**
 * A video into the pack with the phone's decoders. First way: the frames one after the other through [MediaCodec] into [GlPictures], each decoder of the phone in turn. Second way, when
 * no decoder gets through: [MediaMetadataRetriever], one seek for each picture.
 */
internal class VideoFrames(private val source: File, private val kind: MotionKind, private val run: MotionRun, private val placer: MotionPlacer) {
    private val tries = mutableListOf<VideoTry>()
    private var emptyButWhole = false

    fun read(): MotionInfo? {
        val video = readContainer(source)
        return if (video != null) contained(video) else extracted()
    }

    private fun extracted(): MotionInfo? {
        val found = VideoSource.tracks(source) ?: return VideoSource.refused(kind)
        // No video in it (sound alone, a still picture in boxes): the caller goes on as with a photo.
        if (found.isEmpty()) return null
        val said = VideoSource.said(source)
        run.startsWithin(VideoSource.durationUs(found.first().second, said))
        return decoded(found.map { ExtractorTrack(source, it.first) }, said) { sought(found.first(), said) }
    }

    /** An AVI or an FLV: its JPEG pictures by the phone's photo decoder, anything else by the video decoders (the retriever does not open these files). */
    private fun contained(video: ContainerVideo): MotionInfo? {
        run.startsWithin(video.durationUs)
        if (video.codec == ContainerCodec.MJPEG) return JpegPictures(source, video, placer).read(run)
        return decoded(listOf(ContainerTrack(source, video)), VideoSaid(video.width, video.height, 0, video.durationUs)) { null }
    }

    private fun decoded(tracks: List<VideoTrack>, said: VideoSaid, secondWay: () -> VideoTry?): MotionInfo? {
        try {
            val best = codecs(tracks, said) ?: secondWay() ?: tries.maxByOrNull { it.info?.frames ?: 0 }
            val info = best?.info
            if (best != null && info != null) {
                if (run.live == null && !best.file.renameTo(run.part)) throw WallpaperFailure(WallpaperProblem.NO_ROOM)
                return info
            }
            return if (emptyButWhole) null else VideoSource.refused(kind)
        } finally {
            tries.forEach { it.file.delete() }
        }
    }

    /** Each track through each decoder, until one reaches the end with pictures. */
    private fun codecs(tracks: List<VideoTrack>, said: VideoSaid): VideoTry? {
        var whole: VideoTry? = null
        val all = tracks.asSequence().flatMap(::ways).iterator()
        while (whole == null && all.hasNext()) {
            run.watch.check()
            val (track, name, pace) = all.next()
            val made = CodecPictures(run, track, name, said, placer).attempt(File(run.part.path + tries.size), pace)
            tries += made
            if (made.whole && made.info != null) whole = made
            if (made.whole && made.info == null) emptyButWhole = true
        }
        return whole
    }

    /** The decoders to try on [track], with its pace. */
    private fun ways(track: VideoTrack): List<Triple<VideoTrack, String, VideoPace>> {
        val mime = track.format().getString(MediaFormat.KEY_MIME) ?: return emptyList()
        val pace = VideoSource.pace(track)
        return decodersFor(mime).map { Triple(track, it, pace) }
    }

    /** The second way, when no decoder went through: a seek for each picture. */
    private fun sought(video: Pair<Int, MediaFormat>, said: VideoSaid): VideoTry? {
        val (number, format) = video
        val made = SoughtPictures(source, run, format, said, placer, ExtractorTrack(source, number)).read(File(run.part.path + "r")) ?: return null
        tries += made
        // A second way that got less far than a decoder is not the one kept.
        return made.takeIf { (it.info?.frames ?: 0) >= (tries.maxOf { t -> t.info?.frames ?: 0 }) }
    }

    companion object {
        private const val MAX_DECODERS = 5

        /** The phone's own choice first, then every other decoder that says it takes [mime], the software ones among them. */
        fun decodersFor(mime: String): List<String> {
            val usual = try {
                val codec = MediaCodec.createDecoderByType(mime)
                codec.name.also { codec.release() }
            } catch (e: IOException) {
                VideoSource.log("no decoder of the phone's choice for $mime (${e.javaClass.simpleName})")
                null
            } catch (e: IllegalArgumentException) {
                VideoSource.log("no decoder for $mime (${e.javaClass.simpleName})")
                null
            }
            val others = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { info -> !info.isEncoder && !info.isAlias && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }
                .map { it.name }
            return (listOfNotNull(usual) + others).distinct().take(MAX_DECODERS)
        }
    }
}
