package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The countdown of the "Bloquear a tela" button (0.4.1, [LockCountdown]): when it begins, how it ends (the time, a touch on the button), what cancels it, and the idle lock of 5 s
 * that a cancelled one leaves, until the lock takes the screen. Pure, with the clock handed in.
 */
class LockCountdownTest {
    private val lines = mutableListOf<String>()
    private val run = LockCountdown.Run { lines += it }

    /** The state of a ride that has gone on without a countdown (the first look only learns it): the dash not ready, REau in front, the button on the screen. */
    private fun rideBegun(at: Long = 0L) {
        run.follow(ready = false, front = true, locked = false, notice = false, nowMs = at)
        run.buttonVisible(true, at)
    }

    private fun ready(at: Long, front: Boolean = true, locked: Boolean = false, notice: Boolean = false) = run.follow(true, front, locked, notice, at)

    @Test
    fun `it begins when the projection becomes ready, with REau in front and the button on the screen, and says so`() {
        rideBegun()
        assertFalse(run.counting)
        ready(10_000L)
        assertTrue(run.counting)
        assertEquals(10_000L, run.since)
        assertEquals(listOf("countdown start 5s"), lines)
    }

    @Test
    fun `the state it finds when the activity begins is not a return of the dash, so REau opened in the middle of a ride begins no count`() {
        run.follow(ready = true, front = false, locked = false, notice = false, nowMs = 0L)
        run.buttonVisible(true, 0L)
        ready(1_000L)
        assertFalse(run.counting)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun `it waits for the button to be on the screen, and does not begin for one that comes after it has left the front or the lock is on`() {
        run.follow(false, front = true, locked = false, notice = false, nowMs = 0L)
        ready(1_000L)
        assertFalse("the button is not composed yet", run.counting)
        run.buttonVisible(true, 1_100L)
        assertEquals("it begins when the button is there", 1_100L, run.since)

        val other = LockCountdown.Run { lines += it }
        other.follow(false, front = true, locked = false, notice = false, nowMs = 0L)
        other.buttonVisible(true, 0L)
        other.follow(true, front = false, locked = false, notice = false, nowMs = 1_000L)
        other.follow(true, front = true, locked = false, notice = false, nowMs = 2_000L)
        assertFalse("the dash became ready with REau away: coming back is not a return of the dash", other.counting)

        val locked = LockCountdown.Run { lines += it }
        locked.follow(false, front = true, locked = true, notice = false, nowMs = 0L)
        locked.buttonVisible(true, 0L)
        locked.follow(true, front = true, locked = true, notice = false, nowMs = 1_000L)
        locked.follow(true, front = true, locked = false, notice = false, nowMs = 2_000L)
        assertFalse("the dash became ready with the lock on: leaving the lock is not a return of the dash", locked.counting)

        val notice = LockCountdown.Run { lines += it }
        notice.follow(false, front = true, locked = false, notice = false, nowMs = 0L)
        notice.buttonVisible(true, 0L)
        notice.follow(true, front = true, locked = false, notice = true, nowMs = 1_000L)
        assertFalse("a notice open over the screen", notice.counting)
    }

    @Test
    fun `it runs out five seconds after it began and then the lock takes the screen, and says it ran out`() {
        rideBegun()
        ready(10_000L)
        assertFalse(run.due(10_000L))
        assertFalse(run.due(14_999L))
        assertTrue(run.due(15_000L))
        run.finish(15_020L)
        assertFalse(run.counting)
        assertNull(run.since)
        assertFalse("a count that ran out is no cancelled one: the idle lock stays the phone's own", run.quiet)
        assertEquals("countdown end reason=timeout after=5.0s", lines.last())
    }

    @Test
    fun `a touch on the button during the count ends it at once and says it was a tap`() {
        rideBegun()
        ready(0L)
        run.tapped(2_340L)
        assertFalse(run.counting)
        assertFalse(run.quiet)
        assertEquals("countdown end reason=tap after=2.3s", lines.last())
        run.tapped(3_000L)
        assertEquals("nothing to end the second time", 2, lines.size)
    }

    @Test
    fun `a touch anywhere else cancels it, says when, and leaves the idle lock quiet`() {
        rideBegun()
        ready(0L)
        run.touched(1_700L)
        assertFalse(run.counting)
        assertTrue(run.quiet)
        assertEquals("countdown cancel reason=touch after=1.7s", lines.last())
        assertFalse("a count that was cancelled does not run out", run.due(60_000L))
    }

    @Test
    fun `a touch with no count running changes nothing`() {
        rideBegun()
        run.touched(1_000L)
        assertFalse(run.quiet)
        ready(2_000L)
        run.finish(7_000L)
        run.touched(8_000L)
        assertFalse("after a count that ran out", run.quiet)
        assertEquals(2, lines.size)
    }

    @Test
    fun `leaving the front or the button leaving the screen cancels it without making the idle lock quiet, and a notice does make it quiet`() {
        rideBegun()
        ready(0L)
        run.follow(true, front = false, locked = false, notice = false, nowMs = 1_000L)
        assertFalse(run.counting)
        assertFalse(run.quiet)
        assertEquals("countdown cancel reason=left after=1.0s", lines.last())

        val other = LockCountdown.Run { lines += it }
        other.follow(false, front = true, locked = false, notice = false, nowMs = 0L)
        other.buttonVisible(true, 0L)
        other.follow(true, front = true, locked = false, notice = false, nowMs = 100L)
        other.buttonVisible(false, 2_100L)
        assertFalse(other.counting)
        assertFalse(other.quiet)
        assertEquals("countdown cancel reason=hidden after=2.0s", lines.last())

        val notice = LockCountdown.Run { lines += it }
        notice.follow(false, front = true, locked = false, notice = false, nowMs = 0L)
        notice.buttonVisible(true, 0L)
        notice.follow(true, front = true, locked = false, notice = false, nowMs = 100L)
        notice.follow(true, front = true, locked = false, notice = true, nowMs = 600L)
        assertFalse(notice.counting)
        assertTrue("the rider is busy with it", notice.quiet)
        assertEquals("countdown cancel reason=notice after=0.5s", lines.last())
    }

    @Test
    fun `it begins again at each return of the dash to ready, and the quiet idle lock ends with the dash leaving ready`() {
        rideBegun()
        ready(0L)
        run.touched(500L)
        assertTrue(run.quiet)
        run.follow(false, front = true, locked = false, notice = false, nowMs = 20_000L)
        assertFalse("the dash fell: the idle lock is the phone's own again", run.quiet)
        assertFalse(run.counting)
        ready(30_000L)
        assertTrue("the dash is back at Pronto: a new count", run.counting)
        assertEquals(30_000L, run.since)
        assertEquals(listOf("countdown start 5s", "countdown cancel reason=touch after=0.5s", "countdown start 5s"), lines)
        // And again, after one that ran out.
        run.finish(35_000L)
        run.follow(false, front = true, locked = false, notice = false, nowMs = 40_000L)
        ready(50_000L)
        assertEquals(50_000L, run.since)
    }

    @Test
    fun `the dash falling in the middle of a count stops it, and it is a new one when the dash is back`() {
        rideBegun()
        ready(0L)
        run.follow(false, front = true, locked = false, notice = false, nowMs = 3_000L)
        assertFalse(run.counting)
        assertFalse("a fall is not a rider's cancel", run.quiet)
        assertEquals("countdown cancel reason=hidden after=3.0s", lines.last())
        ready(4_000L)
        assertEquals(4_000L, run.since)
    }

    @Test
    fun `the quiet idle lock goes back to the phone's own when REau's lock takes the screen, whatever took it`() {
        rideBegun()
        ready(0L)
        run.touched(500L)
        assertTrue(run.quiet)
        run.follow(true, front = true, locked = true, notice = false, nowMs = 5_500L)
        assertFalse(run.quiet)
        // The rider unlocks: still the phone's own, and no count (the dash did not come back).
        run.follow(true, front = true, locked = false, notice = false, nowMs = 60_000L)
        assertFalse(run.quiet)
        assertFalse(run.counting)
    }

    @Test
    fun `the lock taking the screen in the middle of a count ends it quietly`() {
        rideBegun()
        ready(0L)
        run.follow(true, front = true, locked = true, notice = false, nowMs = 1_000L)
        assertFalse(run.counting)
        assertFalse(run.quiet)
    }

    @Test
    fun `after a cancel the idle lock is 5 s with no touch, each touch begins them again, and out of it the phone's own screen timeout rules`() {
        assertEquals(5_000L, LockCountdown.QUIET_MS)
        assertEquals("quiet: 5 s, whatever the phone's own screen timeout", 5_000L, LockCountdown.idleTimeoutMs(true, 30_000))
        assertEquals(5_000L, LockCountdown.idleTimeoutMs(true, 600_000))
        assertEquals("not quiet: the phone's own, as IdleLock reads it", 30_000L, LockCountdown.idleTimeoutMs(false, 30_000))
        assertEquals(IdleLock.MIN_TIMEOUT_MS, LockCountdown.idleTimeoutMs(false, 5_000))
        assertEquals(IdleLock.MAX_TIMEOUT_MS, LockCountdown.idleTimeoutMs(false, 0))

        // The count of the quiet lock, begun by the touch that cancelled at 100 s.
        val count = IdleLock.Count(LockCountdown.idleTimeoutMs(true, 30_000), 100_000L)
        assertFalse(count.expired(104_999L))
        count.touch(103_000L)
        assertFalse("a touch begins the 5 s again", count.expired(107_999L))
        assertTrue(count.expired(108_000L))
        assertEquals(1_000L, count.msUntilExpiry(107_000L))
        // And a notice holds it, as it holds the other.
        count.hold()
        assertFalse(count.expired(200_000L))
        count.release(200_000L)
        assertFalse("from the moment the notice is answered", count.expired(204_999L))
        assertTrue(count.expired(205_000L))
    }

    @Test
    fun `the button says the seconds left from 5 to 1, and its bar fills with the time`() {
        assertEquals(5, LockCountdown.secondsLeft(0L))
        assertEquals(5, LockCountdown.secondsLeft(1L))
        assertEquals(4, LockCountdown.secondsLeft(1_000L))
        assertEquals(4, LockCountdown.secondsLeft(1_999L))
        assertEquals(3, LockCountdown.secondsLeft(2_000L))
        assertEquals(1, LockCountdown.secondsLeft(4_000L))
        assertEquals("never zero", 1, LockCountdown.secondsLeft(4_999L))
        assertEquals(1, LockCountdown.secondsLeft(9_000L))
        assertEquals("a clock that went back", 5, LockCountdown.secondsLeft(-3L))
        assertEquals(0f, LockCountdown.fraction(0L), 0f)
        assertEquals(0.5f, LockCountdown.fraction(2_500L), 1e-6f)
        assertEquals(1f, LockCountdown.fraction(5_000L), 0f)
        assertEquals(1f, LockCountdown.fraction(8_000L), 0f)
        assertEquals(0f, LockCountdown.fraction(-1L), 0f)
    }

    @Test
    fun `a touch is on the button when it lands inside its rectangle`() {
        assertTrue(LockCountdown.onButton(50f, 40f, 10f, 20f, 110f, 76f))
        assertTrue("its edge", LockCountdown.onButton(10f, 20f, 10f, 20f, 110f, 76f))
        assertFalse(LockCountdown.onButton(9f, 40f, 10f, 20f, 110f, 76f))
        assertFalse(LockCountdown.onButton(50f, 77f, 10f, 20f, 110f, 76f))
    }

    @Test
    fun `the countdown's entry into the lock has its own word, and the lines sit under the lock tag`() {
        assertEquals("manual on reason=countdown", ScreenLock.onLine(ScreenLock.Entry.COUNTDOWN))
        assertEquals("countdown start 5s", LockCountdown.startLine())
        assertEquals("idle timer on timeout=5s after=countdown-cancel", IdleLock.onLine(5_000L, quiet = true))
        assertEquals("idle timer on timeout=30s", IdleLock.onLine(30_000L))
        assertEquals("lock", ScreenLock.TAG)
    }
}
