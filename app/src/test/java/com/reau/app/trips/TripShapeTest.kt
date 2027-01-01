package com.reau.app.trips

import com.reau.app.fuzz.Seeded
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The drawing of a trip: its shape on the plane, what is drawn as not known, how few places it takes, and where it goes on the screen. */
class TripShapeTest {
    private val degree = TripGeo.DEGREE_M

    /** A point [east] and [north] metres from the made-up place 10, 20, or from [lat], [lon], a second after the one before. */
    private fun ride(vararg places: Pair<Double, Double>, lat: Double = 10.0, lon: Double = 20.0): List<TripPoint> = places.mapIndexed { i, (east, north) ->
        val there = lat + north / degree
        point(i * 1_000, there, lon + east / (degree * kotlin.math.cos(Math.toRadians(lat))))
    }

    private fun point(tMs: Int, lat: Double, lon: Double, kind: TripKind = TripKind.MOVE) =
        TripPoint(kind, tMs, Math.round(lat * 1e7).toInt(), Math.round((if (lon > 180) lon - 360 else lon) * 1e7).toInt())

    private fun TripShape.places() = lines.flatMap { it.places }

    private fun assertPlace(east: Double, north: Double, place: TripPlace, delta: Double = 1.0) {
        assertEquals("east", east, place.east, delta)
        assertEquals("north", north, place.north, delta)
    }

    @Test
    fun `a corner is drawn as it was ridden, in metres, north up`() {
        val shape = TripShape.of(ride(100.0 to 50.0, 100.0 to 350.0, 500.0 to 350.0))!!
        assertEquals(400.0, shape.wide, 1.0)
        assertEquals(300.0, shape.high, 1.0)
        val places = shape.lines.single().places
        assertPlace(0.0, 0.0, places[0])
        assertPlace(0.0, 300.0, places[1])
        assertPlace(400.0, 300.0, places[2])
        assertPlace(0.0, 0.0, shape.start)
        assertPlace(400.0, 300.0, shape.end)
        assertFalse(shape.hasGaps)
    }

    @Test
    fun `any point of the trip has its place on the drawing, also one that the line left out`() {
        val points = ride(100.0 to 50.0, 100.0 to 200.0, 100.0 to 350.0, 500.0 to 350.0)
        val shape = TripShape.of(points)!!
        assertEquals("the second is on the straight line", 3, shape.lines.single().places.size)
        assertPlace(0.0, 150.0, shape.placeOf(points[1]))
        for ((point, place) in listOf(points.first() to shape.start, points.last() to shape.end)) assertPlace(place.east, place.north, shape.placeOf(point), 0.001)
        val far = ride(0.0 to 0.0, 3_000.0 to 1_000.0, lat = -16.5, lon = 180.0)
        assertPlace(3_000.0, 1_000.0, TripShape.of(far)!!.placeOf(far[1]), 5.0)
    }

    @Test
    fun `it has the same shape anywhere on Earth`() {
        for ((lat, lon) in listOf(0.0 to 0.0, 60.0 to 20.0, -33.0 to -70.0, -16.5 to 180.0, 70.0 to -180.0)) {
            val shape = TripShape.of(ride(0.0 to 0.0, 3_000.0 to 1_000.0, -2_000.0 to 2_500.0, lat = lat, lon = lon))!!
            assertEquals("$lat $lon wide", 5_000.0, shape.wide, 5.0)
            assertEquals("$lat $lon high", 2_500.0, shape.high, 5.0)
            assertPlace(2_000.0, 0.0, shape.start, 5.0)
            assertPlace(0.0, 2_500.0, shape.end, 5.0)
        }
    }

