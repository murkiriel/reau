package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When a screen that went off is lit ([ScreenKeepWait]): at once, as always, or after 60 s when REau is known not to be in front. Pure, on a virtual clock: the clock is a number the
 * tests move, nothing waits. The wiring in [ScreenKeeper] is held by [ScreenKeepIsWiredTest].
 */
class ScreenKeepWaitTest {
    private var clock = 0L
    private fun wait() = ScreenKeepWait.Wait { clock }

    private val reasons = listOf(
        ScreenKeepPolicy.REASON_SCREENOFF, ScreenKeepPolicy.REASON_START, ScreenKeepPolicy.REASON_DARK, ScreenKeepPolicy.REASON_PANEL,
    )
    private val offFor = listOf(-5L, 0L, 1L, 10_000L, 59_999L, 60_000L, 60_001L, 600_000L)

    @Test
    fun `only the screen going off waits, and only with REau known not to be in front, and the wait ends when the screen has been off 60 s`() {
        for (reason in reasons) for (confirmed in listOf(true, false)) for (off in offFor) {
            val left = ScreenKeepWait.remainingMs(reason, confirmed, off)
            val waits = reason == ScreenKeepPolicy.REASON_SCREENOFF && confirmed
            val expected = if (waits) (60_000L - off.coerceAtLeast(0L)).coerceAtLeast(0L) else 0L
            assertEquals("$reason confirmed=$confirmed off=$off", expected, left)
        }
        assertEquals(60_000L, ScreenKeepWait.NOT_FRONT_RELIGHT_AFTER_MS)
        assertEquals("a screen off for exactly 60 s is lit", 0L, ScreenKeepWait.remainingMs(ScreenKeepPolicy.REASON_SCREENOFF, true, 60_000L))
        assertEquals(1L, ScreenKeepWait.remainingMs(ScreenKeepPolicy.REASON_SCREENOFF, true, 59_999L))
        assertEquals("the dark retry and the others never wait, so the safety tick cannot be what puts a light off", 0L, ScreenKeepWait.remainingMs(ScreenKeepPolicy.REASON_DARK, true, 0L))
    }

    @Test
    fun `the first light of a projection, and any light with no look at the front that said not in front, is at once as before`() {
        val w = wait()
        assertFalse("nothing known yet", w.confirmedNotFront(activityResumed = false, resumeCount = 0))
        w.frontSeen(resumed = true, resumeCount = 1)
        assertFalse("the last look found REau in front", w.confirmedNotFront(activityResumed = false, resumeCount = 1))
        w.frontSeen(resumed = false, resumeCount = 1)
        assertTrue("the last look found it not in front", w.confirmedNotFront(activityResumed = false, resumeCount = 1))
        assertFalse("resumed right now", w.confirmedNotFront(activityResumed = true, resumeCount = 1))
        assertFalse("resumed since the look: the rider came back to REau", w.confirmedNotFront(activityResumed = false, resumeCount = 2))
        w.reset()
        assertFalse("a new projection begins with nothing known", w.confirmedNotFront(activityResumed = false, resumeCount = 1))
    }

    @Test
    fun `the clock begins again when the screen is lit for another reason, and the time it was off is counted`() {
        val w = wait()
        w.off()
        clock += 20_000
        assertEquals(20_000L, w.offForMs())
        assertEquals(40_000L, ScreenKeepWait.remainingMs(ScreenKeepPolicy.REASON_SCREENOFF, true, w.offForMs()))
        assertEquals(ScreenKeepWait.WAIT_LINE, w.waitedNow())
        // The rider lit it (the button, the proximity letting go): the wait is over.
        clock += 10_000
        w.on()
        assertFalse(w.waiting)
        assertEquals("not off any more", 0L, w.offForMs())
        clock += 5_000
        w.off()
        assertEquals("the new off counts from zero", 0L, w.offForMs())
        assertEquals(60_000L, ScreenKeepWait.remainingMs(ScreenKeepPolicy.REASON_SCREENOFF, true, w.offForMs()))
        assertEquals("and says the wait again", ScreenKeepWait.WAIT_LINE, w.waitedNow())
    }

