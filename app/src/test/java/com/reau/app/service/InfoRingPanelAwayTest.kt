package com.reau.app.service

import com.reau.app.weather.RingFrame
import com.reau.app.weather.RingIcon
import com.reau.app.weather.RingKind
import com.reau.app.weather.RingPage
import com.reau.app.weather.RingTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** With the dash away for long the info ring counts as not shown, so its GPS is given back: the decision, with the clock given from outside. */
class InfoRingPanelAwayTest {
    private val running = Projection(phase = Phase.RUNNING)

    private fun seen(state: Projection, nowMs: Long, sinceStartMs: Long = nowMs) =
        InfoRingPanel.sees(ScreenKeepPanel.absentMs(state, nowMs, sinceStartMs))

    @Test
    fun `a short drop of the dash's Wi-Fi changes nothing, and a minute away takes the ring off`() {
        val dropped = running.copy(dash = DashLink.DROPPED, dashWasReady = true, dashGoneAtMs = 500_000L)
        assertTrue(seen(dropped, nowMs = 500_000L))
        assertTrue(seen(dropped, nowMs = 559_999L))
        assertEquals(false, seen(dropped, nowMs = 560_000L))
        assertEquals("being tried again, still away", false, seen(dropped.copy(dash = DashLink.CONNECTING), nowMs = 900_000L))
    }

    @Test
    fun `a dash never seen counts from the start of the projection`() {
        val searching = running.copy(dash = DashLink.CONNECTING)
        assertTrue(seen(searching, nowMs = 1_000_000L, sinceStartMs = 59_999L))
        assertEquals(false, seen(searching, nowMs = 1_000_000L, sinceStartMs = 60_000L))
    }

    @Test
    fun `the dash back, or its network back, brings the ring back however long it was away`() {
        assertTrue(seen(running.copy(dash = DashLink.READY, dashWasReady = true), nowMs = 9_000_000L))
        assertTrue("the drop's instant is cleared when the network returns", seen(running.copy(dash = DashLink.CONNECTING, dashWasReady = true), nowMs = 9_000_000L))
    }

    @Test
    fun `with the network server, or no projection running, there is no dash to miss`() {
        assertTrue(seen(running.copy(networkServer = true), nowMs = 9_000_000L))
        assertTrue(seen(Projection(), nowMs = 9_000_000L))
    }

    @Test
    fun `the ring's loop gives the GPS back with the dash away and makes a picture at once when it returns`() {
        var gpsStops = 0
        var made = 0
        val loop = InfoRingFeed.Loop(ticksPerLook = 20, stopGps = { gpsStops++ }, warn = {})
        val frame = RingFrame(RingPage(RingKind.SKY, 1, RingIcon.CLEAR, RingTone.NONE, emptyList()), stale = false, night = false)
        val look = { absentMs: Long? ->
            loop.step(InfoRingFeed.shown(true, dashRingVisible = true) && InfoRingPanel.sees(absentMs)) {
                made++
                frame
            }
        }
        assertNotNull(look(null))
        assertNotNull(look(30_000L))
        assertEquals(0, gpsStops)
        assertNull(look(60_000L))
        assertEquals(1, gpsStops)
        assertNotNull(look(null))
        assertEquals("the first look and the first after the dash came back", 2, made)
    }

    @Test
    fun `the service gives the sides the machine's state and the ring's loop asks it`() {
        val live = source("service/LiveSides.kt")
        assertTrue("InfoRingPanel.sees(ScreenKeepPanel.absentNowMs(projectionState()," in live)
        assertTrue("ring.step(started && seen && InfoRingFeed.shown(ringWanted, session.infoVisible))" in live)
        assertTrue("override fun watchProjection(state: () -> Projection) {\n        projectionState = state\n" in live)
        assertTrue("sides?.watchProjection { controller.state }" in source("service/ProjectionService.kt"))
    }

    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()
}
