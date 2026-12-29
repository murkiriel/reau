package com.reau.app.trips

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A trip seen again: where it was at each moment, what is said of a stop and of a stretch with no GPS, how fast it goes on the screen, and its speeds over the time. */
class TripReplayTest {
    @get:Rule val tmp = TemporaryFolder()
    private val degree = TripGeo.DEGREE_M

    /** A point so many metres to the [north] of a made-up place, [s] seconds after the start. */
    private fun point(s: Int, north: Int, mps: Int? = 15, kind: TripKind = TripKind.MOVE) =
        TripPoint(kind, s * 1_000, Math.round((10 + north / degree) * 1e7).toInt(), 200_000_000, mps?.let { it * 100 })

    private fun replay(vararg points: TripPoint): TripReplay = TripReplay.of(points.toList(), TripShape.of(points.toList())!!)!!

    /** Ten seconds at 15 m/s, a stop of ten minutes, which the GPS never says is quite at zero, and ten seconds more. */
    private fun withStop(): TripReplay =
        replay(*(0..9).map { point(it, it * 15) }.toTypedArray(), point(10, 150, kind = TripKind.STOP).copy(speedCms = 60), *(0..10).map { point(610 + it, 150 + it * 15) }.toTypedArray())

    /** Two seconds, a tunnel of [tunnelS] and 1.5 km, and two seconds more. */
    private fun withTunnel(tunnelS: Int = 100, mps: Int? = 15) =
        replay(point(0, 0, mps), point(1, 15, mps), point(2, 30, mps), point(2 + tunnelS, 1_530, mps), point(3 + tunnelS, 1_545, mps), point(4 + tunnelS, 1_560, mps))

    private fun assertScene(what: String, scene: TripScene, stretch: TripStretch, north: Double, speedCms: Int?, meters: Int) {
        assertEquals("$what: how", stretch, scene.stretch)
        assertEquals("$what: where", north, scene.place.north, 0.1)
        assertEquals("$what: how fast", speedCms, scene.speedCms)
        assertEquals("$what: how far", meters.toDouble(), scene.meters.toDouble(), 1.0)
    }

    @Test
    fun `while it moves the bike is between its two readings, at the speed of the one before`() {
        val replay = replay(point(0, 0, 10), point(1, 10, 20), point(2, 30, 20))
        assertEquals(0 to 2_000, replay.startMs to replay.endMs)
        assertScene("at the start", replay.at(0), TripStretch.MOVING, 0.0, 1_000, 0)
        assertScene("halfway", replay.at(500), TripStretch.MOVING, 5.0, 1_000, 5)
        assertScene("at a reading", replay.at(1_000), TripStretch.MOVING, 10.0, 2_000, 10)
        assertScene("after it", replay.at(1_750), TripStretch.MOVING, 25.0, 2_000, 25)
        assertScene("at the end", replay.at(2_000), TripStretch.MOVING, 30.0, 2_000, 30)
        assertScene("before the start", replay.at(-5), TripStretch.MOVING, 0.0, 1_000, 0)
        assertScene("after the end", replay.at(99_999), TripStretch.MOVING, 30.0, 2_000, 30)
    }

    @Test
    fun `in a stop the bike stands where it stopped, at zero, and the stop says how long it is`() {
        val replay = withStop()
        for (s in listOf(10, 11, 300, 609)) {
            val scene = replay.at(s * 1_000)
            assertScene("$s s", scene, TripStretch.STANDING, 150.0, 0, 150)
            assertEquals(600_000, scene.idleMs)
        }
        assertScene("it goes on", replay.at(611_500), TripStretch.MOVING, 172.5, 1_500, 172)
        assertEquals(0, replay.at(611_500).idleMs)
        val ended = replay(point(0, 0), point(1, 15), point(2, 30, 3, TripKind.STOP))
        assertScene("a trip that ends in a stop", ended.at(2_000), TripStretch.STANDING, 30.0, 0, 30)
    }

