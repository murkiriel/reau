package com.reau.app.dash

import com.reau.app.dash.NavEntryPace.Pace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The plan B of the quick entry (18/12/2026), the decision alone, with a clock the test moves: a quick entry's session that falls in its first [NavEntryPace.TRIAL_MS] makes the next entry the old pace,
 * once; no other session changes anything.
 */
class NavEntryPaceTest {
    private var now = 1_000L
    private val pace = NavEntryPace { now }

    /** When the stream of the session begins, 0.7 s after its entry (the time of the connections measured); the tests that fall in STREAMING say it. */
    private var streamed = 0L

    private fun quickSession(): Pace {
        pace.sessionStarts()
        streamed = now + 700
        return pace.entryStarts()
    }

    /** The stream begins at [streamed], and the clock stays there. */
    private fun stream() {
        now = streamed
        pace.streamStarts()
    }

    @Test
    fun `the pauses of the quick pace are 4 times 100 ms and the old pace 100, 500, 500 and 500 ms, in this order`() {
        assertEquals(listOf(100L, 100L, 100L, 100L), NavEntryPace.pausesMs(Pace.QUICK))
        assertEquals(listOf(100L, 500L, 500L, 500L), NavEntryPace.pausesMs(Pace.OLD))
        assertEquals(listOf(100L, 100L, 100L, 100L), DashSession.navEntryPausesMs())
    }

    @Test
    fun `sessions that do not fall go on entering at the quick pace, whatever their number`() {
        repeat(6) { assertEquals(Pace.QUICK, quickSession()) }
        assertFalse(pace.oldIsNext)
    }

    @Test
    fun `a session that falls after the trial changes nothing, the ordinary end of a ride`() {
        quickSession()
        stream()
        now = streamed + NavEntryPace.TRIAL_MS + 1
        assertNull(pace.fell("Dash stopped responding — connection lost"))
        assertEquals(Pace.QUICK, quickSession())
    }

    @Test
    fun `a quick entry's session that falls before STREAMING makes the next entry the old pace, and the line says why`() {
        quickSession()
        now += 3_200
        val line = pace.fell("Lost connection to dash — socket error")
        assertEquals(
            "nav entry: the quick entry's session fell 3.2 s after it, before STREAMING (Lost connection to dash — socket error); the next connection enters at the old pace (100/500/500/500 ms)",
            line,
        )
        assertTrue(pace.oldIsNext)
        assertEquals(Pace.OLD, quickSession())
    }

    @Test
    fun `a fall in the first seconds of STREAMING counts, and the line says it was in STREAMING`() {
        quickSession()
        stream()
        now = streamed + 15_200 // the first-ack watch's own end, 15 s after STREAMING and a tick
        val line = pace.fell("Dash never showed the video — check the WiFi link")
        assertNotNull(line)
        assertTrue(line, "15.9 s after it, in STREAMING" in line!!)
        assertEquals(Pace.OLD, quickSession())
    }

    @Test
    fun `the edge of the trial is 20 s, counted from the start of the entry before STREAMING and from the start of the stream after it`() {
        quickSession()
        now += NavEntryPace.TRIAL_MS
        assertNotNull(pace.fell("x"))
        pace.entryStarts() // takes the old pace away
        quickSession()
        now += NavEntryPace.TRIAL_MS + 1
        assertNull(pace.fell("x"))
        quickSession()
        stream()
        now = streamed + NavEntryPace.TRIAL_MS
        assertNotNull(pace.fell("x"))
        pace.entryStarts()
        quickSession()
        stream()
        now = streamed + NavEntryPace.TRIAL_MS + 1
        assertNull(pace.fell("x"))
        assertEquals(20_000L, NavEntryPace.TRIAL_MS)
    }

    @Test
    fun `a stream that begins late is still held to its first 20 s, so the first-ack watch's 15 s are always inside the trial`() {
        quickSession()
        streamed = now + 6_000 // 6 s from the entry to STREAMING: ten times what was measured
        stream()
        now = streamed + 15_200
        assertNotNull(pace.fell("Dash never showed the video — check the WiFi link"))
    }

    @Test
    fun `the old pace is for one connection only, the one after it is quick again`() {
        quickSession()
        now += 1_000
        pace.fell("x")
        assertEquals(Pace.OLD, quickSession())
        assertEquals(Pace.QUICK, quickSession())
        assertEquals(Pace.QUICK, quickSession())
    }

    @Test
    fun `a session that fell at the old pace asks for nothing, so the two paces never take turns`() {
        quickSession()
        pace.fell("x")
        assertEquals(Pace.OLD, quickSession())
        now += 2_000
        assertNull(pace.fell("x"))
        assertEquals(Pace.QUICK, quickSession())
    }

    @Test
    fun `a second fall of the same session says nothing more`() {
        quickSession()
        now += 1_000
        assertNotNull(pace.fell("x"))
        assertNull(pace.fell("y"))
    }

    @Test
    fun `a session that fell before its entry (no quick entry on trial) changes nothing, and the old pace waits for the entry that comes`() {
        quickSession()
        now += 1_000
        pace.fell("x")
        pace.sessionStarts()
        assertNull(pace.fell("The link never opened")) // no entry of this session
        assertTrue(pace.oldIsNext)
        assertEquals(Pace.OLD, pace.entryStarts())
    }

    @Test
    fun `what an earlier session left on trial is not the next one's`() {
        quickSession()
        pace.sessionStarts() // the earlier one ended with no failure (the rider's switch-off)
        now += 1_000
        assertNull(pace.fell("x"))
        assertFalse(pace.oldIsNext)
    }

    @Test
    fun `the stream of an earlier session is not the next one - a new session that falls before its stream says so`() {
        quickSession()
        stream()
        pace.sessionStarts()
        pace.entryStarts()
        now += 2_000
        val line = pace.fell("x")
        assertNotNull(line)
        assertTrue(line, "before STREAMING" in line!!)
    }
}
