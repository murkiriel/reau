package com.reau.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.trips.TripDot
import com.reau.app.trips.TripGrip
import com.reau.app.trips.TripLens
import com.reau.app.trips.TripPlot
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripRib
import com.reau.app.trips.TripStretch
import com.reau.app.trips.TripView

/** The bike at a moment of the replay, on the drawing in three dimensions. */
private class SolidBike(val tMs: Int, val seen: Boolean) {
    val top = TripDot()
    val foot = TripDot()
}

/**
 * The path of a trip in three dimensions: over the ground, the line as high as the road was, a curtain down from it, and its shadow. The marks are those of the flat drawing ([TripDrawing]), and in a replay what
 * is behind the bike is drawn over the rest, which goes faint. A finger that goes sideways turns it, two bring it near; up and down the page scrolls. A screen reader hears [said] alone.
 */
@Composable
internal fun TripSolidDrawing(ride: TripRide, viewer: TripViewer, player: TripPlayer, arrived: Boolean, beside: TripBeside, said: String, high: Dp) {
    val solid = ride.land.solid ?: return
    val ink = tripInk()
    Spacer(
        Modifier.fillMaxWidth().height(high).clipToBounds().testTag("trip_solid").clearAndSetSemantics { contentDescription = said }
            // Kept as a picture of its own: the page scrolls over it without the path being drawn again.
            .turnedBy(viewer).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
                val whole = SolidPen(ink, TripPlot(solid.nodes))
                val light = if (solid.few === solid.nodes) whole else SolidPen(ink, TripPlot(solid.few))
                val dot = TripDot()
                var lens: TripLens? = null
                // The flags beside the path are within the drawing, as in the flat one.
                val reach = solid.reach(beside.places.map(ride.land.shape::placeOf))
                // Not read here: what is read out of the drawing makes all of this again at each move of a finger.
                var seen: TripView? = null
                onDrawBehind {
                    // Only a turn of the view asks for all of it to be worked out again; the replay, at each frame, does not.
                    var now = lens
                    if (now == null || seen != viewer.view) {
                        val view = viewer.view
                        seen = view
                        now = TripLens(solid, view, size.width, size.height, MARGIN.toPx(), reach)
                        lens = now
                    }
                    val quick = viewer.moving || player.gliding
                    val pen = if (quick) light else whole
                    pen.seen(now)
                    val bike = player.scene(ride.replay)?.let { scene ->
                        SolidBike(scene.tMs, scene.stretch != TripStretch.LOST).also {
                            val up = solid.up(ride.heights?.at(scene.tMs) ?: Float.NaN)
                            now.project(solid.east(scene.place), solid.north(scene.place), up, it.top)
                            now.project(solid.east(scene.place), solid.north(scene.place), 0f, it.foot)
                        }
                    }
                    with(pen) { path(bike, quick) }
                    val plot = pen.plot
                    val last = plot.nodes.size - 1
                    tripMarks(Offset(plot.topX[0], plot.topY[0]), Offset(plot.topX[last], plot.topY[last]), ink, arrived)
                    marksBeside(ride, now, dot, beside, ink)
                    bike?.let {
                        drawLine(ink.mark, Offset(it.foot.x, it.foot.y), Offset(it.top.x, it.top.y), STEM.toPx())
                        bikeMark(Offset(it.top.x, it.top.y), ink, it.seen)
                    }
                }
            },
    )
}

/** Each of what is beside the path where [lens] sees it, at the height of the path at its moment: the signs of the log, and over them the flags of the places marked, or their numbers. */
private fun DrawScope.marksBeside(ride: TripRide, lens: TripLens, dot: TripDot, beside: TripBeside, ink: TripInk) {
    val solid = ride.land.solid ?: return
    fun seen(point: TripPoint, metres: Float): Offset {
        val place = ride.land.shape.placeOf(point)
        lens.project(solid.east(place), solid.north(place), solid.up(metres), dot)
        return Offset(dot.x, dot.y)
    }
    for (sign in beside.signs) signMark(seen(sign, ride.heights?.at(sign.tMs) ?: Float.NaN), ink)
    fun at(marked: TripPoint) = seen(marked, ride.heights?.within(marked.tMs) ?: Float.NaN)
    if (!beside.numbered) for (marked in beside.places) flagMark(at(marked), ink)
    if (beside.numbered) beside.places.forEachIndexed { i, marked -> numberMark(at(marked), i + 1, ink) }
}

