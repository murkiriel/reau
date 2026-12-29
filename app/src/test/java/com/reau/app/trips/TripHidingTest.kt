package com.reau.app.trips

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is kept to the rider when a trip is shared: nothing near where it starts and ends is in what is seen, nor can it be worked out from where the path is cut, nor from the numbers. */
class TripHidingTest {
    /** The distances that there are to pick, in metres and in miles, each with the side of its squares. */
    private val sides = mapOf(161 to 250, 200 to 250, 483 to 500, 500 to 500, 805 to 1_000, 1_000 to 1_000, 1_609 to 2_000, 2_000 to 2_000)
    private val choices = sides.keys

    /** The most that is hidden from a place on, with [meters] to hide: it may be at a corner of its square, and the way go over the opposite one. */
    private fun mostHidden(meters: Int) = (sides.getValue(meters) * sqrt(2.0) + meters) * 1.01

    /** Points a second apart at the places [through], in metres to the east and to the north of a made-up one, at 15 m/s in straight lines. */
    private fun ride(vararg through: Pair<Int, Int>, lat: Double = 10.0, lon: Double = 20.0, fromS: Int = 0, kind: TripKind = TripKind.MOVE): List<TripPoint> {
        val places = arrayListOf(through.first().let { it.first.toDouble() to it.second.toDouble() })
        for ((a, b) in through.toList().zipWithNext()) {
            val steps = maxOf(1, (hypot(b.first - a.first.toDouble(), b.second - a.second.toDouble()) / 15).toInt())
            for (i in 1..steps) places += a.first + (b.first - a.first) * i.toDouble() / steps to a.second + (b.second - a.second) * i.toDouble() / steps
        }
        return places.mapIndexed { i, (east, north) -> point((fromS + i) * 1_000, east, north, lat, lon, kind) }
    }

    private fun point(tMs: Int, east: Double, north: Double, lat: Double = 10.0, lon: Double = 20.0, kind: TripKind = TripKind.MOVE): TripPoint {
        val lonThere = Math.IEEEremainder(lon + east / (TripGeo.DEGREE_M * cos(Math.toRadians(lat))), 360.0)
        return TripPoint(kind, tMs, Math.round((lat + north / TripGeo.DEGREE_M) * 1e7).toInt(), Math.round(lonThere * 1e7).toInt(), 1_500, altitudeHalfM = 200)
    }

    private fun hiding(points: List<TripPoint>, meters: Int) = TripHiding(listOf(points.first(), points.last()), meters)
    private fun seen(points: List<TripPoint>, meters: Int) = hiding(points, meters).of(points)

    /** The trips of a made-up ride. It goes on past the 180th meridian, where a GPS begins again at -180. */
    private fun tripsOf(ride: MadeUpRide) = ListBook.of(ride.fixes.map { it.copy(lon = Math.IEEEremainder(it.lon, 360.0)) }).trips

    /** The places on the line that is drawn from [a] to [b], some metres apart. */
    private fun between(a: TripPoint, b: TripPoint) =
        (0..10).map { a.lat + (b.lat - a.lat) * it / 10 to a.lon + Math.IEEEremainder(b.lon - a.lon, 360.0) * it / 10 }

    @Test
    fun `nothing within the distance of where it starts or ends is seen, not even a straight line, anywhere on Earth and wherever in the trip it is`() {
        var cut = 0
        var overTheLine = 0
        for ((i, spot) in listOf(0.0 to 0.0, 10.0 to 20.0, -33.4 to -70.6, 60.2 to 24.9, -16.5 to 179.99, 52.0 to -179.995, 78.2 to 15.6).withIndex()) {
            for (meters in choices) {
                val ride = MadeUpRide(i + 1L, lat = spot.first, lon = spot.second).ride(400, 14.0).stand(60).ride(200, 20.0, heard = false).ride(500, 17.0).ride(5, 9.0, offM = 900.0).ride(300, 12.0)
                for (points in tripsOf(ride).map { it.points }) {
                    val seen = seen(points, meters) ?: continue
                    cut++
                    if (points.any { it.lon > 179 } && points.any { it.lon < -179 }) overTheLine++
                    val ends = listOf(points.first(), points.last())
                    for (point in seen.parts.flatten()) for (end in ends) assertTrue("$meters at $spot", TripGeo.meters(point, end) >= meters)
                    for (part in seen.parts) for ((a, b) in part.zipWithNext()) for ((lat, lon) in between(a, b)) for (end in ends) {
                        val away = TripGeo.meters(lat, lon, end.lat, end.lon)
                        assertTrue("$meters at $spot: $away", away >= meters)
                    }
                }
            }
        }
        assertTrue("$cut were cut", cut > 25)
        assertTrue("$overTheLine go over the 180th meridian", overTheLine > 5)
    }

