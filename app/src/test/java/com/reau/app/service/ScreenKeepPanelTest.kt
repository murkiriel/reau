package com.reau.app.service

import com.reau.app.settings.REauSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The screen kept lit stops lighting when the dash is away for long: the limit, the clock of the absence and the decision. Pure, no Android. */
class ScreenKeepPanelTest {
    private val short = ScreenKeepPanel.SHORT_MS
    private val long = ScreenKeepPanel.LONG_MS

    private fun why(goneMs: Long?, limitMs: Long, since: Long? = null, paused: Boolean = false, proximity: Boolean = false, enabled: Boolean = true) =
        ScreenKeepPolicy.why(enabled, since, paused, proximity, goneMs?.let { ScreenKeepPanel.Absence(it, limitMs) })

    private fun running(dash: DashLink, goneAtMs: Long? = null, networkServer: Boolean = false, phase: Phase = Phase.RUNNING, wasReady: Boolean = false) =
        Projection(phase = phase, dash = dash, dashGoneAtMs = goneAtMs, networkServer = networkServer, dashWasReady = wasReady)

    @Test
    fun `the limit follows the stop without a dash setting, 5 minutes for 5 and 10, 10 minutes for 20 and for never`() {
        assertEquals(5 * 60_000L, short)
        assertEquals(10 * 60_000L, long)
        assertEquals(short, ScreenKeepPanel.limitMs(5))
        assertEquals(short, ScreenKeepPanel.limitMs(10))
        assertEquals(long, ScreenKeepPanel.limitMs(20))
        assertEquals("never is 0", long, ScreenKeepPanel.limitMs(0))
        assertEquals("every option the rider can pick has an answer", setOf(short, long), REauSettings.NO_DASH_STOP_MINUTES.map(ScreenKeepPanel::limitMs).toSet())
    }

    @Test
    fun `with the dash away less than 5 minutes the screen is lit, at 5 minutes and after it nothing is`() {
        assertNull("the dash is there", why(null, short))
        assertNull(why(0L, short))
        assertNull("4 minutes", why(4 * 60_000L, short))
        assertNull("one ms short", why(short - 1, short))
        assertEquals("no-panel", why(short, short))
        assertEquals("no-panel", why(6 * 60_000L, short))
        assertEquals(ScreenKeepPolicy.WHY_NO_PANEL, why(short + 1, short))
        assertEquals("nothing trigger=screenoff reason=no-panel", ScreenKeepPolicy.nothingLine(ScreenKeepPolicy.WHY_NO_PANEL))
    }

    @Test
    fun `with the limit of 10 minutes 6 minutes away still lights and 10 minutes does not`() {
        assertNull(why(6 * 60_000L, long))
        assertNull(why(long - 1, long))
        assertEquals("no-panel", why(long, long))
        assertEquals("no-panel", why(11 * 60_000L, long))
    }

    @Test
    fun `no absence given lights as before, and the switch, the pause and the proximity come before the dash`() {
        assertNull(ScreenKeepPolicy.why(true, null))
        assertEquals("off", why(short, short, enabled = false))
        assertEquals("paused", why(short, short, paused = true))
        assertEquals("proximity", why(short, short, proximity = true))
        assertEquals("the dash's absence is said before the gap", "no-panel", why(short, short, since = 1_000L))
        assertEquals("gap", why(short - 1, short, since = 1_000L))
    }

    @Test
    fun `the absence counts from the drop of a dash that had been ready`() {
        assertEquals(90_000L, ScreenKeepPanel.absentMs(running(DashLink.DROPPED, goneAtMs = 10_000L), nowMs = 100_000L, sinceStartMs = 3_600_000L))
        assertEquals("still looked for after the drop", 90_000L, ScreenKeepPanel.absentMs(running(DashLink.CONNECTING, goneAtMs = 10_000L), 100_000L, 3_600_000L))
        assertEquals("a clock that went back is zero", 0L, ScreenKeepPanel.absentMs(running(DashLink.DROPPED, goneAtMs = 200_000L), 100_000L, 0L))
    }

    @Test
    fun `a dash that was never ready in this projection counts from the beginning of the light, the bike never switched on`() {
        assertEquals(7 * 60_000L, ScreenKeepPanel.absentMs(running(DashLink.OFF), nowMs = 1_000_000L, sinceStartMs = 7 * 60_000L))
        assertEquals(0L, ScreenKeepPanel.absentMs(running(DashLink.CONNECTING), 1_000_000L, 0L))
        assertEquals(short, ScreenKeepPanel.absentMs(running(DashLink.NAME_NEEDED), 1_000_000L, short))
        assertEquals("no-panel", why(ScreenKeepPanel.absentMs(running(DashLink.OFF), 1L, 6 * 60_000L), short))
        assertNull(why(ScreenKeepPanel.absentMs(running(DashLink.OFF), 1L, 4 * 60_000L), short))
    }

