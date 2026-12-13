package com.reau.app.web

import com.reau.app.aa.PhoneTouch
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The web server with the pod's picture: the page is told the size, the strokes are read in it and the log says what is served. And the dash's server, with no picture of its own, as it always was:
 * the same words to the page, the same log, the same touch.
 */
class WebBridgePodPictureTest {
    private class FakeSource : WebVideoSource {
        var starts = 0
        override fun start(): Boolean { starts++; return true }
        override fun stop() = Unit
        override fun requestKeyFrame() = Unit
    }

    private val touches = CopyOnWriteArrayList<PhoneTouch.Sent>()
    private val logs = CopyOnWriteArrayList<String>()
    private val clients = mutableListOf<WsTestClient>()
    private val bridges = mutableListOf<WebBridge>()
    private val source = FakeSource()

    private fun ports() = ServerSocket(0).use { it.localPort }.let { it..minOf(it + 9, 65_535) }

    private fun bridge(picture: (() -> WebPicture?)?): WebBridge {
        val network = WebBridge.Network(ports(), allowed = { true }, thePhone = { false })
        val env = if (picture == null) {
            WebBridge.Env(page = { ByteArray(0) }, video = { source }, sendTouch = { touches += it }, delayer = { _, _ -> {} }, log = { logs += it }, network = network)
        } else {
            WebBridge.Env(page = { ByteArray(0) }, video = { source }, sendTouch = { touches += it }, delayer = { _, _ -> {} }, log = { logs += it }, network = network, picture = picture)
        }
        return WebBridge(env).also { bridges += it }
    }

    @After
    fun tearDown() {
        clients.forEach { runCatching { it.socket.close() } }
        bridges.forEach { runCatching { it.release() } }
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (WebViewers.tellingsInFlight.get() != 0 && System.nanoTime() < until) Thread.sleep(10)
        WebAccess.clear()
    }

    private fun join(): WsTestClient {
        val access = checkNotNull(WebAccess.state.value)
        return WsTestClient(access.port).also { clients += it }.also { assertTrue(it.upgrade(access.pin).startsWith("HTTP/1.1 101")) }
    }

    /** The server reads a browser's frames in order: the answer to a ping is behind everything sent before it. */
    private fun handledUpTo(c: WsTestClient) {
        repeat(MAX_FRAMES) {
            val frame = checkNotNull(c.frame()) { "the connection ended before the ping was answered" }
            if (frame.first == WebSocketCodec.PONG) return
        }
        error("no answer to the ping")
    }

    @Test
    fun `a viewer of the pod's server is told the size of the picture with the state, and the log says what is served`() {
        val shown = WebPicture.forPod(720, 1228)
        val b = bridge { shown }
        b.apply(webView = true, webTouch = true)
        assertTrue("the log says the size and the pace once the server listens: $logs", shown.serverLine() in logs)
        val c = join()
        assertEquals("{\"state\":\"off\",\"touch\":true,\"w\":576,\"h\":976}", c.text())
        b.androidAutoChanged(active = true)
        assertEquals("{\"state\":\"live\",\"touch\":true,\"w\":576,\"h\":976}", c.text())
    }

    @Test
    fun `the touch of the pod's browser is read in the pod's picture and goes out as it was read`() {
        val b = bridge { WebPicture.forPod(720, 1228) }
        b.apply(webView = true, webTouch = true)
        val c = join()
        c.text()
        c.sendText("{\"a\":\"d\",\"x\":570,\"y\":900}")
        c.sendText("{\"a\":\"u\",\"x\":570,\"y\":900}")
        c.sendText("{\"a\":\"d\",\"x\":700,\"y\":10}")
        c.sendFrame(WebSocketCodec.PING, byteArrayOf(1))
        handledUpTo(c)
        assertEquals(listOf(PhoneTouch.Sent(PhoneTouch.Action.DOWN, 570, 900), PhoneTouch.Sent(PhoneTouch.Action.UP, 570, 900)), touches.toList())
    }

    @Test
    fun `the dash's server says no size to the page, writes no line of the pod's and reads the 800x480`() {
        for (made in listOf(bridge(null), bridge { null })) {
            logs.clear()
            made.apply(webView = true, webTouch = true)
            assertFalse("no line of what is served: $logs", logs.any { "serves" in it })
            val c = join()
            assertEquals("{\"state\":\"off\",\"touch\":true}", c.text())
            c.sendText("{\"a\":\"d\",\"x\":799,\"y\":479}")
            c.sendText("{\"a\":\"u\",\"x\":799,\"y\":479}")
            c.sendText("{\"a\":\"d\",\"x\":800,\"y\":1}")
            c.sendFrame(WebSocketCodec.PING, byteArrayOf(1))
            handledUpTo(c)
            assertNotNull(touches.firstOrNull())
            assertEquals(2, touches.size)
            touches.clear()
            made.release()
        }
    }

    private companion object {
        const val MAX_FRAMES = 50
    }
}