    @Test
    fun `what is far from both is all seen`() {
        val points = ride(0 to 0, 0 to 20_000, 20_000 to 20_000)
        for (meters in choices) {
            val seen = seen(points, meters)!!
            val far = points.filter { p -> listOf(points.first(), points.last()).all { TripGeo.meters(p, it) > mostHidden(meters) } }
            assertTrue(far.isNotEmpty() && seen.parts.flatten().containsAll(far))
            assertEquals("in the order it was ridden", seen.parts.flatten().sortedBy { it.tMs }, seen.parts.flatten())
            assertEquals(1, seen.parts.size)
        }
    }

    @Test
    fun `fifty homes along a kilometre give three cuts at the most, so the cut does not say which it was`() {
        for (meters in listOf(500, 1_000)) for (lat in listOf(10.0, -47.0)) {
            val cuts = (0 until 50).map { home ->
                // Each one's street goes to the same road.
                val street = ride(home * 20 to 0, home * 20 to 30, 500 to 60, lat = lat)
                val road = ride(500 to 60, 500 to 9_000, lat = lat, fromS = 1_000)
                val seen = TripHiding(listOf(street.first()), meters).of(street + road)!!
                val away = TripGeo.meters(street.first(), seen.first)
                assertTrue("$away", away >= meters && away <= mostHidden(meters) + 15)
                seen.first.latE7
            }
            val squares = 1_000 / meters + 1
            assertTrue("$cuts", cuts.distinct().size in 1..squares)
        }
    }

    @Test
    fun `a longer distance hides all that a shorter one does, whatever home it is, anywhere on Earth`() {
        var cut = 0
        for ((lat, lon) in listOf(0.0 to 0.0, 10.0 to 20.0, -33.4 to -70.6, 60.2 to 24.9, -16.5 to 179.99, 78.2 to 15.6)) for (home in 0 until 40) {
            // Homes over some kilometres, so that they are at every place of a square, and roads that go by and turn back.
            val (x, y) = home * 173 to home * 97
            val points = ride(x to y, x + 700 to y + 90, x + 700 to y + 6_000, x - 300 to y + 6_000, x - 300 to y - 6_000, lat = lat, lon = lon)
            val seen = choices.sorted().map { meters -> TripHiding(points.take(1), meters).of(points)!!.parts.flatten().toSet() }
            for ((shorter, longer) in seen.zipWithNext()) assertTrue("$home at $lat", shorter.containsAll(longer))
            cut += seen.zipWithNext().count { (shorter, longer) -> shorter.size > longer.size }
        }
        assertTrue("$cut", cut > 1_000)
    }

    @Test
    fun `there and back loses the two ends, and each pass by them in the middle too`() {
        fun metresOf(points: List<TripPoint>) = TripSum().apply { points.forEach(::add) }.totals.meters
        // Ten kilometres out and ten back: all that goes is what is near home, once on the way out and once on the way in.
        val once = ride(0 to 0, 0 to 10_000, 0 to 0)
        assertEquals(20_000.0, metresOf(once).toDouble(), 100.0)
        val oneWayLost = metresOf(once) - seen(once, 500)!!.totals.meters
        assertTrue("$oneWayLost", oneWayLost in 1_000..2_500)
        // The same way as seven times there and back over a kilometre and a half: home is passed fourteen times, and a great part of the way goes.
        val laps = ride(0 to 0, *Array(14) { if (it % 2 == 0) 0 to 1_500 else 0 to 0 })
        val whole = metresOf(laps)
        assertEquals(21_000.0, whole.toDouble(), 100.0)
        val seen = seen(laps, 500)!!
        assertTrue("$whole and ${seen.totals.meters}", whole - seen.totals.meters > 5 * oneWayLost)
        assertEquals("one part for each time away", 7, seen.parts.size)
        for (point in seen.parts.flatten()) assertTrue(TripGeo.meters(point, laps.first()) >= 500)
    }

