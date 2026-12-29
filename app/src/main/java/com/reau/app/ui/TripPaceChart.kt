package com.reau.app.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.trips.TripPace
import com.reau.app.ui.components.hairline

/**
 * How fast the bike went along the whole trip, right over the bar that moves the replay, whose track it is as wide as ([side] is what the button beside the bar takes): the average in each piece of the time as a line,
 * between the lowest and the highest in it as a shade. A stop is at zero; where the GPS saw nothing there is no line, only the dashes that the drawing has there too. The upright line is the moment that the
 * replay shows, and a finger moves it. A screen reader hears [said] alone, and has the bar.
 */
@Composable
internal fun TripPaceChart(ride: TripRide, axis: TripAxis, words: TripPaceWords, side: Dp, said: String, player: TripPlayer) {
    val ink = tripInk()
    val rule = hairline(RULE, RULE_LIGHT)
    val high = chartHigh(words)
    // The trip being recorded is read again every ten seconds, with a finger on it or not: the finger goes on with the new reading.
    val latest by rememberUpdatedState(ride)
    val moved = Modifier.testTag("trip_pace").clearAndSetSemantics { contentDescription = said }.movedOver({ latest }, side, player)
    Spacer(
        moved.fillMaxWidth().height(high).drawWithCache {
            val area = PaceArea.of(size.width, size.height, side.toPx(), CHART_THUMB.toPx(), words.high)
            fun level(cms: Int) = (cms / axis.cms).toFloat()
            val runs = TripPace.runs(ride.pace).map { run ->
                ChartBand(run, ride.pace.size, area) { i -> ride.pace[i]!!.let { ChartLevel(level(it.low), level(it.mean), level(it.high)) } }
            }
            onDrawBehind {
                sideWords(words, area, rule)
                for ((from, to) in ride.lost) lost(area.x(from), area.x(to), area.bottom, ink)
                for (run in runs) band(run, ink)
                player.scene(ride.replay)?.let { scene ->
                    cursor(area, area.x(ride.shareOf(scene.tMs)), scene.speedCms?.let { area.y(level(it)) } ?: Float.NaN, ink)
                }
            }
        },
    )
}

/** A tap, or a finger going sideways, takes the replay to the moment under it. */
internal fun Modifier.movedOver(ride: () -> TripRide, side: Dp, player: TripPlayer): Modifier {
    fun PointerInputScope.momentAt(x: Float) = ride().momentOf(((x - side.toPx()) / (size.width - side.toPx())).coerceIn(0f, 1f))
    return pointerInput(player, side) { detectTapGestures { player.moveTo(momentAt(it.x)) } }.pointerInput(player, side) {
        player.heldIn {
            detectHorizontalDragGestures(onDragEnd = player::release, onDragCancel = player::release) { change, _ -> player.hold(momentAt(change.position.x)) }
        }
    }
}

/** Where the lines of a chart are, in pixels. */
internal class PaceArea(val left: Float, val right: Float, val top: Float, val bottom: Float) {
    /** From 0, the start of the trip, to 1, its end. */
    fun x(share: Float) = left + (right - left) * share

    /** From 0, the lowest line of the chart, to 1, its top one. */
    fun y(level: Float) = bottom - (bottom - top) * level

    companion object {
        /** That of a chart [wide] by [high] pixels, with [side] for the words and the button, the bar's [thumb], and words [line] high. */
        fun of(wide: Float, high: Float, side: Float, thumb: Float, line: Int) = PaceArea(side + thumb / 2, wide - thumb / 2, line * 1.5f, high - line / 2f)
    }
}

/** A piece of a chart: its lowest, its mean and its highest, each as a level of [PaceArea.y]. */
internal class ChartLevel(val low: Float, val mean: Float, val high: Float)

/** The line and the shade of the pieces [run] of [count], which have none missing between them. They go from the edge of the first one to that of the last: a piece alone would be a point. */
internal class ChartBand(run: IntRange, count: Int, area: PaceArea, level: (Int) -> ChartLevel) {
    private val pieces = run.map(level)
    private val xs = (listOf(run.first.toFloat()) + run.map { it + 0.5f } + listOf(run.last + 1f)).map { area.x(it / count) }
    private val through = listOf(pieces.first()) + pieces + listOf(pieces.last())
    val line = path(places(area) { it.mean })
    val shade = path(places(area) { it.high } + places(area) { it.low }.asReversed())

    private fun places(area: PaceArea, of: (ChartLevel) -> Float) = xs.zip(through) { x, piece -> Offset(x, area.y(of(piece))) }

    private fun path(places: List<Offset>) = Path().apply { places.forEachIndexed { i, at -> if (i == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y) } }
}

internal fun DrawScope.band(band: ChartBand, ink: TripInk) {
    drawPath(band.shade, ink.path, SHADE)
    drawPath(band.line, ink.edge ?: ink.path, style = Stroke(LINE.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** The upright line of the moment that the replay shows, at [x], with a dot on the chart's line when something is known there ([y], NaN when not). */
internal fun DrawScope.cursor(area: PaceArea, x: Float, y: Float, ink: TripInk) {
    drawLine(ink.mark, Offset(x, area.top), Offset(x, area.bottom), CURSOR.toPx())
    if (!y.isNaN()) drawCircle(ink.mark, DOT.toPx(), Offset(x, y))
}

/** How high a chart with these [words] is. */
@Composable
internal fun chartHigh(words: TripPaceWords): Dp = with(LocalDensity.current) { maxOf(LOWEST, words.high.toDp() * LINES) + words.high.toDp() * 2 }

/** The bar's thumb (Material 3), whose middle goes from half of it to half of it before the end of the bar. */
internal val CHART_THUMB = 4.dp

internal fun DrawScope.sideWords(words: TripPaceWords, area: PaceArea, rule: Color) {
    fun at(word: TextLayoutResult, y: Float) = Offset(area.left - PAD.toPx() - word.size.width, y)
    drawText(words.unit, topLeft = at(words.unit, 0f))
    words.lines.forEachIndexed { i, line ->
        val y = area.top + (area.bottom - area.top) * i / words.lines.lastIndex
        drawText(line, topLeft = at(line, y - line.size.height / 2f))
        drawLine(rule, Offset(area.left, y), Offset(area.right, y), 1.dp.toPx())
    }
}

internal fun DrawScope.lost(from: Float, to: Float, y: Float, ink: TripInk) {
    val stroke = gapStroke()
    drawLine(ink.gap, Offset(from, y), Offset(to, y), stroke.width, pathEffect = stroke.pathEffect)
}

/** The chart is at least this high, and as many lines of its words. */
private val LOWEST = 72.dp
private const val LINES = 3

/** From the words to the lines they are of. */
private val PAD = 10.dp
private val LINE = 2.dp
private val CURSOR = 1.5.dp
private val DOT = 4.dp
private const val RULE = 0.22f
private const val RULE_LIGHT = 0.4f
private const val SHADE = 0.22f
