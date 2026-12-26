package com.reau.app.card

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import com.reau.app.card.motion.LivePictures
import com.reau.app.card.motion.MotionCut
import java.util.concurrent.CancellationException
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import androidx.core.graphics.createBitmap
import com.reau.app.card.motion.MotionReaders
import com.reau.app.dash.DashConfig
import com.reau.app.data.RideDiagnostics
import com.reau.app.video.DashGlass
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * What the wallpaper's picture needs of Android: reading a photo with [ImageDecoder] (it turns the photo upright by its EXIF, reads HEIC where the phone can, takes the first frame of
 * an animation, and decodes at the size asked, so a photo of tens of megapixels is never held whole), and drawing the dash's frame. The rules around them are in
 * [WallpaperStore], [WallpaperFrame] and [PicturePlacement].
 */
@Suppress("TooManyFunctions") // every reading and drawing of the wallpaper that needs Android, each a short function
object WallpaperImaging : WallpaperStore.Imaging {
    private const val JPEG_QUALITY = 90

    /**
     * The gallery of this app: its folder `wallpaper` under the files the app alone can read, a store for each picture, with the ride log for their lines (a format, sizes and times,
     * never an address or a name).
     */
    fun galleryOf(context: Context): WallpaperGallery = WallpaperGallery(
        File(context.filesDir, "wallpaper"), WallpaperExamples.entryIds, { RideDiagnostics.log("wallpaper", it) },
    ) { dir -> WallpaperStore(dir, this, { RideDiagnostics.log("wallpaper", it) }, decoder = MotionReaders) }

