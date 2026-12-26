package com.reau.app.card.motion

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import java.io.ByteArrayOutputStream

/** Each picture through the caller's [place], then to a JPEG. The bitmap handed over is made for that picture alone, and let go once it is written. */
internal class MotionPlacer(private val place: (Bitmap) -> Bitmap) : MotionEncoder {
    @Suppress("TooGenericExceptionCaught") // whatever the placing throws is that the drawing failed, not the decoder that was feeding it
    fun picture(bitmap: Bitmap): MotionPicture {
        val placed = try {
            place(bitmap)
        } catch (e: RuntimeException) {
            throw WallpaperFailure(WallpaperProblem.DRAW_FAILED, e)
        }
        val out = ByteArrayOutputStream()
        if (!placed.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) throw WallpaperFailure(WallpaperProblem.DRAW_FAILED)
        val made = MotionPicture(out.toByteArray(), placed.width, placed.height)
        // The one handed over is this class's, written or drawn from by now. Another one given back is the placing's own: it may use it again.
        bitmap.recycle()
        return made
    }

    override fun picture(pixels: IntArray, w: Int, h: Int): MotionPicture = picture(bitmapOf(pixels, w, h))

    companion object {
        const val JPEG_QUALITY = 90

        fun bitmapOf(pixels: IntArray, w: Int, h: Int): Bitmap = createBitmap(w, h).apply { setPixels(pixels, 0, w, 0, 0, w, h) }
    }
}