    @Test
    fun `where the GPS saw nothing there is no speed, no way and no distance, only where the bike was last seen`() {
        val replay = withTunnel()
        for (s in listOf(2, 3, 50, 101)) {
            val scene = replay.at(s * 1_000)
            assertScene("$s s", scene, TripStretch.LOST, 30.0, null, 30)
            assertEquals(100_000, scene.idleMs)
        }
        assertScene("out of it, with the straight line that the numbers count", replay.at(102_000), TripStretch.MOVING, 1_530.0, 1_500, 1_530)
        val long = withTunnel(tunnelS = 400)
        assertScene("a longer one counts nothing", long.at(402_000), TripStretch.MOVING, 1_530.0, 1_500, 30)
    }

    @Test
    fun `a place that changed all at once is not ridden to`() {
        val replay = replay(point(0, 0), point(1, 15), point(2, 5_000, 15, TripKind.JUMP), point(3, 5_015))
        assertScene("before", replay.at(1_900), TripStretch.LOST, 15.0, null, 15)
        assertScene("after", replay.at(2_000), TripStretch.MOVING, 5_000.0, 1_500, 15)
    }

    @Test
    fun `a stop left with nobody seeing is a stop, and with no GPS only for the way that was made`() {
        val replay = replay(point(0, 0), point(1, 15), point(2, 30, 0, TripKind.STOP), point(902, 1_530), point(903, 1_545))
        assertScene("it stands", replay.at(500_000), TripStretch.STANDING, 30.0, 0, 30)
        assertEquals("1.5 km at 5 m/s are the last five minutes", 600_000, replay.at(500_000).idleMs, 10)
        assertScene("it left", replay.at(700_000), TripStretch.LOST, 30.0, null, 30)
        assertEquals("and the rest", 300_000, replay.at(700_000).idleMs, 10)
    }

    @Test
    fun `what the phone did not say stays not said, and a speed seen once is no more than the highest of the page`() {
        assertNull(replay(point(0, 0, null), point(1, 15, null), point(2, 30, null)).at(500).speedCms)
        assertNull("one speed alone may be an error", replay(point(0, 0, null), point(1, 15, 40), point(2, 30, null)).at(1_500).speedCms)
        val wrong = replay(point(0, 0, 15), point(1, 15, 16), point(2, 30, 60), point(3, 45, 14), point(4, 60, 14))
        assertEquals("the page says 16 m/s", listOf(1_500, 1_600, 1_600, 1_400, 1_400), (0..4).map { wrong.at(it * 1_000).speedCms })
    }

    @Test
    fun `with nothing to see again there is no replay`() {
        val shape = TripShape.of(listOf(point(0, 0), point(1, 15)))!!
        for (points in listOf(emptyList(), listOf(point(0, 0)), listOf(point(5, 0), point(5, 15)), listOf(point(5, 0), point(3, 15)))) assertNull(TripReplay.of(points, shape))
        assertNotNull(TripReplay.of(listOf(point(0, 0), point(1, 15)), shape))
    }

    @Test
    fun `a file with times that go back is seen as its numbers count it`() {
        val replay = replay(point(0, 0, kind = TripKind.STOP), point(4, 0), point(5, 15), point(3, 900), point(5, 25), point(6, 40))
        assertEquals("from the first movement", 4_000 to 6_000, replay.startMs to replay.endMs)
        assertScene("the one from before is not there", replay.at(5_500), TripStretch.MOVING, 32.5, 1_500, 32)
        val twice = replay(point(0, 0), point(1, 15), point(2, 30, 0, TripKind.STOP), point(5, 30, 0, TripKind.STOP), point(8, 30), point(9, 45))
        assertEquals("a second stop is the same one", listOf(0..1_000, 1_000..2_000, 2_000..8_000, 8_000..9_000), twice.legs.map { it.time })
    }

