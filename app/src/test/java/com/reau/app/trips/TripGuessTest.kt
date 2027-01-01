package com.reau.app.trips

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** About how fast a trip of a GPX file with no speeds went: near what it was, and never a number for what nobody saw. */
class TripGuessTest {
    /** At [ms], so many metres [north] and [east] of the start. */
    private fun at(ms: Int, north: Double, east: Double = 0.0, kind: TripKind = TripKind.MOVE) = TripPoint(
        kind, ms, Math.round((10 + north / TripGeo.DEGREE_M) * 1e7).toInt(),
        Math.round((20 + east / (TripGeo.DEGREE_M * cos(Math.toRadians(10.0)))) * 1e7).toInt(),
    )

    /** To each second of [seconds] at the speed that [mps] has for it. */
    private fun ride(seconds: Int, mps: (Int) -> Double): List<TripPoint> {
        var north = 0.0
        return (0..seconds).map { s -> at(s * 1_000, if (s == 0) 0.0 else mps(s).let { north += it; north }) }
    }

    private fun guess(points: List<TripPoint>) = TripGuess.of(points)!!

    private fun all(points: List<TripPoint>): List<Int?> = guess(points).let { of -> points.indices.map(of::to) }

    private fun near(what: String, expected: Int, actual: Int?, by: Int) = assertTrue("$what: $actual, not $expected", actual != null && abs(actual - expected) <= by)

    @Test
    fun `at a steady pace it is that pace, from the first second to the last`() {
        val all = all(ride(60) { 15.0 })
        assertNull("nothing leads to the first point", all.first())
        for (cms in all.drop(1)) near("steady", 1_500, cms, 3)
    }

    @Test
    fun `the distance goes by the way ridden and not by the straight line, as in a hairpin`() {
        // Around a half circle of 12 m at 6 m/s.
        val radius = 12.0
        val turn = (0..40).map { s ->
            val along = s * 6.0 - 100
            val angle = (along / radius).coerceIn(0.0, PI)
            val straight = if (along < 0) along else if (along > PI * radius) PI * radius - along else 0.0
            at(s * 1_000, straight + radius * sin(angle), radius * (1 - cos(angle)))
        }
        for (cms in all(turn).drop(1)) near("in the turn", 600, cms, 30)
    }

    @Test
    fun `it speeds up and brakes as the bike did, a little smoothed`() {
        // 0 to 20 m/s in 10 s, 10 s there, and a hard braking to nothing in 4 s.
        val all = all(ride(40) { s -> if (s <= 10) s * 2.0 else if (s <= 20) 20.0 else maxOf(0.0, 20.0 - (s - 20) * 5) })
        near("halfway up", 1_000, all[5], 100)
        near("at the top", 2_000, all[15], 5)
        near("halfway down", 1_000, all[22], 350)
        assertEquals("and it stands", 0, all[35])
        assertTrue(all.filterNotNull().max() <= 2_001)
    }

    @Test
    fun `a jump of the GPS and back makes no peak, riding or standing`() {
        for (pace in listOf(15.0, 0.0)) for (off in listOf(40.0, 300.0, 5_000.0)) for (long in if (off > 100) listOf(1, 4, 8) else listOf(1, 4)) {
            val whole = ride(60) { pace }
            val jumped = whole.mapIndexed { i, point -> if (i in 30 until 30 + long) at(point.tMs, i * pace, off) else point }
            val all = all(jumped).drop(1)
            for (cms in all) if (cms != null) near("$pace m/s, off by $off m for $long s", (pace * 100).toInt(), cms, 200)
            assertTrue("$pace $off $long: ${all.count { it == null }}", all.count { it == null } <= long + 4)
        }
    }

    @Test
    fun `a jump that stays makes no peak either`() {
        val all = all(ride(60) { if (it == 30) 200.0 else 12.0 }).drop(1)
        for (cms in all) near("a place put right", 1_200, cms, 5)
    }

    @Test
    fun `jumps of a file with a point every ten seconds are left with no speed`() {
        val sparse = ride(300) { 10.0 }.filterIndexed { i, _ -> i % 10 == 0 }
        for (cms in all(sparse).drop(1)) near("ten seconds apart", 1_000, cms, 5)
        val all = all(sparse.mapIndexed { i, point -> if (i == 15) at(point.tMs, 1_500.0, 600.0) else point })
        assertEquals(listOf(15, 16), all.indices.drop(1).filter { all[it] == null })
        for (i in listOf(14, 17)) near("beside it", 1_000, all[i], 5)
    }

