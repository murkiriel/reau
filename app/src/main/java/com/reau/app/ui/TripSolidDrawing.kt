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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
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
internal fun TripSolidDrawing(ride: TripRide, viewer: TripViewer, player: TripPlayer, arrived: Boolean, signs: List<TripPoint>, said: String, high: Dp) {
    val solid = ride.land.solid ?: return
    val ink = tripInk()
    Spacer(
        Modifier.fillMaxWidth().height(high).clipToBounds().testTag("trip_solid").clearAndSetSemantics { contentDescription = said }
            .turnedBy(viewer).drawWithCache {
                val plot = TripPlot(solid)
                val pen = SolidPen(ink, plot, ride)
                val dot = TripDot()
                var lens: TripLens? = null
                // Not read here: what is read out of the drawing makes all of this again at each move of a finger.
                var seen: TripView? = null
                onDrawBehind {
                    // Only a turn of the view asks for all of it to be worked out again; the replay, at each frame, does not.
                    var now = lens
                    if (now == null || seen != viewer.view) {
                        val view = viewer.view
                        seen = view
                        now = TripLens(solid, view, size.width, size.height, MARGIN.toPx())
                        plot.seen(now)
                        lens = now
                    }
                    val bike = player.scene(ride.replay)?.let { scene ->
                        SolidBike(scene.tMs, scene.stretch != TripStretch.LOST).also {
                            val up = solid.up(ride.heights?.at(scene.tMs) ?: Float.NaN)
                            now.project(solid.east(scene.place), solid.north(scene.place), up, it.top)
                            now.project(solid.east(scene.place), solid.north(scene.place), 0f, it.foot)
                        }
                    }
                    with(pen) { path(bike) }
                    val last = solid.nodes.size - 1
                    startMark(Offset(plot.topX[0], plot.topY[0]), ink)
                    endMark(Offset(plot.topX[last], plot.topY[last]), ink, arrived)
                    for (sign in signs) {
                        val place = ride.land.shape.placeOf(sign)
                        now.project(solid.east(place), solid.north(place), solid.up(ride.heights?.at(sign.tMs) ?: Float.NaN), dot)
                        signMark(Offset(dot.x, dot.y), ink)
                    }
                    bike?.let {
                        drawLine(ink.mark, Offset(it.foot.x, it.foot.y), Offset(it.top.x, it.top.y), STEM.toPx())
                        bikeMark(Offset(it.top.x, it.top.y), ink, it.seen)
                    }
                }
            },
    )
}

/** What draws the ground, the curtain and the line, with what it needs made once: a frame of the replay makes nothing of them again. */
private class SolidPen(private val ink: TripInk, private val plot: TripPlot, ride: TripRide) {
    private val nodes = ride.land.solid!!.nodes
    private val curtain = Path()
    private var dashes: PathEffect? = null

    // Faint by being mixed with the ground and not by being seen through: where the round ends of two pieces overlap, that would show as beads.
    private val shadow = lerp(ink.ground, ink.mark, SHADE)
    private val faintPath = lerp(ink.ground, ink.path, FAINT)
    private val faintEdge = ink.edge?.let { lerp(ink.ground, it, FAINT) }
    private val faintGap = lerp(ink.ground, ink.gap, FAINT)

    /** The shadow of the whole path on the ground first, and then each piece of it from the farthest to the nearest. */
    fun DrawScope.path(bike: SolidBike?) {
        for (i in plot.order) {
            if (nodes.ribs[i] == TripRib.GAP) continue
            val from = Offset(plot.footX[i], plot.footY[i])
            drawLine(shadow, from, Offset(plot.footX[i + 1], plot.footY[i + 1]), SHADOW.toPx(), StrokeCap.Round)
        }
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
            TripRib.GAP -> {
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
        curtain.rewind()
        curtain.moveTo(footA.x, footA.y)
        curtain.lineTo(a.x, a.y)
        curtain.lineTo(b.x, b.y)
        curtain.lineTo(footB.x, footB.y)
        curtain.close()
        drawPath(curtain, ink.path, if (ahead) CURTAIN_AHEAD else CURTAIN)
        line(a, b, ahead, PATH)
    }

    /** A piece of the line as the flat drawing has it: with its edge where the theme asks for one, and of what is ahead the edge alone there. */
    private fun DrawScope.line(a: Offset, b: Offset, ahead: Boolean, wide: Dp) {
        val edge = if (ahead) faintEdge else ink.edge
        // The edge under the line ends flat: round, that of each piece would be a ring over the end of the one before, and the line a string of beads.
        edge?.let { drawLine(it, a, b, (wide + EDGE * 2).toPx(), if (ahead) StrokeCap.Round else StrokeCap.Butt) }
        if (edge == null || !ahead) drawLine(if (ahead) faintPath else ink.path, a, b, wide.toPx(), StrokeCap.Round)
    }
}

/** One finger that goes sideways turns the drawing, two bring it near and move it; nothing is held when they are gone, however they went. */
private fun Modifier.turnedBy(viewer: TripViewer): Modifier = pointerInput(viewer) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var grip = TripGrip.UNDECIDED
        var way = Offset.Zero
        while (true) {
            val event = awaitPointerEvent()
            val fingers = event.changes.count { it.pressed }
            if (fingers == 0) break
            val pan = event.calculatePan()
            way += pan
            grip = grip.next(fingers, way.x, way.y, viewConfiguration.touchSlop, event.changes.any { it.isConsumed })
            if (grip == TripGrip.TURN) viewer.view = viewer.view.turned(pan.x.toDp().value, pan.y.toDp().value)
            if (grip == TripGrip.PINCH) viewer.view = viewer.view.pinched(event.calculateZoom(), pan.x / size.width, pan.y / size.height)
            if (grip == TripGrip.TURN || grip == TripGrip.PINCH) event.changes.forEach { it.consume() }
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
