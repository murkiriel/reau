package com.reau.app.service

import com.reau.app.aa.AaLinkState
import com.reau.app.service.ProjectionEffect.RetryDashIn
import com.reau.app.service.ProjectionEffect.StartDash
import com.reau.app.service.ProjectionEffect.StopVideo
import com.reau.app.service.ProjectionEvent.AndroidAutoChanged
import com.reau.app.service.ProjectionEvent.BikeNetworkAvailable
import com.reau.app.service.ProjectionEvent.DashChanged
import com.reau.app.service.ProjectionEvent.DashRetryDue
import com.reau.app.service.ProjectionEvent.Prepared
import com.reau.app.service.ProjectionEvent.Start
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ride log of 28/11/2026, 18:56:26 (the "fall 3"): the system dropped the dash's Wi-Fi and joined it again 0.64 s later, as another network. The
 * Wi-Fi manager told the machine that the network was up at 26.894 and the session, bound to the network that went, failed at 26.902: the machine
 * heard the news with the dash still READY (it did nothing) and the drop after it (it waited 2 s). The session was redone at 28.997, 5.1 s without
 * the picture. The news of a network that comes under a ready dash is kept now, and the drop that follows it is tried at once.
 *
 * The times are the log's, in milliseconds from 18:56:00.
 */
class ProjectionMachineNetworkReplacedTest {
    private var state = Projection()

    private fun on(event: ProjectionEvent, nowMs: Long): List<ProjectionEffect> {
        val step = ProjectionMachine.step(state, event, nowMs)
        state = step.state
        return step.effects
    }

    /** The projection running with the dash streaming since 03.9 s. */
    private fun streaming() {
        on(Start, 0L)
        on(Prepared, 0L)
        on(AndroidAutoChanged(AaLinkState.ACTIVE), 0L)
        on(DashChanged(DashLink.READY), 3_939L)
    }

    @Test
    fun `the session lost 8 ms after the new network came is tried at once, not after two seconds`() {
        streaming()
        assertTrue("the news with the dash ready changes nothing to do", on(BikeNetworkAvailable, 26_894L).isEmpty())
        val effects = on(DashChanged(DashLink.DROPPED), 26_902L)
        assertEquals(listOf(StopVideo, StartDash), effects)
        assertEquals(DashLink.CONNECTING, state.dash)
        assertTrue("no wait is armed", effects.none { it is RetryDashIn })
    }

    @Test
    fun `the drop that comes the other way round, the wait cut by the news, is as before`() {
        streaming()
        val wait = on(DashChanged(DashLink.DROPPED), 26_902L).filterIsInstance<RetryDashIn>().single().delayMs
        assertEquals(2_000L, wait)
        assertEquals(listOf(ProjectionEffect.CancelDashRetry, StartDash), on(BikeNetworkAvailable, 26_960L))
    }

    @Test
    fun `a drop with no network news waits the first two seconds as before (a network lost for real)`() {
        streaming()
        val effects = on(DashChanged(DashLink.DROPPED), 26_902L)
        assertEquals(listOf<ProjectionEffect>(StopVideo, RetryDashIn(2_000L)), effects)
        assertEquals(1, state.dashRetries)
    }

    @Test
    fun `news that is older than a second and a half is not the replaced network of this drop`() {
        streaming()
        on(BikeNetworkAvailable, 20_000L)
        val effects = on(DashChanged(DashLink.DROPPED), 20_000L + ProjectionMachine.NETWORK_REPLACED_MS + 1)
        assertEquals(listOf<ProjectionEffect>(StopVideo, RetryDashIn(2_000L)), effects)
        // And at the limit itself it still is.
        streaming()
        on(BikeNetworkAvailable, 40_000L)
        assertEquals(listOf(StopVideo, StartDash), on(DashChanged(DashLink.DROPPED), 40_000L + ProjectionMachine.NETWORK_REPLACED_MS))
    }

    @Test
    fun `the try made at once does not use up the first wait, so a failure of it waits two seconds like the first failure`() {
        streaming()
        on(BikeNetworkAvailable, 26_894L)
        on(DashChanged(DashLink.DROPPED), 26_902L)
        assertEquals(0, state.dashRetries)
        assertNull("the news is used once", state.bikeNetworkAtMs)
        val wait = on(DashChanged(DashLink.DROPPED), 28_000L).filterIsInstance<RetryDashIn>().single().delayMs
        assertEquals(2_000L, wait)
        assertEquals(1, state.dashRetries)
    }

    @Test
    fun `a drop of a dash that was not ready is not the session of a replaced network`() {
        streaming()
        on(BikeNetworkAvailable, 26_894L)
        on(DashChanged(DashLink.CONNECTING), 26_900L)
        val effects = on(DashChanged(DashLink.DROPPED), 26_950L)
        assertTrue(effects.none { it == StartDash })
        assertEquals(2_000L, effects.filterIsInstance<RetryDashIn>().single().delayMs)
    }

    @Test
    fun `the second drop of a run of tries is never tried at once, whatever the news`() {
        streaming()
        on(DashChanged(DashLink.DROPPED), 26_902L) // the first, with a wait
        on(DashRetryDue, 28_902L)
        on(BikeNetworkAvailable, 29_000L) // connecting: the news is the retry's business, not kept
        assertNull(state.bikeNetworkAtMs)
        val effects = on(DashChanged(DashLink.DROPPED), 29_100L)
        assertTrue(effects.none { it == StartDash })
        assertEquals("a wait all the same, and the first one again (ProjectionMachineDashReturnsTest)", 2_000L, effects.filterIsInstance<RetryDashIn>().single().delayMs)
    }

    @Test
    fun `with Android Auto down the replaced network is tried at once all the same (the dash no longer waits for Android Auto)`() {
        streaming()
        on(BikeNetworkAvailable, 26_894L)
        on(AndroidAutoChanged(AaLinkState.DROPPED), 26_895L)
        val effects = on(DashChanged(DashLink.DROPPED), 26_902L)
        assertTrue(effects.any { it == StartDash })
        assertEquals(DashLink.CONNECTING, state.dash)
        assertTrue(effects.none { it is RetryDashIn })
    }

    @Test
    fun `a dash taken by another app is not tried at once`() {
        streaming()
        on(BikeNetworkAvailable, 26_894L)
        val effects = on(DashChanged(DashLink.TAKEN), 26_902L)
        assertTrue(effects.none { it == StartDash })
        assertEquals(DashLink.TAKEN, state.dash)
    }
}
