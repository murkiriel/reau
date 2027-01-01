package com.reau.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.util.SparseArray
import androidx.core.content.ContextCompat
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import com.reau.app.R
import com.reau.app.ui.theme.StatusErro
import com.reau.app.ui.theme.StatusSucesso
import kotlin.math.roundToInt

/** Paints a [TripCard] with Android's canvas and REau's letters, in the colours of [paper]. What these have no shape for (an emoji, another alphabet) comes from the phone's, as on the screen. */
internal class TripPainter private constructor(private val context: Context, var canvas: Canvas, private val paper: TripPaper) : TripBrush {
    private val letters = TripType.entries.associateWith { type ->
        paint(paper.colorOf(type)).apply {
            typeface = ResourcesCompat.getFont(context, fontOf(type))
            textSize = type.size
        }
    }
    private val strokes = TripStroke.entries.associateWith { stroke ->
        when (stroke) {
            TripStroke.EDGE -> pen(paper.way.casing, PATH + CASING * 2, Paint.Cap.ROUND)
            TripStroke.EDGE_AHEAD -> pen(paper.ahead.casing, PATH + CASING * 2, Paint.Cap.ROUND)
            TripStroke.PATH -> pen(TripPaper.GOLD, PATH, Paint.Cap.ROUND)
            TripStroke.GAP -> pen(paper.way.gap, GAP, Paint.Cap.BUTT).apply { pathEffect = DashPathEffect(floatArrayOf(DASH, DASH), 0f) }
            TripStroke.SCALE -> pen(paper.letters.ink, SCALE, Paint.Cap.SQUARE)
            TripStroke.CLOTH -> pen(TripPaper.GOLD, SCALE, Paint.Cap.ROUND).apply { style = Paint.Style.FILL_AND_STROKE }
            TripStroke.SIGN -> pen(paper.letters.ink, SCALE, Paint.Cap.ROUND).apply { style = Paint.Style.FILL_AND_STROKE }
            TripStroke.SIGN_EDGE -> pen(paper.grounds.panel, PATH + CASING, Paint.Cap.ROUND)
            TripStroke.FOOT -> paint(paper.grounds.foot)
            TripStroke.AHEAD -> pen(paper.ahead.way, PATH, Paint.Cap.ROUND)
            TripStroke.GAP_AHEAD -> pen(paper.ahead.gap, GAP, Paint.Cap.BUTT).apply { pathEffect = DashPathEffect(floatArrayOf(DASH, DASH), 0f) }
            TripStroke.SHADOW -> pen(paper.way.shade, PATH, Paint.Cap.ROUND)
            TripStroke.STEM -> pen(paper.letters.ink, SCALE, Paint.Cap.ROUND)
        }
    }

    private val panel = paint(paper.grounds.panel)
    private val edge = paper.grounds.edge.takeIf { it != 0 }?.let { pen(it, EDGE, Paint.Cap.BUTT) }
    private val gold = paint(TripPaper.GOLD)
    private val goldShade = paint(TripPaper.GOLD_SHADE)
    private val mark = paint(paper.letters.ink)
    private val ring = pen(paper.letters.ink, RING_LINE, Paint.Cap.BUTT)
    private val startDot = paint(StatusSucesso.toArgb())
    private val endDot = paint(StatusErro.toArgb())
    private val dotEdge = pen(paper.letters.ink, DOT_EDGE, Paint.Cap.BUTT)
    private val curtain = paint(paper.way.curtain)
    private val curtainAhead = paint(paper.ahead.curtain)

    /** Read once each, at the first tile that has it. */
    private val icons = SparseArray<Drawable>()

    /** The one path of every line, so that none is made at each frame. */
    private val trace = Path()

    override fun width(text: String, type: TripType): Float = letters.getValue(type).measureText(text)

    override fun text(text: String, x: Float, y: Float, type: TripType, by: Float) {
        val pen = letters.getValue(type)
        pen.textSize = type.size * by
        canvas.drawText(text, x, y, pen)
        pen.textSize = type.size
    }