    @Test
    fun `with most of the time around it in a jump there is none`() {
        val sparse = ride(200) { 10.0 }.filterIndexed { i, _ -> i % 4 == 0 }
        val all = all(sparse.mapIndexed { i, point -> if (i == 25) at(point.tMs, 1_000.0, 900.0) else point })
        assertEquals(listOf(25, 26), all.indices.drop(1).filter { all[it] == null })
    }

    @Test
    fun `faster than any bike, as in a plane, says nothing`() {
        assertTrue(all(ride(60) { 90.0 }).all { it == null })
        near("as fast as one may go", 6_500, all(ride(60) { 65.0 })[30], 5)
    }

    @Test
    fun `the same place said again, and points of the same moment, are no stop and no peak`() {
        val late = ride(90) { 15.0 }.let { whole -> whole.mapIndexed { i, point -> whole[i / 3 * 3].copy(tMs = point.tMs) } }
        for (cms in all(late).drop(1)) near("each place three times", 1_500, cms, 60)
        val slow = ride(90) { 3.0 }.let { whole -> whole.mapIndexed { i, point -> whole[i / 3 * 3].copy(tMs = point.tMs) } }
        for (cms in all(slow).drop(1)) near("the same in a queue", 300, cms, 30)
        for (pace in listOf(15.0, 3.0)) {
            val later = ride(96) { pace }.let { whole -> whole.mapIndexed { i, point -> whole[i / 8 * 8].copy(tMs = point.tMs) } }
            for (cms in all(later).drop(1)) near("each place eight times", (pace * 100).toInt(), cms, 60)
        }
        val twice = ride(60) { 15.0 }.flatMap { listOf(it, it) }
        val all = all(twice)
        for (i in 1 until twice.size) if (i % 2 == 0) near("twice", 1_500, all[i], 3) else assertNull("no time went by", all[i])
        val moved = ride(60) { 15.0 }.flatMapIndexed { i, point -> listOf(point, at(point.tMs, i * 15.0 + 9)) }
        for (cms in all(moved).filterNotNull()) near("two places in one moment", 1_500, cms, 5)
        assertTrue(all(List(20) { at(0, it * 10.0) }).all { it == null })
    }

    @Test
    fun `many points a second are not added up in zigzag`() {
        val random = Random(7)
        val fast = (0..600).map { at(it * 100, it * 1.0 + random.nextGaussian() * 0.5, random.nextGaussian() * 0.5) }
        for (cms in all(fast).drop(1)) near("ten a second", 1_000, cms, 130)
    }

    @Test
    fun `a stop is zero, however the GPS wavers, and the time it took is not ridden`() {
        val random = Random(3)
        fun waver() = random.nextDouble() * 2 - 1
        val stop = (0..30).map { at(it * 1_000, it * 10.0) } + (31..90).map { at(it * 1_000, 300 + waver(), waver()) } + (91..120).map { at(it * 1_000, 300 + (it - 90) * 10.0) }
        val all = all(stop)
        for (i in 38..83) assertEquals("at $i s", 0, all[i])
        near("before", 1_000, all[20], 5)
        near("after", 1_000, all[110], 5)
        // The same with the place said again and again, until it leaves.
        val still = all(stop.mapIndexed { i, point -> if (i in 31..90) at(point.tMs, 300.0) else point })
        for (i in 36..85) assertEquals("still at $i s", 0, still[i])
        near("it left", 1_000, still[100], 5)
        val left = all((0..30).map { at(it * 1_000, if (it < 28) 0.0 else (it - 27) * 9.0) })
        for (i in 1..22) assertEquals("gone at the end, $i s", 0, left[i])
    }

    @Test
    fun `a slow pace with a point every eight seconds is no stop`() {
        val slow = ride(160) { 1.2 }.filterIndexed { i, _ -> i % 8 == 0 }
        for (cms in all(slow).drop(1)) near("a queue", 120, cms, 2)
    }

    @Test
    fun `where the GPS saw nothing there is none, and what is beside it knows nothing of it`() {
        val whole = ride(200) { 15.0 }
        val tunnel = whole.filterIndexed { i, _ -> i <= 60 || i >= 120 }
        val all = all(tunnel)
        assertEquals(listOf(0, 61), all.indices.filter { all[it] == null })
        for (i in all.indices - setOf(0, 61)) near("$i", 1_500, all[i], 3)
        val segments = whole.mapIndexed { i, point -> if (i >= 100) at(point.tMs, 90_000 + i * 15.0, kind = if (i == 100) TripKind.JUMP else TripKind.MOVE) else point }
        assertEquals(listOf(0, 100), all(segments).let { of -> of.indices.filter { of[it] == null } })
    }

