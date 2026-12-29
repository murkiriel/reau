package com.reau.app.trips

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The path with its height: how much taller it is drawn, what of it is up in the air, on the ground or dashed, and how few nodes it has. */
class TripSolidTest {
    /** A point [north] and [east] metres from a made-up place, [s] seconds after the start and [metres] high. */
    private fun point(s: Int, north: Double, metres: Double?, east: Double = 0.0, kind: TripKind = TripKind.MOVE) = TripPoint(
        kind, s * 1_000, Math.round((10 + north / TripGeo.DEGREE_M) * 1e7).toInt(),
        Math.round((20 + east / (TripGeo.DEGREE_M * 0.98480775)) * 1e7).toInt(), 1_500, metres?.let { Math.round(it * 2).toInt() },
    )

    private fun ride(seconds: Int, step: Double = 15.0, metres: (Int) -> Double?) = (0..seconds).map { point(it, it * step, metres(it)) }

    private fun solid(points: List<TripPoint>) = TripSolid.of(points, TripShape.of(points)!!, TripHeights.of(points)!!)!!

    private fun TripSolid.highest() = (0 until nodes.size).mapNotNull { nodes.up[it].takeUnless(Float::isNaN) }.max()

    private fun TripSolid.lowest() = (0 until nodes.size).mapNotNull { nodes.up[it].takeUnless(Float::isNaN) }.min()

    @Test
    fun `a road is drawn as many times taller as its relief asks for, and no more than fifty`() {
        // 9 km with 100 m of relief: 15 percent of the size would be 13.5 times.
        assertEquals(12, solid(ride(600) { 100.0 + it.coerceAtMost(600) / 6.0 }).taller)
        assertEquals("a mountain road needs none", 1, solid(ride(60) { it * 10.0 }).taller)
        assertEquals("a long flat one", 50, solid(ride(2_000, step = 100.0) { 100.0 + it % 2 }).taller)
    }

    @Test
    fun `a flat road with noise is flat, as if its relief were fifty metres`() {
        val noise = Random(3)
        val solid = solid(ride(600) { 500 + noise.nextDouble(-6.0, 6.0) })
        assertEquals("as for fifty metres of relief", 25, solid.taller)
        assertTrue("what is left of the noise is less than a tenth of it", solid.highest() - solid.lowest() < 5f * solid.taller)
        assertTrue("and the ground is under it all", solid.lowest() > 0f)
    }

    @Test
    fun `a climb and a descent are up and down on the drawing`() {
        val solid = solid(ride(600) { if (it <= 300) 100.0 + it else 700.0 - it })
        val nodes = solid.nodes
        val peak = (0 until nodes.size).maxBy { nodes.up[it] }
        assertEquals(300.0, nodes.times[peak] / 1_000.0, 20.0)
        assertTrue(nodes.up[0] < nodes.up[peak] / 3 && nodes.up[nodes.size - 1] < nodes.up[peak] / 3)
        assertEquals("a metre of altitude is as tall as the factor", solid.taller.toFloat(), solid.up(201f) - solid.up(200f), 0.001f)
        assertTrue("the middle of the drawing is the middle of the way", abs(nodes.north[0] + nodes.north[nodes.size - 1]) < 1f)
    }

    @Test
    fun `where the GPS saw nothing the way is dashed, and where no altitude is known it is only on the ground`() {
        val points = ride(100) { if (it in 30..60) null else 100.0 } + (200..300).map { point(it, it * 15.0, 100.0) }
        val solid = solid(points)
        val nodes = solid.nodes
        assertEquals("one piece over the whole of the way not seen", 1, nodes.ribs.count { it == TripRib.GAP })
        val gap = nodes.ribs.indexOf(TripRib.GAP)
        assertEquals(100_000 to 200_000, nodes.times[gap] to nodes.times[gap + 1])
        assertTrue(solid.hasFlat)
        for (i in nodes.ribs.indices) {
            val inside = nodes.times[i] >= 30_000 && nodes.times[i + 1] <= 60_000
            if (inside) assertEquals("${nodes.times[i]}", TripRib.FLAT, nodes.ribs[i])
            if (nodes.ribs[i] == TripRib.RAISED) assertTrue(!nodes.up[i].isNaN() && !nodes.up[i + 1].isNaN())
        }
    }

    @Test
    fun `half a day of road is drawn with few nodes, none far from the next, and its hills are still there`() {
        val points = (0..43_200).map { s -> point(s, s * 5.0, 300 + 100 * kotlin.math.sin(s / 1_500.0), east = 2_000 * kotlin.math.sin(s / 400.0)) }
        val solid = solid(points)
        val nodes = solid.nodes
        assertTrue("${nodes.size}", nodes.size <= TripSolid.MOST_NODES)
        assertTrue("${nodes.size}", nodes.size > 60)
        for (i in 1 until nodes.size) assertTrue(hypot(nodes.east[i] - nodes.east[i - 1], nodes.north[i] - nodes.north[i - 1]) < 216_000 / 8)
        assertEquals(200.0 * solid.taller, (solid.highest() - solid.lowest()).toDouble(), 10.0 * solid.taller)
    }

    @Test
    fun `while it moves a road of many nodes is drawn with few of them, the same ends and nothing across what is hidden`() {
        val points = (0..6_000).map { s -> point(s, s * 8.0, 300.0 + s % 500, east = 900 * kotlin.math.sin(s / 40.0)) }
        val cut = setOf(3_000_000)
        val solid = TripSolid.of(points, TripShape.of(points)!!, TripHeights.of(points)!!, cut)!!
        val all = solid.nodes
        val few = solid.few
        assertTrue("${all.size}", all.size > TripSolid.MOVING_NODES)
        assertTrue("${few.size}", few.size in 40..TripSolid.MOVING_NODES)
        assertEquals(all.times.first() to all.times.last(), few.times.first() to few.times.last())
        fun TripNodes.hidden() = ribs.indices.filter { ribs[it] == TripRib.CUT }.map { times[it] to times[it + 1] }
        assertEquals("the same piece is left out", all.hidden(), few.hidden())
        assertEquals(1, few.hidden().size)
        assertTrue("only nodes of the whole one", few.times.all { it in all.times })
    }

    @Test
    fun `a road of few nodes has no other drawing for when it moves`() {
        val solid = solid(ride(600) { 100.0 })
        assertSame(solid.nodes, solid.few)
    }

    @Test
    fun `a straight road keeps a node every so often, so that each piece is drawn in its turn`() {
        val solid = solid(ride(600) { 100.0 })
        assertTrue("${solid.nodes.size}", solid.nodes.size in 20..90)
    }

    @Test
    fun `with one point, or two at the same moment, there is nothing to draw in three dimensions`() {
        val points = ride(60) { 100.0 }
        assertNotNull(solid(points))
        assertNull(TripSolid.of(points.take(1), TripShape.of(points)!!, TripHeights.of(points)!!))
    }
}