    override fun panel(from: TripSpot, to: TripSpot) = canvas.card(from, to, CORNER, panel, edge)

    override fun tile(from: TripSpot, to: TripSpot, filled: Boolean) = canvas.card(from, to, TILE_CORNER, if (filled) gold else panel, edge)

    override fun icon(icon: Int, from: TripSpot, side: Float, filled: Boolean) {
        canvas.drawRoundRect(from.x, from.y, from.x + side, from.y + side, ICON_CORNER, ICON_CORNER, if (filled) goldShade else gold)
        val drawn = icons.get(icon) ?: checkNotNull(ContextCompat.getDrawable(context, icon)).mutate().also {
            it.setTint(TripPaper.ON_GOLD)
            icons.put(icon, it)
        }
        val inset = side * ICON_INSET
        val left = (from.x + inset).roundToInt()
        val top = (from.y + inset).roundToInt()
        drawn.setBounds(left, top, (from.x + side - inset).roundToInt(), (from.y + side - inset).roundToInt())
        drawn.draw(canvas)
    }

    /** The colours that have no outline say so with none for it ([TripWay.casing]). */
    override val outlined = paper.way.casing != 0
    override val outlinedAhead = paper.ahead.casing != 0
    override val footed = paper.grounds.foot != 0

    override fun line(through: List<TripSpot>, stroke: TripStroke) {
        // Ahead may have no outline where the way behind has: nothing is painted with no colour.
        val pen = strokes.getValue(stroke).takeIf { it.alpha != 0 } ?: return
        canvas.drawPath(trace.along(through), pen)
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
        canvas.drawPath(trace.along(corners).apply { close() }, if (ahead) curtainAhead else curtain)

    override fun bike(at: TripSpot, known: Boolean) {
        canvas.drawCircle(at.x, at.y, BIKE, if (known) mark else panel)
        canvas.drawCircle(at.x, at.y, BIKE, if (known) strokes.getValue(TripStroke.PATH) else ring)
    }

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
        private const val CASING = 3f
        private const val EDGE = 2f
        private const val TILE_CORNER = 24f
        private const val ICON_CORNER = 20f
        private const val ICON_INSET = 0.18f

        /** A brush for the frames of a video, one after the other, each on the [canvas] that it is given then; it reads the letters once. */
        fun brush(context: Context, canvas: Canvas, paper: TripPaper) = TripPainter(context, canvas, paper)

        /** [card] as a picture. It takes some tens of milliseconds: not for the main thread. */
        fun picture(context: Context, card: TripCard, paper: TripPaper): Bitmap {
            val picture = createBitmap(TripCard.WIDE.toInt(), TripCard.HIGH.toInt())
            val canvas = Canvas(picture)
            canvas.drawColor(paper.grounds.ground)
            card.paint(TripPainter(context, canvas, paper))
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
    TripType.NAME, TripType.BRAND, TripType.BRAND_END, TripType.NUMBER, TripType.NUMBER_ON -> R.font.fraunces_600
    TripType.UNIT, TripType.UNIT_ON -> R.font.hanken_grotesk_600
    TripType.DAY -> R.font.hanken_grotesk_500
    TripType.LABEL, TripType.NOTE, TripType.TILE, TripType.TILE_ON -> R.font.hanken_grotesk_400
}

private fun Canvas.card(from: TripSpot, to: TripSpot, corner: Float, fill: Paint, edge: Paint?) {
    drawRoundRect(from.x, from.y, to.x, to.y, corner, corner, fill)
    edge?.let { drawRoundRect(from.x, from.y, to.x, to.y, corner, corner, it) }
}

/** The line [through] these places, in the one path of them all. */
private fun Path.along(through: List<TripSpot>): Path {
    rewind()
    for (i in through.indices) if (i == 0) moveTo(through[i].x, through[i].y) else lineTo(through[i].x, through[i].y)
    return this
}
