package com.reau.app.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.graphics.createBitmap

/**
 * How [MsClock]'s time is inked, one way for both places that show it: the video to the dash and the "Tela do Android Auto". White fixed-width digits on a black
 * box, so a camera reads them over any map. On the dash it is laid on the output only, over everything else: the screen classifier reads Android Auto's own picture
 * ([CompositorGl.look]), so the clock is never in what it reads. One bitmap is kept and written again for each frame.
 */
class MsClockInk {
    private var bitmap: Bitmap? = null

    fun render(text: String, size: Int): Bitmap {
        val (width, height) = MsClockOverlay.box(size)
        val picture = bitmap?.takeIf { it.width == width && it.height == height } ?: createBitmap(width, height).also { release(); bitmap = it }
        draw(Canvas(picture), text, size, 0f, 0f)
        return picture
    }

    fun release() {
        bitmap?.recycle()
        bitmap = null
    }

    companion object {
        /** Draws [text] with its box's top-left corner at ([left], [top]), everything multiplied by [scale]. */
        @Suppress("LongParameterList") // the box's place, its letters and the scale
        fun draw(canvas: Canvas, text: String, size: Int, left: Float, top: Float, scale: Float = 1f) {
            val (width, height) = MsClockOverlay.box(size)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = size * scale
                textAlign = Paint.Align.CENTER
                color = Color.BLACK
            }
            canvas.drawRect(left, top, left + width * scale, top + height * scale, paint)
            paint.color = Color.WHITE
            canvas.drawText(text, left + width * scale / 2f, top + height * scale / 2f - (paint.ascent() + paint.descent()) / 2f, paint)
        }

        /** The compositor's clock layer, inking on [gl]; a failure goes to [log]. */
        internal fun layer(gl: CompositorGl, log: (String) -> Unit): MsClockLayer {
            val ink = MsClockInk()
            return MsClockLayer(
                paint = { text, look ->
                    gl.setClock(ink.render(text, look.size))
                    gl.drawClock(look.x, look.y)
                },
                drop = ink::release,
                failed = { log("compositor: the millisecond clock failed and is off: $it") },
            )
        }
    }
}