    @Test
    fun `what a cut would leave on each side has nothing of the way between the two readings, nor of what comes right after it`() {
        val straight = replay(*(0..20).map { point(it, it * 15) }.toTypedArray())
        assertEquals("at a reading, the way to the next is in neither", 150 to 135, straight.sidesAt(10_000))
        assertEquals(150 to 135, straight.sidesAt(10_999))
        assertEquals(0 to 285, straight.sidesAt(-5))
        assertEquals(285 to 0, straight.sidesAt(20_000))
        assertEquals(285 to 0, straight.sidesAt(99_999))
        val stop = withStop()
        assertEquals("in the stop", 150 to 150, stop.sidesAt(300_000))
        assertEquals("on the way to it the stop is no part of the second", 135 to 150, stop.sidesAt(9_500))
        val tunnel = withTunnel()
        assertEquals("in the tunnel", 30 to 30, tunnel.sidesAt(50_000))
        assertEquals("right before it", 15 to 30, tunnel.sidesAt(1_500))
    }

    @Test
    fun `it goes so many times as fast as the trip did`() {
        val replay = replay(*(0..600).map { point(it, it * 15) }.toTypedArray())
        assertEquals(16, replay.after(0, shownMs = 16, times = 1))
        assertEquals(100_160, replay.after(100_000, 16, 10))
        assertEquals(100_960, replay.after(100_000, 16, 60))
        assertEquals("and stays at the end", 600_000, replay.after(599_999, 16, 60))
        assertEquals(600_000, replay.after(600_000, 16, 1))
        var at = 0
        var shown = 0
        while (at < replay.endMs) {
            at = replay.after(at, 16, 30)
            shown += 16
        }
        assertEquals("ten minutes at 30x", 20_000, shown, 16)
    }

    private fun assertEquals(what: String, expected: Int, actual: Int, off: Int) = assertTrue("$what: $actual and not $expected", actual in expected - off..expected + off)

    /** How long the screen takes from the start to the end, in frames of [frameMs]. */
    private fun shownMs(replay: TripReplay, times: Int, frameMs: Long = 16): Int {
        var at = replay.startMs
        var frames = 0
        while (at < replay.endMs) {
            val next = replay.after(at, frameMs, times)
            assertTrue("it always goes on", next > at)
            at = next
            frames++
        }
        return (frames * frameMs).toInt()
    }

    @Test
    fun `a stop and a stretch with no GPS take a second of the screen at the most, at any speed`() {
        assertEquals("20 s of ride and a second", 21_000, shownMs(withStop(), times = 1), 50)
        assertEquals("the ride is over in 2 s", 3_000, shownMs(withStop(), times = 10), 50)
        assertEquals("4 s and a second", 5_000, shownMs(withTunnel(), times = 1), 50)
        val short = replay(point(0, 0), point(1, 15, 0, TripKind.STOP), point(31, 15), point(32, 30))
        assertEquals("one that is over sooner anyway is not held", 533, shownMs(short, times = 60), 40)
        assertEquals("one frame passes a stop and what comes after it", 611_000, withStop().after(9_000, shownMs = 3_000, times = 1))
    }

    @Test
    fun `the speeds over the time have the stop at zero and a gap where there was no GPS`() {
        val stop = TripPace.of(withStop(), 62)
        assertEquals(62, stop.size)
        assertEquals(TripPace(1_500, 1_500, 1_500), stop.first())
        assertEquals(List(59) { TripPace(0, 0, 0) }, stop.subList(2, 61))
        assertEquals(TripPace(1_500, 1_500, 1_500), stop.last())
        val tunnel = TripPace.of(withTunnel(), 52)
        assertEquals("nothing from one side to the other", List(50) { null }, tunnel.subList(1, 51))
        assertEquals(listOf(1_500, 1_500), listOf(tunnel.first(), tunnel.last()).map { it!!.mean })
        assertTrue(TripPace.of(withTunnel(mps = null), 52).all { it == null })
    }

    @Test
    fun `the parts that something is known of are run together, and end at each that nothing is`() {
        val some = TripPace(1, 1, 1)
        fun runs(vararg known: Int) = TripPace.runs(known.map { some.takeIf { _ -> it == 1 } })
        assertEquals(emptyList<IntRange>(), runs())
        assertEquals(emptyList<IntRange>(), runs(0, 0))
        assertEquals(listOf(0..3), runs(1, 1, 1, 1))
        assertEquals(listOf(1..2, 4..4, 6..6), runs(0, 1, 1, 0, 1, 0, 1))
    }

