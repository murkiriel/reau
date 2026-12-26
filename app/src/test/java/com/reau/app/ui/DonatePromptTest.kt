package com.reau.app.ui

import com.reau.app.ui.DonatePrompt.AWAY_MS
import com.reau.app.ui.DonatePrompt.GAP_MS
import com.reau.app.ui.DonatePrompt.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the donation sheet opens by itself (the owner's decision of 26/12/2026): 30 openings and 15 days, and what an opening and a main screen at rest are. */
class DonatePromptTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L

    /** [count] openings at [at], from [start]. */
    private fun opened(count: Int, at: Long = now, start: State = State()): State = (1..count).fold(start) { s, _ -> DonatePrompt.opened(s, at) }

    @Test
    fun `the numbers are the owner's`() {
        assertEquals(30, DonatePrompt.OPENINGS)
        assertEquals(15 * day, GAP_MS)
        assertEquals(30L * 60 * 1000, AWAY_MS)
    }

    @Test
    fun `the first time is the 30th opening, not the 29th, with no days to wait`() {
        assertFalse(DonatePrompt.due(opened(29), now))
        assertTrue(DonatePrompt.due(opened(30), now))
    }

    @Test
    fun `after a showing the count begins again, and both 30 openings and 15 days are needed`() {
        val shown = DonatePrompt.shown(now)
        assertEquals(State(0, now), shown)
        assertFalse("29 openings, long after", DonatePrompt.due(opened(29, now + 100 * day, shown), now + 100 * day))
        assertTrue(DonatePrompt.due(opened(30, now + 15 * day, shown), now + 15 * day))
        assertFalse("one millisecond short of the days", DonatePrompt.due(opened(30, now + 15 * day - 1, shown), now + 15 * day - 1))
    }

    @Test
    fun `30 openings before the 15 days leave it owed until the first opening after them`() {
        val early = opened(80, now + day, DonatePrompt.shown(now))
        assertFalse(DonatePrompt.due(early, now + day))
        val after = DonatePrompt.opened(early, now + 15 * day)
        assertTrue(DonatePrompt.due(after, now + 15 * day))
        assertEquals("the count does not grow past what is needed", 30, after.openings)
    }

    @Test
    fun `a clock that went back neither locks the sheet nor opens it at every turn`() {
        val owed = opened(30, now, DonatePrompt.shown(now + 400 * day))
        assertEquals("the time ahead is taken as now", now, owed.shownAtMs)
        assertFalse("not at once", DonatePrompt.due(owed, now))
        assertTrue("and after the 15 days, not after the 400", DonatePrompt.due(DonatePrompt.opened(owed, now + 15 * day), now + 15 * day))
    }

    @Test
    fun `an opening is the app that was closed, or 30 minutes or more away from it`() {
        assertTrue("closed before", DonatePrompt.isOpening(true, now - 1000, now))
        assertTrue(DonatePrompt.isOpening(true, 0, now))
        assertFalse("back before 30 minutes", DonatePrompt.isOpening(false, now - AWAY_MS + 1, now))
        assertTrue(DonatePrompt.isOpening(false, now - AWAY_MS, now))
        assertFalse("no leaving kept", DonatePrompt.isOpening(false, 0, now))
        assertFalse("the clock went back while away", DonatePrompt.isOpening(false, now + day, now))
    }

    @Test
    fun `the main screen is free only when all is at rest`() {
        fun free(
            resumed: Boolean = true, mainScreen: Boolean = true, panelAsking: Boolean = false, lockNotice: Boolean = false, overlayOpen: Boolean = false,
            projectionStopped: Boolean = true, starting: Boolean = false, locked: Boolean = false,
        ) = DonatePrompt.free(DonatePrompt.Screen(resumed, mainScreen, panelAsking, lockNotice, overlayOpen, projectionStopped, starting, locked))
        assertTrue(free())
        assertFalse("a permission's window or another app over it", free(resumed = false))
        assertFalse("another screen, or the terms", free(mainScreen = false))
        assertFalse(free(panelAsking = true))
        assertFalse(free(lockNotice = true))
        assertFalse(free(overlayOpen = true))
        assertFalse("the projection is on", free(projectionStopped = false))
        assertFalse("a Ligar is on its way", free(starting = true))
        assertFalse(free(locked = true))
    }
}
