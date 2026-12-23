package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whether the Pod's full screen still holds the display on. Pure, no Android. */
class PodScreenHoldAwayTest {
    private val short = ScreenKeepPanel.SHORT_MS
    private val long = ScreenKeepPanel.LONG_MS
    private val away = Projection(phase = Phase.RUNNING, podMode = true, pod = PodLink.DROPPED, podWasReady = true, podRunAtMs = 1_000L, podLostAtMs = 100_000L)

    private fun holds(state: Projection, nowMs: Long, sign: Long? = null, minutes: Int = 5, openedAt: Long = 0L) = PodAway.holdsScreen(state, nowMs, openedAt, sign, minutes)

    @Test
    fun `a linked pod holds it for ever`() {
        assertTrue(holds(away.copy(pod = PodLink.READY, podLostAtMs = null), 24 * 3_600_000L))
    }

    @Test
    fun `a pod gone for the limit lets it go, and a touch or the pod coming back holds it again`() {
        assertTrue(holds(away, 100_000L + short - 1))
        assertFalse(holds(away, 100_000L + short))
        val later = 100_000L + 3 * short
        assertTrue("a touch, or a route that moves, or a call", holds(away, later, sign = later - 1))
        assertFalse(holds(away, later + short, sign = later))
        assertTrue(holds(away.copy(pod = PodLink.READY, podLostAtMs = null), later))
    }

    @Test
    fun `the limit is the one of the screen lit again, never being the long one`() {
        for ((minutes, limit) in listOf(5 to short, 10 to short, 20 to long, 0 to long)) {
            assertTrue("$minutes", holds(away, 100_000L + limit - 1, minutes = minutes))
            assertFalse("$minutes", holds(away, 100_000L + limit, minutes = minutes))
        }
    }

    @Test
    fun `the pod on its clock is away, a pod never linked counts from the run, and with no projection from the screen's opening`() {
        val onClock = away.copy(pod = PodLink.READY)
        for (minutes in listOf(5, 10, 20, 0)) {
            assertTrue(holds(onClock, 100_000L + 30 * 60_000L - 1, minutes = minutes))
            assertFalse(holds(onClock, 100_000L + 30 * 60_000L, minutes = minutes))
        }
        val never = away.copy(podLostAtMs = null, podWasReady = false, pod = PodLink.SCANNING)
        assertTrue(holds(never, 1_000L + short - 1))
        assertFalse(holds(never, 1_000L + short))
        assertTrue(holds(Projection(), 500_000L + short - 1, openedAt = 500_000L))
        assertFalse("after it turned itself off too", holds(Projection(), 500_000L + short, openedAt = 500_000L))
        assertTrue(holds(Projection(), 500_000L + 2 * short, openedAt = 500_000L, sign = 500_000L + 2 * short))
    }

    @Test
    fun `the full screen asks the rule again and again and hands it to the picture's view`() {
        val screen = java.io.File("src/main/java/com/reau/app/ui/PodAndroidAutoScreen.kt").readText()
        assertTrue("update = { it.keepScreenOn = holdsScreen }," in screen)
        assertTrue("value = PodAway.holdsScreen(projection, MonotonicClock.nowMs(), openedAt, PodRiderSigns.shared.look(context), noDashStopMinutes)" in screen)
        assertTrue("delay(HOLD_LOOK_MS)" in screen)
        assertEquals("the one flag of the screen", 2, Regex("keepScreenOn = ").findAll(screen).count())
        val main = java.io.File("src/main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue("PodAndroidAutoScreen(onBack, settings.podOrientation, settings.noDashStopMinutes)" in main)
    }
}
