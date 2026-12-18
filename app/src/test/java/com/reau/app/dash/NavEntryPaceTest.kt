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

    private fun quickSession(): Pace {
        pace.sessionStarts()
        return pace.entryStarts()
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
        now += NavEntryPace.TRIAL_MS + 1
        assertNull(pace.fell("Dash stopped responding — connection lost", streaming = true))
        assertEquals(Pace.QUICK, quickSession())
    }

    @Test
    fun `a quick entry's session that falls before STREAMING makes the next entry the old pace, and the line says why`() {
        quickSession()
        now += 3_200
        val line = pace.fell("Lost connection to dash — socket error", streaming = false)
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
        now += 15_900 // the first-ack watch's own end
        val line = pace.fell("Dash never showed the video — check the WiFi link", streaming = true)
        assertNotNull(line)
        assertTrue(line, "15.9 s after it, in STREAMING" in line!!)
        assertEquals(Pace.OLD, quickSession())
    }

    @Test
    fun `the edge of the trial is 20 s, counted from the start of the entry`() {
        quickSession()
        now += NavEntryPace.TRIAL_MS
        assertNotNull(pace.fell("x", streaming = true))
        pace.entryStarts() // takes the old pace away
        now += 10
        quickSession()
        now += NavEntryPace.TRIAL_MS + 1
        assertNull(pace.fell("x", streaming = true))
        assertEquals(20_000L, NavEntryPace.TRIAL_MS)
    }

    @Test
    fun `the old pace is for one connection only, the one after it is quick again`() {
        quickSession()
        now += 1_000
        pace.fell("x", streaming = false)
        assertEquals(Pace.OLD, quickSession())
        assertEquals(Pace.QUICK, quickSession())
        assertEquals(Pace.QUICK, quickSession())
    }

    @Test
    fun `a session that fell at the old pace asks for nothing, so the two paces never take turns`() {
        quickSession()
        pace.fell("x", streaming = false)
        assertEquals(Pace.OLD, quickSession())
        now += 2_000
        assertNull(pace.fell("x", streaming = true))
        assertEquals(Pace.QUICK, quickSession())
    }

    @Test
    fun `a second fall of the same session says nothing more`() {
        quickSession()
        now += 1_000
        assertNotNull(pace.fell("x", streaming = false))
        assertNull(pace.fell("y", streaming = false))
    }

    @Test
    fun `a session that fell before its entry (no quick entry on trial) changes nothing, and the old pace waits for the entry that comes`() {
        quickSession()
        now += 1_000
        pace.fell("x", streaming = false)
        pace.sessionStarts()
        assertNull(pace.fell("The link never opened", streaming = false)) // no entry of this session
        assertTrue(pace.oldIsNext)
        assertEquals(Pace.OLD, pace.entryStarts())
    }

    @Test
    fun `what an earlier session left on trial is not the next one's`() {
        quickSession()
        pace.sessionStarts() // the earlier one ended with no failure (the rider's switch-off)
        now += 1_000
        assertNull(pace.fell("x", streaming = false))
        assertFalse(pace.oldIsNext)
    }
}
