package com.reau.app.dash

import com.reau.app.data.RideDiagnostics
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The dash's `09 04` and `09 06` (ride logs of 13/10 to 30/11/2026, measured in the dash's behaviour): a `09 04` is the dash's echo of REau's navigation latch `06 05` (`55` on, mostly in a pair 0.4 to 1 s apart; `AA` off),
 * and a `09 06 55` is a pair 5 to 10 s into the stream. The ride log says each one in every build, REau answers as it always did, and neither is counted as a frame the dash decoded:
 * not in `acks=` of the stats, not in the `dash=` of the stream's line, and not as the first frame of the stream.
 */
class DashSessionPanelNoticesTest {
    @get:Rule val phonePorts = PhonePortsRule()

    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loopback = InetSocketAddress(InetAddress.getLoopbackAddress(), 9)
    private val stats = DashStats()
    private val sock = DashSocket(ctrlDest = loopback, rtpDest = loopback).also { it.stats = stats }
    private val session = DashSession(scope)

    @After
    fun tearDown() {
        sock.close()
        session.disconnect()
        scope.cancel()
        RideDiagnostics.testOnlyReset()
    }

    private fun packet(type: Int, sub: Int, value: Int): ByteArray =
        byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, type.toByte(), sub.toByte(), 0x00, 0x01, value.toByte())

    private fun file(): File = tmp.newFile("ride-panel-notices.log").also { RideDiagnostics.testOnlySetFile(it) }

    private fun lines(file: File, vararg words: String): List<String> {
        RideDiagnostics.logAndWait("ui", "end")
        return file.readLines().filter { line -> words.any { it in line } }
    }

    /** What the socket sent, by command, from the stats line of a window. */
    private fun sent(): String = stats.windowLine(windowMs = 5_000, nowMs = 10_000).substringAfter("tx=").substringBefore(") rx=")

    @Test
    fun `the pair of 09 04 55 is one line and a line that says repeat, and each is answered 06 12`() {
        val f = file()
        session.dispatchIncoming(packet(0x09, 0x04, 0x55), sock)
        session.dispatchIncoming(packet(0x09, 0x04, 0x55), sock)
        val said = lines(f, "dash echoed the navigation latch")
        assertEquals(said.toString(), 2, said.size)
        assertTrue(said[0], "dash echoed the navigation latch on (0904:55), answered 0612:55" in said[0])
        assertFalse(said[0], "repeat" in said[0])
        assertTrue(said[1], "dash echoed the navigation latch on (0904:55) (repeat), answered 0612:55" in said[1])
        val tx = sent()
        assertTrue(tx, tx.endsWith("0612=2"))
    }

    @Test
    fun `a 09 04 AA is the latch off, told and not answered`() {
        val f = file()
        session.dispatchIncoming(packet(0x09, 0x04, 0xAA), sock)
        val said = lines(f, "0904")
        assertEquals(said.toString(), 1, said.size)
        assertTrue(said[0], "dash echoed the navigation latch off (0904:AA)" in said[0])
        assertFalse(said[0], "latch on" in said[0] || "repeat" in said[0])
        val tx = sent()
        assertFalse(tx, "0612" in tx)
    }

    @Test
    fun `a 09 04 of another value right after a 55 is not a repeat of it`() {
        val f = file()
        session.dispatchIncoming(packet(0x09, 0x04, 0x55), sock)
        session.dispatchIncoming(packet(0x09, 0x04, 0xAA), sock)
        val said = lines(f, "0904")
        assertEquals(said.toString(), 2, said.size)
        assertFalse(said[1], "repeat" in said[1])
    }

    @Test
    fun `a 09 06 55 is a line with its number and the time into the stream, answered 06 11`() {
        val f = file()
        session.stateForTest(DashState.READY)
        session.startStreaming()
        session.dispatchIncoming(packet(0x09, 0x06, 0x55), sock)
        session.dispatchIncoming(packet(0x09, 0x06, 0x55), sock)
        val said = lines(f, "notice 09 06 55 #")
        assertEquals(said.toString(), 2, said.size)
        assertTrue(said[0], Regex("""notice 09 06 55 #1, \d+\.\d s into the stream, STREAMING: answered with 06 11""").containsMatchIn(said[0]))
        assertTrue(said[1], "#2" in said[1])
        val tx = sent()
        assertTrue(tx, tx.endsWith("0611=2"))
    }

    @Test
    fun `a 09 06 with another value says its value`() {
        val f = file()
        session.dispatchIncoming(packet(0x09, 0x06, 0xAA), sock)
        val said = lines(f, "0906")
        assertEquals(said.toString(), 1, said.size)
        assertTrue(said[0], "dash sent 0906:AA (unknown value)" in said[0])
        val tx = sent()
        assertFalse(tx, "0611" in tx)
    }

    @Test
    fun `neither notice is a decoded frame, in the count of the session or in the stats`() {
        session.stateForTest(DashState.STREAMING)
        repeat(3) { session.dispatchIncoming(packet(0x09, 0x04, 0x55), sock) }
        repeat(2) { session.dispatchIncoming(packet(0x09, 0x06, 0x55), sock) }
        assertEquals(0L, session.decodedFrameCount)
        assertEquals(0L, stats.totals().acks)
        assertEquals(5L, stats.totals().rx)
        val line = stats.windowLine(5_000, 10_000)
        assertTrue(line, " acks=0 " in line)
    }

    @Test
    fun `a 09 04 while streaming does not take the first frame or say the dash is showing the video`() {
        val f = file()
        session.stateForTest(DashState.READY)
        session.startStreaming()
        session.dispatchIncoming(packet(0x09, 0x04, 0x55), sock)
        session.dispatchIncoming(packet(0x09, 0x04, 0x55), sock)
        assertFalse("a stop notice is not a first frame", session.firstFrameConfirmed)
        assertTrue(lines(f, "first frame confirmed", "DECODED").isEmpty())
    }

    @Test
    fun `a 09 06 55 while streaming writes no first-frame line, the pace still takes it as the dash being alive`() {
        val f = file()
        session.stateForTest(DashState.READY)
        session.startStreaming()
        session.dispatchIncoming(packet(0x09, 0x06, 0x55), sock)
        assertTrue("the pace and the first-ack watch wait for it, as before", session.firstFrameConfirmed)
        assertTrue(lines(f, "first frame confirmed").isEmpty())
    }

    @Test
    fun `a 09 04 55 is not handed on with the telemetry, one of another value is`() = runBlocking {
        val seen = mutableListOf<ByteArray>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) { session.telemetry.collect { seen += it.raw } }
        session.dispatchIncoming(packet(0x09, 0x04, 0x55), sock)
        session.dispatchIncoming(packet(0x09, 0x04, 0xAA), sock)
        yield()
        job.cancel()
        assertEquals(listOf(0xAA), seen.map { it.first().toInt() and 0xFF })
    }
}
