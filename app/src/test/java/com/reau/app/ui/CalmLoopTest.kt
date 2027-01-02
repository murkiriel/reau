package com.reau.app.ui

import java.io.File
import java.util.TreeSet
import kotlin.math.floor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small drawings that go round for ever, and how little they ask of an old phone. */
class CalmLoopTest {
    private class Enough : RuntimeException()

    /** What a loop did in [ms] on a screen of [hz] frames a second. */
    private fun loop(periodMs: Int, ms: Long, hz: Int = 60): List<Float> {
        var now = 1_000.0
        val frame = 1_000.0 / hz
        val ways = ArrayList<Float>()
        runCatching {
            runBlocking {
                CalmLoop.run(periodMs, { ways += it }, { now = (floor(now / frame + 0.001) + 1) * frame; if (now > 1_000.0 + ms) throw Enough() else now.toLong() }, { now += it })
            }
        }
        return ways
    }

    @Test
    fun `it is drawn 30 times a second, on a quick screen too`() {
        for (hz in listOf(60, 90, 120)) {
            val frames = loop(2_800, 10_000L, hz).size
            assertTrue("$hz Hz: $frames", frames in 290..305)
        }
    }

    @Test
    fun `two drawings that began apart, and the heart with them, are drawn in the same frames`() {
        for (hz in listOf(60, 90, 120)) {
            val frame = 1_000.0 / hz
            fun drawnAt(from: Double, draw: suspend (() -> Unit, suspend () -> Long, suspend (Long) -> Unit) -> Unit): Set<Long> {
                var now = from
                val at = TreeSet<Long>()
                runCatching {
                    runBlocking { draw({ at += now.toLong() }, { now = (floor(now / frame + 0.001) + 1) * frame; if (now > 11_000.0) throw Enough() else now.toLong() }, { now += it }) }
                }
                return at.filter { it >= 2_000L }.toSet()
            }
            val one = drawnAt(1_000.0) { drawn, frames, pause -> CalmLoop.run(2_800, { drawn() }, frames, pause) }
            val other = drawnAt(1_017.0) { drawn, frames, pause -> CalmLoop.run(900, { drawn() }, frames, pause) }
            // The last of each beat puts the heart back at rest in the frame that ends it.
            var last = 0f
            val heart = drawnAt(1_009.0) { drawn, frames, pause -> HeartPulse.run({ if (it != last) drawn(); last = it }, frames, pause) }
            assertEquals("$hz Hz", one, other)
            assertTrue("$hz Hz: ${heart.size}", heart.size in 40..80)
            val apart = (heart - one).size
            assertTrue("$hz Hz, the heart's own frames: $apart of ${heart.size}", apart <= 4)
        }
    }

    @Test
    fun `after a rest it is drawn in the first frame of a turn, with the festive days' calm pace too`() {
        var now = 1_000L
        val pauses = ArrayList<Long>()
        fun after(ms: Long, least: Long) = runBlocking { CalmLoop.next(ms, least, { now += 8; now }, { pauses += it; now += it }) }
        assertEquals("33 ms, and 8 to the frame", 1_035L, after(1_000L, 0L))
        now = 1_000L
        assertEquals("the first turn after 120 ms", 1_135L, after(1_000L, 120L))
        assertEquals(listOf(27L, 127L), pauses)
        now = 1_031L
        assertEquals("close to the turn it does not rest", 1_039L, after(1_031L, 0L))
        assertEquals(0L, pauses.last())
    }

    @Test
    fun `where it is comes from the clock, so that the rest makes it no slower`() {
        val ways = loop(1_000, 10_000L)
        // The last frame may fall on the very end of the tenth way, which is the beginning of the next.
        assertTrue("ten ways in ten seconds", ways.zipWithNext().count { (a, b) -> b < a } in 9..10)
        assertTrue(ways.all { it in 0f..<1f })
        assertEquals(0.25f, CalmLoop.wayAt(1_250L, 1_000), 0.001f)
        assertEquals(0f, CalmLoop.wayAt(2_000L, 1_000), 0f)
    }

    @Test
    fun `there and back is full in the middle and begins where it ends`() {
        assertEquals(0f, CalmLoop.thereAndBack(0f), 0f)
        assertEquals(0.5f, CalmLoop.thereAndBack(0.25f), 0.001f)
        assertEquals(1f, CalmLoop.thereAndBack(0.5f), 0.001f)
        assertEquals(0.5f, CalmLoop.thereAndBack(0.75f), 0.001f)
        assertEquals(0f, CalmLoop.thereAndBack(1f), 0.001f)
    }

    @Test
    fun `nothing in the app repeats for ever at every frame of the screen`() {
        val main = File("src/main/java")
        val sources = main.walk().filter { it.extension == "kt" }.associate { it.name to it.readText() }
        assertEquals(emptyList<String>(), sources.filterValues { "InfiniteTransition(" in it || "infiniteRepeatable" in it }.keys.toList())
        // The heart and the festive days' drawings keep the same turns by themselves.
        assertEquals(listOf("CalmLoop.kt", "DonateSheet.kt", "HeartPulse.kt", "SeasonBar.kt"), sources.filterValues { "nextFrameMs" in it }.keys.sorted())
        assertEquals(
            listOf("Basics.kt", "Bridge.kt", "CalmBar.kt", "CalmLoop.kt", "ServerBadge.kt", "TripParkedDial.kt"), sources.filterValues { "rememberCalmLoop(" in it }.keys.sorted(),
        )
    }

    @Test
    fun `it stands still under the lock, and the system's own setting does not stop it`() {
        val loop = File("src/main/java/com/reau/app/ui/CalmLoop.kt").readText()
        assertTrue("LaunchedEffect(periodMs, covered) {\n        if (!covered) CalmLoop.run(periodMs, { way.floatValue = it }, ::nextFrameMs, { delay(it) })" in loop)
    }
}
