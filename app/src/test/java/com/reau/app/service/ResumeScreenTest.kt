package com.reau.app.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What comes back of REau's lock mode after a resume (28/11/2026), and what does not. The service the system starts again lights the screen when the projection starts,
 * as at any start, and arms the app's activity to show over the lock screen. But the activity died with the process, and the service starts none (the lock mode's own
 * rule, [ScreenKeepIsWiredTest]: no full-screen intent, no window over other apps): REau's screen over the lock is back only when the rider opens the app. Until then
 * the screen is lit again each time it goes off, with the phone's own lock screen on it.
 */
class ResumeScreenTest {
    private val main = "src/main/java/com/reau/app/"
    private fun String.between(a: String, b: String): String {
        assertTrue("the anchor is gone: $a", contains(a))
        return substringAfter(a).substringBefore(b)
    }

    @Test
    fun `a resume starts as Ligar does, so it lights the screen and arms the lock screen as any start`() {
        val service = File(main + "service/ProjectionService.kt").readText()
        val resume = service.between("private fun resumeNow(", "private fun batteryExemption()")
        assertTrue("handle(startId, if (verdict.card) ProjectionEvent.StartCard else ProjectionEvent.Start" in resume)
        val housekeeping = service.between("private fun housekeeping() {", "override fun release()")
        assertTrue(housekeeping, housekeeping.indexOf("locks.acquire()") in 0 until housekeeping.indexOf("screenKeeper.sync()"))
        val sync = File(main + "service/ScreenKeeper.kt").readText().between("fun sync() {", "fun stop()")
        assertTrue("the switch is read from the disk at that moment: a resume has the rider's lock mode", "if (settings().lockMode) turnOn() else turnOff()" in sync)
    }

    @Test
    fun `with the lock mode on, a screen that is off when the resumed projection starts is lit at once, and each time it goes off after that`() {
        val keeper = File(main + "service/ScreenKeeper.kt").readText()
        val on = keeper.between("private fun turnOn() {", "private fun watchTheDisplay()")
        assertTrue(on, "ScreenKeepFront.arm(true)" in on)
        assertTrue(on, "if (edge.off) screenOff(ScreenKeepPolicy.REASON_START)" in on)
        assertEquals("the first light of a new process is held back by nothing", null, ScreenKeepPolicy.why(enabled = true, sinceLastWakeMs = null))
        assertEquals("start", ScreenKeepPolicy.REASON_START)
        val off = keeper.between("private fun screenOff(reason: String", "private fun screenOn()")
        assertTrue(off, off.indexOf("ScreenKeepFront.arm(true)") in 0 until off.indexOf("ask(reason)"))
    }

    @Test
    fun `REau's own screen over the lock is the activity's, and the service starts none, so it is back when the rider opens the app`() {
        val service = File(main + "service/ProjectionService.kt").readText() + File(main + "service/ScreenKeeper.kt").readText()
        assertFalse("the service starts no activity", "startActivity(" in service)
        assertFalse(".setFullScreenIntent(" in service)
        val front = File(main + "service/ScreenKeepFront.kt").readText()
        assertTrue("the service only lights the screen and never starts an activity" in front)
    }
}
