package com.reau.app.ui.season

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get

/** What the scenes need of the letters, read off the font itself: where the top of the name is, its width, and the points of the year's digits. */
class SeasonGlyphs(private val typeface: Typeface) {
    private fun paint(size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = this@SeasonGlyphs.typeface
        textSize = size
        letterSpacing = -0.02f // the name's own style (displaySmall)
    }

    /** The name's width in units ([SeasonStage]). */
    fun nameWidth(): Float = paint(SeasonStage.NAME_SIZE).measureText(NAME)

    /** The name's outline in units, where the light of the fireworks shines. */
    fun namePath(): Path {
        val outline = android.graphics.Path()
        paint(SeasonStage.NAME_SIZE).getTextPath(NAME, 0, NAME.length, SeasonStage.NAME_X, SeasonStage.BASE, outline)
        return outline.asComposePath()
    }

    fun nameTops(): NameTops {
        val steps = NameTops.STEPS
        val x0 = (SeasonStage.NAME_X - NameTops.X0) * steps
        return reading(NAME, SeasonStage.NAME_SIZE * steps, 100 * steps.toInt(), 50 * steps.toInt(), x0, SeasonStage.BASE * steps) {
            NameTops(FloatArray(width) { x -> (0 until height).firstOrNull { y -> filled(x, y) }?.let { it / steps } ?: NameTops.NONE })
        }
    }

    /** The points that fill [text], a little over a unit apart: x from its middle, y from its baseline (up is negative). */
    fun points(text: String): List<Pair<Float, Float>> {
        val zoom = 4f
        val size = DIGIT_SIZE * zoom
        val wide = paint(size).measureText(text)
        return reading(text, size, wide.toInt() + 2, size.toInt() + 2, 1f, size) {
            val found = ArrayList<Pair<Float, Float>>()
            var y = 0f
            while (y < height) {
                var x = 0f
                while (x < width) {
                    if (filled(x.toInt(), y.toInt())) found += (x - 1f - wide / 2f) / zoom to (y - size) / zoom
                    x += POINT_GAP * zoom
                }
                y += POINT_GAP * zoom
            }
            found
        }
    }

    @Suppress("LongParameterList") // the text, its place, and what to read
    private inline fun <T> reading(text: String, size: Float, width: Int, height: Int, x: Float, baseline: Float, read: Bitmap.() -> T): T {
        val bitmap = createBitmap(width, height)
        return try {
            Canvas(bitmap).drawText(text, x, baseline, paint(size))
            bitmap.read()
        } finally {
            bitmap.recycle()
        }
    }

    private fun Bitmap.filled(x: Int, y: Int): Boolean = this[x, y] ushr 24 > 120

    private companion object {
        const val NAME = "REau"
        const val DIGIT_SIZE = 23f
        const val POINT_GAP = 1.05f
    }
}