    @Test
    fun `a stretch with no GPS and a jump are drawn as not known, and a stop is not`() {
        val near = 100 / degree
        fun shape(vararg points: TripPoint) = TripShape.of(points.toList())!!
        val whole = shape(point(0, 10.0, 20.0), point(1_000, 10 + near, 20.0), point(2_000, 10 + 2 * near, 20.0))
        assertEquals(listOf(true), whole.lines.map { it.known })
        val tunnel = shape(point(0, 10.0, 20.0), point(1_000, 10 + near, 20.0), point(90_000, 10 + 9 * near, 20.0), point(91_000, 10 + 10 * near, 20.0))
        assertEquals(listOf(true, false, true), tunnel.lines.map { it.known })
        assertTrue(tunnel.hasGaps)
        assertPlace(0.0, 100.0, tunnel.lines[1].places[0])
        assertPlace(0.0, 900.0, tunnel.lines[1].places[1])
        assertPlace(0.0, 1_000.0, tunnel.end)
        val stop = shape(point(0, 10.0, 20.0), point(1_000, 10 + near, 20.0, TripKind.STOP), point(600_000, 10 + near, 20.0), point(601_000, 10 + 2 * near, 20.0))
        assertEquals("ten minutes at a place", listOf(true), stop.lines.map { it.known })
        val jump = shape(point(0, 10.0, 20.0), point(1_000, 10 + near, 20.0, TripKind.STOP), point(600_000, 10 + 9 * near, 20.0, TripKind.JUMP), point(601_000, 10 + 10 * near, 20.0))
        assertEquals("from one place to another all at once, after a stop too", listOf(true, false, true), jump.lines.map { it.known })
        val alone = shape(point(0, 10.0, 20.0), point(60_000, 10 + 9 * near, 20.0), point(120_000, 10 + 20 * near, 20.0))
        assertEquals("places with no line between them", listOf(false, false), alone.lines.map { it.known })
        assertPlace(0.0, 0.0, alone.start)
        assertPlace(0.0, 2_000.0, alone.end)
    }

    @Test
    fun `behind the bike is what it went by, up to where it is, and a way not seen only once it is out of it`() {
        val shape = TripShape.of(ride(0.0 to 0.0, 0.0 to 100.0, 100.0 to 100.0, 100.0 to 200.0))!!
        val line = shape.lines.single()
        assertEquals("each place has its time", listOf(0, 1_000, 2_000, 3_000), line.times)
        val here = TripPlace(50.0, 100.0)
        assertEquals(line.places.take(2) + here to listOf(0, 1_000, 1_500), line.until(1_500, here)!!.let { it.places to it.times })
        assertEquals("at a corner it is not there twice over a length", listOf(0, 1_000, 1_000), line.until(1_000, line.places[1])!!.times)
        assertNull("nothing is behind it at the start", line.until(0, shape.start))
        assertNull(line.until(-1, shape.start))
        for (tMs in listOf(3_000, 99_999)) assertEquals("all of it", line, line.until(tMs, shape.end))
        val tunnel = TripShape.of(listOf(point(0, 10.0, 20.0), point(1_000, 10.001, 20.0), point(90_000, 10.02, 20.0), point(91_000, 10.021, 20.0)))!!
        fun behind(tMs: Int) = tunnel.lines.mapNotNull { it.until(tMs, tunnel.start) }.map { it.known }
        assertEquals(listOf(listOf(true), listOf(true), listOf(true, false), listOf(true, false, true)), listOf(500, 89_999, 90_000, 90_500).map(::behind))
    }

    @Test
    fun `of a trip in parts nothing is drawn between them, and it is as big as what is seen`() {
        val points = ride(0.0 to 0.0, 0.0 to 5_000.0, 0.0 to 5_100.0, 100.0 to 5_100.0, 9_000.0 to 5_100.0, 9_000.0 to 5_000.0, 9_000.0 to 4_900.0)
        val shape = TripShape.ofParts(listOf(points.subList(1, 4), points.subList(5, 7)))!!
        assertEquals(listOf(listOf(1_000, 2_000, 3_000), listOf(5_000, 6_000)), shape.lines.map { it.times })
        assertTrue(shape.lines.all { it.known })
        assertEquals("from 4 900 to 5 100", 200.0, shape.high, 1.0)
        assertPlace(0.0, 100.0, shape.start)
        assertPlace(9_000.0, 0.0, shape.end, 5.0)
        assertNull(TripShape.ofParts(emptyList()))
        assertNull("points alone", TripShape.ofParts(listOf(points.take(1), points.takeLast(1))))
    }