    @Test
    fun `too short a piece says nothing`() {
        val whole = ride(100) { 15.0 }
        val crumbs = all(whole.filterIndexed { i, _ -> i <= 40 || i in 55..57 || i >= 75 })
        assertEquals(listOf(0, 41, 42, 43, 44), crumbs.indices.filter { crumbs[it] == null })
        assertTrue(all(emptyList<TripPoint>() + whole.take(1)).all { it == null })
        assertNull(TripGuess.of(emptyList()))
    }

    @Test
    fun `times that go back, as of a damaged file, break nothing`() {
        val whole = ride(60) { 15.0 }
        val all = all(whole.take(31) + whole.drop(20))
        assertNull(all[31])
        near("before", 1_500, all[30], 3)
        near("from there on", 1_500, all[33], 3)
        near("after", 1_500, all[40], 3)
    }

    @Test
    fun `of a ride that REau recorded nothing is worked out, and all of one point's errors say it was`() {
        val whole = ride(60) { 15.0 }
        assertNotNull(TripGuess.of(whole))
        assertNull(TripGuess.of(whole.map { it.copy(errorM = 4) }))
        assertNull(TripGuess.of(whole.dropLast(1) + whole.last().copy(errorM = 4)))
        assertNull(TripGuess.of(whole.dropLast(1) + whole.last().copy(altitudeErrorM = 3)))
        assertEquals("TripGuess", guess(whole).toString())
    }

    @Test
    fun `days of a point a second are done in one pass`() {
        val long = ride(60 * 3_600) { 15.0 + sin(it / 40.0) * 8 }
        guess(long.take(20_000))
        val began = System.nanoTime()
        assertNotNull(guess(long).to(long.lastIndex))
        val ms = (System.nanoTime() - began) / 1_000_000
        assertTrue("$ms ms", ms < 3_000)
    }

    private fun replay(points: List<TripPoint>, guess: TripGuess? = TripGuess.of(points)) = TripReplay.of(points, TripShape.of(points)!!, guess = guess)!!

    @Test
    fun `the replay has it where the file said nothing, and says that it does`() {
        val silent = ride(60) { 15.0 }
        val replay = replay(silent)
        assertTrue(replay.guessed)
        near("on the way", 1_500, replay.at(30_500).speedCms, 3)
        near("at the end", 1_500, replay.at(60_000).speedCms, 3)
        val without = replay(silent, null)
        assertFalse(without.guessed)
        assertNull(without.at(30_500).speedCms)
    }

    @Test
    fun `a speed that the file said is the one shown, and only the others are worked out`() {
        val some = ride(60) { 15.0 }.mapIndexed { i, point -> if (i < 30) point.copy(speedCms = 1_700) else point }
        val replay = replay(some)
        assertTrue(replay.guessed)
        assertEquals(1_700, replay.at(10_500).speedCms)
        near("the rest", 1_500, replay.at(40_500).speedCms, 3)
        val each = replay(some.map { it.copy(speedCms = 1_700) })
        assertFalse("nothing was worked out", each.guessed)
        // Ten seconds apart no two are in a row: they are shown as they are.
        val sparse = replay(ride(300) { 15.0 }.filterIndexed { i, _ -> i % 10 == 0 }.map { it.copy(speedCms = 1_700) })
        assertEquals(1_700 to false, sparse.at(155_000).speedCms to sparse.guessed)
    }

    @Test
    fun `a stretch with no GPS and a stop are as they were`() {
        val points = ride(400) { 15.0 }.filterIndexed { i, _ -> i <= 60 || i >= 120 }
        val replay = replay(points)
        assertEquals(TripStretch.LOST to null, replay.at(90_000).let { it.stretch to it.speedCms })
        val recorded = points.map { it.copy(errorM = 5, speedCms = 1_500) } + points.last().copy(kind = TripKind.STOP, tMs = 401_000, errorM = 5, speedCms = 0)
        assertEquals("of a recorded one", (0..401).map { replay(recorded, null).at(it * 1_000).speedCms }, (0..401).map { replay(recorded).at(it * 1_000).speedCms })
        assertFalse(replay(recorded).guessed)
    }

    @Test
    fun `what leaves REau has none of it`() {
        val sent = sentOf(ride(60) { 15.0 })!!
        val reel = TripReel.of(sent.seen, TripShape.ofParts(sent.seen.parts)!!)!!
        for (frame in 0 until TripReel.FRAMES step 30) assertNull(reel.at(frame).speedCms)
        assertEquals(0, sent.seen.totals.topCms)
        val guess = Regex("""TripGuess\b|guess = """)
        val who = java.io.File("src/main/java/com/reau/app").walk().filter { it.extension == "kt" && guess.containsMatchIn(it.readText()) }.map { it.name }.toSet()
        assertEquals(setOf("TripGuess.kt", "TripReplay.kt", "TripRide.kt", "TripScreen.kt"), who)
    }
}
