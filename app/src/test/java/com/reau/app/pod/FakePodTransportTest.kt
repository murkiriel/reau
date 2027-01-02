package com.reau.app.pod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fake pod that the session tests lean on has to behave like the facts it was written from. */
class FakePodTransportTest {
    private val clock = VirtualClock()
    private val pod = FakePodTransport(clock)
    private val heard = ArrayList<ByteArray>()
    private val drops = ArrayList<PodDropCause>()
    private var connected = 0
    private var found = 0

    init {
        pod.listener = object : PodTransport.Listener {
            override fun onPodFound() { found++ }
            override fun onConnected() { connected++ }
            override fun onDisconnected(cause: PodDropCause) { drops += cause }
            override fun onWritten(ok: Boolean) = Unit
            override fun onReceived(bytes: ByteArray) { heard += bytes }
        }
    }

    private fun advance(ms: Long) {
        repeat((ms / 10).toInt()) {
            clock.nowMs += 10
            pod.step()
        }
    }

    private fun link() {
        pod.connect()
        advance(400)
    }

    @Test
    fun `a pod that advertises is found by a scan and connected to`() {
        pod.startScan()
        advance(300)
        assertEquals(1, found)
        assertTrue(pod.hasKnownPod)
        link()
        assertEquals(1, connected)
        assertTrue(pod.linked)
    }

    @Test
    fun `a scan that sees nothing is taken and finds no pod, until it sees`() {
        pod.scanSees = false
        pod.startScan()
        advance(300)
        assertEquals(1 to true, pod.scans to pod.scanning)
        pod.ignition()
        advance(300)
        assertEquals(0, found)
        pod.scanSees = true
        pod.startQuietScan()
        advance(300)
        assertEquals(1, found)
    }

    @Test
    fun `a frame with a bad CRC gets a NACK and is not drawn`() {
        link()
        val bad = PodProtocol.status(PodScreen.Status(0x1C, false)).also { it[19] = (it[19].toInt() xor 1).toByte() }
        pod.write(bad)
        advance(50)
        assertEquals(PodReply.Unexpected02, PodProtocol.parse(heard.single()))
        assertEquals(null, pod.screen)
    }

    @Test
    fun `the right PIN is accepted and a wrong one is not`() {
        link()
        pod.write(PodProtocol.showPin())
        advance(50)
        assertTrue(pod.showingPin)
        pod.write(PodProtocol.pin("000000"))
        advance(50)
        assertEquals(PodReply.Auth(false), PodProtocol.parse(heard.last()))
        pod.write(PodProtocol.pin("123456"))
        advance(50)
        assertEquals(PodReply.Auth(true), PodProtocol.parse(heard.last()))
        assertTrue(pod.pairedWith)
        assertFalse(pod.showingPin)
    }

    @Test
    fun `the pod drops the link by itself after 5 seconds without a frame, and advertises again`() {
        link()
        advance(4_500)
        assertTrue(pod.linked)
        advance(1_000)
        assertFalse(pod.linked)
        assertEquals(listOf(PodDropCause.POD), drops)
        assertTrue(pod.advertising)
    }

    @Test
    fun `a frame renews the watchdog`() {
        link()
        repeat(10) {
            advance(1_000)
            pod.write(PodProtocol.pingVersion())
        }
        assertTrue(pod.linked)
    }

    @Test
    fun `a link the phone ended makes the pod silent until the ignition`() {
        link()
        pod.disconnect()
        advance(10)
        assertEquals(listOf(PodDropCause.LOCAL), drops)
        assertFalse(pod.advertising)
        val before = connected
        pod.connect()
        advance(500)
        assertEquals(before, connected)
        pod.ignition()
        pod.connect()
        advance(500)
        assertEquals(before + 1, connected)
    }

    @Test
    fun `told to hold an idle link, the pod does until something is drawn on it`() {
        pod.holdsIdleLink = true
        link()
        pod.write(PodProtocol.pingVersion())
        advance(60_000)
        assertTrue(pod.linked)
        assertEquals("nothing will happen on its own", Long.MAX_VALUE, pod.nextEventMs())
        pod.write(PodProtocol.status(PodScreen.Status(0x1C, false)))
        advance(4_900)
        assertTrue(pod.linked)
        advance(200)
        assertFalse(pod.linked)
        assertEquals(listOf(PodDropCause.POD), drops)
    }

    @Test
    fun `it can be found for a while only, after the ignition and after a link it ends, when told so`() {
        pod.advertisesForMs = 30_000L
        pod.ignition()
        advance(29_900)
        assertTrue(pod.advertising)
        advance(200)
        assertFalse(pod.advertising)
        pod.startScan()
        advance(60_000)
        assertEquals(0, found)
        pod.ignition()
        advance(300)
        assertEquals("by the scan that was on", 1, found)
        link()
        advance(6_000)
        assertFalse("it ended the link", pod.linked)
        assertTrue(pod.advertising)
        advance(30_000)
        assertFalse(pod.advertising)
    }

    @Test
    fun `switched off it is lost a while later, and not found until it is on again`() {
        link()
        pod.ignitionOff(noticedMs = 6_000L)
        advance(5_900)
        assertTrue("the phone has not noticed yet, and the pod's own watchdog is off with it", pod.linked)
        advance(200)
        assertFalse(pod.linked)
        assertEquals(listOf(PodDropCause.OTHER), drops)
        assertFalse(pod.advertising)
        pod.startQuietScan()
        advance(1_000)
        assertEquals(0, found)
        pod.ignition()
        advance(300)
        assertEquals(1, found)
        assertEquals("the light scan is counted apart", 0, pod.scans)
        assertEquals(1, pod.quietScanAts.size)
    }

    @Test
    fun `a connection ended while it was being made does not come up`() {
        pod.connect()
        advance(100)
        pod.disconnect()
        advance(1_000)
        assertEquals(0, connected)
        assertFalse(pod.linked)
    }

    @Test
    fun `a ping is answered with a version and a clock with its ack`() {
        link()
        pod.write(PodProtocol.pingVersion())
        pod.write(PodProtocol.setTime(10, 20))
        advance(50)
        assertEquals(PodReply.Version(1, 2, 1), PodProtocol.parse(heard[0]))
        assertEquals(PodReply.TimeAck, PodProtocol.parse(heard[1]))
    }

    @Test
    fun `the navigation frame is drawn and a call is an overlay that a screen takes off`() {
        link()
        pod.write(PodProtocol.call(PodCallState.RINGING))
        advance(50)
        assertTrue(pod.callOverlay)
        pod.write(PodProtocol.status(PodScreen.Status(0x1C, false)))
        advance(50)
        assertFalse(pod.callOverlay)
        assertFalse(pod.onClock)
    }
}
