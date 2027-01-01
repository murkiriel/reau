package com.reau.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.trips.TripFrame
import com.reau.app.trips.TripLine
import com.reau.app.trips.TripPlace
import com.reau.app.trips.TripScene
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripStretch

/**
 * The path of a trip, with no map under it: north up, the way ridden as a line, a green dot where it started, a red one where it ended ([tripMarks]; a square, when it has not [arrived]), a dashed line where the GPS did not see
 * the way, a triangle at each of the [signs] of the log and a small flag at each of the [places] marked, or, [numbered], its number. Under it, the scale, where the north is and what the other marks are. It is as high as the path asks for, up to [highest]. A screen reader hears [said] and nothing else.
 * In a replay, [now] is the bike's moment: the way behind it is drawn over the rest, which goes faint. It is asked for at each drawing.
 */
@Composable
internal fun TripDrawing(
    shape: TripShape, arrived: Boolean, said: String, numbers: TripNumbers, highest: Dp, signs: List<TripPlace>, places: List<TripPlace> = emptyList(),
    numbered: Boolean = false, now: () -> TripScene? = { null },
) {
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("trip_drawing").clearAndSetSemantics { contentDescription = said }) {
        val high = (maxWidth * TripFrame.proportion(shape, places)).coerceIn(LOWEST, maxOf(LOWEST, highest))
        val density = LocalDensity.current
        val widePx = with(density) { (maxWidth - MARGIN * 2).toPx() }
        val highPx = with(density) { (high - MARGIN * 2).toPx() }
        val frame = remember(shape, widePx, highPx, places) { TripFrame(shape, widePx, highPx, places) }
        val bar = remember(frame, numbers) { numbers.bar(widePx / SCALE_PART / frame.pxPerMetre) }
        Column {
            Picture(shape, frame, arrived, signs, TripSpots(places, numbered), now, Modifier.fillMaxWidth().height(high))
            MapFoot(turn = 0f) { TripScale(bar.text, with(density) { (bar.meters * frame.pxPerMetre).toFloat().toDp() }) }
            // Numbered, they are named by the list under the drawing.
            TripLegend(gaps = shape.hasGaps, signs = signs.isNotEmpty(), places = places.isNotEmpty() && !numbered)
        }
    }
}

@Composable
private fun Picture(
    shape: TripShape, frame: TripFrame, arrived: Boolean, signs: List<TripPlace>, spots: TripSpots, now: () -> TripScene?, modifier: Modifier,
) {
    val ink = tripInk()
    val whole = remember(shape, frame) { TripStrokes(shape.lines, frame) }
    fun at(place: TripPlace) = Offset(frame.x(place), frame.y(place))
    Canvas(modifier) {
        translate(MARGIN.toPx(), MARGIN.toPx()) {
            val scene = now()
            if (scene == null) strokes(whole, ink) else {
                strokes(whole, ink, faint = true)
                strokes(TripStrokes(shape.lines.mapNotNull { it.until(scene.tMs, scene.place) }, frame), ink)
            }
            tripMarks(at(shape.start), at(shape.end), ink, arrived)
            for (sign in signs) signMark(at(sign), ink)
            if (!spots.numbered) for (place in spots.places) flagMark(at(place), ink)
            if (spots.numbered) spots.places.forEachIndexed { i, place -> numberMark(at(place), i + 1, ink) }
            scene?.let { bikeMark(at(it.place), ink, seen = it.stretch != TripStretch.LOST) }
        }
    }
}

/** The places marked on the drawing, and whether they have their numbers on it or flags. */
private class TripSpots(val places: List<TripPlace>, val numbered: Boolean)

/** The strokes of [lines] on the screen: the way ridden, and the straight lines over the ways that the GPS did not see. */
private class TripStrokes(lines: List<TripLine>, frame: TripFrame) {
    val known = Path()
    val gaps = Path()

    init {
        for (line in lines) {
            val path = if (line.known) known else gaps
            line.places.forEachIndexed { i, place -> if (i == 0) path.moveTo(frame.x(place), frame.y(place)) else path.lineTo(frame.x(place), frame.y(place)) }
        }
    }
}

/** [strokes] as they are drawn; [faint], the way that a replay has not come to yet. */
private fun DrawScope.strokes(strokes: TripStrokes, ink: TripInk, faint: Boolean = false) {
    val alpha = if (faint) FAINT else 1f
    drawPath(strokes.gaps, ink.gap, alpha, gapStroke())
    ink.edge?.let { drawPath(strokes.known, it, alpha, pathStroke(PATH + EDGE * 2)) }
    // With an edge, the faint way is the edge alone: Ouro over it would be neither.
    if (ink.edge == null || !faint) drawPath(strokes.known, ink.path, alpha, pathStroke(PATH))
}

private fun DrawScope.pathStroke(wide: Dp) = Stroke(wide.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

/** Around the path, so that the marks at its ends are whole. */
private val MARGIN = 20.dp
private val LOWEST = 160.dp

/** The scale takes at most this part of the drawing's width. */
private const val SCALE_PART = 3
private val PATH = 4.dp
private val EDGE = 1.5.dp
private const val FAINT = 0.3f