    @Suppress("TooGenericExceptionCaught") // a decoder fails by many kinds of exception: all of them are a picture that does not open
    override fun keepOriginal(source: File, original: File): WallpaperStore.Imaging.Info {
        var mime = "?"
        var width = 0
        var height = 0
        var kept: WallpaperFrame.Size? = null
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(source)) { decoder, info, _ ->
                mime = info.mimeType
                width = info.size.width
                height = info.size.height
                val size = WallpaperFrame.reducedSize(width, height) ?: throw WallpaperFailure(WallpaperProblem.TOO_BIG)
                kept = size
                decoder.setTargetSize(size.w, size.h)
                // Software: the picture is drawn with a Canvas and its pixels are read; a photo in another colour space (wide gamut) is turned into sRGB.
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            }
        } catch (e: WallpaperFailure) {
            throw e
        } catch (e: Exception) {
            throw WallpaperFailure(WallpaperProblem.UNSUPPORTED, e)
        }
        // A JPEG has no transparency: what the photo leaves clear goes over black, as in the frame.
        val flat = if (bitmap.hasAlpha()) over(bitmap) else bitmap
        writePicture(original) { flat.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        val size = kept ?: WallpaperFrame.Size(bitmap.width, bitmap.height)
        return WallpaperStore.Imaging.Info(mime, width, height, size.w, size.h)
    }

    /** The kept photo as pixels, upright; a [WallpaperFailure] says why it cannot be read. */
    @Suppress("TooGenericExceptionCaught") // as in keepOriginal
    fun readOriginal(original: File): WallpaperPhoto {
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(original)) { decoder, _, _ -> decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
        } catch (e: Exception) {
            throw WallpaperFailure(WallpaperProblem.NOT_READABLE, e)
        }
        return photoOf(bitmap)
    }

    /** The pixels of [bitmap] as a photo of the editor. */
    fun photoOf(bitmap: Bitmap): WallpaperPhoto {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return WallpaperPhoto(bitmap.width, bitmap.height, pixels)
    }

    /** [pixels] (526×300, ARGB) as a bitmap of the dash's frame. */
    fun bitmapOf(pixels: IntArray): Bitmap = createBitmap(DashGlass.FRAME_W, DashGlass.FRAME_H).apply {
        setPixels(pixels, 0, DashGlass.FRAME_W, 0, 0, DashGlass.FRAME_W, DashGlass.FRAME_H)
    }

    override fun drawFrame(original: File, frame: File, params: WallpaperParams) {
        val bitmap = bitmapOf(WallpaperPixels.render(readOriginal(original), params).frame)
        writePicture(frame) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    override fun placer(params: WallpaperParams, sample: Bitmap?): (Bitmap) -> Bitmap {
        var sigma = sample?.let { WallpaperPixels.render(photoOf(it), params, null).sigma }
        return { picture ->
            val done = WallpaperPixels.render(photoOf(picture), params, sigma)
            sigma = done.sigma
            val video = DashConfig.VIDEO_FRAME
            createBitmap(video.width, video.height).apply { setPixels(WallpaperPixels.continued(done.frame), 0, video.width, 0, 0, video.width, video.height) }
        }
    }

    override fun keepFramed(packed: ByteArray, to: File) {
        val picture = BitmapFactory.decodeByteArray(packed, 0, packed.size) ?: throw WallpaperFailure(WallpaperProblem.NOT_READABLE)
        writePicture(to) { framePart(picture).compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
    }

    /** The dash's 526×300 of a picture of the movement, without what continues it to the video's size. */
    fun framePart(picture: Bitmap): Bitmap = Bitmap.createBitmap(picture, 0, 0, DashGlass.FRAME_W, DashGlass.FRAME_H)

    /** The picture [atMs] into the moving picture that waits in [store] for its cut, no longer than [maxSide] on a side; null when there is none to be had. It reads a file: not for the main thread. */
    fun stagedPicture(store: WallpaperStore, atMs: Long, maxSide: Int): Bitmap? =
        runCatching { MotionReaders.picture(store.stagedFile, atMs, maxSide) }.getOrNull()

    /**
     * The piece [cut] of the moving picture waiting in [store], watched: round after round at its own pace, each picture given to [show], until [cancelled] says so (it then ends by a
     * [java.util.concurrent.CancellationException]). A failure to read it is thrown. No sound. Not for the main thread.
     */
    fun playStaged(store: WallpaperStore, cut: MotionCut, cancelled: () -> Boolean, show: (Bitmap) -> Unit) {
        val stop = { if (cancelled()) throw CancellationException("the watching of the piece ended") }
        while (true) {
            val live = LivePictures({ jpeg -> BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.let(show) }, SystemClock::elapsedRealtime, stop)
            stop()
            if (!MotionReaders.play(store.stagedFile, cut, PLAY_SIDE, live, cancelled)) throw WallpaperFailure(WallpaperProblem.UNSUPPORTED)
        }
    }

    /** The longest side of a picture while the piece is watched: the frame's width and some room to zoom. */
    private const val PLAY_SIDE = 720

    /** One drawn picture of a moving wallpaper, into [reuse] when it is given (the same size, mutable). */
    fun decodeMotionPicture(jpeg: ByteArray, reuse: Bitmap?): Bitmap {
        val options = BitmapFactory.Options().apply {
            inMutable = true
            inBitmap = reuse
        }
        val video = DashConfig.VIDEO_FRAME
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)?.takeIf { it.width == video.width && it.height == video.height }
            ?: throw WallpaperFailure(WallpaperProblem.NOT_READABLE)
    }

    /** The dash's frame for [picture] as [params] place it ([WallpaperParams.DEFAULT]: whole and centred), black around it and past the glass's rim ([WallpaperFrame.blackOutsideGlass]). */
    fun compose(picture: Bitmap, params: WallpaperParams = WallpaperParams.DEFAULT): Bitmap = bitmapOf(WallpaperPixels.render(photoOf(picture), params).frame)

    private fun over(picture: Bitmap): Bitmap = createBitmap(picture.width, picture.height).apply {
        eraseColor(WallpaperFrame.BLACK)
        Canvas(this).drawBitmap(picture, 0f, 0f, null)
    }
}

/**
 * [compress] (a [Bitmap.compress]) into [file]. On a full disk it does not throw: Android takes the stream's exception and answers false. Either way the picture was not written for want of
 * room ([WallpaperProblem.NO_ROOM]), and not because it could not be read.
 */
internal fun writePicture(file: File, compress: (OutputStream) -> Boolean) {
    val written = try {
        file.outputStream().use(compress)
    } catch (e: IOException) {
        throw WallpaperFailure(WallpaperProblem.NO_ROOM, e)
    }
    if (!written) throw WallpaperFailure(WallpaperProblem.NO_ROOM)
}
