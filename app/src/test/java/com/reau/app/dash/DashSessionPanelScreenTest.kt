package com.reau.app.dash

import com.reau.app.dash.protocol.TelemetryEvent
import com.reau.app.data.RideDiagnostics
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The dash's `09 07` reaches the ride log and the owner of the video ([PanelScreenWatch]): inside the state block of a connection (`0F04 0907 0908 0303 …`) and alone, at each
 * change; the packet still goes on to the telemetry as before, a failure of the owner never ends the receive loop, and a connection that begins over, or ends, tells that nothing is
 * known of the new one.
 */
class DashSessionPanelScreenTest {
    @get:Rule val phonePorts = PhonePortsRule()

    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var sock: DashSocket? = null
    private var session: DashSession? = null

    @After
    fun tearDown() {
        sock?.close()
        session?.disconnect()
        scope.cancel()
        RideDiagnostics.testOnlyReset()
    }

    private fun tlv(type: Int, sub: Int, value: ByteArray) =
        byteArrayOf(type.toByte(), sub.toByte(), ((value.size shr 8) and 0xFF).toByte(), (value.size and 0xFF).toByte()) + value

    private fun packet(vararg tlvs: ByteArray): ByteArray = byteArrayOf(0x00, 0x00, 0x00, tlvs.size.toByte(), 0x00, 0x00, 0x00, 0x00) + tlvs.reduce { a, b -> a + b }

    private val analog = packet(tlv(0x09, 0x07, byteArrayOf(0x55)))
    private val digital = packet(tlv(0x09, 0x07, byteArrayOf(0xAA.toByte())))

    private fun open(): Triple<DashSession, DashSocket, File> {
        val file = tmp.newFile("ride-panel-screen.log")
        RideDiagnostics.testOnlySetFile(file)
        val s = DashSession(scope).also { session = it }
        val socket = DashSocket().also { sock = it }
        return Triple(s, socket, file)
    }

    private fun lines(file: File): List<String> {
        RideDiagnostics.logAndWait("ui", "end")
        return file.readLines().filter { "dash screen:" in it }
    }

    @Test
    fun `a 09 07 alone tells the owner and writes the line, and still goes on to the telemetry`() = runBlocking {
        val (s, socket, file) = open()
        val told = mutableListOf<PanelScreen?>()
        s.onPanelScreen = { told += it }
        val events = mutableListOf<TelemetryEvent>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) { s.telemetry.collect { events.add(it) } }
        s.dispatchIncoming(analog, socket)
        s.dispatchIncoming(digital, socket)
        yield()
        job.cancel()
        assertEquals(listOf(PanelScreen.ANALOG, PanelScreen.DIGITAL), told)
        assertEquals(listOf(0x09 to 0x07, 0x09 to 0x07), events.map { it.type to it.sub })
        val said = lines(file)
        assertEquals(said.toString(), 2, said.size)
        assertTrue(said[0], said[0].endsWith("dash screen: analog (no video)"))
        assertTrue(said[1], "dash screen: digital (video), after " in said[1] && said[1].endsWith(" s of analog"))
    }

    @Test
    fun `the state block of a connection carries the 09 07 among the others, and it counts`() {
        val (s, socket, file) = open()
        val told = mutableListOf<PanelScreen?>()
        s.onPanelScreen = { told += it }
        val block = packet(
            tlv(0x0F, 0x04, byteArrayOf(0x55)), tlv(0x09, 0x07, byteArrayOf(0x55)), tlv(0x09, 0x08, byteArrayOf(0x55)),
            tlv(0x03, 0x03, byteArrayOf(0x01, 0x02)),
        )
        s.dispatchIncoming(block, socket)
        assertEquals("a connection that opens already analog is told so", listOf(PanelScreen.ANALOG), told)
        assertEquals(1, lines(file).size)
    }

    @Test
    fun `the same value again says nothing, and a new connection tells it again after telling that nothing is known`() {
        val (s, socket, file) = open()
        val told = mutableListOf<PanelScreen?>()
        s.onPanelScreen = { told += it }
        s.dispatchIncoming(analog, socket)
        s.dispatchIncoming(analog, socket)
        assertEquals(listOf<PanelScreen?>(PanelScreen.ANALOG), told)
        s.beginAuthState(null)
        assertEquals("the new connection knows nothing of the dash's screen", listOf(PanelScreen.ANALOG, null), told)
        s.dispatchIncoming(analog, socket)
        assertEquals(listOf(PanelScreen.ANALOG, null, PanelScreen.ANALOG), told)
        assertEquals(2, lines(file).size)
    }

    @Test
    fun `the end of the session tells the owner that nothing is known`() {
        val (s, socket, _) = open()
        val told = mutableListOf<PanelScreen?>()
        s.onPanelScreen = { told += it }
        s.dispatchIncoming(analog, socket)
        s.disconnect()
        assertEquals(listOf(PanelScreen.ANALOG, null), told)
    }

    @Test
    fun `a value that is not 55 or AA, or a 09 07 that is not one byte, tells the owner nothing`() {
        val (s, socket, file) = open()
        val told = mutableListOf<PanelScreen?>()
        s.onPanelScreen = { told += it }
        s.dispatchIncoming(packet(tlv(0x09, 0x07, byteArrayOf(0x12))), socket)
        s.dispatchIncoming(packet(tlv(0x09, 0x07, byteArrayOf(0x55, 0x55))), socket)
        s.dispatchIncoming(packet(tlv(0x0C, 0x07, byteArrayOf(0x55))), socket)
        assertEquals(emptyList<PanelScreen?>(), told)
        assertEquals("only the strange value has a line", 1, lines(file).size)
    }

    @Test
    fun `a failure of the owner never stops the telemetry or the packets after`() = runBlocking {
        val (s, socket, _) = open()
        s.onPanelScreen = { error("no owner") }
        val events = mutableListOf<TelemetryEvent>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) { s.telemetry.collect { events.add(it) } }
        s.dispatchIncoming(analog, socket)
        s.dispatchIncoming(packet(tlv(0x0C, 0x02, byteArrayOf(0x11))), socket)
        yield()
        job.cancel()
        assertEquals(listOf(0x09, 0x0C), events.map { it.type })
    }

    @Test
    fun `with the video withheld the first-ack watch is told not to wait, and a stream that starts again does not wait either`() {
        val (s, _, _) = open()
        assertTrue("before: it waits for a frame", !s.firstFrameConfirmed)
        s.videoWithheldByPanel(true)
        assertTrue("the dash is analog: no frame is to be waited for", s.firstFrameConfirmed)
        s.videoWithheldByPanel(false)
        assertTrue("and after the video is back it is not asked for a first ack either", s.firstFrameConfirmed)
    }
}