    @Test
    fun `a dash that was ready and is tried again with no drop instant has no absence, however long the light has been on`() {
        // A two-hour ride, the dash blinks: the bike's network comes back, the machine clears the instant and the dash is CONNECTING.
        val twoHours = 2 * 60 * 60_000L
        assertNull(ScreenKeepPanel.absentMs(running(DashLink.CONNECTING, wasReady = true), 1_000_000L, twoHours))
        assertNull(ScreenKeepPanel.absentMs(running(DashLink.DROPPED, wasReady = true), 1_000_000L, twoHours))
        assertNull("so the screen is lit", why(ScreenKeepPanel.absentMs(running(DashLink.CONNECTING, wasReady = true), 1_000_000L, twoHours), short))
        assertEquals("with the instant set again by a failed try the count is the drop's", 90_000L, ScreenKeepPanel.absentMs(running(DashLink.DROPPED, goneAtMs = 10_000L, wasReady = true), 100_000L, twoHours))
        assertEquals("a dash that never was ready still counts from the light's start", twoHours, ScreenKeepPanel.absentMs(running(DashLink.CONNECTING), 1_000_000L, twoHours))
    }

    @Test
    fun `the dash back, or none expected, is no absence, and the screen is lit again`() {
        assertNull("ready", ScreenKeepPanel.absentMs(running(DashLink.READY), 100_000L, 3_600_000L))
        assertNull("ready, with the old drop still on the record", ScreenKeepPanel.absentMs(running(DashLink.READY, goneAtMs = 10_000L), 100_000L, 3_600_000L))
        assertNull("the network server looks for no dash", ScreenKeepPanel.absentMs(running(DashLink.OFF, networkServer = true), 100_000L, 3_600_000L))
        assertNull("not running", ScreenKeepPanel.absentMs(running(DashLink.DROPPED, goneAtMs = 1L, phase = Phase.PREPARING), 100_000L, 3_600_000L))
        assertEquals("no-panel", why(ScreenKeepPanel.absentMs(running(DashLink.DROPPED, goneAtMs = 1L), 2 * short, 0L), short))
        assertNull(why(ScreenKeepPanel.absentMs(running(DashLink.READY), 2 * short, 0L), short))
    }

    @Test
    fun `the lines of the dash's absence and return`() {
        assertEquals("panel absent 312s", ScreenKeepPanel.absentLine(312))
        assertEquals("wake reason=panel after=95s", ScreenKeepPolicy.wakeLine(95, ScreenKeepPolicy.REASON_PANEL))
    }

    // ── what the keeper remembers of the absence, with a clock that is given ──

    private var clock = 5_000_000L
    private var toldSince = mutableListOf<Long>()
    private fun hold(answer: (Long) -> Long? = { it }) = ScreenKeepPanel.Hold({ clock }, { since -> toldSince += since; answer(since) })

    @Test
    fun `the hold counts the absence from when the light began, on the keeper's own clock`() {
        val h = hold()
        h.begin()
        clock += 7 * 60_000L
        val absence = h.absence(short)!!
        assertEquals("7 minutes on, not the clock's own value", 7 * 60_000L, absence.goneMs)
        assertEquals(listOf(7 * 60_000L), toldSince)
        assertEquals(short, absence.limitMs)
        assertTrue(absence.over)
        assertNull("the dash is there", hold { null }.absence(short))
    }

    @Test
    fun `the line of the absence is said once for an episode, and again for the next one`() {
        val h = hold()
        h.begin()
        val absence = ScreenKeepPanel.Absence(312_999L, short)
        assertNull("lit: no line", h.decided(null, null))
        assertEquals("panel absent 312s", h.decided(ScreenKeepPolicy.WHY_NO_PANEL, absence))
        assertTrue(h.suspended)
        assertNull("the same episode says nothing more", h.decided(ScreenKeepPolicy.WHY_NO_PANEL, absence))
        assertNull("another reason is no episode", h.decided(ScreenKeepPolicy.WHY_GAP, null))
        assertEquals("not held back now", false, h.suspended)
        assertEquals("the next episode says it again", "panel absent 312s", h.decided(ScreenKeepPolicy.WHY_NO_PANEL, absence))
    }

