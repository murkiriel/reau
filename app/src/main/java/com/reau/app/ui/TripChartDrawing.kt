package com.reau.app.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import com.reau.app.trips.TripScene

/** What of the chart is worked out once for each size of it, and drawn at each frame of the replay with the moment that it shows ([scene], null at rest). */
internal class ChartFrame(
    private val area: PaceArea, private val speeds: List<ChartBand>, private val rises: List<ChartBand>,
    private val speed: TripSpeedScale?, private val rise: TripRiseScale?,
) {
    fun DrawScope.draw(ride: TripRide, scene: TripScene?, ink: TripInk, rule: Color) {
        scales(area, rule, speed?.words, rise?.words)
        for (run in rises) risen(run, ink)
        // At rest the whole of it is as what has gone by, as on the drawing.
        val upTo = scene?.let { area.x(ride.shareOf(it.tMs)) } ?: size.width
        clipRect(right = upTo) { for (run in speeds) gone(run, ink) }
        clipRect(left = upTo) { for (run in speeds) line(run.line, ink.gap) }
        for ((from, to) in ride.lost) lost(area.x(from), area.x(to), area.bottom, ink)
        if (scene != null) cursor(area, upTo, level(ride, scene)?.let(area::y) ?: Float.NaN, ink)
    }

    /** Where the dot of the moment goes: on the line of the speeds, or, with none, on that of the altitudes. */
    private fun level(ride: TripRide, scene: TripScene): Float? {
        if (speed != null) return scene.speedCms?.let { (it / speed.axis.cms).toFloat() }
        val metres = ride.heights?.at(scene.tMs) ?: Float.NaN
        return if (metres.isNaN()) null else rise?.axis?.level(metres)
    }
}

/** Where the lines of a chart are, in pixels. */
internal class PaceArea(val left: Float, val right: Float, val top: Float, val bottom: Float) {
    /** From 0, the start of the trip, to 1, its end. */
    fun x(share: Float) = left + (right - left) * share

    /** From 0, the lowest line of the chart, to 1, its top one. */
    fun y(level: Float) = bottom - (bottom - top) * level

    companion object {
        /** That of a chart [wide] by [high] pixels, with [before] and [after] it for the numbers of the scales, and numbers [line] high. */
        fun of(wide: Float, high: Float, before: Float, after: Float, line: Int) = PaceArea(before, wide - after, line / 2f, high - line / 2f)
    }
}

/**
 * The line of the pieces [run] of [count], which have none missing between them, each at its [level] ([PaceArea.y]), and the area under it. They go from the edge of the first one to that of the last: a piece
 * alone would be a point.
 */
internal class ChartBand(run: IntRange, count: Int, area: PaceArea, level: (Int) -> Float) {
    private val levels = run.map(level)
    private val xs = (listOf(run.first.toFloat()) + run.map { it + 0.5f } + listOf(run.last + 1f)).map { area.x(it / count) }
    private val places = xs.zip(listOf(levels.first()) + levels + listOf(levels.last())) { x, at -> Offset(x, area.y(at)) }
    val line = path(places)
    val under = path(places + Offset(xs.last(), area.bottom) + Offset(xs.first(), area.bottom))

    private fun path(through: List<Offset>) = Path().apply { through.forEachIndexed { i, at -> if (i == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y) } }
}

/** The altitude, behind all. */
private fun DrawScope.risen(band: ChartBand, ink: TripInk) {
    drawPath(band.under, ink.path, RISE_FILL)
    drawPath(band.line, ink.path, RISE_LINE, Stroke(LINE.toPx(), join = StrokeJoin.Round))
}

/** The speed up to the moment shown. */
private fun DrawScope.gone(band: ChartBand, ink: TripInk) {
    drawPath(band.under, ink.path, GONE_FILL)
    line(band.line, ink.mark)
}

private fun DrawScope.line(path: Path, color: Color) = drawPath(path, color, style = Stroke(LINE.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

/** The upright line of the moment that the replay shows, at [x], with a dot on the chart's line when something is known there ([y], NaN when not). */
internal fun DrawScope.cursor(area: PaceArea, x: Float, y: Float, ink: TripInk) {
    drawLine(ink.mark, Offset(x, area.top), Offset(x, area.bottom), CURSOR.toPx())
    if (y.isNaN()) return
    drawCircle(ink.path, DOT.toPx(), Offset(x, y))
    drawCircle(ink.mark, DOT.toPx(), Offset(x, y), style = Stroke(CURSOR.toPx()))
}

/** The three lines, the numbers of the speeds at their left and those of the altitudes at their right. */
private fun DrawScope.scales(area: PaceArea, rule: Color, speed: TripPaceWords?, rise: TripPaceWords?) {
    for (i in 0 until SCALE_LINES) {
        val y = area.top + (area.bottom - area.top) * i / (SCALE_LINES - 1)
        drawLine(rule, Offset(area.left, y), Offset(area.right, y), 1.dp.toPx())
        fun at(word: TextLayoutResult, x: Float) = drawText(word, topLeft = Offset(x, y - word.size.height / 2f))
        speed?.lines?.get(i)?.let { at(it, area.left - PAD.toPx() - it.size.width) }
        rise?.lines?.get(i)?.let { at(it, area.right + PAD.toPx()) }
    }
}

internal fun DrawScope.lost(from: Float, to: Float, y: Float, ink: TripInk) {
    val stroke = gapStroke()
    drawLine(ink.gap, Offset(from, y), Offset(to, y), stroke.width, pathEffect = stroke.pathEffect)
}

private const val SCALE_LINES = 3

/** From the numbers to the lines they are of. */
private val PAD = 8.dp
private val LINE = 2.dp
private val CURSOR = 1.5.dp
private val DOT = 5.dp
private const val GONE_FILL = 0.55f
private const val RISE_FILL = 0.18f
private const val RISE_LINE = 0.7f
