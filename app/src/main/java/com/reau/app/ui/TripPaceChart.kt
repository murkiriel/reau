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
import com.reau.app.trips.TripStretch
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
    val high = with(LocalDensity.current) { maxOf(LOWEST, words.high.toDp() * LINES) + words.high.toDp() * 2 }
    // The trip being recorded is read again every ten seconds, with a finger on it or not: the finger goes on with the new reading.
    val latest by rememberUpdatedState(ride)
    val moved = Modifier.testTag("trip_pace").clearAndSetSemantics { contentDescription = said }.movedOver({ latest }, side, player)
    Spacer(
        moved.fillMaxWidth().height(high).drawWithCache {
            val area = PaceArea(side.toPx() + THUMB.toPx() / 2, size.width - THUMB.toPx() / 2, words.high * 1.5f, size.height - words.high / 2f)
            val runs = TripPace.runs(ride.pace).map { PaceRun(ride.pace, it, axis, area) }
            onDrawBehind {
                sideWords(words, area, rule)
                for (leg in ride.replay.legs) {
                    if (leg.stretch == TripStretch.LOST) lost(area.x(ride.shareOf(leg.from)), area.x(ride.shareOf(leg.to)), area.bottom, ink)
                }
                for (run in runs) {
                    drawPath(run.shade, ink.path, SHADE)
                    drawPath(run.line, ink.edge ?: ink.path, style = Stroke(LINE.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                player.scene(ride.replay)?.let { scene ->
                    val x = area.x(ride.shareOf(scene.tMs))
                    drawLine(ink.mark, Offset(x, area.top), Offset(x, area.bottom), CURSOR.toPx())
                    scene.speedCms?.let { drawCircle(ink.mark, DOT.toPx(), Offset(x, area.y(it, axis))) }
                }
            }
        },
    )
}

/** A tap, or a finger going sideways, takes the replay to the moment under it. */
private fun Modifier.movedOver(ride: () -> TripRide, side: Dp, player: TripPlayer): Modifier {
    fun PointerInputScope.momentAt(x: Float) = ride().momentOf(((x - side.toPx()) / (size.width - side.toPx())).coerceIn(0f, 1f))
    return pointerInput(player, side) { detectTapGestures { player.moveTo(momentAt(it.x)) } }.pointerInput(player, side) {
        player.heldIn {
            detectHorizontalDragGestures(onDragEnd = player::release, onDragCancel = player::release) { change, _ -> player.hold(momentAt(change.position.x)) }
        }
    }
}

/** Where the lines of the chart are, in pixels. */
private class PaceArea(val left: Float, val right: Float, val top: Float, val bottom: Float) {
    /** From 0, the start of the trip, to 1, its end. */
    fun x(share: Float) = left + (right - left) * share

    fun y(cms: Int, axis: TripAxis) = bottom - (bottom - top) * (cms / axis.cms).toFloat()
}

/** The line and the shade of the pieces [run], which have none missing between them. They go from the edge of the first one to that of the last: a piece alone would be a point. */
private class PaceRun(pace: List<TripPace?>, run: IntRange, axis: TripAxis, area: PaceArea) {
    private val pieces = run.map { pace[it]!! }
    private val xs = (listOf(run.first.toFloat()) + run.map { it + 0.5f } + listOf(run.last + 1f)).map { area.x(it / pace.size) }
    private val through = listOf(pieces.first()) + pieces + listOf(pieces.last())
    val line = path(places(axis, area) { it.mean })
    val shade = path(places(axis, area) { it.high } + places(axis, area) { it.low }.asReversed())

    private fun places(axis: TripAxis, area: PaceArea, speed: (TripPace) -> Int) = xs.zip(through) { x, piece -> Offset(x, area.y(speed(piece), axis)) }

    private fun path(places: List<Offset>) = Path().apply { places.forEachIndexed { i, at -> if (i == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y) } }
}

private fun DrawScope.sideWords(words: TripPaceWords, area: PaceArea, rule: Color) {
    fun at(word: TextLayoutResult, y: Float) = Offset(area.left - PAD.toPx() - word.size.width, y)
    drawText(words.unit, topLeft = at(words.unit, 0f))
    words.lines.forEachIndexed { i, line ->
        val y = area.top + (area.bottom - area.top) * i / words.lines.lastIndex
        drawText(line, topLeft = at(line, y - line.size.height / 2f))
        drawLine(rule, Offset(area.left, y), Offset(area.right, y), 1.dp.toPx())
    }
}

private fun DrawScope.lost(from: Float, to: Float, y: Float, ink: TripInk) {
    val stroke = gapStroke()
    drawLine(ink.gap, Offset(from, y), Offset(to, y), stroke.width, pathEffect = stroke.pathEffect)
}

/** The chart is at least this high, and as many lines of its words. */
private val LOWEST = 72.dp
private const val LINES = 3

/** The bar's thumb (Material 3), whose middle goes from half of it to half of it before the end of the bar. */
private val THUMB = 4.dp

/** From the words to the lines they are of. */
private val PAD = 10.dp
private val LINE = 2.dp
private val CURSOR = 1.5.dp
private val DOT = 4.dp
private const val RULE = 0.22f
private const val RULE_LIGHT = 0.4f
private const val SHADE = 0.22f