/**
 * What draws the ground, the curtain and the line, with what it needs made once: a frame of the replay makes nothing of them again.
 *
 * While the drawing is moving (a finger on it or on the replay, or the replay playing) it is drawn the quick way: what costs a slow phone most are the curtains, one path for each piece, and the round ends of
 * the lines. All the curtains of a strength are then one path, under all the lines, and the lines end square. At rest it is drawn piece by piece again.
 */
private class SolidPen(private val ink: TripInk, val plot: TripPlot) {
    private val nodes = plot.nodes
    private var placed: TripLens? = null
    private val curtain = Path()
    private val curtainAhead = Path()
    private var quick = false

    /** Of the quick way: the curtains are being put together, and no line is drawn yet. */
    private var curtains = false
    private var dashes: PathEffect? = null

    // Faint by being mixed with the ground and not by being seen through: where the round ends of two pieces overlap, that would show as beads.
    private val shadow = lerp(ink.ground, ink.mark, SHADE)
    private val faintPath = lerp(ink.ground, ink.path, FAINT)
    private val faintEdge = ink.edge?.let { lerp(ink.ground, it, FAINT) }
    private val faintGap = lerp(ink.ground, ink.gap, FAINT)

    /** Puts its nodes where [lens] sees them; once for each lens. */
    fun seen(lens: TripLens) {
        if (placed === lens) return
        placed = lens
        plot.seen(lens)
    }

    /** The shadow of the whole path on the ground first, and then each piece of it from the farthest to the nearest. */
    fun DrawScope.path(bike: SolidBike?, quick: Boolean) {
        this@SolidPen.quick = quick
        for (i in plot.order) {
            if (nodes.ribs[i] == TripRib.GAP) continue
            val from = Offset(plot.footX[i], plot.footY[i])
            drawLine(shadow, from, Offset(plot.footX[i + 1], plot.footY[i + 1]), SHADOW.toPx(), end())
        }
        if (quick) {
            curtain.rewind()
            curtainAhead.rewind()
            curtains = true
            ribs(bike)
            curtains = false
            drawPath(curtainAhead, ink.path, CURTAIN_AHEAD)
            drawPath(curtain, ink.path, CURTAIN)
        }
        ribs(bike)
    }

    private fun end() = if (quick) StrokeCap.Square else StrokeCap.Round

    private fun DrawScope.ribs(bike: SolidBike?) {
        for (i in plot.order) {
            val from = nodes.times[i]
            val to = nodes.times[i + 1]
            when {
                bike == null || to <= bike.tMs -> rib(i, ahead = false)
                // A way that the GPS did not see is behind only when the bike is out of it.
                from >= bike.tMs || nodes.ribs[i] == TripRib.GAP -> rib(i, ahead = true)
                else -> {
                    rib(i, ahead = true)
                    upTo(i, bike)
                }
            }
        }
    }

    private fun DrawScope.rib(i: Int, ahead: Boolean) {
        val a = Offset(plot.footX[i], plot.footY[i])
        val b = Offset(plot.footX[i + 1], plot.footY[i + 1])
        when (nodes.ribs[i]) {
            TripRib.RAISED -> raised(a, b, Offset(plot.topX[i], plot.topY[i]), Offset(plot.topX[i + 1], plot.topY[i + 1]), ahead)
            TripRib.FLAT -> line(a, b, ahead, FLAT)
            TripRib.CUT -> Unit
            TripRib.GAP -> if (!curtains) {
                val effect = dashes ?: PathEffect.dashPathEffect(floatArrayOf(DASH.toPx(), DASH.toPx())).also { dashes = it }
                drawLine(if (ahead) faintGap else ink.gap, a, b, FLAT.toPx(), pathEffect = effect)
            }
        }
    }