    @Test
    fun `the same home is hidden in the same way in every trip, however the GPS wavers`() {
        // In the middle of a square of 500 m, with the readings some metres around it.
        val middle = 500 * 2_224.5
        val lat = middle / TripGeo.DEGREE_M
        val cuts = (0 until 20).map { i ->
            val home = point(0, 250 + (i * 7 % 40) - 20.0, (i * 13 % 40) - 20.0, lat = lat, lon = 0.0)
            TripHiding(listOf(home), 500).of(ride(0 to 0, 9_000 to 0, lat = lat, lon = 0.0))!!.first
        }
        assertEquals(1, cuts.distinct().size)
    }

    @Test
    fun `a trip that goes by the home again on its way is cut there too`() {
        val points = ride(0 to 0, 0 to 4_000, 3_000 to 4_000, 3_000 to 0, -5_000 to 0, -5_000 to -6_000)
        val seen = seen(points, 500)!!
        assertEquals(2, seen.parts.size)
        val (out, back) = seen.parts
        assertTrue("before the home and after it", out.last().lonE7 > points.first().lonE7 && back.first().lonE7 < points.first().lonE7)
        assertTrue(back.first().tMs - out.last().tMs > 60_000)
        val round = ride(0 to 0, 0 to 4_000, 3_000 to 4_000, 3_000 to 0, 0 to 0)
        assertEquals("a round trip has one circle", 1, seen(round, 500)!!.parts.size)
    }

    @Test
    fun `a straight line over a way that was not seen does not go through it either`() {
        val home = point(0, 0.0, 0.0)
        val points = ride(-5_000 to 0, -2_000 to 0) + ride(2_000 to 0, 5_000 to 0, fromS = 400)
        assertEquals("with nothing to hide it is drawn as a gap", 1, TripHiding(listOf(home), 0).of(points)!!.parts.size)
        assertEquals(2, TripHiding(listOf(home), 500).of(points)!!.parts.size)
        val beside = ride(-5_000 to 3_000, -2_000 to 3_000) + ride(2_000 to 3_000, 5_000 to 3_000, fromS = 400)
        assertEquals("one that does not come near it stays", 1, TripHiding(listOf(home), 500).of(beside)!!.parts.size)
    }

    @Test
    fun `the numbers are those of what is seen, and tell nothing of the rest`() {
        val points = ride(0 to 0, 0 to 600) + point(41_000, 0.0, 600.0, kind = TripKind.STOP) + ride(0 to 600, 0 to 4_000, fromS = 700) +
            point(927_000, 0.0, 4_000.0, kind = TripKind.STOP) + ride(0 to 4_000, 8_000 to 4_000, fromS = 1_000)
        val whole = TripSum().apply { points.forEach(::add) }.totals
        assertEquals("a stop by the home and one on the way", 659_000 + 73_000, whole.standingMs)
        val seen = seen(points, 500)!!
        assertEquals("only the one on the way", 73_000, seen.totals.standingMs)
        val meters = seen.parts.sumOf { part -> part.zipWithNext().sumOf { (a, b) -> TripGeo.meters(a, b) } }
        assertEquals(meters, seen.totals.meters.toDouble(), 16.0)
        assertTrue(seen.totals.meters < whole.meters - 1_000)
        assertEquals("from the first moment seen to the last", seen.last.tMs - seen.first.tMs, seen.totals.totalMs)
        assertEquals(1_500, seen.totals.topCms)
        assertEquals(0, seen.totals.climbM)
    }

    @Test
    fun `a part that begins as the bike stops has that stop in its numbers, as it has it in its times`() {
        val out = ride(0 to 0, 0 to 4_000)
        val hiding = TripHiding(out.take(1), 500)
        val edge = out.indexOf(hiding.of(out)!!.first)
        // It stands for a minute and a half at the first place that is seen.
        val points = out.take(edge) + out[edge].copy(kind = TripKind.STOP) + out.drop(edge).map { it.copy(tMs = it.tMs + 90_000) }
        val seen = hiding.of(points)!!
        assertEquals(TripKind.STOP, seen.first.kind)
        assertEquals(90_000, seen.totals.standingMs)
        assertEquals("from the first moment seen to the last", seen.last.tMs - seen.first.tMs, seen.totals.totalMs)
    }