    @Test
    fun `too few points are no drawing`() {
        assertNull(TripShape.of(emptyList()))
        assertNull(TripShape.of(listOf(point(0, 10.0, 20.0))))
        assertNotNull("two at the same place are, however small", TripShape.of(listOf(point(0, 10.0, 20.0), point(1_000, 10.0, 20.0))))
    }

    /** Four hours on winding roads. */
    private fun winding(): List<TripPoint> {
        var lat = 10.0
        var lon = 20.0
        return List(14_400) { i ->
            val heading = 0.9 * kotlin.math.sin(i / 70.0) + 0.4 * kotlin.math.sin(i / 11.0) + i / 9_000.0
            lat += 18 * kotlin.math.cos(heading) / degree
            lon += 18 * kotlin.math.sin(heading) / degree
            point(i * 1_000, lat, lon)
        }
    }

    @Test
    fun `a long ride takes few places, and none of its points is off the line by more than a pixel`() {
        val points = winding()
        val shape = TripShape.of(points)!!
        val drawn = shape.places()
        assertTrue("${drawn.size} places", drawn.size in 100..TripShape.MOST_PLACES)
        val size = maxOf(shape.wide, shape.high)
        // Where each point would be with nothing left out.
        val south = points.minOf { it.lat }
        val west = points.minOf { it.lon }
        val eastM = degree * kotlin.math.cos(Math.toRadians((south + points.maxOf { it.lat }) / 2))
        for (point in points.filterIndexed { i, _ -> i % 7 == 0 }) {
            val place = TripPlace((point.lon - west) * eastM, (point.lat - south) * degree)
            val off = drawn.zipWithNext().minOf { (a, b) -> distance(place, a, b) }
            assertTrue("$off metres of $size", off <= size / 1_000)
        }
        assertPlace((points.first().lon - west) * eastM, (points.first().lat - south) * degree, shape.start, 0.1)
        assertPlace((points.last().lon - west) * eastM, (points.last().lat - south) * degree, shape.end, 0.1)
    }

    private fun distance(p: TripPlace, a: TripPlace, b: TripPlace): Double {
        val length = hypot(b.east - a.east, b.north - a.north)
        val along = if (length == 0.0) 0.0 else (((p.east - a.east) * (b.east - a.east) + (p.north - a.north) * (b.north - a.north)) / (length * length)).coerceIn(0.0, 1.0)
        return hypot(p.east - a.east - along * (b.east - a.east), p.north - a.north - along * (b.north - a.north))
    }

    @Test
    fun `a day of going round and round is still few places`() {
        val random = Seeded.random(7)
        var lat = 10.0
        var lon = 20.0
        val points = List(40_000) { i ->
            lat = (lat + (random.nextDouble() - 0.5) * 60 / degree).coerceIn(9.995, 10.005)
            lon = (lon + (random.nextDouble() - 0.5) * 60 / degree).coerceIn(19.995, 20.005)
            point(i * 1_000, lat, lon)
        }
        assertTrue(TripShape.of(points)!!.places().size <= TripShape.MOST_PLACES)
    }

    @Test(timeout = 20_000)
    fun `however many holes a trip has, its drawing is done`() {
        val points = List(6_000) { i -> point(i * 60_000, 10 + i * 400 / degree, 20.0) }
        val shape = TripShape.of(points)!!
        assertEquals("each hole is a line of its own, and none is left out", 5_999, shape.lines.size)
        assertEquals(5_999 * 400.0, shape.high, 5_999 * 0.02)
    }

    @Test
    fun `an out and back road is not cut short`() {
        // The far end is on the straight line of the two ends, but past them.
        val shape = TripShape.of(ride(0.0 to 0.0, 0.0 to 100.0, 0.0 to 2_000.0, 0.0 to 100.0, 0.0 to 50.0))!!
        assertEquals(2_000.0, shape.high, 1.0)
        assertTrue(shape.places().any { abs(it.north - 2_000) < 1 })
    }

