package com.reau.app.card.motion

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import com.reau.app.card.WallpaperProblems
import com.reau.app.data.RideDiagnostics
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException

/**
 * The reader of moving wallpapers: it picks by what the file's bytes are ([MotionSniff]), never by its name. GIF, animated WebP and animated PNG are read by REau's own code
 * ([Animations]), everything else by the phone's decoders ([VideoFrames]), with the AVI and FLV containers read by REau ([ContainerVideo]).
 */
@Suppress("TooManyFunctions") // one small step per format and per thing asked of a moving picture
object MotionReaders : MotionDecoder {
    /** The file [picture] was asked of last, kept open. */
    private var peek: MotionPeek? = null
    private var peekOf = ""

    override fun probe(source: File): MotionProbe? = reading {
        when (val kind = MotionSniff.kind(head(source))) {
            MotionKind.STILL -> null
            MotionKind.GIF -> probeOf("image/gif", Animations.gifTimes(source))
            MotionKind.WEBP -> probeOf("image/webp", Animations.webpTimes(source))
            MotionKind.PNG -> probeOf("image/apng", PngAnimation.times(source))
            MotionKind.SEQUENCE, MotionKind.VIDEO, MotionKind.UNKNOWN -> VideoSource.probe(source, kind)
        }
    }

    private fun probeOf(mime: String, times: Animations.Times?): MotionProbe? = times?.let {
        val sizes = MotionGeometry.sizes(it.width, it.height)
        MotionProbe(mime, sizes.shownW, sizes.shownH, it.totalMs)
    }

    @Synchronized
    @Suppress("TooGenericExceptionCaught") // a picture that does not come is null, whatever the decoder threw
    override fun picture(source: File, atMs: Long, maxSide: Int): Bitmap? = try {
        val of = "${source.path}|${source.length()}|${source.lastModified()}"
        if (of != peekOf) {
            forget()
            peek = peekAt(source)
            peekOf = of
        }
        peek?.at(atMs, maxSide)
    } catch (e: Exception) {
        RideDiagnostics.log("wallpaper", "no picture of the moving one (${e.javaClass.simpleName})")
        forget()
        null
    } catch (_: OutOfMemoryError) {
        forget()
        null
    }

    private fun peekAt(source: File): MotionPeek? = when (val kind = MotionSniff.kind(head(source))) {
        MotionKind.STILL -> null
        MotionKind.GIF -> AnimationPeek { Animations.gifScreen(source) }
        MotionKind.WEBP -> AnimationPeek { Animations.webpScreen(source, ::stillPixels) }
        MotionKind.PNG -> AnimationPeek { PngAnimation.screen(source, ::stillPixels) }
        MotionKind.SEQUENCE, MotionKind.VIDEO, MotionKind.UNKNOWN -> ContainerPeek.of(source)
            ?: VideoSource.probe(source, kind)?.let { VideoPeek(source, it.width, it.height) }
    }

    @Synchronized
    private fun forget() {
        runCatching { peek?.close() }
        peek = null
        peekOf = ""
    }

    /**
     * One round of watching the piece [cut] of [source]: read as for the pack ([decode]), with each picture, reduced to [maxSide], handed to [live] at its instant and nothing written.
     * False when no movement came out. It holds the lock of this object for the round, so the single pictures of the cut's screen wait and no second decoder is opened on the file.
     */
    @Synchronized
    internal fun play(source: File, cut: MotionCut, maxSide: Int, live: LivePictures, cancelled: () -> Boolean): Boolean = reading {
        forget()
        val watch = MotionWatch(cancelled) {}
        watch.check()
        val info = read(source, MotionRun(File(source.path + ".play"), watch, cut, maxSide, live), MotionPlacer { it })
        if (info != null) live.finish()
        info != null
    }

    @Synchronized
    override fun decode(source: File, pack: File, cut: MotionCut, place: (Bitmap) -> Bitmap, cancelled: () -> Boolean, progress: (Int) -> Unit): MotionInfo? {
        forget()
        val watch = MotionWatch(cancelled, progress)
        val part = File(pack.path + ".part")
        return reading {
            try {
                watch.check()
                val info = read(source, MotionRun(part, watch, cut), MotionPlacer(place))
                if (info != null) {
                    if (!part.renameTo(pack)) throw WallpaperFailure(WallpaperProblem.NO_ROOM)
                    val what = "${info.route}, ${info.width}x${info.height}, ${info.frames} pictures of ${info.keptW}x${info.keptH}, cut ${info.cut}"
                    val short = if (info.shorter) ", stopped short" else ""
                    RideDiagnostics.log("wallpaper", "moving picture: $what$short")
                    watch.at(100)
                }
                info
            } finally {
                part.delete()
            }
        }
    }

    private fun read(source: File, run: MotionRun, placer: MotionPlacer): MotionInfo? = when (val kind = MotionSniff.kind(head(source))) {
        MotionKind.STILL -> null
        MotionKind.GIF -> Animations.gif(source, placer, run)
        MotionKind.WEBP -> Animations.webp(source, placer, run, ::stillPixels)
        MotionKind.PNG -> PngAnimation.read(source, placer, run, ::stillPixels)
        MotionKind.SEQUENCE, MotionKind.VIDEO, MotionKind.UNKNOWN -> VideoFrames(source, kind, run, placer).read()
    }

    /** Every failure of [block] said as a [WallpaperFailure]; a cancellation stays one. */
    @Suppress("TooGenericExceptionCaught") // a decoder fails by many kinds of exception: all of them are a file that cannot be read
    private fun <T> reading(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: WallpaperFailure) {
        throw e
    } catch (e: IOException) {
        throw WallpaperFailure(WallpaperProblems.ofChoosing(e), e)
    } catch (e: OutOfMemoryError) {
        throw WallpaperFailure(WallpaperProblem.TOO_BIG, e)
    } catch (e: Exception) {
        throw WallpaperFailure(WallpaperProblem.UNSUPPORTED, e)
    }

    private fun head(source: File): ByteArray = source.inputStream().use { input ->
        val head = ByteArray(MotionSniff.HEAD_BYTES)
        var n = 0
        while (n < head.size) {
            val got = input.read(head, n, head.size - n)
            if (got < 0) break
            n += got
        }
        head.copyOf(n)
    }

    /** A frame of a WebP or of a PNG, a still picture of its own. */
    private fun stillPixels(picture: ByteArray, width: Int, height: Int): IntArray? {
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(picture))) { decoder, info, _ ->
                // The bitstream has a size of its own: one that is not the box's is a damaged file.
                if (info.size.width != width || info.size.height != height) throw IOException("a frame of another size")
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isUnpremultipliedRequired = true
            }
        } catch (_: IOException) {
            return null
        }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()
        return pixels
    }
}