    @Test
    fun `of more parts than one the numbers are added up`() {
        val points = ride(0 to 0, 0 to 4_000, 3_000 to 4_000, 3_000 to 0, -5_000 to 0, -5_000 to -6_000).mapIndexed { i, p -> if (i < 300) p.copy(speedCms = 2_000) else if (i > 700) p.copy(altitudeHalfM = null) else p }
        val seen = seen(points, 500)!!
        val each = seen.parts.map { part -> TripSum().apply { part.forEach(::add) }.totals }
        assertEquals(2, each.size)
        assertEquals(each.sumOf { it.meters }, seen.totals.meters)
        assertEquals(each.sumOf { it.movingMeters }, seen.totals.movingMeters)
        assertEquals("the time between them is not there", each.sumOf { it.totalMs }, seen.totals.totalMs)
        assertEquals("the highest of any", listOf(2_000, 1_500), each.map { it.topCms })
        assertEquals(2_000, seen.totals.topCms)
        assertEquals("the climb of the part that has one", listOf(0, null), each.map { it.climbM })
        assertEquals(0, seen.totals.climbM)
    }

    @Test
    fun `with nothing to hide it is the whole trip, with the numbers of its page`() {
        for (seed in 1L..5L) {
            val trip = ListBook.of(MadeUpRide(seed).ride(200, 14.0).stand(90).ride(60, 20.0, heard = false).ride(200, 17.0).fixes).trips.single()
            val seen = seen(trip.points, 0)!!
            assertEquals(listOf(trip.points), seen.parts)
            assertEquals(trip.totals, seen.totals)
        }
    }

    @Test
    fun `when nearly nothing is left there is nothing to share`() {
        for (points in listOf(emptyList(), ride(0 to 0))) for (meters in listOf(0, 500)) assertNull(TripHiding(points.take(1), meters).of(points))
        assertNotNull("with nothing to hide, however short", seen(ride(0 to 0, 0 to 100), 0))
        val short = ride(0 to 0, 0 to 900)
        assertNull("all of it is near one end or the other", seen(short, 1_000))
        val points = ride(0 to 0, 0 to 9_000)
        for (left in listOf(100 to true, 200 to false)) {
            // Up to so many metres after the circle ends.
            val cut = points.indexOf(TripHiding(points.take(1), 500).of(points)!!.first)
            val seen = TripHiding(points.take(1), 500).of(points.take(cut + left.first / 15 + 1))
            assertEquals("${left.first} m", left.second, seen == null)
        }
    }

    @Test
    fun `where one trip starts is hidden in all those that are shared with it`() {
        val fromHome = ride(0 to 0, 0 to 9_000)
        val byTheHome = ride(-9_000 to 100, 9_000 to 100)
        val alone = seen(byTheHome, 500)!!
        assertEquals(1, alone.parts.size)
        val together = TripHiding(listOf(fromHome, byTheHome).flatMap { listOf(it.first(), it.last()) }, 500).of(byTheHome)!!
        assertEquals(2, together.parts.size)
        assertTrue(together.parts.flatten().all { TripGeo.meters(it, fromHome.first()) >= 500 })
    }

    @Test
    fun `what a damaged file has out of its time is not shared`() {
        val points = ride(0 to 0, 0 to 3_000)
        val damaged = points.take(100) + point(5_000, 5_000.0, 5_000.0) + points.drop(100)
        assertEquals(listOf(points), seen(damaged, 0)!!.parts)
    }

    @Test
    fun `the way is one run up to where it was not seen`() {
        val tunnel = ride(0 to 0, 0 to 600) + ride(0 to 2_000, 0 to 3_000, fromS = 200)
        val seen = seen(tunnel, 0)!!
        assertEquals(1, seen.parts.size)
        assertEquals(listOf(41, 67), seen.runs().map { it.size })
        assertEquals(tunnel, seen.runs().flatten())
        val jump = ride(0 to 0, 0 to 600) + point(41_000, 900.0, 900.0, kind = TripKind.JUMP) + ride(900 to 900, 900 to 1_500, fromS = 42)
        assertEquals(listOf(41, 42), seen(jump, 0)!!.runs().map { it.size })
        val stop = ride(0 to 0, 0 to 600) + point(41_000, 0.0, 600.0, kind = TripKind.STOP) + ride(0 to 600, 0 to 900, fromS = 500)
        assertEquals("a stop is no hole", 1, seen(stop, 0)!!.runs().size)
    }

    @Test
    fun `no text of it says where`() {
        val points = ride(0 to 0, 0 to 3_000)
        for (what in listOf(hiding(points, 500), seen(points, 500)!!)) assertTrue("$what", what.toString().matches(Regex("""com\.reau\.app\.trips\.Trip\w+@[0-9a-f]+""")))
    }
}
