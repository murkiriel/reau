package com.reau.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the drawing in three dimensions goes on the screen: what is farther and higher, that it all fits at any turn, and the order it is drawn in. */
class TripLensTest {
    /** A square of 3 km a side, ridden north, east, south and west, with a hill on its way north. */
    private val points = (0..800).map { s ->
        val side = s / 200
        val way = (s % 200) * 15.0
        val (east, north) = when (side) {
            0 -> 0.0 to way
            1 -> way to 3_000.0
            2 -> 3_000.0 to 3_000.0 - way
            3 -> 3_000.0 - way to 0.0
            else -> 0.0 to 0.0
        }
        val metres = if (side == 0) 100 + (100 - kotlin.math.abs(s - 100)) else 100
        TripPoint(TripKind.MOVE, s * 1_000, 100_000_000 + Math.round(north * 90).toInt(), 200_000_000 + Math.round(east * 91).toInt(), 1_500, metres * 2)
    }
    private val solid = TripSolid.of(points, TripShape.of(points)!!, TripHeights.of(points)!!)!!

    private fun lens(view: TripView = TripView()) = TripLens(solid, view, 1_000f, 800f, 20f)

    private fun at(lens: TripLens, east: Float, north: Float, up: Float = 0f) = TripDot().also { lens.project(east, north, up, it) }

    @Test
    fun `the north is farther and higher on the screen, and smaller, and what is high is drawn higher`() {
        val lens = lens()
        val south = at(lens, 0f, -1_000f)
        val north = at(lens, 0f, 1_000f)
        assertTrue(north.y < south.y && north.depth > south.depth)
        assertEquals("both in the middle", 500f to 500f, south.x to north.x)
        assertTrue("in perspective", at(lens, 1_000f, 1_000f).x - north.x < at(lens, 1_000f, -1_000f).x - south.x)
        assertTrue(at(lens, 0f, 0f, 500f).y < at(lens, 0f, 0f).y)
        assertEquals("with no altitude it is on the ground", at(lens, 100f, 100f).y, at(lens, 100f, 100f, Float.NaN).y)
    }

    @Test
    fun `turned a quarter, what was east is north`() {
        val turned = lens(TripView(yaw = 90f))
        val east = at(turned, 1_000f, 0f)
        assertEquals(500f, east.x, 0.01f)
        assertTrue(east.depth > 0)
    }

    @Test
    fun `the whole path fits at any turn and tilt`() {
        val plot = TripPlot(solid.nodes)
        for (yaw in 0..350 step 10) for (pitch in listOf(15f, 35f, 75f)) {
            plot.seen(lens(TripView(yaw = yaw.toFloat(), pitch = pitch)))
            for (i in 0 until solid.nodes.size) {
                assertTrue("$yaw $pitch: ${plot.topX[i]} ${plot.topY[i]}", plot.topX[i] in 0f..1_000f && plot.topY[i] in 0f..800f)
                assertTrue("$yaw $pitch: ${plot.footX[i]} ${plot.footY[i]}", plot.footX[i] in 0f..1_000f && plot.footY[i] in 0f..800f)
            }
        }
    }

    @Test
    fun `nearer it is larger around the middle, and moved it goes with the fingers`() {
        val east = at(lens(), 1_000f, 0f).x
        assertEquals((east - 500f) * 2, at(lens(TripView(zoom = 2f)), 1_000f, 0f).x - 500f, 0.1f)
        assertEquals(east + 100f, at(lens(TripView(panX = 0.1f)), 1_000f, 0f).x, 0.1f)
    }

    @Test
    fun `a flag beside the path, far from it, fits with it at any turn, and the path alone is as large as before without it`() {
        val far = TripPlace(solid.radius * 20.0, 0.0)
        val reach = solid.reach(listOf(far))
        assertTrue("$reach", reach > solid.radius * 10)
        assertEquals(0f, solid.reach(emptyList()), 0f)
        for (yaw in 0 until 360 step 15) {
            val lens = TripLens(solid, TripView(yaw.toFloat()), 1_000f, 800f, 20f, reach)
            val dot = at(lens, solid.east(far), solid.north(far))
            assertTrue("$yaw ${dot.x} ${dot.y}", dot.x in 0f..1_000f && dot.y in 0f..800f)
        }
        assertEquals(lens().scale, TripLens(solid, TripView(), 1_000f, 800f, 20f, 0f).scale, 0f)
        assertTrue(TripLens(solid, TripView(), 1_000f, 800f, 20f, reach).scale < lens().scale)
    }

    @Test
    fun `the pieces are drawn from the farthest to the nearest, whatever the turn`() {
        val plot = TripPlot(solid.nodes)
        for (yaw in listOf(0f, 90f, 200f)) {
            val lens = lens(TripView(yaw = yaw))
            plot.seen(lens)
            val nodes = solid.nodes
            val depths = plot.order.map { at(lens, (nodes.east[it] + nodes.east[it + 1]) / 2, (nodes.north[it] + nodes.north[it + 1]) / 2).depth }
            assertEquals("each once", nodes.ribs.indices.toList(), plot.order.sorted())
            for ((far, near) in depths.zipWithNext()) assertTrue("$yaw: $far then $near", far >= near - 1f)
        }
    }
}
