package com.reau.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import com.reau.app.R
import com.reau.app.ui.theme.StatusErro
import com.reau.app.ui.theme.StatusSucesso

/** Paints a [TripCard] with Android's canvas and REau's letters. What these have no shape for (an emoji, another alphabet) comes from the phone's, as on the screen. */
internal class TripPainter private constructor(context: Context, private var canvas: Canvas) : TripBrush {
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
            TripStroke.AHEAD -> pen(FAINT_PATH, PATH, Paint.Cap.ROUND)
            TripStroke.GAP_AHEAD -> pen(FAINT_GAP, GAP, Paint.Cap.BUTT).apply { pathEffect = DashPathEffect(floatArrayOf(DASH, DASH), 0f) }
            TripStroke.SHADOW -> pen(SHADE, PATH, Paint.Cap.ROUND)
            TripStroke.STEM -> pen(TripCard.MARFIM, SCALE, Paint.Cap.ROUND)
        }
    }
    private val panel = paint(TripCard.PANEL)
    private val mark = paint(TripCard.MARFIM)
    private val ring = pen(TripCard.MARFIM, RING_LINE, Paint.Cap.BUTT)
    private val startDot = paint(StatusSucesso.toArgb())
    private val endDot = paint(StatusErro.toArgb())
    private val dotEdge = pen(TripCard.MARFIM, DOT_EDGE, Paint.Cap.BUTT)
    private val curtain = paint(CURTAIN)
    private val curtainAhead = paint(CURTAIN_AHEAD)

    override fun width(text: String, type: TripType): Float = letters.getValue(type).measureText(text)

    override fun text(text: String, x: Float, y: Float, type: TripType) = canvas.drawText(text, x, y, letters.getValue(type))

    override fun smaller(text: String, x: Float, y: Float, type: TripType, by: Float) {
        val pen = letters.getValue(type)
        pen.textSize = type.size * by
        canvas.drawText(text, x, y, pen)
        pen.textSize = type.size
    }

    override fun panel(from: TripSpot, to: TripSpot) = canvas.drawRoundRect(from.x, from.y, to.x, to.y, CORNER, CORNER, panel)

    override fun line(through: List<TripSpot>, stroke: TripStroke) {
        canvas.drawPath(pathOf(through), strokes.getValue(stroke))
    }

    override fun mark(at: TripSpot, start: Boolean) {
        // What is shared is over: its end is an arrival.
        canvas.drawCircle(at.x, at.y, TripCard.DOT, if (start) startDot else endDot)
        canvas.drawCircle(at.x, at.y, TripCard.DOT, dotEdge)
    }

    override fun bothMark(at: TripSpot) {
        val radius = TripCard.DOT
        // The start's half on the left and the end's on the right; degrees from three o'clock the way of the clock.
        canvas.drawArc(at.x - radius, at.y - radius, at.x + radius, at.y + radius, QUARTER, HALF, true, startDot)
        canvas.drawArc(at.x - radius, at.y - radius, at.x + radius, at.y + radius, -QUARTER, HALF, true, endDot)
        canvas.drawCircle(at.x, at.y, radius, dotEdge)
    }

    override fun fill(corners: List<TripSpot>, ahead: Boolean) =
        canvas.drawPath(pathOf(corners).apply { close() }, if (ahead) curtainAhead else curtain)

    override fun bike(at: TripSpot, known: Boolean) {
        canvas.drawCircle(at.x, at.y, BIKE, if (known) mark else panel)
        canvas.drawCircle(at.x, at.y, BIKE, if (known) strokes.getValue(TripStroke.PATH) else ring)
    }

    /** The next frame of a video goes on [next], with the same letters and pens. */
    fun on(next: Canvas): TripPainter = apply { canvas = next }

    companion object {
        private const val PATH = 9f
        private const val GAP = 5f
        private const val DASH = 14f
        private const val SCALE = 4f
        private const val CORNER = 32f
        private const val QUARTER = 90f
        private const val HALF = 180f
        private const val DOT_EDGE = 3f
        private const val RING_LINE = 5f

        private const val BIKE = 15f

        /** Ouro, the grey of the gaps and Marfim, faint by being mixed with the ground of the drawing: where two pieces overlap, seeing through would show as beads. */
        private const val FAINT_PATH = 0xFF5B4810.toInt()
        private const val FAINT_GAP = 0xFF4F4A40.toInt()
        private const val SHADE = 0xFF464139.toInt()
        private const val CURTAIN = 0x52E1AD01
        private const val CURTAIN_AHEAD = 0x1FE1AD01

        /** A brush for the frames of a video, one after the other ([on]); it reads the letters once. */
        fun brush(context: Context, canvas: Canvas) = TripPainter(context, canvas)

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

private fun pathOf(through: List<TripSpot>) = Path().apply {
    through.forEachIndexed { i, spot -> if (i == 0) moveTo(spot.x, spot.y) else lineTo(spot.x, spot.y) }
}
