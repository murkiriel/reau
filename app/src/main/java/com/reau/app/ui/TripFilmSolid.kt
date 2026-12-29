package com.reau.app.ui

import com.reau.app.trips.TripDot
import com.reau.app.trips.TripFrame
import com.reau.app.trips.TripHeights
import com.reau.app.trips.TripLens
import com.reau.app.trips.TripPlace
import com.reau.app.trips.TripPlot
import com.reau.app.trips.TripRib
import com.reau.app.trips.TripSolid
import com.reau.app.trips.TripView
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The path in three dimensions on a frame of the video, as the page of the trip draws it ([TripSolidDrawing]): the shadow, then each piece from the farthest to the nearest, what the bike has not come to yet faint.
 * It is seen from one place from the first frame to the last. [taller] says how many times as high the road is drawn, null when it is as it is.
 */
internal class TripFilmSolid(private val solid: TripSolid, private val heights: TripHeights, private val view: TripView, val taller: String?) {
    private val plot = TripPlot(solid)
    private var corner = TripSpot(0f, 0f)
    private var sized: TripSpot? = null
    private var lens: TripLens? = null
    private var fit = TripFit(1f, 0f, 0f)

    /** The drawing in the area that begins at [from] and is [size] large, as the [ride] is; [marked] with where it started and where it ended. */
    fun paint(brush: TripBrush, from: TripSpot, size: TripSpot, ride: TripCardRide, marked: Boolean) {
        corner = from
        val now = lens?.takeIf { sized == size } ?: TripLens(solid, view, size.x, size.y, 0f).also {
            plot.seen(it)
            fit = TripFit.of(plot, size, min(size.x, size.y) / TripFrame.LEAST_M.toFloat() / it.scale)
            lens = it
            sized = size
        }
        val bike = ride.takeUnless { it.done }?.let {
            val east = solid.east(it.here)
            val north = solid.north(it.here)
            TripBikeAt(it, spot(now, east, north, solid.up(heights.at(it.tMs))), spot(now, east, north, 0f))
        }
        path(brush, bike)
        if (marked) {
            brush.mark(top(0), start = true)
            if (bike == null) brush.mark(top(solid.nodes.size - 1), start = false)
        }
        bike?.let {
            brush.line(listOf(it.foot, it.top), TripStroke.STEM)
            brush.bike(it.top, it.ride.known)
        }
    }

    /** An arrow to the north around [at], as the drawing is turned. */
    fun north(brush: TripBrush, at: TripSpot) {
        val turn = Math.toRadians(view.yaw.toDouble())
        val x = -sin(turn).toFloat()
        val y = -cos(turn).toFloat()
        fun along(far: Float, side: Float) = TripSpot(at.x + x * far - y * side, at.y + y * far + x * side)
        brush.line(listOf(along(-ARROW, 0f), along(ARROW, 0f)), TripStroke.SCALE)
        brush.line(listOf(along(0f, HEAD), along(ARROW, 0f), along(0f, -HEAD)), TripStroke.SCALE)
    }

    private class TripBikeAt(val ride: TripCardRide, val top: TripSpot, val foot: TripSpot)

    private fun spot(lens: TripLens, east: Float, north: Float, up: Float): TripSpot {
        val dot = TripDot()
        lens.project(east, north, up, dot)
        return fit.spot(corner, dot.x, dot.y)
    }

    /** Where the place on the ground is in the frame painted last. */
    fun ground(place: TripPlace): TripSpot = spot(checkNotNull(lens), solid.east(place), solid.north(place), 0f)

    private fun top(i: Int) = fit.spot(corner, plot.topX[i], plot.topY[i])

    private fun foot(i: Int) = fit.spot(corner, plot.footX[i], plot.footY[i])

    private fun path(brush: TripBrush, bike: TripBikeAt?) {
        val nodes = solid.nodes
        for (i in plot.order) {
            if (nodes.ribs[i] != TripRib.GAP && nodes.ribs[i] != TripRib.CUT) brush.line(listOf(foot(i), foot(i + 1)), TripStroke.SHADOW)
        }
        for (i in plot.order) {
            val from = nodes.times[i]
            val to = nodes.times[i + 1]
            when {
                bike == null || to <= bike.ride.tMs -> rib(brush, i, ahead = false)
                from >= bike.ride.tMs || nodes.ribs[i] == TripRib.GAP -> rib(brush, i, ahead = true)
                else -> {
                    rib(brush, i, ahead = true)
                    upTo(brush, i, bike)
                }
            }
        }
    }

    private fun rib(brush: TripBrush, i: Int, ahead: Boolean) {
        when (solid.nodes.ribs[i]) {
            TripRib.RAISED -> raised(brush, listOf(foot(i), top(i), top(i + 1), foot(i + 1)), ahead)
            TripRib.FLAT -> brush.line(listOf(foot(i), foot(i + 1)), if (ahead) TripStroke.AHEAD else TripStroke.PATH)
            TripRib.GAP -> brush.line(listOf(foot(i), foot(i + 1)), if (ahead) TripStroke.GAP_AHEAD else TripStroke.GAP)
            TripRib.CUT -> Unit
        }
    }

    /** What of the piece [i] is behind the bike, which is in it. */
    private fun upTo(brush: TripBrush, i: Int, bike: TripBikeAt) {
        when (solid.nodes.ribs[i]) {
            TripRib.RAISED -> raised(brush, listOf(foot(i), top(i), bike.top, bike.foot), ahead = false)
            TripRib.FLAT -> brush.line(listOf(foot(i), bike.foot), TripStroke.PATH)
            else -> Unit
        }
    }

    /** The curtain under a piece of the road, its corners from one foot over the road to the other, and the road on it. */
    private fun raised(brush: TripBrush, corners: List<TripSpot>, ahead: Boolean) {
        brush.fill(corners, ahead)
        brush.line(listOf(corners[1], corners[2]), if (ahead) TripStroke.AHEAD else TripStroke.PATH)
    }

    private companion object {
        const val ARROW = 16f
        const val HEAD = 7f
    }
}

/**
 * How what a lens draws is made to fill its area: the lens keeps room for the drawing to be turned, which here it never is. The road and its shadow, which are all that is seen of the trip, are made as large as the
 * width or the height allows, with room for the marks, and put in the middle. One of some metres is not blown up to fill it, as in the flat drawing ([TripFrame]).
 */
private class TripFit(private val scale: Float, private val dx: Float, private val dy: Float) {
    /** Where what the lens puts at [x] and [y] is on the frame, in the area that begins at [corner]. */
    fun spot(corner: TripSpot, x: Float, y: Float) = TripSpot(corner.x + dx + x * scale, corner.y + dy + y * scale)

    companion object {
        private const val ROOM = 24f

        fun of(plot: TripPlot, size: TripSpot, most: Float): TripFit {
            val left = min(plot.topX.min(), plot.footX.min())
            val right = max(plot.topX.max(), plot.footX.max())
            val top = min(plot.topY.min(), plot.footY.min())
            val bottom = max(plot.topY.max(), plot.footY.max())
            val scale = min((size.x - ROOM * 2) / max(right - left, 1f), (size.y - ROOM * 2) / max(bottom - top, 1f)).coerceAtMost(most)
            return TripFit(scale, size.x / 2 - (left + right) / 2 * scale, size.y / 2 - (top + bottom) / 2 * scale)
        }
    }
}
