package com.reau.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import com.reau.app.R

/** Paints a [TripCard] with Android's canvas and REau's letters. What these have no shape for (an emoji, another alphabet) comes from the phone's, as on the screen. */
internal class TripPainter private constructor(context: Context, private val canvas: Canvas) : TripBrush {
    private val letters = TripType.entries.associateWith { type ->
        paint(type.color).apply {
            typeface = ResourcesCompat.getFont(context, fontOf(type))
            textSize = type.size
        }
    }
    private val strokes = TripStroke.entries.associateWith { stroke ->
        when (stroke) {
            TripStroke.PATH -> pen(TripCard.OURO, PATH, Paint.Cap.ROUND)
            TripStroke.GAP -> pen(TripCard.SOFT, GAP, Paint.Cap.BUTT).apply { pathEffect = DashPathEffect(floatArrayOf(DASH, DASH), 0f) }
            TripStroke.SCALE -> pen(TripCard.MARFIM, SCALE, Paint.Cap.SQUARE)
        }
    }
    private val panel = paint(TripCard.PANEL)
    private val mark = paint(TripCard.MARFIM)
    private val ring = pen(TripCard.MARFIM, RING_LINE, Paint.Cap.BUTT)

    override fun width(text: String, type: TripType): Float = letters.getValue(type).measureText(text)

    override fun text(text: String, x: Float, y: Float, type: TripType) = canvas.drawText(text, x, y, letters.getValue(type))

    override fun panel(from: TripSpot, to: TripSpot) = canvas.drawRoundRect(from.x, from.y, to.x, to.y, CORNER, CORNER, panel)

    override fun line(through: List<TripSpot>, stroke: TripStroke) {
        val path = Path()
        through.forEachIndexed { i, spot -> if (i == 0) path.moveTo(spot.x, spot.y) else path.lineTo(spot.x, spot.y) }
        canvas.drawPath(path, strokes.getValue(stroke))
    }

    override fun mark(at: TripSpot, start: Boolean) {
        if (start) {
            canvas.drawCircle(at.x, at.y, RING, panel)
            canvas.drawCircle(at.x, at.y, RING, ring)
        } else {
            canvas.drawRect(at.x - SQUARE, at.y - SQUARE, at.x + SQUARE, at.y + SQUARE, mark)
        }
    }

    private fun paint(ink: Int) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = ink }

    private fun pen(ink: Int, wide: Float, end: Paint.Cap) = paint(ink).apply {
        style = Paint.Style.STROKE
        strokeWidth = wide
        strokeCap = end
        strokeJoin = Paint.Join.ROUND
    }

    private fun fontOf(type: TripType): Int = when (type) {
        TripType.NAME, TripType.BRAND, TripType.BRAND_END -> R.font.fraunces_600
        TripType.NUMBER -> R.font.hanken_grotesk_600
        TripType.DAY -> R.font.hanken_grotesk_500
        TripType.LABEL -> R.font.hanken_grotesk_400
    }

    companion object {
        private const val PATH = 9f
        private const val GAP = 5f
        private const val DASH = 14f
        private const val SCALE = 4f
        private const val CORNER = 32f
        private const val RING = 16f
        private const val RING_LINE = 5f

        /** Half of the side of the square of the end, which fits in the ring of the start. */
        private const val SQUARE = 8f

        /** [card] as a picture. It takes some tens of milliseconds: not for the main thread. */
        fun picture(context: Context, card: TripCard): Bitmap {
            val picture = createBitmap(TripCard.WIDE.toInt(), TripCard.HIGH.toInt())
            val canvas = Canvas(picture)
            canvas.drawColor(TripCard.GROUND)
            card.paint(TripPainter(context, canvas))
            return picture
        }
    }
}
