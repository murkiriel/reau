package com.reau.app.card

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.reau.app.data.RideDiagnostics
import com.reau.app.video.DashGlass
import java.io.File
import java.io.IOException

/**
 * What the wallpaper's picture needs of Android: reading a photo with [ImageDecoder] (it turns the photo upright by its EXIF, reads HEIC where the phone can, takes the first frame of
 * an animation, and decodes at the size asked, so a photo of tens of megapixels is never held whole), and drawing the dash's frame. The rules around them are in
 * [WallpaperStore], [WallpaperFrame] and [PicturePlacement].
 */
object WallpaperImaging : WallpaperStore.Imaging {
    private const val JPEG_QUALITY = 90

    /** The store of this app: its folder `wallpaper` under the files the app alone can read, with the ride log for its lines (a format, sizes and times, never an address or a name). */
    fun storeOf(context: Context): WallpaperStore =
        WallpaperStore(File(context.filesDir, "wallpaper"), this, { RideDiagnostics.log("wallpaper", it) })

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
        try {
            // A JPEG has no transparency: what the photo leaves clear goes over black, as in the frame.
            val flat = if (bitmap.hasAlpha()) over(bitmap) else bitmap
            original.outputStream().use { check(flat.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)) { "the copy was not written" } }
        } catch (e: IOException) {
            throw WallpaperFailure(WallpaperProblem.NO_ROOM, e)
        }
        val size = kept ?: WallpaperFrame.Size(bitmap.width, bitmap.height)
        return WallpaperStore.Imaging.Info(mime, width, height, size.w, size.h)
    }

    @Suppress("TooGenericExceptionCaught") // as in keepOriginal
    override fun drawFrame(original: File, frame: File) {
        val picture = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(original)) { decoder, _, _ -> decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
        } catch (e: Exception) {
            throw WallpaperFailure(WallpaperProblem.NOT_READABLE, e)
        }
        val bitmap = compose(picture)
        try {
            frame.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "the frame was not written" } }
        } catch (e: IOException) {
            throw WallpaperFailure(WallpaperProblem.NO_ROOM, e)
        }
    }

    /** The dash's frame for [picture]: whole and centred as [PicturePlacement] says, black around it and past the glass's rim ([WallpaperFrame.blackOutsideGlass]). */
    fun compose(picture: Bitmap): Bitmap {
        val frame = createBitmap(DashGlass.FRAME_W, DashGlass.FRAME_H).apply { eraseColor(WallpaperFrame.BLACK) }
        val at = PicturePlacement.inFrame(picture.width, picture.height)
        // A large picture is halved on its way down, so that the last step is a reduction of less than 2 and a fine texture is not left in grains.
        var scaled = picture
        repeat(WallpaperFrame.halvings(picture.width, picture.height, at.w, at.h)) {
            scaled = scaled.scale(scaled.width / 2, scaled.height / 2)
        }
        Canvas(frame).drawBitmap(scaled, null, Rect(at.x, at.y, at.right, at.bottom), Paint(Paint.FILTER_BITMAP_FLAG))
        val pixels = IntArray(DashGlass.FRAME_W * DashGlass.FRAME_H)
        frame.getPixels(pixels, 0, DashGlass.FRAME_W, 0, 0, DashGlass.FRAME_W, DashGlass.FRAME_H)
        WallpaperFrame.blackOutsideGlass(pixels)
        frame.setPixels(pixels, 0, DashGlass.FRAME_W, 0, 0, DashGlass.FRAME_W, DashGlass.FRAME_H)
        return frame
    }

    private fun over(picture: Bitmap): Bitmap = createBitmap(picture.width, picture.height).apply {
        eraseColor(WallpaperFrame.BLACK)
        Canvas(this).drawBitmap(picture, 0f, 0f, null)
    }
}