    @Test
    fun `a screen that is on, a light let go and a light that begins hold nothing back`() {
        val h = hold()
        h.begin()
        h.decided(ScreenKeepPolicy.WHY_NO_PANEL, ScreenKeepPanel.Absence(400_000L, short))
        assertTrue(h.suspended)
        h.forget()
        assertEquals(false, h.suspended)
        assertEquals("the episode after a screen on says its line again", "panel absent 400s", h.decided(ScreenKeepPolicy.WHY_NO_PANEL, ScreenKeepPanel.Absence(400_000L, short)))
        h.begin()
        assertEquals("a new light begins with nothing held back", false, h.suspended)
    }

    @Test
    fun `a screen held back for the absence is released when the absence is no longer over, and not before`() {
        val limit = short
        var gone: Long? = null
        val h = ScreenKeepPanel.Hold({ clock }, { gone })
        h.begin()
        assertEquals("nothing held back: nothing to release", false, h.released(limit))
        gone = limit + 1_000L
        h.decided(ScreenKeepPolicy.WHY_NO_PANEL, h.absence(limit))
        assertTrue(h.suspended)
        assertEquals("still over: held", false, h.released(limit))
        gone = limit - 1L
        assertTrue("under the limit: the rule is back to normal", h.released(limit))
        gone = null
        assertTrue("no absence at all (the dash is tried again): released", h.released(limit))
        h.decided(null, null)
        assertEquals("lit: the hold is gone, nothing more to release", false, h.released(limit))
    }

    @Test
    fun `a dash that never was ready whose try fails starts its count at the failure, and the held screen is released, then held again if it stays away`() {
        // Never ready, 7 minutes on with no dash: held back. The first try fails and the machine stamps the drop at 7 min; the count starts there.
        val start = 1_000_000L
        val h = ScreenKeepPanel.Hold({ clock }, { since -> ScreenKeepPanel.absentMs(state, start + since, since) })
        state = running(DashLink.CONNECTING)
        clock = 5_000_000L
        h.begin()
        clock += 7 * 60_000L
        h.decided(ScreenKeepPolicy.WHY_NO_PANEL, h.absence(short))
        assertTrue("held: the bike was never switched on", h.suspended)
        assertEquals(false, h.released(short))
        // The failed try.
        state = running(DashLink.DROPPED, goneAtMs = start + 7 * 60_000L)
        assertTrue("released at the failure", h.released(short))
        h.decided(null, null)
        // A new try after the failure, the dash still away: the count goes on from the failure and holds again after the limit.
        state = running(DashLink.CONNECTING, goneAtMs = start + 7 * 60_000L)
        clock += short - 1_000L
        assertEquals("not over yet", null, ScreenKeepPolicy.why(true, null, panel = h.absence(short)))
        clock += 2_000L
        assertEquals("over again", ScreenKeepPolicy.WHY_NO_PANEL, ScreenKeepPolicy.why(true, null, panel = h.absence(short)))
    }

    @Test
    fun `ready then dropped holds after the limit, never ready then ready lights, the paths of the dash around the hold`() {
        val twoHours = 2 * 60 * 60_000L
        // Ready then dropped: counts from the drop.
        assertEquals(short, ScreenKeepPanel.absentMs(running(DashLink.DROPPED, goneAtMs = 1_000L, wasReady = true), 1_000L + short, twoHours))
        // Never ready, then ready: no absence, the screen is lit (the hold is released too).
        assertNull(ScreenKeepPanel.absentMs(running(DashLink.READY, wasReady = true), 1_000L, twoHours))
        var absence: Long? = twoHours
        val h = ScreenKeepPanel.Hold({ clock }, { absence })
        h.begin()
        h.decided(ScreenKeepPolicy.WHY_NO_PANEL, h.absence(short))
        absence = null
        assertTrue(h.released(short))
    }

    private var state = running(DashLink.CONNECTING)

    @Test
    fun `the absence of the projection is read on the clock that stamps the dash's drop`() {
        // The machine stamps dashGoneAtMs with MonotonicClock; the wall clock or the phone's uptime would give an absence of other size altogether.
        val droppedAt = com.reau.app.util.MonotonicClock.nowMs()
        Thread.sleep(120)
        val ms = ScreenKeepPanel.absentNowMs(running(DashLink.DROPPED, goneAtMs = droppedAt, wasReady = true), sinceStartMs = 3_600_000L)!!
        assertTrue("about 120 ms, not $ms", ms in 120L..5_000L)
    }
}
