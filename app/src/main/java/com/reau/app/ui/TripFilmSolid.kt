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
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The path in three dimensions on the picture or a frame of the video, as the page of the trip draws it ([TripSolidDrawing]): the shadow, then each piece from the farthest to the nearest, what the bike has not come to yet faint.
 * The eye goes slowly around it, from one side of [middle] to the other, as near all the way ([TripOrbit]); not [moving], it stays at [middle]. [taller] says how many times as high the road is drawn, null when it
 * is as it is.
 */
internal class TripFilmSolid(
    private val solid: TripSolid, private val heights: TripHeights, middle: TripView, val taller: String?,
    private val orbit: TripOrbit = TripOrbit(middle, moving = true), private val beside: List<TripStood> = emptyList(),
) {
    private val plot = TripPlot(solid.nodes)
    private var corner = TripSpot(0f, 0f)
    private var sized: TripSpot? = null
    private var lens: TripLens? = null
    private var fit = TripFit(1f, 0f, 0f)

    /** Where the lens of the frame puts each of what is [beside] the way, and how far of the middle the farthest flag is, which the drawing takes in. */
    private val dots = List(beside.size) { TripDot() }
    private val reach = beside.filterNot { it.sign }.maxOfOrNull { hypot(it.east, it.north) } ?: 0f

    /** From where the frame painted last is seen. */
    var view = middle
        private set
    private var near = 1f

    /** The drawing in the area that begins at [from] and is [size] large, as the [ride] is, or the whole of it with no bike when there is none: a picture. [marked] with where it started and where it ended. */
    fun paint(brush: TripBrush, from: TripSpot, size: TripSpot, ride: TripCardRide?, marked: Boolean) {
        corner = from
        if (sized != size) {
            near = orbit.places().minOf { TripFit.largest(plot, dots, size, look(it, size)) }
            sized = size
        }
        val now = look(orbit.at(ride?.gone ?: 0f), size)
        // The scale of a lens wavers a little as it turns: what is kept the same all along is how many pixels a metre takes.
        fit = TripFit.of(plot, dots, size, near / now.scale)
        val bike = ride?.takeUnless { it.done }?.let {
            val east = solid.east(it.here)
            val north = solid.north(it.here)
            TripBikeAt(it, spot(now, east, north, solid.up(heights.at(it.tMs))), spot(now, east, north, 0f))
        }
        path(brush, bike)
        if (marked) {
            brush.marks(at(0, up = true), if (bike == null) at(solid.nodes.size - 1, up = true) else null)
        }
        for ((i, stood) in beside.withIndex()) {
            val spot = fit.spot(corner, dots[i].x, dots[i].y)
            if (stood.sign) brush.sign(spot) else brush.flag(spot)
        }
        bike?.let {
            brush.line(listOf(it.foot, it.top), TripStroke.STEM)
            brush.bike(it.top, it.ride.known)
        }
    }

    private fun look(from: TripView, size: TripSpot): TripLens = TripLens(solid, from, size.x, size.y, 0f, reach).also {
        plot.seen(it)
        for ((i, stood) in beside.withIndex()) it.project(stood.east, stood.north, stood.up, dots[i])
        lens = it
        view = from
    }

    private class TripBikeAt(val ride: TripCardRide, val top: TripSpot, val foot: TripSpot)

    private fun spot(lens: TripLens, east: Float, north: Float, up: Float): TripSpot {
        val dot = TripDot()
        lens.project(east, north, up, dot)
        return fit.spot(corner, dot.x, dot.y)
    }

    /** Where the place on the ground is in the frame painted last. */
    fun ground(place: TripPlace): TripSpot = spot(checkNotNull(lens), solid.east(place), solid.north(place), 0f)

    /** The end [i] of a piece in the frame painted last: on the road ([up]) or on the ground under it. */
    private fun at(i: Int, up: Boolean) = if (up) fit.spot(corner, plot.topX[i], plot.topY[i]) else fit.spot(corner, plot.footX[i], plot.footY[i])

    private fun path(brush: TripBrush, bike: TripBikeAt?) {
        val nodes = solid.nodes
        for (i in plot.order) {
            if (nodes.ribs[i] != TripRib.GAP && nodes.ribs[i] != TripRib.CUT) brush.line(listOf(at(i, up = false), at(i + 1, up = false)), TripStroke.SHADOW)
        }
        if (brush.outlined) outline(brush, bike)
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

    /** All that goes around the road, before any of its gold: a round end over the piece before would tooth it at the sharp turns. */
    private fun outline(brush: TripBrush, bike: TripBikeAt?) {
        fun edge(i: Int, stroke: TripStroke, to: TripBikeAt? = null) {
            when (solid.nodes.ribs[i]) {
                TripRib.RAISED -> brush.line(listOf(at(i, up = true), to?.top ?: at(i + 1, up = true)), stroke)
                TripRib.FLAT -> brush.line(listOf(at(i, up = false), to?.foot ?: at(i + 1, up = false)), stroke)
                else -> Unit
            }
        }
        val times = solid.nodes.times
        if (bike == null) {
            for (i in plot.order) edge(i, TripStroke.EDGE)
            return
        }
        // Not even the places of one that the colours do not paint: some hundreds of lines at each frame, on an old phone.
        if (brush.outlinedAhead) for (i in plot.order) if (times[i + 1] > bike.ride.tMs) edge(i, TripStroke.EDGE_AHEAD)
        for (i in plot.order) {
            if (times[i + 1] <= bike.ride.tMs) edge(i, TripStroke.EDGE) else if (times[i] < bike.ride.tMs) edge(i, TripStroke.EDGE, bike)
        }
    }

    private fun rib(brush: TripBrush, i: Int, ahead: Boolean) {
        when (solid.nodes.ribs[i]) {
            TripRib.RAISED -> raised(brush, listOf(at(i, up = false), at(i, up = true), at(i + 1, up = true), at(i + 1, up = false)), ahead)
            TripRib.FLAT -> brush.line(listOf(at(i, up = false), at(i + 1, up = false)), if (ahead) TripStroke.AHEAD else TripStroke.PATH)
            TripRib.GAP -> brush.line(listOf(at(i, up = false), at(i + 1, up = false)), if (ahead) TripStroke.GAP_AHEAD else TripStroke.GAP)
            TripRib.CUT -> Unit
        }
    }

    /** What of the piece [i] is behind the bike, which is in it. */
    private fun upTo(brush: TripBrush, i: Int, bike: TripBikeAt) {
        when (solid.nodes.ribs[i]) {
            TripRib.RAISED -> raised(brush, listOf(at(i, up = false), at(i, up = true), bike.top, bike.foot), ahead = false)
            TripRib.FLAT -> brush.line(listOf(at(i, up = false), bike.foot), TripStroke.PATH)
            else -> Unit
        }
    }

    /** The curtain under a piece of the road, its corners from one foot over the road to the other, and the road on it. */
    private fun raised(brush: TripBrush, corners: List<TripSpot>, ahead: Boolean) {
        brush.fill(corners, ahead)
        brush.line(listOf(corners[1], corners[2]), if (ahead) TripStroke.AHEAD else TripStroke.PATH)
    }
}

/** Something beside the way in three dimensions: where it stands over the ground of the drawing, and whether it is a point of attention or a flag. */
internal class TripStood(val east: Float, val north: Float, val up: Float, val sign: Boolean)

/** From where the path is seen all along the video: [moving], it goes [SWEEP] degrees around, with [middle] half way, and sets off and stops softly; else it is [middle] all along. */
internal class TripOrbit(private val middle: TripView, moving: Boolean) {
    private val sweep = if (moving) SWEEP else 0f

    /** The view when [gone] of the video, from 0 to 1, has gone by. */
    fun at(gone: Float): TripView {
        val soft = gone * gone * (3 - 2 * gone)
        return TripView(middle.yaw + sweep * (soft - HALF), middle.pitch)
    }

    /** Some of the views, close to one another, from the first to the last. */
    fun places(): List<TripView> = (0..PLACES).map { at(it / PLACES.toFloat()) }

    private companion object {
        const val SWEEP = 130f
        const val HALF = 0.5f
        const val PLACES = 48
    }
}

/**
 * How what a lens draws is made to fill its area: the lens keeps room for the drawing to be turned all around, and here it is only a part. The road and its shadow, which are all that is seen of the trip, are made as large as the
 * width or the height allows, with room for the marks, and put in the middle; the same all along the video, so that it does not grow and shrink as it turns. One of some metres is not blown up to fill it, as in the flat drawing ([TripFrame]).
 */
private class TripFit(private val scale: Float, private val dx: Float, private val dy: Float) {
    /** Where what the lens puts at [x] and [y] is on the frame, in the area that begins at [corner]. */
    fun spot(corner: TripSpot, x: Float, y: Float) = TripSpot(corner.x + dx + x * scale, corner.y + dy + y * scale)

    companion object {
        private const val ROOM = 24f

        /** How many pixels a metre may take at most for what is in [plot], as [lens] sees it, to be whole in an area of this [size]. */
        fun largest(plot: TripPlot, beside: List<TripDot>, size: TripSpot, lens: TripLens): Float {
            val of = TripExtent.of(plot, beside)
            val wide = of.right - of.left
            val high = of.bottom - of.top
            val fits = min((size.x - ROOM * 2) / max(wide, 1f), (size.y - ROOM * 2) / max(high, 1f)) * lens.scale
            return min(fits, min(size.x, size.y) / TripFrame.LEAST_M.toFloat())
        }

        /** What is in [plot] made [scale] times as large, in the middle of the area. */
        fun of(plot: TripPlot, beside: List<TripDot>, size: TripSpot, scale: Float): TripFit {
            val of = TripExtent.of(plot, beside)
            val across = of.left + of.right
            val down = of.top + of.bottom
            return TripFit(scale, size.x / 2 - across / 2 * scale, size.y / 2 - down / 2 * scale)
        }
    }
}

/** From where to where on the screen what is drawn goes: the road, its shadow and what stands beside it. */
private class TripExtent(val left: Float, val right: Float, val top: Float, val bottom: Float) {
    companion object {
        fun of(plot: TripPlot, beside: List<TripDot>): TripExtent {
            var left = min(plot.topX.min(), plot.footX.min())
            var right = max(plot.topX.max(), plot.footX.max())
            var top = min(plot.topY.min(), plot.footY.min())
            var bottom = max(plot.topY.max(), plot.footY.max())
            for (dot in beside) {
                left = min(left, dot.x)
                right = max(right, dot.x)
                top = min(top, dot.y)
                bottom = max(bottom, dot.y)
            }
            return TripExtent(left, right, top, bottom)
        }
    }
}

/** An arrow to the north around [at], as a drawing seen from [view] is turned. */
internal fun northArrow(brush: TripBrush, at: TripSpot, view: TripView) {
    val turn = Math.toRadians(view.yaw.toDouble())
    val x = -sin(turn).toFloat()
    val y = -cos(turn).toFloat()
    fun along(far: Float, side: Float) = TripSpot(at.x + x * far - y * side, at.y + y * far + x * side)
    brush.line(listOf(along(-ARROW, 0f), along(ARROW, 0f)), TripStroke.SCALE)
    brush.line(listOf(along(0f, HEAD), along(ARROW, 0f), along(0f, -HEAD)), TripStroke.SCALE)
}

private const val ARROW = 16f
private const val HEAD = 7f
