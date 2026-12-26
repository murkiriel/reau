package com.reau.app.card.motion

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import com.reau.app.card.WallpaperProblems
import com.reau.app.data.RideDiagnostics
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException

/**
 * The reader of moving wallpapers: it picks by what the file's bytes are ([MotionSniff]), never by its name. GIF and animated WebP are read by REau's own code ([Animations]),
 * everything else by the phone's decoders ([VideoFrames]).
 */
object MotionReaders : MotionDecoder {
    @Suppress("TooGenericExceptionCaught") // a decoder fails by many kinds of exception: all of them are a file that cannot be read
    override fun decode(source: File, pack: File, cancelled: () -> Boolean, progress: (Int) -> Unit): MotionInfo? {
        val watch = MotionWatch(cancelled, progress)
        val part = File(pack.path + ".part")
        return try {
            watch.check()
            val kind = MotionSniff.kind(head(source))
            val info = if (kind == MotionKind.STILL) null else MotionRun.atSizes(part, watch) { read(source, kind, it) }
            if (info != null) {
                if (!part.renameTo(pack)) throw WallpaperFailure(WallpaperProblem.NO_ROOM)
                RideDiagnostics.log("wallpaper", "moving picture: ${info.route}, ${info.width}x${info.height}, ${info.frames} pictures kept, cut ${info.cut}")
                watch.at(100)
            }
            info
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
        } finally {
            part.delete()
        }
    }

    private fun read(source: File, kind: MotionKind, run: MotionRun): MotionInfo? = when (kind) {
        MotionKind.STILL -> null
        MotionKind.GIF -> Animations.gif(source, ::jpeg, run)
        MotionKind.WEBP -> Animations.webp(source, ::jpeg, run, ::webpPixels)
        MotionKind.SEQUENCE, MotionKind.VIDEO, MotionKind.UNKNOWN -> VideoFrames(source, kind, run).read()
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

    private fun jpeg(pixels: IntArray, w: Int, h: Int, quality: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        return jpegOf(bitmap, quality).also { bitmap.recycle() }
    }

    internal fun jpegOf(bitmap: Bitmap, quality: Int): ByteArray = ByteArrayOutputStream().also {
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it)) throw WallpaperFailure(WallpaperProblem.UNSUPPORTED)
    }.toByteArray()

    private fun webpPixels(webp: ByteArray, width: Int, height: Int): IntArray? {
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(webp))) { decoder, info, _ ->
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
