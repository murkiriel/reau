package com.reau.app.trips

import java.io.ByteArrayInputStream
import java.time.Instant
import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The speeds that a GPX file says: one that the way around it has no room for is left out, and none that a bike did is. */
class TripSaidSpeedTest {
    /** One point of a file: when, how far along the way, and the speed it says. */
    private class Said(val ms: Long, val metres: Double, val mps: Double?)

    private fun read(points: List<Said>, segmentAt: Int = -1): List<TripPoint> {
        val text = points.withIndex().joinToString("") { (i, point) ->
            val speed = point.mps?.let { "<speed>$it</speed>" }.orEmpty()
            val cut = if (i == segmentAt) "</trkseg><trkseg>" else ""
            """$cut<trkpt lat="${10 + point.metres / TripGeo.DEGREE_M}" lon="20"><time>${Instant.ofEpochMilli(START + point.ms)}</time>$speed</trkpt>"""
        }
        val tracks = ArrayList<TripGpxTrack>()
        TripGpxReader({ 0 }, takeUntimed = true) { tracks += it }.read(ByteArrayInputStream("<gpx><trk><trkseg>$text</trkseg></trk></gpx>".toByteArray()))
        val records = tracks.single().records
        return (0 until records.size / TripFormat.RECORD_BYTES).mapNotNull { TripFormat.record(records, it * TripFormat.RECORD_BYTES) as? TripPoint }
    }

    /** At 15 m/s with a point every [stepS] seconds for [seconds], all saying so but the one at [peak], which says 70. */
    private fun steady(stepS: Int, seconds: Int, peak: Int, others: Double? = 15.0) =
        (0..seconds / stepS).map { Said(it * stepS * 1_000L, it * stepS * 15.0, if (it == peak) 70.0 else others) }

    private fun replay(points: List<TripPoint>) = TripReplay.of(points, TripShape.of(points)!!, guess = TripGuess.of(points))!!

    @Test
    fun `a peak in one point alone is left out, wherever it is, and the others stay`() {
        for (step in listOf(1, 3, 5, 10, 15)) for (peak in listOf(0, 1, 30, 3_600 / step)) {
            val points = steady(step, 3_600, peak)
            val what = "$step s apart, at $peak"
            val said = read(points).associateBy { it.tMs.toLong() }
            assertNull(what, said.getValue(points[peak].ms).speedCms)
            assertEquals(what, points.size - 1, points.count { said.getValue(it.ms).speedCms == 1_500 })
            assertTrue(what, replay(read(points)).legs.all { (it.speedCms ?: 0) in 1_480..1_520 })
        }
    }

    @Test
    fun `nor is it taken where the other points say nothing, in a stop, after a new segment or beside a jump`() {
        val random = Random(7)
        val shaken = (0..3_000).map { Said(it * 100L, it * 1.5 + random.nextDouble() * 3 - 1.5, if (it == 1_500) 40.0 else 15.0) }
        assertEquals("the error of two places so close is no room for it", listOf(150_000), read(shaken).filter { it.speedCms == null }.map { it.tMs })
        for (peak in listOf(0, 30)) assertTrue("$peak", read(steady(5, 600, peak, others = null)).all { it.speedCms == null })
        val stop = (0..200).map { Said(it * 1_000L, if (it < 100) it * 15.0 else 1_500.0, if (it == 150) 40.0 else if (it < 100) 15.0 else 0.0) }
        assertNull(read(stop)[150].speedCms)
        assertNull(read(steady(1, 600, 300), segmentAt = 300)[300].speedCms)
        val jump = steady(1, 600, 300).mapIndexed { i, point -> if (i == 302) Said(point.ms, point.metres + 9_000, point.mps) else point }
        assertNull("a jump of the GPS is no room for it", read(jump)[300].speedCms)
    }

    /** What a fast motorcycle does: hard gains and harder brakings, short peaks, and stops; how far and how fast at each tenth of a second. */
    private fun hard(seconds: Int): List<Pair<Double, Double>> {
        val random = Random(11)
        var speed = 0.0
        var metres = 0.0
        var wanted = 30.0
        return (0..seconds * 10).map {
            val now = metres to speed
            speed = if (speed < wanted) min(wanted, speed + (if (speed < 30) 0.6 else 0.35)) else max(wanted, speed - 0.9)
            metres += speed / 10
            if (abs(speed - wanted) < 0.01 && random.nextInt(25) == 0) wanted = if (random.nextBoolean()) 20 + random.nextDouble() * 38 else random.nextDouble() * 12
            now
        }
    }

    private fun lost(points: List<Said>): List<String> {
        val read = read(points).filter { it.speedCms == null }.map { it.tMs.toLong() }.toSet()
        return points.filter { it.ms in read }.map { "${it.ms / 1_000} s: ${it.mps}" }
    }

    @Test
    fun `no speed that a bike did is lost, with the gains and brakings of a fast one, whatever the time between points`() {
        val ride = hard(3_600)
        val random = Random(5)
        for (step in listOf(1, 2, 3, 5, 7, 10, 15, 30)) for (late in listOf(0, 1, 2)) {
            // The place is late, and off by the error of the GPS.
            val points = (0..3_600 step step).map { s -> Said(s * 1_000L, ride[max(0, s - late) * 10].first + random.nextDouble() * 3 - 1.5, ride[s * 10].second) }
            assertEquals("$step s apart, $late s late", emptyList<String>(), lost(points))
        }
    }

    @Test
    fun `nor with each place said three times, two points in each second, or ten`() {
        val ride = hard(1_200)
        assertEquals(emptyList<String>(), lost((0..1_200).map { s -> Said(s * 1_000L, ride[s / 3 * 30].first, ride[s * 10].second) }))
        assertEquals(emptyList<String>(), lost((0..2_399).map { half -> Said(half / 2 * 1_000L, ride[half * 5].first, ride[half * 5].second) }))
        assertEquals(emptyList<String>(), lost((0..12_000).map { Said(it * 100L, ride[it].first, ride[it].second) }))
    }

    @Test
    fun `between two far points with their speeds, those made get what is between them`() {
        val far = (0..20).map { Said(it * 40_000L, it * 600.0, if (it % 2 == 0) 12.0 else 18.0) }
        val read = read(far)
        assertEquals(20 * 4 + 1, read.size)
        assertEquals(listOf(1_200, 1_350, 1_500, 1_650, 1_800, 1_650), read.take(6).map { it.speedCms })
        assertFalse("all of it read", replay(read).guessed)
        // With one end that says nothing, nothing is made up of the other.
        val some = read(far.mapIndexed { i, point -> if (i == 1) Said(point.ms, point.metres, null) else point })
        assertEquals(listOf(1_200) + List(7) { null } + 1_200, some.take(9).map { it.speedCms })
    }

    private companion object {
        const val START = 1_798_000_000_000L
    }
}
