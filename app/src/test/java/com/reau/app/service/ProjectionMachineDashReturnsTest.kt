package com.reau.app.service

import com.reau.app.aa.AaLinkState
import com.reau.app.service.ProjectionEffect.CancelDashRetry
import com.reau.app.service.ProjectionEffect.CancelWifiOffWait
import com.reau.app.service.ProjectionEffect.NotifyNoDash
import com.reau.app.service.ProjectionEffect.RetryDashIn
import com.reau.app.service.ProjectionEffect.StartDash
import com.reau.app.service.ProjectionEvent.AndroidAutoChanged
import com.reau.app.service.ProjectionEvent.BikeNetworkAvailable
import com.reau.app.service.ProjectionEvent.DashChanged
import com.reau.app.service.ProjectionEvent.DashRetryDue
import com.reau.app.service.ProjectionEvent.Prepared
import com.reau.app.service.ProjectionEvent.Start
import com.reau.app.service.ProjectionEvent.WifiRadio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.PriorityQueue

/**
 * The dash's Wi-Fi back in the middle of an absence, and how much that is worth ([DashReturns]). Ride log of 24/11/2026: the Wi-Fi was back at 02:08:57 under a try, that try failed 15 s later
 * (the dash did not answer yet), and the next ones came after 16, 30 and 30 s, the pace of the absence before; only a Wi-Fi found with the retry waiting started the quick tries over. Now both
 * do, and neither does it without end: a Wi-Fi that comes and goes used to put the stop by itself off for ever.
 */
class ProjectionMachineDashReturnsTest {
    private var state = Projection()

    private fun on(event: ProjectionEvent, nowMs: Long): List<ProjectionEffect> {
        val step = ProjectionMachine.step(state, event, nowMs)
        state = step.state
        return step.effects
    }

    /** The dash up, at 0. */
    private fun up() {
        state = Projection()
        on(Start, 0L)
        on(Prepared, 0L)
        on(AndroidAutoChanged(AaLinkState.ACTIVE), 0L)
        on(DashChanged(DashLink.READY), 0L)
    }

    /** The dash, or the try for it, falls at [nowMs]: the wait before the next one. */
    private fun fails(nowMs: Long): Long = on(DashChanged(DashLink.DROPPED), nowMs).filterIsInstance<RetryDashIn>().single().delayMs

    /** The dash gone since 0, each try failing after 20 s: when the one under way now began, at [untilMs] or the first after it. */
    private fun triedUntil(untilMs: Long): Long {
        up()
        var now = 0L
        while (true) {
            val began = now + fails(now)
            assertEquals(listOf(StartDash), on(DashRetryDue, began))
            if (began >= untilMs) return began
            now = began + 20_000L
        }
    }

    /** An absence since 0 that has had its [DashReturns.FULL] returns, 40 s apart, each with three tries that failed after it: the last one at 120 s, and the dash gone again at 135 s. */
    private fun threeReturns() {
        up()
        fails(0L)
        repeat(DashReturns.FULL) { before ->
            val back = (before + 1) * 40_000L
            assertEquals(listOf(CancelDashRetry, StartDash), on(BikeNetworkAvailable, back))
            assertEquals(before + 1, state.dashReturns.times)
            assertNull("the time to stop by itself starts over", state.dashGoneAtMs)
            assertEquals(2_000L, fails(back + 15_000L))
            on(DashRetryDue, back + 17_000L)
            assertEquals(4_000L, fails(back + 18_000L))
            on(DashRetryDue, back + 22_000L)
            assertEquals(8_000L, fails(back + 23_000L))
        }
    }

    /** The phone's own radio, switched off and on again. */
    private fun radioBack(nowMs: Long): List<ProjectionEffect> {
        on(WifiRadio(false), nowMs - 1_000L)
        return on(WifiRadio(true), nowMs)
    }

    // ── what a return is worth ─────────────────────────────────────────────

