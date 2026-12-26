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
internal class VideoFrames(private val source: File, private val kind: MotionKind, private val run: MotionRun) {
    private val tries = mutableListOf<VideoTry>()
    private var emptyButWhole = false

    fun read(): MotionInfo? {
        val tracks = tracks() ?: return refused()
        // No video in it (sound alone, a still picture in boxes): the caller goes on as with a photo.
        if (tracks.isEmpty()) return null
        val said = VideoSource.said(source)
        try {
            val best = codecs(tracks, said) ?: sought(tracks.first().second, said) ?: tries.maxByOrNull { it.info?.frames ?: 0 }
            val info = best?.info
            if (best != null && info != null) {
                if (!best.file.renameTo(run.part)) throw WallpaperFailure(WallpaperProblem.NO_ROOM)
                return info
            }
            return if (emptyButWhole) null else refused()
        } finally {
            tries.forEach { it.file.delete() }
        }
    }

    /** A container that was recognised says it cannot be read; anything else goes on as a photo. */
    private fun refused(): MotionInfo? = if (kind == MotionKind.VIDEO) throw WallpaperFailure(WallpaperProblem.UNSUPPORTED) else null

    /** The video tracks (their number and format); null when the phone's extractor does not open the file. */
    private fun tracks(): List<Pair<Int, MediaFormat>>? = try {
        VideoSource.extracting(source) { x ->
            (0 until x.trackCount).map { it to x.getTrackFormat(it) }.filter { it.second.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
        }
    } catch (e: IOException) {
        log("the extractor refused the file (${e.javaClass.simpleName})")
        null
    }

    /** Each track through each decoder, until one reaches the end with pictures. */
    private fun codecs(tracks: List<Pair<Int, MediaFormat>>, said: VideoSaid): VideoTry? {
        var whole: VideoTry? = null
        val all = tracks.asSequence().flatMap { (track, format) -> ways(track, format) }.iterator()
        while (whole == null && all.hasNext()) {
            run.watch.check()
            val (track, name, frameMs) = all.next()
            val made = CodecPictures(source, run, track, name, said).attempt(File(run.part.path + tries.size), frameMs)
            tries += made
            if (made.whole && made.info != null) whole = made
            if (made.whole && made.info == null) emptyButWhole = true
        }
        return whole
    }

    /** The decoders to try on [track], with the step of its pictures. */
    private fun ways(track: Int, format: MediaFormat): List<Triple<Int, String, Int>> {
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return emptyList()
        val frameMs = MotionPace.frameMs(VideoSource.usualUs(source, track))
        return decodersFor(mime).map { Triple(track, it, frameMs) }
    }

    /** The phone's own choice first, then every other decoder that says it takes [mime], the software ones among them. */
    private fun decodersFor(mime: String): List<String> {
        val usual = try {
            val codec = MediaCodec.createDecoderByType(mime)
            codec.name.also { codec.release() }
        } catch (e: IOException) {
            log("no decoder of the phone's choice for $mime (${e.javaClass.simpleName})")
            null
        } catch (e: IllegalArgumentException) {
            log("no decoder for $mime (${e.javaClass.simpleName})")
            null
        }
        val others = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { info -> !info.isEncoder && !info.isAlias && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }
            .map { it.name }
        return (listOfNotNull(usual) + others).distinct().take(MAX_DECODERS)
    }

    /** The second way, when no decoder went through: a seek for each picture. */
    private fun sought(format: MediaFormat, said: VideoSaid): VideoTry? {
        val made = SoughtPictures(source, run, format, said).read(File(run.part.path + "r")) ?: return null
        tries += made
        // A second way that got less far than a decoder is not the one kept.
        return made.takeIf { (it.info?.frames ?: 0) >= (tries.maxOf { t -> t.info?.frames ?: 0 }) }
    }

    private fun log(line: String) = VideoSource.log(line)

    private companion object {
        const val MAX_DECODERS = 5
    }
}
