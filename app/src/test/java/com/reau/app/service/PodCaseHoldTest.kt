package com.reau.app.service

import com.reau.app.pod.PodFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A simulated state of the pod's link ("Simulate failures", a debug build): told at once, the real one told again after the hold, and nothing after the end of the run. */
class PodCaseHoldTest {
    private val reported = mutableListOf<ProjectionEvent.PodChanged>()
    private var alive = true
    private var realLink = ProjectionEvent.PodChanged(PodLink.READY)
    private val pending = mutableListOf<Pair<Long, () -> Unit>>()
    private var calledOff = 0
    private val hold = PodCaseHold(
        report = { reported += it },
        real = { realLink },
        schedule = { delay, action ->
            val entry = delay to action
            pending += entry
            ({ pending -= entry; calledOff++ })
        },
        alive = { alive },
        holdMs = 45_000L,
    )
    private val lost = ProjectionEvent.PodChanged(PodLink.DROPPED)
    private val refused = ProjectionEvent.PodChanged(PodLink.GAVE_UP, PodFailure.PIN_REFUSED)

    @Test
    fun `the fake state is told at once and the real one after the hold`() {
        hold.serve(lost)
        assertEquals(listOf(lost), reported)
        assertEquals(listOf(45_000L), pending.map { it.first })
        pending.single().second()
        assertEquals(listOf(lost, realLink), reported)
    }

    @Test
    fun `the real state is the one of that moment, not of the press`() {
        hold.serve(lost)
        realLink = ProjectionEvent.PodChanged(PodLink.SCANNING)
        pending.single().second()
        assertEquals(PodLink.SCANNING, reported.last().link)
    }

    @Test
    fun `a second case replaces the first one's timer, so only one real state comes back`() {
        hold.serve(lost)
        hold.serve(refused)
        assertEquals(1, calledOff)
        assertEquals(1, pending.size)
        pending.single().second()
        assertEquals(listOf(lost, refused, realLink), reported)
    }

    @Test
    fun `after the end of the run nothing is told, with the timer called off or already on its way`() {
        hold.serve(lost)
        val late = pending.single().second
        hold.cancel()
        assertTrue(pending.isEmpty())
        alive = false
        late()
        assertEquals(listOf(lost), reported)
    }
}
