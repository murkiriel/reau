package com.reau.app.ui

import java.io.File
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
                CalmLoop.run(periodMs, { ways += it }, { now = (floor(now / frame) + 1) * frame; if (now > 1_000.0 + ms) throw Enough() else now.toLong() }, { now += it })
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
        // The heart and the festive days' drawings rest by themselves.
        assertEquals(listOf("CalmLoop.kt", "DonateSheet.kt", "HeartPulse.kt", "SeasonBar.kt"), sources.filterValues { "nextFrameMs" in it }.keys.sorted())
        assertEquals(
            listOf("Basics.kt", "Bridge.kt", "CalmLoop.kt", "ServerBadge.kt", "TripParkedDial.kt"), sources.filterValues { "rememberCalmLoop(" in it }.keys.sorted(),
        )
    }

    @Test
    fun `it stands still under the lock, and the system's own setting does not stop it`() {
        val loop = File("src/main/java/com/reau/app/ui/CalmLoop.kt").readText()
        assertTrue("LaunchedEffect(periodMs, covered) {\n        if (!covered) CalmLoop.run(periodMs, { way.floatValue = it }, ::nextFrameMs, { delay(it) })" in loop)
    }
}
