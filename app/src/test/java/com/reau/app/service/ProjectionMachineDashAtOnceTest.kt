package com.reau.app.service

import com.reau.app.aa.AaLinkState
import com.reau.app.service.ProjectionEffect.CancelDashRetry
import com.reau.app.service.ProjectionEffect.RetryDashIn
import com.reau.app.service.ProjectionEffect.StartAndroidAuto
import com.reau.app.service.ProjectionEffect.StartDash
import com.reau.app.service.ProjectionEffect.StartVideo
import com.reau.app.service.ProjectionEvent.AndroidAutoChanged
import com.reau.app.service.ProjectionEvent.BikeNetworkAvailable
import com.reau.app.service.ProjectionEvent.DashChanged
import com.reau.app.service.ProjectionEvent.DashRetryDue
import com.reau.app.service.ProjectionEvent.Prepared
import com.reau.app.service.ProjectionEvent.Start
import com.reau.app.service.ProjectionEvent.StartCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The dash does not wait for Android Auto (0.4.1). Ride of 28/11/2026: the dash's Wi-Fi was back at 19:01:57 and REau joined it in 4.8 s, but the session was
 * only opened at 19:04:17, when the rider's repair of Android Auto came, because the machine held the dash back until Android Auto's session was up: 140 s of an
 * empty dash with no word on it. Now both sides start together, the dash shows black and "waiting for Android Auto" ([com.reau.app.aa.WaitingForAndroidAuto]),
 * and Android Auto's picture takes its place in the same session. The ordinary ignition, where Android Auto answers at once, is the same as before from the rider's
 * side: the dash is up in the seconds its Wi-Fi takes, and the picture comes with Android Auto.
 */
class ProjectionMachineDashAtOnceTest {
    private var state = Projection()

    private fun on(event: ProjectionEvent, nowMs: Long = 0L): List<ProjectionEffect> {
        val step = ProjectionMachine.step(state, event, nowMs)
        state = step.state
        return step.effects
    }

    private fun running() {
        on(Start)
        on(Prepared)
    }

    @Test
    fun `once ready both sides start together, the dash connecting`() {
        on(Start)
        assertEquals(listOf(StartAndroidAuto, StartDash), on(Prepared))
        assertEquals(DashLink.CONNECTING, state.dash)
        assertEquals(Headline.CONNECTING, state.headline)
    }

    @Test
    fun `Android Auto answering at once, as it usually does, changes nothing on the dash`() {
        running()
        assertTrue("the dash is not started a second time", on(AndroidAutoChanged(AaLinkState.CONNECTING)).isEmpty())
        assertTrue(on(AndroidAutoChanged(AaLinkState.ACTIVE)).isEmpty())
        assertEquals(listOf(StartVideo), on(DashChanged(DashLink.READY)))
        assertTrue(state.streaming)
        assertEquals(Headline.STREAMING, state.headline)
    }

    @Test
    fun `the dash up before Android Auto streams the empty picture, and Android Auto's session joins it without a new dash session`() {
        running()
        assertEquals(listOf(StartVideo), on(DashChanged(DashLink.READY)))
        assertEquals("the dash is ready and Android Auto is not: not streaming", false, state.streaming)
        assertEquals(Headline.CONNECTING, state.headline)
        // Android Auto comes: no effect at all, the dash session stays as it is.
        assertTrue(on(AndroidAutoChanged(AaLinkState.ACTIVE)).isEmpty())
        assertTrue(state.streaming)
        assertEquals(DashLink.READY, state.dash)
    }

