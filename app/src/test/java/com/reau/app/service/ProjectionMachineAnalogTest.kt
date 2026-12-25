package com.reau.app.service

import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.service.ProjectionEvent.DashAnalog
import com.reau.app.ui.MainLook
import com.reau.app.ui.ScreenText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The dash on its analog screen holds the video on purpose ([AnalogHold]): the screen and the notification say so, and that the map comes back with the
 * digital screen, instead of "Transmitindo" over a dash with no map. A normal state: nothing is stopped, started or alerted.
 */
class ProjectionMachineAnalogTest {
    private val streaming = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE, dash = DashLink.READY, dashWasReady = true)

    private fun Projection.after(event: ProjectionEvent) = ProjectionMachine.step(this, event).state

    private val analog = streaming.after(DashAnalog(true))

    @Test
    fun `the screen and the notification say the dash is analog, and the digital screen brings streaming back`() {
        val step = ProjectionMachine.step(streaming, DashAnalog(true))
        assertEquals(Headline.DASH_ANALOG, step.state.headline)
        assertTrue("nothing stopped or started", step.effects.isEmpty())
        assertEquals(R.string.headline_dash_analog, ScreenText.headline(step.state.headline))
        assertEquals(R.string.sub_dash_analog, MainLook.sub(step.state))
        assertEquals(R.string.headline_dash_analog to R.string.sub_dash_analog, ProjectionNotification.contentFor(step.state.headline))
        assertEquals(Headline.STREAMING, step.state.after(DashAnalog(false)).headline)
    }

    @Test
    fun `it is no alarm - the notification keeps the colour of streaming`() {
        assertEquals(ProjectionNotification.colorFor(Headline.STREAMING), ProjectionNotification.colorFor(Headline.DASH_ANALOG))
    }

    @Test
    fun `a stuck picture nobody sees does not come before it`() {
        assertEquals(Headline.DASH_ANALOG, analog.after(ProjectionEvent.AndroidAutoImageStale(true)).headline)
    }

    @Test
    fun `the failures stay in front, and only an open session says it`() {
        assertEquals(Headline.DASH_LOST, analog.after(ProjectionEvent.DashChanged(DashLink.DROPPED)).headline)
        assertEquals(Headline.ANDROID_AUTO_NO_VIDEO, analog.after(ProjectionEvent.AndroidAutoVideo(true)).headline)
        assertEquals(Headline.ANDROID_AUTO_UNRESPONSIVE, analog.after(ProjectionEvent.AndroidAutoChanged(AaLinkState.UNRESPONSIVE)).headline)
        assertEquals(Headline.CONNECTING, analog.after(ProjectionEvent.AndroidAutoChanged(AaLinkState.CONNECTING)).headline)
        val off = analog.after(ProjectionEvent.DashChanged(DashLink.DROPPED)).copy(wifiOff = true, wifiOffLasted = true)
        assertEquals(Headline.WIFI_OFF, off.headline)
    }

    @Test
    fun `a connection that begins over forgets it, and the screen the dash says while authenticating counts`() {
        val dropped = analog.after(ProjectionEvent.DashChanged(DashLink.DROPPED)).after(DashAnalog(false))
        assertFalse(dropped.dashAnalog)
        val connecting = dropped.after(ProjectionEvent.DashRetryDue)
        assertEquals(Headline.STREAMING, connecting.after(ProjectionEvent.DashChanged(DashLink.READY)).headline)
        // The 09 07 comes in the connection's state block, before the dash is ready.
        assertEquals(Headline.DASH_ANALOG, connecting.after(DashAnalog(true)).after(ProjectionEvent.DashChanged(DashLink.READY)).headline)
    }

    @Test
    fun `Desligar takes it away, and a late word after it is not heard`() {
        val stopped = analog.after(ProjectionEvent.Stop)
        assertFalse(stopped.dashAnalog)
        assertEquals(Headline.STOPPING, stopped.headline)
        assertFalse(stopped.after(DashAnalog(true)).dashAnalog)
        assertFalse(Projection().after(DashAnalog(true)).dashAnalog)
    }

    @Test
    fun `the pod mode has no such state, and the card mode has no map to come back`() {
        val pod = Projection(phase = Phase.RUNNING, podMode = true, androidAuto = AaLinkState.ACTIVE, pod = PodLink.READY)
        assertFalse(pod.after(DashAnalog(true)).dashAnalog)
        assertEquals(Headline.POD_READY, pod.after(DashAnalog(true)).headline)
        assertEquals(Headline.CARD, streaming.copy(card = true).after(DashAnalog(true)).headline)
    }

    @Test
    fun `a quick analog and digital does not make the notification blink`() {
        val shown = mutableListOf<Headline>()
        var waiting: (() -> Unit)? = null
        val pacer = HeadlinePacer(250, { _, action -> waiting = action; { if (waiting === action) waiting = null } }, { shown += it })
        pacer.alreadyShown(Headline.STREAMING)
        pacer.offer(analog.headline)
        pacer.offer(analog.after(DashAnalog(false)).headline)
        waiting?.invoke()
        assertEquals(emptyList<Headline>(), shown)
    }
}
