package com.reau.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.ui.theme.LocalREauDark
import com.reau.app.ui.theme.StatusErro
import com.reau.app.ui.theme.StatusSucesso

/** The colours of a trip's drawing in the theme in force. Ouro fades into the light theme's Marfim, so there the path has an [edge] in the colour of the text. */
internal class TripInk(val path: Color, val edge: Color?, val gap: Color, val mark: Color, val ground: Color)

@Composable
internal fun tripInk(): TripInk = with(MaterialTheme.colorScheme) {
    TripInk(path = primary, edge = if (LocalREauDark.current) null else onSurface, gap = onSurfaceVariant, mark = onSurface, ground = surfaceContainer)
}

/** Where the trip started: a green dot, larger than the red one of [endMark], since a round trip ends there too and both are to be seen, also by who does not tell the two colours apart. */
internal fun DrawScope.startMark(at: Offset, ink: TripInk) = dot(at, START.toPx(), StatusSucesso, ink)

/** Where it ended, a red dot; with the trip not over ([arrived] false) this is only where the bike is, a square with no colour of its own. */
internal fun DrawScope.endMark(at: Offset, ink: TripInk, arrived: Boolean) {
    if (arrived) return dot(at, END.toPx(), StatusErro, ink)
    val side = SQUARE.toPx()
    drawRect(ink.mark, Offset(at.x - side / 2, at.y - side / 2), Size(side, side))
}

/** A dot with a thin edge in the colour of the text, which holds it apart from the path and from the ground in both themes. */
private fun DrawScope.dot(at: Offset, radius: Float, color: Color, ink: TripInk) {
    drawCircle(color, radius, at)
    drawCircle(ink.mark, radius, at, style = Stroke(DOT_EDGE.toPx()))
}

/** Where the bike is in the replay; hollow while the GPS did not see it, for then it is only where it was last seen. */
internal fun DrawScope.bikeMark(at: Offset, ink: TripInk, seen: Boolean) {
    drawCircle(ink.ground, (BIKE + RING_LINE).toPx(), at)
    if (seen) drawCircle(ink.path, BIKE.toPx(), at)
    drawCircle(ink.mark, BIKE.toPx(), at, style = Stroke(RING_LINE.toPx()))
}

/** Where something may call attention: a triangle, with a ground of its own around it, for it is on the path. */
internal fun DrawScope.signMark(at: Offset, ink: TripInk) {
    val half = TRIANGLE.toPx() / 2
    val triangle = Path().apply {
        moveTo(at.x, at.y - half)
        lineTo(at.x + half, at.y + half)
        lineTo(at.x - half, at.y + half)
        close()
    }
    drawPath(triangle, ink.ground, style = Stroke(RING_LINE.toPx() * 2, join = StrokeJoin.Round))
    drawPath(triangle, ink.mark)
}

/** The line of a way that the GPS did not see. */
internal fun DrawScope.gapStroke() = Stroke(LINE.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(DASH.toPx(), DASH.toPx())))

/** [length] on the drawing is [text] on the road; and north is up. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TripScale(text: String, length: Dp) {
    val ink = tripInk()
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(6.dp)) {
        Item(text, length) {
            val line = LINE.toPx()
            drawLine(ink.mark, Offset(0f, center.y), Offset(size.width, center.y), line)
            for (x in listOf(line / 2, size.width - line / 2)) drawLine(ink.mark, Offset(x, center.y - TICK.toPx()), Offset(x, center.y + TICK.toPx()), line)
        }
        Text("↑ ${stringResource(R.string.trip_north)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What each mark of the drawing is; the line of the [gaps], the mark of the [signs] and, in three dimensions, the line with no altitude ([flat]) only when there is one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TripLegend(end: String, arrived: Boolean, gaps: Boolean, signs: Boolean, flat: Boolean = false) {
    val ink = tripInk()
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp), Arrangement.spacedBy(6.dp)) {
        Item(stringResource(R.string.trip_start), SAMPLE) { startMark(center, ink) }
        Item(end, SAMPLE) { endMark(center, ink, arrived) }
        if (gaps) Item(stringResource(R.string.trip_no_signal), SAMPLE_LINE) {
            val stroke = gapStroke()
            drawLine(ink.gap, Offset(0f, center.y), Offset(size.width, center.y), stroke.width, pathEffect = stroke.pathEffect)
        }
        if (signs) Item(stringResource(R.string.trip_sign), SAMPLE) { signMark(center, ink) }
        if (flat) {
            Item(stringResource(R.string.trip_no_height), SAMPLE_LINE) {
                drawLine(ink.edge ?: ink.path, Offset(0f, center.y), Offset(size.width, center.y), LINE.toPx())
            }
        }
    }
}

/** A mark, [wide], and what it is. */
@Composable
private fun Item(text: String, wide: Dp, mark: DrawScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.width(wide).height(SAMPLE), mark)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val LINE = 2.dp
private val TICK = 4.dp
private val DASH = 6.dp
private val START = 8.dp
private val END = 5.dp
private val DOT_EDGE = 1.5.dp
private val RING_LINE = 2.5.dp
private val SQUARE = 8.dp
private val BIKE = 7.dp
private val TRIANGLE = 12.dp
private val SAMPLE = 20.dp
private val SAMPLE_LINE = 30.dp
