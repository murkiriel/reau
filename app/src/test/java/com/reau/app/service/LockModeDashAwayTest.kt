package com.reau.app.service

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * REau's lock mode lets the screen go once the dash is away past the limit of the screen kept lit: the decision with a given clock, the notice of the phone's lock that must not
 * follow from it, and (of the text of the source: they need an Activity and a window) where the mode, the keeper and the service carry it.
 */
class LockModeDashAwayTest {
    @After
    fun tearDown() {
        ScreenKeepFront.panel(false)
        ScreenKeepFront.letGo = false
    }

    private var nowMs = 0L
    private var state = Projection(phase = Phase.RUNNING, dash = DashLink.READY, dashWasReady = true)
    private val hold = ScreenKeepPanel.Hold({ nowMs }) { since -> ScreenKeepPanel.absentMs(state, nowMs, since) }

    @Test
    fun `the dash there, or away for less than the limit, keeps the screen, and past it lets it go until the dash is back`() {
        hold.begin()
        val limit = ScreenKeepPanel.limitMs(20)
        assertEquals(10 * 60_000L, limit)
        assertFalse(hold.gone(limit))
        nowMs = 1_000_000L
        state = state.copy(dash = DashLink.DROPPED, dashGoneAtMs = nowMs)
        nowMs += limit - 1
        assertFalse(hold.gone(limit))
        nowMs += 1
        assertTrue(hold.gone(limit))
        assertTrue("5 or 10 min to turn off by itself: 5 min", hold.gone(ScreenKeepPanel.limitMs(5)))
        state = state.copy(dash = DashLink.READY, dashGoneAtMs = null)
        assertFalse(hold.gone(limit))
    }

    @Test
    fun `a dash never seen counts from the light going on`() {
        state = Projection(phase = Phase.RUNNING, dash = DashLink.CONNECTING)
        nowMs = 3_000_000L
        hold.begin()
        assertFalse(hold.gone(ScreenKeepPanel.SHORT_MS))
        nowMs += ScreenKeepPanel.SHORT_MS
        assertTrue(hold.gone(ScreenKeepPanel.SHORT_MS))
    }

    @Test
    fun `the Pod's absence is the one the rule already counts, with the longer limit of a Pod on its clock`() {
        state = Projection(phase = Phase.RUNNING, podMode = true, pod = PodLink.SCANNING, podLostAtMs = 0L)
        nowMs = ScreenKeepPanel.LONG_MS
        assertTrue(hold.gone(PodAway.screenLimitMs(false, 20)))
        assertFalse(hold.gone(PodAway.screenLimitMs(true, 20)))
    }

    @Test
    fun `a phone lock that came because REau let the screen go is not told to the dash`() {
        val ready = Projection(phase = Phase.RUNNING, dash = DashLink.READY)
        val rule = { letGo: Boolean, locked: Boolean -> LockPillRule.ineligible(ready, { true }, { locked }, reauLockOn = false, letGo = { letGo }) }
        assertNull(rule(false, true))
        assertEquals(LockPillRule.LET_GO, rule(true, true))
        assertEquals(LockPillRule.UNLOCKED, rule(true, false))
    }

    @Test
    fun `the keeper tells it from the same absence and limit, at each tick and when the dash changes, and lets it go with itself`() {
        val keeper = source("service/ScreenKeeper.kt")
        assertTrue("private fun tellPanel() = ScreenKeepFront.panel(panel.gone(panelLimitMs()))" in keeper)
        assertTrue("            tellPanel()\n            seen(displayOff(), ScreenKeepPolicy.Via.TICK)" in keeper)
        assertTrue("tellPanel()" in keeper.substringAfter("fun panelBack()").substringBefore("fun panelChanged()"))
        assertTrue("tellPanel()" in keeper.substringAfter("fun panelChanged()").substringBefore("private fun tellPanel"))
        val off = keeper.substringAfter("private fun turnOff()").substringBefore("private fun screenOff(")
        assertTrue("ScreenKeepFront.panel(false)" in off && "ScreenKeepFront.letGo = false" in off)
    }

    @Test
    fun `the lock mode lets its own hold go, takes it again, and does not take the timeout that follows for the power button`() {
        val mode = source("ui/ScreenLockMode.kt")
        assertTrue("ScreenKeepFront.panelGone.collect(::holdTheScreen)" in mode)
        assertTrue("if (dashGone) keep.release(SOURCE) else keep.want(SOURCE)" in mode)
        assertTrue("if (!ScreenKeepFront.panelGone.value) keep.want(SOURCE)" in mode)
        assertTrue("if (ScreenKeepFront.panelGone.value) ScreenKeepFront.letGo = true else log(pocket.powerButton(SystemClock.elapsedRealtime()).line)" in mode)
    }

    @Test
    fun `the service gives the rule the let-go and forgets it once the phone is seen unlocked`() {
        val service = source("service/ProjectionService.kt")
        assertTrue("letGo = { ScreenKeepFront.letGo }," in service)
        assertTrue(".also { if (it == false) ScreenKeepFront.letGo = false }" in service)
    }

    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()
}