    @Test
    fun `it goes in the middle of the area, at one scale, north at the top`() {
        val shape = TripShape.of(ride(0.0 to 0.0, 1_000.0 to 500.0))!!
        val flat = TripFrame(shape, wide = 500f, high = 400f)
        assertEquals(0.5, flat.pxPerMetre, 0.001)
        assertEquals(listOf(0f, 325f, 500f, 75f), listOf(flat.x(shape.start), flat.y(shape.start), flat.x(shape.end), flat.y(shape.end)).map { Math.round(it).toFloat() })
        val tall = TripFrame(shape, wide = 2_000f, high = 250f)
        assertEquals("the side that lacks says the scale", 0.5, tall.pxPerMetre, 0.001)
        assertEquals(listOf(750f, 250f, 1_250f, 0f), listOf(tall.x(shape.start), tall.y(shape.start), tall.x(shape.end), tall.y(shape.end)).map { Math.round(it).toFloat() })
    }

    @Test
    fun `a path of some metres is a small one, and one with no width has no wild numbers`() {
        val small = TripShape.of(ride(0.0 to 0.0, 0.0 to 20.0))!!
        val frame = TripFrame(small, 500f, 500f)
        assertEquals(5.0, frame.pxPerMetre, 0.001)
        assertEquals(listOf(250f, 300f, 250f, 200f), listOf(frame.x(small.start), frame.y(small.start), frame.x(small.end), frame.y(small.end)).map { Math.round(it).toFloat() })
        val point = TripShape.of(ride(0.0 to 0.0, 0.0 to 0.0))!!
        assertEquals(250f, TripFrame(point, 500f, 500f).x(point.start), 0.1f)
        val unseen = TripFrame(small, 0f, 0f)
        assertTrue("before the screen has a size", unseen.pxPerMetre > 0 && unseen.x(small.end).isFinite() && unseen.y(small.end).isFinite())
    }

    @Test
    fun `the area asks for the path's own proportion`() {
        assertEquals("twice as wide as it is high", 0.5f, TripFrame.proportion(TripShape.of(ride(0.0 to 0.0, 1_000.0 to 500.0))!!), 0.001f)
        assertEquals("a road to the north", 20f, TripFrame.proportion(TripShape.of(ride(0.0 to 0.0, 0.0 to 2_000.0))!!), 0.01f)
        assertEquals("some metres are drawn as in a square", 1f, TripFrame.proportion(TripShape.of(ride(0.0 to 0.0, 30.0 to 0.0))!!), 0.001f)
    }

    @Test
    fun `what is marked beside the path is within the drawing too, and with nothing marked beside it nothing changes`() {
        val shape = TripShape.of(ride(0.0 to 0.0, 1_000.0 to 500.0))!!
        fun drawn(frame: TripFrame, vararg places: TripPlace) = places.flatMap { listOf(Math.round(frame.x(it)), Math.round(frame.y(it))) }
        val plain = TripFrame(shape, 500f, 400f)
        for (also in listOf(emptyList(), listOf(TripPlace(500.0, 250.0)))) {
            val same = TripFrame(shape, 500f, 400f, also)
            assertEquals(plain.pxPerMetre, same.pxPerMetre, 0.0)
            assertEquals(listOf(plain.x(shape.start), plain.y(shape.start)), listOf(same.x(shape.start), same.y(shape.start)))
            assertEquals(TripFrame.proportion(shape), TripFrame.proportion(shape, also), 0f)
        }
        val west = TripPlace(-1_000.0, -500.0)
        val east = TripPlace(3_000.0, 1_500.0)
        val wider = TripFrame(shape, 500f, 400f, listOf(west, east))
        assertEquals(0.125, wider.pxPerMetre, 0.001)
        assertEquals(listOf(0L, 325, 500, 75).map { it.toLong() }, drawn(wider, west, east).map { it.toLong() })
        val below = TripPlace(500.0, -1_500.0)
        assertEquals("the area asks for their proportion too", 2f, TripFrame.proportion(shape, listOf(below)), 0.01f)
        val tall = TripFrame(shape, 500f, 1_000f, listOf(below))
        assertEquals(listOf(250L, 1_000L), drawn(tall, below).map { it.toLong() })
    }

    @Test
    fun `no text of it says where`() {
        val shape = TripShape.of(ride(0.0 to 0.0, 0.0 to 20.0))!!
        assertEquals("TripPlace", shape.start.toString())
        assertEquals("[TripPlace, TripPlace]", shape.lines.single().places.toString())
    }
}