    /** What of the piece [i] is behind the bike, which is in it. */
    private fun DrawScope.upTo(i: Int, bike: SolidBike) {
        val a = Offset(plot.footX[i], plot.footY[i])
        val foot = Offset(bike.foot.x, bike.foot.y)
        if (nodes.ribs[i] == TripRib.RAISED) {
            raised(a, foot, Offset(plot.topX[i], plot.topY[i]), Offset(bike.top.x, bike.top.y), ahead = false)
        } else {
            line(a, foot, ahead = false, FLAT)
        }
    }

    private fun DrawScope.raised(footA: Offset, footB: Offset, a: Offset, b: Offset, ahead: Boolean) {
        if (!quick) {
            curtain.rewind()
            curtain.add(footA, a, b, footB)
            drawPath(curtain, ink.path, if (ahead) CURTAIN_AHEAD else CURTAIN)
        } else if (curtains) {
            // All the same way round: in one path, two that went opposite ways would leave a hole where they are over one another.
            val into = if (ahead) curtainAhead else curtain
            if (goesClockwise(footA, a, b, footB)) into.add(footA, a, b, footB) else into.add(footB, b, a, footA)
        }
        line(a, b, ahead, PATH)
    }

    private fun Path.add(first: Offset, second: Offset, third: Offset, fourth: Offset) {
        moveTo(first.x, first.y)
        lineTo(second.x, second.y)
        lineTo(third.x, third.y)
        lineTo(fourth.x, fourth.y)
        close()
    }

    /** A piece of the line as the flat drawing has it: with its edge where the theme asks for one, and of what is ahead the edge alone there. */
    private fun DrawScope.line(a: Offset, b: Offset, ahead: Boolean, wide: Dp) {
        if (curtains) return
        val edge = if (ahead) faintEdge else ink.edge
        // The edge under the line ends flat: round, that of each piece would be a ring over the end of the one before, and the line a string of beads.
        edge?.let { drawLine(it, a, b, (wide + EDGE * 2).toPx(), if (ahead) end() else StrokeCap.Butt) }
        if (edge == null || !ahead) drawLine(if (ahead) faintPath else ink.path, a, b, wide.toPx(), end())
    }
}

/** Whether the four corners of a piece of curtain, one after the other, go with the clock on the screen. */
internal fun goesClockwise(first: Offset, second: Offset, third: Offset, fourth: Offset): Boolean =
    // Twice the area of the four-sided figure, by its diagonals: on a screen, where y goes down, more than 0 is with the clock.
    (third.x - first.x) * (fourth.y - second.y) - (fourth.x - second.x) * (third.y - first.y) >= 0

/** One finger that goes sideways turns the drawing, two bring it near and move it; nothing is held when they are gone, however they went. */
private fun Modifier.turnedBy(viewer: TripViewer): Modifier = pointerInput(viewer) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var grip = TripGrip.UNDECIDED
        var way = Offset.Zero
        viewer.moved {
            while (true) {
                val event = awaitPointerEvent()
                val fingers = event.changes.count { it.pressed }
                if (fingers == 0) break
                val pan = event.calculatePan()
                way += pan
                grip = grip.next(fingers, way.x, way.y, viewConfiguration.touchSlop, event.changes.any { it.isConsumed })
                val holds = grip == TripGrip.TURN || grip == TripGrip.PINCH
                if (holds) viewer.moving = true
                if (grip == TripGrip.TURN) viewer.view = viewer.view.turned(pan.x.toDp().value, pan.y.toDp().value)
                if (grip == TripGrip.PINCH) viewer.view = viewer.view.pinched(event.calculateZoom(), pan.x / size.width, pan.y / size.height)
                if (holds) event.changes.forEach { it.consume() }
            }
        }
    }
}

private val MARGIN = 20.dp
private val PATH = 3.dp
private val FLAT = 2.dp
private val EDGE = 1.dp
private val SHADOW = 3.dp
private val STEM = 2.dp
private val DASH = 6.dp
private const val SHADE = 0.18f
private const val CURTAIN = 0.32f
private const val CURTAIN_AHEAD = 0.12f
private const val FAINT = 0.3f