    @Test
    fun `the wait is said once for each time the screen goes off, and the summary counts lights at once, lights after a wait and the longest time off`() {
        val w = wait()
        assertNull("nothing happened, no summary", w.summaryLine())
        w.off()
        w.lit()
        clock += 200
        w.on()
        w.off()
        assertEquals(ScreenKeepWait.WAIT_LINE, w.waitedNow())
        assertNull("not said again in the same off", w.waitedNow())
        clock += 60_000
        w.lit()
        w.on()
        w.off()
        assertEquals("said again in the next off", ScreenKeepWait.WAIT_LINE, w.waitedNow())
        clock += 100
        w.on()
        w.off()
        clock += 50
        w.on()
        assertEquals("light summary now=1 waited=1 late=0 longest=60s", w.summaryLine())
        w.reset()
        assertNull(w.summaryLine())
    }

    @Test
    fun `a wait ends when the policy held the light back, and the next light is counted as at once`() {
        val w = wait()
        w.off()
        w.waitedNow()
        assertTrue(w.waiting)
        w.settled()
        assertFalse(w.waiting)
        w.lit()
        assertEquals("light summary now=1 waited=0 late=0 longest=0s", w.summaryLine())
    }

    @Test
    fun `a look at the front with the display not on says nothing, so the next light is at once and not after 60 s`() {
        val w = wait()
        w.frontSeen(resumed = false, resumeCount = 1)
        assertTrue(w.confirmedNotFront(activityResumed = false, resumeCount = 1))
        // REau was in front, the screen lit, the rider pressed the button a second later: the activity is paused because the screen is off, not because of another app.
        w.frontSeen(resumed = false, resumeCount = 1, displayOn = false)
        assertFalse("not known: the next light is at once", w.confirmedNotFront(activityResumed = false, resumeCount = 1))
        w.frontSeen(resumed = false, resumeCount = 1, displayOn = true)
        assertTrue("a look with the display on is as before", w.confirmedNotFront(activityResumed = false, resumeCount = 1))
        w.frontSeen(resumed = true, resumeCount = 1, displayOn = false)
        assertFalse(w.confirmedNotFront(activityResumed = false, resumeCount = 1))
    }

    @Test
    fun `a light after a wait that comes with the screen off for more than 66 s is said and counted, and one in time or at once is not`() {
        val w = wait()
        w.off()
        w.waitedNow()
        clock += ScreenKeepWait.MAX_DARK_MS
        assertNull("exactly the limit is in time", w.lit())
        w.on()
        w.off()
        w.waitedNow()
        clock += ScreenKeepWait.MAX_DARK_MS + 1_500
        assertEquals("light late after=67s", w.lit())
        w.on()
        w.off()
        clock += 200_000
        assertNull("a light at once is never late (the policy held it back on purpose)", w.lit())
        assertEquals("light summary now=1 waited=2 late=1 longest=200s", w.summaryLine())
        w.reset()
        assertNull(w.summaryLine())
    }

    @Test
    fun `a screen still off when the function ends counts its time in the summary`() {
        val w = wait()
        w.off()
        clock += 75_000
        assertEquals("light summary now=0 waited=0 late=0 longest=75s", w.summaryLine())
    }

    @Test
    fun `the policy that decides whether to light is the one of before, so the proximity lock, the pause and the dash away hold the light back as they did`() {
        fun before(enabled: Boolean, since: Long?, paused: Boolean, proximity: Boolean, over: Boolean): String? = when {
            !enabled -> "off"
            paused -> "paused"
            proximity -> "proximity"
            over -> "no-panel"
            since != null && since in 0L until 3_000L -> "gap"
            else -> null
        }
        val sinces = listOf(null, -5L, 0L, 1_000L, 2_999L, 3_000L, 10_000L, 600_000L)
        for (enabled in listOf(true, false)) for (since in sinces) for (paused in listOf(true, false)) for (proximity in listOf(true, false)) for (over in listOf(true, false)) {
            val absence = if (over) ScreenKeepPanel.Absence(goneMs = 999_999L, limitMs = 1L) else null
            assertEquals("$enabled $since $paused $proximity $over", before(enabled, since, paused, proximity, over), ScreenKeepPolicy.why(enabled, since, paused, proximity, absence))
        }
        assertEquals("the proximity lock covering the display is still not lit", ScreenKeepPolicy.WHY_PROXIMITY, ScreenKeepPolicy.why(true, null, false, true, null))
    }