    @Test
    fun `the Wi-Fi back under a try that then fails leaves the quick tries, not the wait of the absence before it`() {
        for (goneMs in listOf(30_000L, 2 * MINUTE, 7 * MINUTE, 18 * MINUTE)) {
            val back = triedUntil(goneMs) + 5_000L
            assertTrue("the try goes on: there is nothing to do", on(BikeNetworkAvailable, back).isEmpty())
            assertEquals(DashLink.CONNECTING, state.dash)
            var now = back + 15_000L
            val waits = List(5) {
                fails(now).also { wait ->
                    on(DashRetryDue, now + wait)
                    now += wait + 15_000L
                }
            }
            assertEquals("gone for ${goneMs / 1_000} s", listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L), waits)
        }
    }

    @Test
    fun `a bike switched on after nineteen minutes has the whole time to stop by itself again, whatever becomes of the first tries`() {
        val back = triedUntil(18 * MINUTE + 30_000L) + 5_000L
        assertTrue("$back", back < ProjectionMachine.NO_DASH_STOP_MS)
        on(BikeNetworkAvailable, back)
        val goneAgain = back + 15_000L
        fails(goneAgain)
        assertEquals("past the twenty minutes of the absence", listOf(StartDash), on(DashRetryDue, 21 * MINUTE))
        fails(21 * MINUTE + 15_000L)
        assertEquals(listOf(StartDash), on(DashRetryDue, goneAgain + ProjectionMachine.NO_DASH_STOP_MS - 1))
        fails(goneAgain + ProjectionMachine.NO_DASH_STOP_MS - 1)
        assertTrue(on(DashRetryDue, goneAgain + ProjectionMachine.NO_DASH_STOP_MS).any { it is NotifyNoDash })
    }

    @Test
    fun `a return told three times within seconds is one`() {
        val back = triedUntil(2 * MINUTE) + 1_000L
        on(BikeNetworkAvailable, back)
        fails(back + 200L) // the new network refused the session at once
        assertEquals(listOf(CancelDashRetry, StartDash), on(BikeNetworkAvailable, back + 2_000L))
        on(BikeNetworkAvailable, back + 2_500L)
        assertEquals(1, state.dashReturns.times)
        assertEquals("and worth what it was", 0 to null, state.dashRetries to state.dashGoneAtMs)
    }

    @Test
    fun `for half a minute it is the same return, then it is another`() {
        val away = Projection(phase = Phase.RUNNING, dash = DashLink.CONNECTING, dashRetries = 4, dashGoneAtMs = 1_000L)
        val first = DashReturns.taken(away, 50_000L)
        assertEquals(ReturnCount(1, 50_000L), first.dashReturns)
        val failed = first.copy(dashRetries = 2, dashGoneAtMs = 52_000L)
        assertEquals("told again: counted from the first time", first, DashReturns.taken(failed, 50_000L + DashReturns.SAME_MS - 1))
        val second = DashReturns.taken(failed, 50_000L + DashReturns.SAME_MS)
        assertEquals(ReturnCount(2, 80_000L), second.dashReturns)
        assertEquals(30_000L, DashReturns.SAME_MS)
    }

    // ── its measure ────────────────────────────────────────────────────────

    @Test
    fun `the fourth return of an absence has the dash tried at once and starts nothing over`() {
        assertEquals(3, DashReturns.FULL)
        threeReturns()
        val before = state
        assertEquals(listOf(CancelDashRetry, StartDash), on(BikeNetworkAvailable, 160_000L))
        assertEquals(before.copy(dash = DashLink.CONNECTING), state)
        assertEquals("the pace goes on", 16_000L, fails(175_000L))
        // Under a try, it is the same.
        on(DashRetryDue, 191_000L)
        val trying = state
        assertTrue(on(BikeNetworkAvailable, 195_000L).isEmpty())
        assertEquals(trying, state)
    }

    @Test
    fun `after them one return in five minutes has the quick tries again, and the time to stop by itself goes on`() {
        threeReturns()
        on(DashRetryDue, 7 * MINUTE)
        on(BikeNetworkAvailable, 7 * MINUTE + 5_000L)
        assertEquals("the minute of a dash gone for over five is not waited", 2_000L, fails(7 * MINUTE + 20_000L))
        on(DashRetryDue, 7 * MINUTE + 22_000L)
        assertEquals(4_000L, fails(7 * MINUTE + 30_000L))
        on(BikeNetworkAvailable, 8 * MINUTE + 20_000L)
        assertEquals("another so soon only tries at once", 8_000L, fails(8 * MINUTE + 30_000L))
        assertEquals(135_000L, state.dashGoneAtMs)
        on(DashRetryDue, 12 * MINUTE)
        assertEquals("five minutes after that return, it is a minute again", 60_000L, fails(12 * MINUTE + 5_000L))
        assertTrue(on(DashRetryDue, 135_000L + ProjectionMachine.NO_DASH_STOP_MS).any { it is NotifyNoDash })
    }

    @Test
    fun `the five minutes count from the last return that had them`() {
        val late = Projection(
            phase = Phase.RUNNING, dash = DashLink.DROPPED, dashRetries = 5, dashGoneAtMs = 90_000L, dashReturns = ReturnCount(DashReturns.FULL, 80_000L),
        )
        assertEquals(late, DashReturns.taken(late, 80_000L + DashReturns.LATER_MS - 1))
        val taken = DashReturns.taken(late, 80_000L + DashReturns.LATER_MS)
        assertEquals(late.copy(dashRetries = 0, dashReturns = ReturnCount(DashReturns.FULL + 1, 380_000L)), taken)
        val failed = taken.copy(dashRetries = 1)
        assertEquals("told again within seconds: as it was", taken, DashReturns.taken(failed, 383_000L))
        assertEquals(5 * MINUTE, DashReturns.LATER_MS)
    }

    @Test
    fun `a try held back keeps the pace of the return`() {
        threeReturns()
        on(DashRetryDue, 8 * MINUTE)
        on(BikeNetworkAvailable, 8 * MINUTE + 5_000L)
        assertEquals(listOf(RetryDashIn(2_000L)), on(ProjectionEvent.DashHeld, 8 * MINUTE + 6_000L))
        assertEquals(135_000L, state.dashGoneAtMs)
    }

    @Test
    fun `the dash up, or no longer looked for, ends the absence, and the next one has its returns again`() {
        for (end in listOf(DashChanged(DashLink.READY), ProjectionEvent.NetworkServer(true))) {
            threeReturns()
            radioBack(160_000L)
            assertEquals("$end", 3 to 1, state.dashReturns.times to state.radioReturns.times)
            on(end, 201_000L)
            assertEquals("$end", ReturnCount() to ReturnCount(), state.dashReturns to state.radioReturns)
        }
    }

    // ── the phone's own radio ──────────────────────────────────────────────

    @Test
    fun `the phone's radio on again is worth a return too, and takes none of the three of the dash's Wi-Fi`() {
        threeReturns()
        assertEquals(listOf(CancelWifiOffWait, CancelDashRetry, StartDash), radioBack(160_000L))
        assertEquals(ReturnCount(1, 160_000L), state.radioReturns)
        assertEquals(ReturnCount(DashReturns.FULL, 120_000L), state.dashReturns)
        assertNull("the time to stop by itself starts over", state.dashGoneAtMs)
        assertEquals("and so do the tries", 2_000L, fails(175_000L))

        up()
        fails(0L)
        for (times in 1..DashReturns.FULL) {
            radioBack(times * 40_000L)
            fails(times * 40_000L + 15_000L)
        }
        assertEquals(ReturnCount() to ReturnCount(DashReturns.FULL, 120_000L), state.dashReturns to state.radioReturns)
        assertEquals(listOf(CancelDashRetry, StartDash), on(BikeNetworkAvailable, 160_000L))
        assertEquals("the first of the dash's", ReturnCount(1, 160_000L), state.dashReturns)
        assertNull(state.dashGoneAtMs)
        assertEquals(2_000L, fails(175_000L))
    }

    @Test
    fun `the radio on again under a try that then fails is counted as the radio's too`() {
        val back = triedUntil(7 * MINUTE) + 5_000L
        assertEquals("the try goes on", listOf(CancelWifiOffWait), radioBack(back))
        assertEquals(DashLink.CONNECTING, state.dash)
        assertEquals(ReturnCount() to ReturnCount(1, back), state.dashReturns to state.radioReturns)
        assertEquals("the quick tries", 2_000L, fails(back + 15_000L))
    }

    @Test
    fun `its returns have the same measure, each kind with its own count and its own times`() {
        threeReturns()
        for (times in 1..DashReturns.FULL) {
            radioBack(120_000L + times * 40_000L)
            fails(120_000L + times * 40_000L + 15_000L)
        }
        val goneAt = 255_000L
        assertEquals(goneAt, state.dashGoneAtMs)
        val before = state
        assertEquals("the fourth has the dash tried at once", listOf(CancelWifiOffWait, CancelDashRetry, StartDash), radioBack(290_000L))
        assertEquals("and starts nothing over", before.copy(dash = DashLink.CONNECTING), state)
        fails(305_000L)
        // Five minutes after the dash's last return, and not yet after the radio's.
        radioBack(425_000L)
        assertEquals(before.radioReturns, state.radioReturns)
        fails(430_000L)
        on(BikeNetworkAvailable, 440_000L)
        assertEquals(ReturnCount(4, 440_000L), state.dashReturns)
        assertEquals("the quick tries", 2_000L, fails(445_000L))
        radioBack(540_000L)
        assertEquals(ReturnCount(4, 540_000L), state.radioReturns)
        assertEquals("the quick tries", 2_000L, fails(545_000L))
        assertEquals("none of it moves the clock of the stop", goneAt, state.dashGoneAtMs)
    }

    @Test
    fun `the pace of the tries counts from the later of the two`() {
        val none = Projection()
        assertEquals(90_000L, DashReturns.paceGoneMs(none, goneAtMs = 10_000L, nowMs = 100_000L))
        for ((dash, radio) in listOf(30_000L to null, null to 30_000L, 30_000L to 20_000L, 20_000L to 30_000L)) {
            val state = none.copy(dashReturns = ReturnCount(1, dash), radioReturns = ReturnCount(1, radio))
            assertEquals("$dash $radio", 70_000L, DashReturns.paceGoneMs(state, goneAtMs = 10_000L, nowMs = 100_000L))
            assertEquals("$dash $radio", 60_000L, DashReturns.paceGoneMs(state, goneAtMs = 40_000L, nowMs = 100_000L))
        }
    }

    // ── a Wi-Fi that comes and goes, with a dash that never answers ────────

    /**
     * The projection on a dash whose Wi-Fi is down for [downMs] and up for [upMs], again and again, and that never answers. A try waits up to 20 s for the Wi-Fi and, on it, fails after 15 s or
     * as the Wi-Fi goes. It runs until the projection stops by itself, or for [untilMs].
     */
    private class Flapping(private val upMs: Long, private val downMs: Long, private val limitMs: Long, untilMs: Long) {
        private class Due(val atMs: Long, val order: Int, val what: () -> Unit)

        private val queue = PriorityQueue<Due>(compareBy({ it.atMs }, { it.order }))
        private var projection = Projection()
        private var now = 0L
        private var order = 0
        private var tries = 0
        private var waits = 0
        private val periodMs = upMs + downMs

        /** The tries that the end of a wait made, not a return. */
        val dueAtMs = mutableListOf<Long>()
        var stoppedAtMs: Long? = null
            private set

        init {
            for (back in downMs until untilMs step periodMs) later(back) { on(BikeNetworkAvailable) }
            on(Start)
            on(Prepared)
            while (stoppedAtMs == null && now <= untilMs) {
                val due = queue.poll() ?: break
                now = due.atMs
                due.what()
            }
        }

        private fun later(atMs: Long, what: () -> Unit) {
            queue += Due(atMs, order++, what)
        }

        private fun on(event: ProjectionEvent) {
            val step = ProjectionMachine.step(projection, event, now, limitMs)
            projection = step.state
            for (effect in step.effects) {
                when (effect) {
                    StartDash -> tried()
                    CancelDashRetry -> waits++
                    is RetryDashIn -> waited(++waits, effect.delayMs)
                    is NotifyNoDash -> stoppedAtMs = now
                    else -> Unit
                }
            }
        }

        private fun waited(mine: Int, delayMs: Long) = later(now + delayMs) {
            if (mine == waits) {
                dueAtMs += now
                on(DashRetryDue)
            }
        }

        private fun tried() {
            val mine = ++tries
            val into = now % periodMs
            val upAt = if (into >= downMs) now else now - into + downMs
            val fails = if (upAt - now > 20_000L) now + 20_000L else minOf(upAt + 15_000L, (upAt / periodMs + 1) * periodMs)
            later(fails) { if (mine == tries) on(DashChanged(DashLink.DROPPED)) }
        }
    }

    /** Up, down. In the second the Wi-Fi is back right after each try has failed, so that every wait is cut. */
    private val patterns = listOf(3_000L to 15_000L, 15_000L to 1_500L, 15_000L to 30_000L, 30_000L to 60_000L, 5_000L to 120_000L)

    @Test
    fun `a Wi-Fi that comes and goes puts the stop by itself off by minutes, not for ever`() {
        for ((upMs, downMs) in patterns) {
            val stoppedAt = Flapping(upMs, downMs, ProjectionMachine.NO_DASH_STOP_MS, untilMs = 4 * 60 * MINUTE).stoppedAtMs
            assertNotNull("up $upMs down $downMs", stoppedAt)
            // The three returns that start it over come within half a minute and a turn of the Wi-Fi of each other; then the longest wait, with its try, passes before the limit is looked at.
            val atMost = ProjectionMachine.NO_DASH_STOP_MS + DashReturns.FULL * (DashReturns.SAME_MS + upMs + downMs) + 150_000L
            assertTrue("up $upMs down $downMs: $stoppedAt", stoppedAt!! in ProjectionMachine.NO_DASH_STOP_MS..atMost)
        }
    }

    @Test
    fun `with no time to stop, hours of it are tried at no more than the pace of a dash that has just gone`() {
        for ((upMs, downMs) in patterns) {
            val flapping = Flapping(upMs, downMs, limitMs = 0L, untilMs = 3 * 60 * MINUTE)
            assertNull(flapping.stoppedAtMs)
            val later = flapping.dueAtMs.filter { it > 10 * MINUTE }
            // 2, 4, 8 and 16 s, then every half minute: thirteen in the first five minutes, were each to fail at once.
            val most = later.maxOfOrNull { from -> later.count { it in from until from + 5 * MINUTE } } ?: 0
            assertTrue("up $upMs down $downMs: $most", most <= 13)
        }
    }

    @Test
    fun `a radio switched off and on again and again does not put the stop off for ever either, nor do the two together`() {
        for (both in listOf(false, true)) {
            up()
            fails(0L)
            var now = 0L
            while (state.phase == Phase.RUNNING && now < 60 * MINUTE) {
                now += 15_000L
                radioBack(now)
                if (both) on(BikeNetworkAvailable, now + 500L)
                if (state.dash == DashLink.CONNECTING) fails(now + 1_000L)
            }
            assertEquals(Phase.STOPPED, state.phase)
            // The two together have six returns that start it over, one after the other.
            assertTrue("$both: $now", now in 20 * MINUTE..(if (both) 24 else 22) * MINUTE)
        }
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}
