package com.reau.app.web

import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The server's restart as one step and its release as an end ([WebBridge.restart], [WebBridge.release]): a step queued before the end of the projection (the pod's plan B) never brings the server up again, and the
 * rider's switch that went off in the meantime is not undone.
 */
class WebBridgeRestartTest {
    private val events = CopyOnWriteArrayList<String>()
    private val bridges = mutableListOf<WebBridge>()
    private val clients = mutableListOf<WsTestClient>()

    private class Source(val events: MutableList<String>) : WebVideoSource {
        override fun start(): Boolean { events += "video start"; return true }
        override fun stop() { events += "video stop" }
        override fun requestKeyFrame() = Unit
    }

    private fun ports() = ServerSocket(0).use { it.localPort }.let { it..minOf(it + 9, 65_535) }

    private fun bridge(): WebBridge = WebBridge(
        WebBridge.Env(
            page = { ByteArray(0) }, video = { Source(events) }, sendTouch = {}, delayer = { _, _ -> {} },
            log = { events += it },
            network = WebBridge.Network(ports(), allowed = { true }, thePhone = { false }),
        ),
    ).also { bridges += it }

    @After
    fun tearDown() {
        clients.forEach { runCatching { it.socket.close() } }
        bridges.forEach { runCatching { it.release() } }
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (WebViewers.tellingsInFlight.get() != 0 && System.nanoTime() < until) Thread.sleep(10)
        WebAccess.clear()
    }

    private fun up(b: WebBridge): WebAccess.Access {
        b.apply(webView = true, webTouch = true)
        return checkNotNull(WebAccess.state.value)
    }

    @Test
    fun `a server that is up is brought down and up again with a new PIN, and the step in the gap runs with nothing up`() {
        val b = bridge()
        val first = up(b)
        var portOpenInTheGap = true
        val restarted = b.restart {
            events += "gap"
            // Nothing is up in the gap: the screen shows no server, and the old port is closed.
            portOpenInTheGap = WebAccess.state.value != null
        }
        assertTrue(restarted)
        assertFalse("in the gap the screen shows no server", portOpenInTheGap)
        val second = checkNotNull(WebAccess.state.value)
        assertNotEquals("a new PIN, the browsers out", first.pin, second.pin)
        assertEquals("the gap is once, between the stop and the start", 1, events.count { it == "gap" })
        val serverOn = events.indices.filter { events[it].startsWith("web: server on port") }
        assertEquals("the server was up twice", 2, serverOn.size)
        assertTrue("the gap is between the two", events.indexOf("gap") in serverOn[0]..serverOn[1])
    }

    @Test
    fun `the browsers are put out by the restart`() {
        val b = bridge()
        val access = up(b)
        val c = WsTestClient(access.port).also { clients += it }
        assertTrue(c.upgrade(access.pin).startsWith("HTTP/1.1 101"))
        c.text()
        b.restart()
        // The connection is closed by the server: the next read ends.
        var ended = false
        repeat(50) { if (!ended && c.frame() == null) ended = true }
        assertTrue("the browser was put out", ended)
    }

    @Test
    fun `a server the rider switched off is not brought up by the restart, and the step still runs`() {
        val b = bridge()
        up(b)
        b.apply(webView = false, webTouch = true)
        var ran = 0
        assertFalse(b.restart { ran++ })
        assertEquals("what the step changes is in place for the next start", 1, ran)
        assertNull("nothing is on the screen", WebAccess.state.value)
        assertEquals(1, events.count { it.startsWith("web: server on port") })
    }

    @Test
    fun `the switch cannot be turned off in the middle of the restart, and what comes after it is the rider's`() {
        val b = bridge()
        up(b)
        val inGap = CountDownLatch(1)
        val letGo = CountDownLatch(1)
        val offer = Thread {
            inGap.await()
            b.apply(webView = false, webTouch = true)
            events += "switched off"
        }.apply { isDaemon = true; start() }
        val restarting = Thread {
            b.restart {
                inGap.countDown()
                // The switch is waiting for the lock all this time.
                letGo.await(300, TimeUnit.MILLISECONDS)
                events += "gap ends"
            }
        }.apply { isDaemon = true; start() }
        restarting.join(30_000)
        offer.join(30_000)
        assertTrue("the restart ended before the switch was taken", events.indexOf("gap ends") < events.indexOf("switched off"))
        assertNull("the rider's off is what is left", WebAccess.state.value)
    }

    @Test
    fun `after release nothing brings the server up - not apply, not restart - and the step of the gap does not run`() {
        val b = bridge()
        up(b)
        b.release()
        assertNull(WebAccess.state.value)
        events.clear()
        b.apply(webView = true, webTouch = true)
        assertNull("apply after the end starts nothing", WebAccess.state.value)
        var ran = false
        assertFalse(b.restart { ran = true })
        assertFalse("no step after the end", ran)
        assertNull(WebAccess.state.value)
        assertTrue("no server was made: $events", events.none { it.startsWith("web: server on port") })
        assertEquals("a release twice is harmless", Unit, b.release())
    }

    @Test
    fun `the restart with no server up and none asked for starts nothing`() {
        val b = bridge()
        assertFalse(b.restart())
        assertNull(WebAccess.state.value)
        assertNotNull(b)
    }
}