    /**
     * A MODEL of the keeper's loop, not the real ScreenKeeper (which needs Android): the same rules written out again on the virtual clock, so it proves the rules (ScreenKeepWait and the
     * policy) leave no way of more than [ScreenKeepWait.MAX_DARK_MS], not that the keeper calls them as it should. That the real keeper does (the policy first, the wait in `wake`, the timer, the
     * tick's branch, the clock on and off, the look at the front) is held by the tests that read the source in [ScreenKeepIsWiredTest]. The loop as it is wired, on the virtual clock, for one screen that goes off at [offAt] (confirmed not in front or not): the display event asks at once; the policy's gap
     * holds a try back and the tick asks again; a light put off has its own timer (which may be [timerLate] milliseconds late, or [timerLost]) and the safety tick asks again every
     * [ScreenKeepPolicy.TICK_MS] (the tick may come [tickLate] late). Returns when the screen was lit.
     */
    private fun lightedAt(offAt: Long, confirmed: Boolean, lastWake: Long?, timerLate: Long, timerLost: Boolean, tickPhase: Long, tickLate: Long): Long {
        var retry = false
        var waiting = false
        var timerAt: Long? = null
        fun ask(at: Long): Boolean {
            val why = ScreenKeepPolicy.why(true, lastWake?.let { at - it }, false, false, null)
            retry = why == ScreenKeepPolicy.WHY_GAP
            if (why != null) {
                waiting = false
                return false
            }
            val left = ScreenKeepWait.remainingMs(ScreenKeepPolicy.REASON_SCREENOFF, confirmed, at - offAt)
            if (left > 0L) {
                waiting = true
                timerAt = if (timerLost) null else at + left + timerLate
                return false
            }
            return true
        }
        if (ask(offAt)) return offAt
        var tick = offAt + tickPhase
        var at = offAt
        while (at < offAt + 10 * ScreenKeepWait.MAX_DARK_MS) {
            val nextTimer = timerAt
            at = if (nextTimer != null && nextTimer < tick) nextTimer else tick
            if (at == nextTimer) timerAt = null else tick += ScreenKeepPolicy.TICK_MS + tickLate
            if (at == nextTimer) {
                if (ask(at)) return at
            } else if ((retry || waiting) && ask(at)) {
                return at
            }
        }
        error("the screen was never lit")
    }

    @Test
    fun `with the function on no way leaves the screen off for more than 60 s and the tolerance, the timer lost, late or on time`() {
        var worst = 0L
        for (confirmed in listOf(true, false)) for (lastWake in listOf(null, -500L, -2_900L, -3_000L, -20_000L)) {
            for (lost in listOf(true, false)) for (timerLate in listOf(0L, 1_000L, 4_000L)) for (phase in listOf(1L, 1_700L, 4_999L)) for (tickLate in listOf(0L, 1_000L)) {
                val offAt = 1_000_000L
                val lit = lightedAt(offAt, confirmed, lastWake?.let { offAt + it }, timerLate, lost, phase, tickLate)
                val dark = lit - offAt
                worst = maxOf(worst, dark)
                val what = "confirmed=$confirmed lastWake=$lastWake lost=$lost late=$timerLate phase=$phase tickLate=$tickLate dark=$dark"
                assertTrue(what, dark <= ScreenKeepWait.MAX_DARK_MS)
                if (confirmed) assertTrue("never before the 60 s: $what", dark >= ScreenKeepWait.NOT_FRONT_RELIGHT_AFTER_MS)
                // Not confirmed: as before, at once, or after the policy's gap by the tick, as it was.
                if (!confirmed) assertTrue("as before: $what", dark <= ScreenKeepPolicy.MIN_GAP_MS + ScreenKeepPolicy.TICK_MS + 1_000L)
            }
        }
        assertTrue("the worst case really goes past 60 s when everything comes late", worst > ScreenKeepWait.NOT_FRONT_RELIGHT_AFTER_MS)
    }

    @Test
    fun `the tolerance is the tick and a second, so the whole limit is 66 s`() {
        assertEquals(6_000L, ScreenKeepWait.LATE_TOLERANCE_MS)
        assertEquals(66_000L, ScreenKeepWait.MAX_DARK_MS)
    }
}
