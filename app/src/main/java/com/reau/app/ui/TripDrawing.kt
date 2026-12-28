package com.reau.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.reau.app.trips.TripShape

/**
 * The path of a trip, with no map under it: north up, the way ridden as a line, a ring where it started, a square where it ended ([end] is its name: "Fim", or "agora"), a dashed line where the GPS did not see
 * the way and a triangle at each of the [signs] of the log. Under it, the scale and what each mark is. It is as high as the path asks for, up to [highest]. A screen reader hears [said] and nothing else.
 */
@Composable
internal fun TripDrawing(shape: TripShape, end: String, said: String, numbers: TripNumbers, highest: Dp, signs: List<TripPlace>) {
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("trip_drawing").clearAndSetSemantics { contentDescription = said }) {
        val high = (maxWidth * TripFrame.proportion(shape)).coerceIn(LOWEST, maxOf(LOWEST, highest))
        val density = LocalDensity.current
        val widePx = with(density) { (maxWidth - MARGIN * 2).toPx() }
        val highPx = with(density) { (high - MARGIN * 2).toPx() }
        val frame = remember(shape, widePx, highPx) { TripFrame(shape, widePx, highPx) }
        val bar = remember(frame, numbers) { numbers.bar(widePx / SCALE_PART / frame.pxPerMetre) }
        Column {
            Picture(shape, frame, signs, Modifier.fillMaxWidth().height(high))
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) {
                TripScale(bar.text, with(density) { (bar.meters * frame.pxPerMetre).toFloat().toDp() })
                TripLegend(end, gaps = shape.hasGaps, signs = signs.isNotEmpty())
            }
        }
    }
}

@Composable
private fun Picture(shape: TripShape, frame: TripFrame, signs: List<TripPlace>, modifier: Modifier) {
    val ink = tripInk()
    val known = remember(shape, frame) { pathOf(shape.lines.filter { it.known }, frame) }
    val gaps = remember(shape, frame) { pathOf(shape.lines.filterNot { it.known }, frame) }
    fun at(place: TripPlace) = Offset(frame.x(place), frame.y(place))
    Canvas(modifier) {
        translate(MARGIN.toPx(), MARGIN.toPx()) {
            drawPath(gaps, ink.gap, style = gapStroke())
            ink.edge?.let { drawPath(known, it, style = pathStroke(PATH + EDGE * 2)) }
            drawPath(known, ink.path, style = pathStroke(PATH))
            startMark(at(shape.start), ink)
            endMark(at(shape.end), ink)
            for (sign in signs) signMark(at(sign), ink)
        }
    }
}

private fun pathOf(lines: List<TripLine>, frame: TripFrame) = Path().apply {
    for (line in lines) {
        val (x, y) = line.places.map(frame::x) to line.places.map(frame::y)
        moveTo(x.first(), y.first())
        for (i in 1 until x.size) lineTo(x[i], y[i])
    }
}

private fun DrawScope.pathStroke(wide: Dp) = Stroke(wide.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

/** Around the path, so that the marks at its ends are whole. */
private val MARGIN = 20.dp
private val LOWEST = 160.dp

/** The scale takes at most this part of the drawing's width. */
private const val SCALE_PART = 3
private val PATH = 4.dp
private val EDGE = 1.5.dp