    @Test
    fun `the 28 11 case, Android Auto mute for minutes with the dash's Wi-Fi back, so the dash is joined and stays so`() {
        running()
        on(AndroidAutoChanged(AaLinkState.UNRESPONSIVE), 10_000L)
        on(DashChanged(DashLink.DROPPED), 12_000L)
        // The dash's Wi-Fi is back 11 s later: the wait is cut and the dash is tried now, with Android Auto still mute.
        val back = on(BikeNetworkAvailable, 23_000L)
        assertEquals(listOf(CancelDashRetry, StartDash), back)
        assertEquals(DashLink.CONNECTING, state.dash)
        assertEquals(listOf(StartVideo), on(DashChanged(DashLink.READY), 28_000L))
        assertEquals(DashLink.READY, state.dash)
        assertEquals(AaLinkState.UNRESPONSIVE, state.androidAuto)
        assertEquals("the rider's word is Android Auto's, not the dash's", Headline.ANDROID_AUTO_UNRESPONSIVE, state.headline)
    }

    @Test
    fun `a retry that comes due with Android Auto down tries the dash`() {
        running()
        on(DashChanged(DashLink.READY))
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        on(DashChanged(DashLink.DROPPED), 5_000L)
        on(AndroidAutoChanged(AaLinkState.DROPPED), 6_000L)
        val due = on(DashRetryDue, 7_000L)
        assertEquals(listOf(StartDash), due)
        assertEquals(DashLink.CONNECTING, state.dash)
        assertTrue(due.none { it is RetryDashIn })
    }

    @Test
    fun `with the browser's server on at the start the dash is not looked for until it is switched off`() {
        on(Start)
        on(ProjectionEvent.NetworkServer(true))
        assertEquals(listOf(StartAndroidAuto), on(Prepared))
        assertEquals(DashLink.OFF, state.dash)
        assertEquals(listOf(StartDash), on(ProjectionEvent.NetworkServer(false)))
    }

    @Test
    fun `the card mode has no Android Auto and goes to the dash at once, the dash first`() {
        on(StartCard)
        assertEquals(listOf(StartDash, StartAndroidAuto), on(Prepared))
        assertEquals(DashLink.CONNECTING, state.dash)
    }

    @Test
    fun `the request to repair Android Auto by hand is on the headline until Android Auto answers`() {
        running()
        on(DashChanged(DashLink.READY))
        on(AndroidAutoChanged(AaLinkState.CONNECTING))
        assertFalse(state.repairAlarm)
        assertTrue(on(ProjectionEvent.AndroidAutoRepair(true)).isEmpty())
        assertTrue(state.repairAlarm)
        assertEquals(Headline.ANDROID_AUTO_REPAIR, state.headline)
        // The third mute makes the state "not responding": the repair is still what the rider is told.
        on(AndroidAutoChanged(AaLinkState.UNRESPONSIVE))
        assertEquals(Headline.ANDROID_AUTO_REPAIR, state.headline)
        on(AndroidAutoChanged(AaLinkState.ACTIVE))
        assertFalse("an answer takes it back, even before the receiver says so", state.aaRepair)
        assertEquals(Headline.STREAMING, state.headline)
    }

    @Test
    fun `the request to repair needs a running projection and goes with the stop`() {
        assertFalse(ProjectionMachine.step(Projection(), ProjectionEvent.AndroidAutoRepair(true)).state.aaRepair)
        running()
        on(ProjectionEvent.AndroidAutoRepair(true))
        on(ProjectionEvent.Stop)
        on(ProjectionEvent.StopDone)
        assertFalse(state.aaRepair)
        assertFalse(state.repairAlarm)
    }

    @Test
    fun `a server that is off takes the request back when the receiver says so`() {
        running()
        on(ProjectionEvent.AndroidAutoRepair(true))
        on(AndroidAutoChanged(AaLinkState.SERVER_OFF))
        // The receiver takes the request back when the port refuses; until it does, the repair is still the first thing to do.
        assertEquals(Headline.ANDROID_AUTO_REPAIR, state.headline)
        on(ProjectionEvent.AndroidAutoRepair(false))
        assertEquals(Headline.ANDROID_AUTO_SERVER_OFF, state.headline)
    }
}
