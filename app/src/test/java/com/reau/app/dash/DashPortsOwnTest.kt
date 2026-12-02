package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The dash's port held by REau's own link that has not let go yet is not "another app" (report of 02/12/2026: five starts 0.1 to 0.2 s after a stop were
 * told the port was taken, and the first one was REau's own socket, still closing). The bind and the clock are given in, so no real port or time is used.
 */
class DashPortsOwnTest {
    private class Scene(var heldUntilMs: Long, var ownMayHold: Boolean) {
        var now = 0L
        val said = mutableListOf<String>()
        val binds = mutableListOf<Int>()
        val bind: (Int) -> String? = { port ->
            binds += port
            if (port == DashPorts.DASH_RX_PORT && now < heldUntilMs) "BindException: bind failed: EADDRINUSE (Address already in use)" else null
        }
        val sleep: (Long) -> Unit = { now += it }

        fun state(waitMs: Long = 2_000) =
            DashPorts.receivePortState(said::add, { ownMayHold }, waitMs, bind, { now }, sleep, { "dash sockets open now: 2, last closed 40 ms ago" })
    }

    @Test
    fun `a free port is free at once and nothing is said`() {
        val scene = Scene(heldUntilMs = 0, ownMayHold = true)
        assertEquals(DashPorts.PortState.FREE, scene.state())
        assertTrue(scene.said.isEmpty())
        assertEquals("one bind, no wait", listOf(DashPorts.DASH_RX_PORT), scene.binds)
        assertEquals(0L, scene.now)
    }

    @Test
    fun `a port REau's own link lets go of within the wait is free, and the log says how long it took`() {
        val scene = Scene(heldUntilMs = 300, ownMayHold = true)
        assertEquals(DashPorts.PortState.FREE, scene.state())
        assertEquals(1, scene.said.size)
        assertTrue(scene.said[0], scene.said[0].contains("REau's own") && scene.said[0].contains("ms"))
        assertTrue("the count of open sockets is in the line: ${scene.said[0]}", scene.said[0].contains("open now: 2"))
        assertTrue("waited about 300 ms: ${scene.now}", scene.now in 300L..400L)
    }

    @Test
    fun `a port held for good while REau's own link may hold it is the own link's and not another app's`() {
        val scene = Scene(heldUntilMs = Long.MAX_VALUE, ownMayHold = true)
        assertEquals(DashPorts.PortState.OWN, scene.state(waitMs = 1_000))
        assertTrue("it waited the whole limit: ${scene.now}", scene.now >= 1_000)
        assertFalse("not told as another app: ${scene.said}", scene.said.any { it.contains("another") })
        assertTrue("the count of open sockets and the last close are in the line: ${scene.said}", scene.said.single().contains("open now: 2, last closed 40 ms ago"))
    }

    @Test
    fun `a port held while REau's own link cannot hold it is another app's, with no wait and the old line`() {
        val scene = Scene(heldUntilMs = Long.MAX_VALUE, ownMayHold = false)
        assertEquals(DashPorts.PortState.TAKEN, scene.state())
        assertEquals("no wait for another app", 0L, scene.now)
        assertEquals(1, scene.said.size)
        assertTrue(scene.said[0], scene.said[0].startsWith("could not bind UDP 2002 ("))
        assertTrue(scene.said[0], scene.said[0].contains("UDP 2000"))
    }

    @Test
    fun `the own link is told apart from another app by the sockets it has open and has just closed`() {
        assertTrue("open now", DashSocket.ownMayHoldPort(open = 1, lastClosed = 0, now = 10_000, graceMs = 3_000))
        assertTrue("closed a moment ago", DashSocket.ownMayHoldPort(open = 0, lastClosed = 9_000, now = 10_000, graceMs = 3_000))
        assertFalse("closed long ago", DashSocket.ownMayHoldPort(open = 0, lastClosed = 5_000, now = 10_000, graceMs = 3_000))
        assertFalse("never opened", DashSocket.ownMayHoldPort(open = 0, lastClosed = 0, now = 10_000, graceMs = 3_000))
    }

    @Test
    fun `the note of the own sockets says how many are open and how long ago the last closed`() {
        assertEquals("dash sockets open now: 1, last closed 250 ms ago", DashSocket.ownHoldNote(open = 1, lastClosed = 9_750, now = 10_000))
        assertEquals("dash sockets open now: 0, none closed yet", DashSocket.ownHoldNote(open = 0, lastClosed = 0, now = 10_000))
    }
}
