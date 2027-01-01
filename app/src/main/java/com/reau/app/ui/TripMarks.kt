package com.reau.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.reau.app.ui.theme.StatusErro
import com.reau.app.ui.theme.StatusSucesso

/*
 * Where a trip started, a green dot, and where it ended, a red one of the same size, each with a thin edge. A round trip ends where it started, and one dot would cover the other: one dot, half green and half red,
 * stands for both then. The page draws them on Compose's canvas and what is shared on a [TripBrush].
 */

/** Whether the two marks, [dx] and [dy] apart from centre to centre, fall so near that they are drawn as one: less than the [radius] of a dot. */
internal fun tripMarksMeet(dx: Float, dy: Float, radius: Float): Boolean = dx * dx + dy * dy < radius * radius

/** The marks of the drawing of the page. With the trip not over ([arrived] false) its end is only where the bike is, and is one with nothing. */
internal fun DrawScope.tripMarks(start: Offset, end: Offset, ink: TripInk, arrived: Boolean) {
    if (arrived && tripMarksMeet(end.x - start.x, end.y - start.y, DOT.toPx())) return splitDot(Offset((start.x + end.x) / 2, (start.y + end.y) / 2), ink)
    startMark(start, ink)
    endMark(end, ink, arrived)
}

/** The marks of what is shared, with no [end] while the bike of a video is still on the way. */
internal fun TripBrush.marks(start: TripSpot, end: TripSpot?) {
    if (end != null && tripMarksMeet(end.x - start.x, end.y - start.y, TripCard.DOT)) return bothMark(TripSpot((start.x + end.x) / 2, (start.y + end.y) / 2))
    mark(start, start = true)
    if (end != null) mark(end, start = false)
}

/** Where the trip started. */
internal fun DrawScope.startMark(at: Offset, ink: TripInk) = dot(at, StatusSucesso, ink)

/** Where it ended; with the trip not over ([arrived] false) this is only where the bike is, a square with no colour of its own. */
internal fun DrawScope.endMark(at: Offset, ink: TripInk, arrived: Boolean) {
    if (arrived) return dot(at, StatusErro, ink)
    val side = SQUARE.toPx()
    drawRect(ink.mark, Offset(at.x - side / 2, at.y - side / 2), Size(side, side))
}

/** A place that the rider marked: a small flag, the foot of its pole at the place. */
internal fun DrawScope.flagMark(at: Offset, ink: TripInk) {
    val high = FLAG_HIGH.toPx()
    val wide = FLAG_WIDE.toPx()
    val cloth = Path().apply {
        moveTo(at.x, at.y - high)
        lineTo(at.x + wide, at.y - high * CLOTH_TIP)
        lineTo(at.x, at.y - high * CLOTH_FOOT)
        close()
    }
    drawPath(cloth, ink.path)
    drawPath(cloth, ink.mark, style = Stroke(DOT_EDGE.toPx()))
    drawLine(ink.mark, at, Offset(at.x, at.y - high), DOT_EDGE.toPx())
}

private fun DrawScope.dot(at: Offset, color: Color, ink: TripInk) {
    drawCircle(color, DOT.toPx(), at)
    edge(at, ink)
}

/** The start's half on the left and the end's on the right, the order that they are named in. */
private fun DrawScope.splitDot(at: Offset, ink: TripInk) {
    val radius = DOT.toPx()
    val corner = Offset(at.x - radius, at.y - radius)
    val whole = Size(radius * 2, radius * 2)
    drawArc(StatusSucesso, QUARTER, HALF, useCenter = true, topLeft = corner, size = whole)
    drawArc(StatusErro, -QUARTER, HALF, useCenter = true, topLeft = corner, size = whole)
    edge(at, ink)
}

/** A thin edge in the colour of the text, which holds a dot apart from the path and from the ground in both themes. */
private fun DrawScope.edge(at: Offset, ink: TripInk) = drawCircle(ink.mark, DOT.toPx(), at, style = Stroke(DOT_EDGE.toPx()))

private val DOT = 8.dp
private val DOT_EDGE = 1.5.dp
private val SQUARE = 8.dp
private val FLAG_HIGH = 18.dp
private val FLAG_WIDE = 11.dp

/** How far up the pole, as parts of it, the tip of the flag and its lower corner are. */
private const val CLOTH_TIP = 0.75f
private const val CLOTH_FOOT = 0.5f

/** Degrees, from three o'clock the way of the clock. */
private const val QUARTER = 90f
private const val HALF = 180f