    @Test
    fun `a part has its lowest, its highest and its mean by the time, and a sparse trip has no holes`() {
        val replay = replay(point(0, 0, 10), point(1, 10, 20), point(2, 30, 20), point(4, 70, 20), point(5, 90, 10, TripKind.STOP), point(8, 90, 10), point(10, 110, 10))
        assertEquals("1 s at 10 and 4 s at 20; 3 s stopped and 2 s at 10", listOf(TripPace(1_000, 1_800, 2_000), TripPace(0, 400, 1_000)), TripPace.of(replay, 2))
        val sparse = replay(point(0, 0, 10), *(0..20).map { point(1 + it * 9, 10 + it * 90, 10) }.toTypedArray())
        assertEquals("a reading each nine seconds", List(181) { TripPace(1_000, 1_000, 1_000) }, TripPace.of(sparse, 181))
    }

    @Test(timeout = 20_000)
    fun `a day's ride is ready at once, and any of its moments is found`() {
        val points = List(86_400) { point(it, it * 15, 15, if (it % 600 == 599) TripKind.JUMP else TripKind.MOVE) }
        val shape = TripShape.of(points)!!
        val replay = TripReplay.of(points, shape)!!
        repeat(200_000) { replay.at(it * 431) }
        assertEquals(400, TripPace.of(replay, 400).size)
        assertTrue(shownMs(replay, times = 60, frameMs = 100) in 1_400_000..1_440_100)
    }

    @Test
    fun `at its end the replay has the distance of the page, and never goes back`() {
        for (seed in 1L..20L) {
            val ride = MadeUpRide(seed).ride(120, 14.0).stand(40).ride(60, 12.0).ride(30, 15.0, heard = false).ride(100, 9.0).ride(4, 9.0, offM = 900.0).stand(700).ride(90, 20.0)
            for (trip in ListBook.of(ride.fixes).trips) {
                val replay = TripReplay.of(trip.points, TripShape.of(trip.points)!!)!!
                assertEquals(trip.totals.totalMs, replay.endMs - replay.startMs)
                assertEquals(trip.totals.meters, replay.at(replay.endMs).meters)
                val seen = (replay.startMs..replay.endMs step 250).map { replay.at(it) }
                assertTrue(seen.zipWithNext().all { (a, b) -> b.meters >= a.meters })
                for ((what, ms) in listOf(TripStretch.MOVING to trip.totals.movingMs, TripStretch.STANDING to trip.totals.standingMs, TripStretch.LOST to trip.totals.lostMs)) {
                    assertEquals("$what of $seed", ms, replay.legs.filter { it.stretch == what }.sumOf { it.ms })
                }
                assertTrue(seen.all { (it.speedCms ?: 0) <= trip.totals.topCms })
            }
        }
    }

    @Test
    fun `it is the trip that the file has, a cut one too`() {
        val rig = TripRig(File(tmp.root, "trips"))
        rig.turnOn(TripRig.DASH).ride(120).stand(60).ride(60, errorM = 60f).ride(60).turnOff()
        val trip = rig.trips.single()
        val file = rig.store.fileOf(trip.id)
        val whole = file.readBytes()
        for (bytes in listOf(whole.size, whole.size - 7, TripFormat.HEADER_BYTES + 50 * TripFormat.RECORD_BYTES + 3)) {
            file.writeBytes(whole.copyOf(bytes))
            val reading = rig.store.read(trip.id)!!
            val replay = TripReplay.of(reading.points, TripShape.of(reading.points)!!)!!
            assertEquals(reading.sum.totals.meters, replay.at(replay.endMs).meters)
            assertEquals(reading.sum.totals.totalMs, replay.endMs - replay.startMs)
        }
    }

    @Test
    fun `no text of it says where or when`() {
        assertEquals("TripScene STANDING", withStop().at(60_000).toString())
        assertTrue(withStop().toString().startsWith("com.reau.app.trips.TripReplay@"))
    }
}
