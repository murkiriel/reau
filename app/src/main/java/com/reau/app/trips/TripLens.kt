package com.reau.app.trips

import java.util.Arrays
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A place on the screen, in pixels, and how far into the drawing it is. It is written over and over, so that a frame makes nothing. */
internal class TripDot {
    var x = 0f
    var y = 0f
    var depth = 0f
}

/**
 * How a [TripSolid] is seen by a [TripView] in an area of [wide] by [high] pixels, with [margin] left around it: in perspective, from a distance of some times its size. It fits the area whole at any turn, so that it
 * does not grow and shrink while a finger turns it.
 */
internal class TripLens(solid: TripSolid, view: TripView, wide: Float, high: Float, margin: Float, reach: Float = 0f) {
    private val turnCos = cos(Math.toRadians(view.yaw.toDouble())).toFloat()
    private val turnSin = sin(Math.toRadians(view.yaw.toDouble())).toFloat()
    private val downCos = cos(Math.toRadians(view.pitch.toDouble())).toFloat()
    private val downSin = sin(Math.toRadians(view.pitch.toDouble())).toFloat()

    /** The circle of the ground that fits: the path's, or wider when what stands beside it is [reach] from the middle. */
    private val round = max(solid.radius, reach)

    /** How far the eye is from the middle of the drawing. */
    val distance: Float = max(round, solid.top) * DISTANCE
    /** How many pixels a metre takes in the middle of the drawing. */
    var scale = 1f
        private set
    private var centreX = 0f
    private var centreY = 0f

    init {
        // The room that the circle of the ground and that of the highest of the road take, seen like this.
        val dot = TripDot()
        var side = 0f
        var under = 0f
        var over = 0f
        for (i in 0 until ROUND) {
            val angle = i * 2 * Math.PI / ROUND
            val east = round * cos(angle).toFloat()
            val north = round * sin(angle).toFloat()
            for (up in listOf(0f, solid.top)) {
                project(east, north, up, dot)
                side = max(side, dot.x)
                under = min(under, -dot.y)
                over = max(over, -dot.y)
            }
        }
        scale = min(max(wide - margin * 2, 1f) / (side * 2), max(high - margin * 2, 1f) / (over - under))
        centreY = high / 2 + (over + under) / 2 * scale
        scale *= view.zoom
        // Nearer, the middle of the drawing stays in the middle of the area.
        centreY = high / 2 + (centreY - high / 2) * view.zoom + view.panY * high
        centreX = wide / 2 + view.panX * wide
    }

    /** Puts in [into] where on the screen the place [east] and [north] of the middle and [up] from the ground is; with no altitude (NaN) it is on the ground. */
    fun project(east: Float, north: Float, up: Float, into: TripDot) {
        val height = if (up.isNaN()) 0f else up
        val x = east * turnCos - north * turnSin
        val away = east * turnSin + north * turnCos
        val depth = away * downCos - height * downSin
        val near = distance / (distance + depth)
        into.x = centreX + x * near * scale
        into.y = centreY - (away * downSin + height * downCos) * near * scale
        into.depth = depth
    }

    private companion object {
        const val DISTANCE = 4f
        const val ROUND = 32
    }
}

/** Where each of [nodes] (those of a [TripSolid], all or the few) and its foot on the ground are on the screen, and the order its ribs are drawn in, the farthest first. All is set aside once: [seen] fills it again for another view. */
internal class TripPlot(val nodes: TripNodes) {
    private val count = nodes.size
    val topX = FloatArray(count)
    val topY = FloatArray(count)
    val footX = FloatArray(count)
    val footY = FloatArray(count)
    private val depths = FloatArray(count)
    private val keys = LongArray(count - 1)

    /** The ribs, by the index of the node each starts at, in the order they are drawn. */
    val order = IntArray(count - 1)
    private val dot = TripDot()

    fun seen(lens: TripLens) {
        for (i in 0 until count) {
            lens.project(nodes.east[i], nodes.north[i], nodes.up[i], dot)
            topX[i] = dot.x
            topY[i] = dot.y
            lens.project(nodes.east[i], nodes.north[i], 0f, dot)
            footX[i] = dot.x
            footY[i] = dot.y
            depths[i] = dot.depth
        }
        // By the depth of the middle of each on the ground, as a whole number with its index after it: sorted as numbers, the nearest come first.
        for (i in keys.indices) {
            val depth = (depths[i] + depths[i + 1]) / 2
            keys[i] = (((depth / lens.distance + 1) * STEPS).toLong() shl INDEX_BITS) or i.toLong()
        }
        Arrays.sort(keys)
        for (i in keys.indices) order[i] = (keys[keys.lastIndex - i] and INDEX_MASK).toInt()
    }

    private companion object {
        const val STEPS = 1_000_000f
        const val INDEX_BITS = 20
        const val INDEX_MASK = (1L shl INDEX_BITS) - 1
    }
}
