package com.reau.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The nudge for Android Auto's frozen map ([AaNudge]), a debug build's tool: it nudges when the map is stuck, the bike moves and the maneuvers advance, not otherwise; at
 * most once a minute and three times a trip, and then only records; it measures whether a new picture came within 5 s; and a release has none of it. The clock and the
 * readings are the test's.
 */
class AaNudgeTest {
    private val lines = mutableListOf<String>()
    private var nudged = 0
    private val tool = AaNudge({ nudged++ }, { lines += it }, debugBuild = true)

    private val riding = 60.0

    private fun stuck(atMs: Long, pictures: Long = 100, stale: Boolean = true, kmh: Double? = riding, advancing: Boolean = true) =
        tool.tick(atMs, stale, kmh, advancing, pictures)

    @Test
    fun `the map stuck, the bike moving and the maneuvers advancing nudge once, and it says so`() {
        stuck(15_000)
        assertEquals(1, nudged)
        assertEquals(1, lines.size)
        assertTrue(lines.single(), lines.single().startsWith("Android Auto nudge 1 of 3: its picture is stuck with the bike moving and the maneuvers advancing"))
        stuck(16_000)
        assertEquals("the second look of the same freeze does not nudge again (the minute)", 1, nudged)
    }

    @Test
    fun `the map alive does not nudge`() {
        stuck(15_000, stale = false)
        assertEquals(0, nudged)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun `the bike stopped does not nudge, at 14 km per hour, stopped or with no speed`() {
        for (kmh in listOf(0.0, 14.9, null)) stuck(15_000, kmh = kmh)
        assertEquals(0, nudged)
        stuck(16_000, kmh = 15.0)
        assertEquals("15 km/h is moving", 1, nudged)
    }

    @Test
    fun `the maneuvers standing still do not nudge`() {
        stuck(15_000, advancing = false)
        assertEquals(0, nudged)
        stuck(16_000)
        assertEquals(1, nudged)
    }

    @Test
    fun `one nudge a minute at most, counted from the last one`() {
        stuck(15_000)
        stuck(74_999)
        assertEquals("59.999 s after", 1, nudged)
        stuck(75_000)
        assertEquals("60 s after", 2, nudged)
        stuck(134_999)
        assertEquals(2, nudged)
        stuck(135_000)
        assertEquals(3, nudged)
    }

    @Test
    fun `three a trip at most, and then it only records, once for each freeze`() {
        for (i in 0..2) stuck(15_000L + i * 60_000L)
        assertEquals(3, nudged)
        lines.clear()
        stuck(200_000)
        stuck(260_000)
        stuck(320_000)
        assertEquals("no fourth nudge, however long it is stuck", 3, nudged)
        val limit = lines.filter { it.startsWith("Android Auto nudge held back") }
        assertEquals("one line for the limit", 1, limit.size)
        assertTrue(limit.single(), limit.single().startsWith("Android Auto nudge held back: 3 of 3 nudges of this trip made, only recording"))
        // The picture is alive for a moment and sticks again: the limit is said again, still no nudge.
        stuck(330_000, stale = false)
        stuck(400_000)
        assertEquals(3, nudged)
        assertEquals("the limit said again for the new freeze", 2, lines.count { it.startsWith("Android Auto nudge held back") })
        assertEquals(3, tool.nudges)
    }

    @Test
    fun `a new picture within 5 s of the nudge is the picture back, with the time it took`() {
        stuck(15_000, pictures = 100)
        lines.clear()
        stuck(17_000, pictures = 100, stale = true)
        assertTrue(lines.isEmpty())
        stuck(18_300, pictures = 101, stale = false)
        assertEquals(listOf("Android Auto nudge 1: the picture came back, a new one 3300 ms after it"), lines)
        stuck(19_000, pictures = 150, stale = false)
        assertEquals("said once", 1, lines.size)
    }

    @Test
    fun `a picture at exactly 5 s still counts, none by then is not back`() {
        stuck(15_000, pictures = 100); lines.clear()
        stuck(20_000, pictures = 101, stale = false)
        assertEquals("a new one 5000 ms after it", true, lines.single().contains("came back, a new one 5000 ms after it"))

        val other = mutableListOf<String>()
        val t2 = AaNudge({}, { other += it }, debugBuild = true)
        t2.tick(15_000, true, riding, true, 100); other.clear()
        t2.tick(19_999, true, riding, true, 100)
        assertTrue(other.isEmpty())
        t2.tick(20_000, true, riding, true, 100)
        assertEquals(listOf("Android Auto nudge 1: the picture did not come back, no new one in 5000 ms"), other)
        t2.tick(21_000, true, riding, true, 200)
        assertEquals("a late picture is not a return", 1, other.size)

        // The first look after the 5 s already finds a new picture: it came too late, so it did not come back.
        val third = mutableListOf<String>()
        val t3 = AaNudge({}, { third += it }, debugBuild = true)
        t3.tick(15_000, true, riding, true, 100); third.clear()
        t3.tick(20_001, true, riding, true, 101)
        assertEquals(listOf("Android Auto nudge 1: the picture did not come back, no new one in 5000 ms"), third)
    }

    @Test
    fun `the number of the nudge is in the line that says whether it came back`() {
        stuck(15_000, pictures = 10); stuck(18_000, pictures = 11, stale = false)
        lines.clear()
        stuck(75_000, pictures = 11); stuck(77_000, pictures = 11); stuck(80_000, pictures = 11)
        assertTrue(lines.toString(), lines.any { it.startsWith("Android Auto nudge 2 of 3") })
        assertTrue(lines.toString(), lines.any { it == "Android Auto nudge 2: the picture did not come back, no new one in 5000 ms" })
    }

    @Test
    fun `a release does nothing, whatever it is told`() {
        val rel = AaNudge({ nudged++ }, { lines += it }, debugBuild = false)
        for (i in 0..5) rel.tick(15_000L + i * 60_000L, true, riding, true, 100)
        assertEquals(0, nudged)
        assertTrue(lines.isEmpty())
        assertEquals(0, rel.nudges)
        assertNull("no tool is built for a release", AaNudge.forBuild({ nudged++ }, debugBuild = false))
        assertFalse(AaNudge.forBuild({ }, debugBuild = true) == null)
    }

    @Test
    fun `the limits are the owner's, 60 s, 3 a trip and 5 s`() {
        assertEquals(60_000L, AaNudge.MIN_GAP_MS)
        assertEquals(3, AaNudge.MAX_PER_TRIP)
        assertEquals(5_000L, AaNudge.BACK_WITHIN_MS)
    }

    @Test
    fun `the main source reaches the nudge through the build's own factory, once, and the nudge is the focus cycle`() {
        val main = File("src/main/java/com/reau/app")
        val sides = File(main, "service/LiveSides.kt").readText()
        assertTrue(sides.contains("AaNudge.forBuild("))
        assertFalse("never built by hand in the sides", sides.contains("AaNudge("))
        assertTrue(sides.contains("aaNudge?.tick("))
        assertTrue("the nudge is the focus cycle of the transport, through its gate", File(main, "aa/AaReceiver.kt").readText().substringAfter("fun nudgeVideoFocus()").take(160).contains("triggerFocusCycleRecovery()"))
    }
}
