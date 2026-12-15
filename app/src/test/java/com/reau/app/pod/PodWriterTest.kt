package com.reau.app.pod

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The single writer by itself: its order, its gap, its one-in-flight rule and what it does with a frame that failed. */
class PodWriterTest {
    private class Stub : PodTransport {
        override var listener: PodTransport.Listener? = null
        override val hasKnownPod = true
        val written = ArrayList<ByteArray>()
        var accept = true
        override fun startScan() = Unit
        override fun stopScan() = Unit
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun write(frame: ByteArray): Boolean {
            if (accept) written += frame
            return accept
        }
    }

    private val transport = Stub()
    private val writer = PodWriter(transport)
    private fun frame(n: Int) = PodProtocol.seal(byteArrayOf(0x30, n.toByte()))

    @Test
    fun `control frames go first, in order, then the screen`() {
        writer.setScreen(frame(9))
        writer.queue(frame(1))
        writer.queue(frame(2))
        var now = 0L
        repeat(3) {
            assertTrue(writer.pump(now))
            assertTrue(writer.onWritten(true, now))
            now += PodWriter.MIN_GAP_MS
        }
        assertEquals(listOf(1, 2, 9), transport.written.map { it[1].toInt() })
        assertFalse(writer.hasPending)
    }

    @Test
    fun `a newer screen replaces one that was not written`() {
        writer.setScreen(frame(1))
        writer.setScreen(frame(2))
        writer.pump(0)
        assertEquals(listOf(2), transport.written.map { it[1].toInt() })
        writer.setScreen(null)
        assertFalse(writer.screenWaits)
    }

    @Test
    fun `the counts of the stats line - screens written, replaced before they were written, refused, and writes that failed`() {
        writer.setScreen(frame(1))
        writer.setScreen(frame(2))
        assertEquals("a screen taken by a newer one is counted", 1, writer.screensReplaced)
        writer.setScreen(null)
        assertEquals("taking it back is not a replacement", 1, writer.screensReplaced)
        writer.setScreen(frame(3))
        writer.pump(0)
        writer.onWritten(true, 0)
        assertEquals(1, writer.screensWritten)
        writer.queue(frame(9))
        writer.pump(100)
        writer.onWritten(true, 100)
        assertEquals("a control frame is not a screen", 1, writer.screensWritten)
        writer.setScreen(frame(4))
        writer.pump(200)
        writer.onWritten(false, 200)
        assertEquals("a write that failed is not a frame sent", 1, writer.screensWritten)
        assertEquals(1, writer.failuresTotal)
        writer.pump(400)
        writer.onWritten(true, 400)
        assertEquals(2, writer.screensWritten)
        assertEquals("the total stays, though the run of failures starts over", 1, writer.failuresTotal)
        assertEquals(0, writer.failures)
        writer.queue(byteArrayOf(0x20, 1, 2))
        writer.pump(600)
        assertEquals("a frame the guard refused", 1, writer.refused)
    }

    @Test
    fun `nothing starts while a write is in flight`() {
        writer.queue(frame(1))
        writer.queue(frame(2))
        writer.pump(0)
        writer.pump(1_000)
        assertEquals(1, transport.written.size)
        assertEquals(0L, writer.inFlightSinceMs)
        writer.onWritten(true, 1_000)
        writer.pump(1_080)
        assertEquals(2, transport.written.size)
    }

    @Test
    fun `the gap of 80 ms counts from the end of the write before, to the millisecond`() {
        writer.queue(frame(1))
        writer.queue(frame(2))
        writer.pump(100)
        writer.onWritten(true, 150)
        writer.pump(229)
        assertEquals(1, transport.written.size)
        assertEquals(230L, writer.nextStartMs)
        writer.pump(230)
        assertEquals(2, transport.written.size)
    }

    @Test
    fun `a write that failed also starts the gap`() {
        writer.queue(frame(1))
        writer.pump(100)
        writer.onWritten(false, 120)
        writer.pump(199)
        assertEquals(1, transport.written.size)
        writer.pump(200)
        assertEquals(2, transport.written.size)
    }

    @Test
    fun `a screen forgotten while its write is in flight is not brought back when it ends`() {
        writer.setScreen(frame(1))
        writer.pump(0)
        writer.forgetScreen()
        writer.onWritten(true, 10)
        assertEquals(null, writer.lastScreen)
        writer.setScreen(frame(2))
        writer.pump(100)
        writer.onWritten(true, 110)
        assertArrayEquals(frame(2), writer.lastScreen)
    }

    @Test
    fun `the first write has no gap to wait`() {
        writer.queue(frame(1))
        assertEquals(0L, writer.nextStartMs)
        writer.pump(0)
        assertEquals(1, transport.written.size)
        assertEquals(PodWriter.NEVER, writer.nextStartMs)
    }

    @Test
    fun `a failed control frame goes back to the front, a failed screen only if no newer one waits`() {
        writer.queue(frame(1))
        writer.queue(frame(2))
        writer.pump(0)
        assertTrue(writer.onWritten(false, 10))
        assertEquals(1, writer.failures)
        writer.pump(100)
        assertArrayEquals(frame(1), transport.written[1])
        writer.onWritten(true, 110)
        assertEquals(0, writer.failures)
        writer.pump(200)
        writer.onWritten(true, 210)
        writer.setScreen(frame(5))
        writer.pump(300)
        writer.setScreen(frame(6))
        writer.onWritten(false, 310)
        writer.pump(400)
        assertArrayEquals(frame(6), transport.written.last())
    }

    @Test
    fun `a write the transport refuses is a failure and is not left in flight`() {
        transport.accept = false
        writer.queue(frame(1))
        assertFalse(writer.pump(0))
        assertEquals(1, writer.failures)
        assertEquals(PodWriter.NEVER, writer.inFlightSinceMs)
        transport.accept = true
        assertTrue(writer.pump(100))
        assertEquals(1, transport.written.size)
    }

    @Test
    fun `a callback for a write that was not started is ignored`() {
        assertFalse(writer.onWritten(true, 0))
        assertFalse(writer.onWritten(false, 0))
        assertEquals(0, writer.failures)
        assertEquals(PodWriter.NEVER, writer.lastOkMs)
    }

    @Test
    fun `the last good write and the last screen are remembered, and the last screen survives a clear`() {
        writer.setScreen(frame(7))
        writer.pump(50)
        writer.onWritten(true, 60)
        assertEquals(60L, writer.lastOkMs)
        assertEquals(50L, writer.lastScreenStartMs)
        assertArrayEquals(frame(7), writer.lastScreen)
        writer.clear()
        assertArrayEquals(frame(7), writer.lastScreen)
        writer.forgetScreen()
        assertEquals(null, writer.lastScreen)
        assertEquals(PodWriter.NEVER, writer.lastScreenStartMs)
    }

    @Test
    fun `clearing drops everything waiting and in flight`() {
        writer.queue(frame(1))
        writer.queue(frame(2))
        writer.setScreen(frame(3))
        writer.pump(0)
        writer.onWritten(true, 5)
        writer.clear()
        assertTrue(writer.idle)
        assertFalse(writer.hasPending)
        assertEquals(PodWriter.NEVER, writer.inFlightSinceMs)
        writer.queue(frame(4))
        writer.pump(10)
        assertEquals("a new link has no gap to wait", 2, transport.written.size)
        assertArrayEquals(frame(4), transport.written[1])
    }

    @Test
    fun `the last frame goes again as what it was, a screen as the screen and a control frame as a control frame`() {
        writer.setScreen(frame(1))
        writer.pump(0)
        writer.onWritten(true, 5)
        writer.resendLast()
        assertTrue(writer.screenWaits)
        writer.pump(100)
        writer.onWritten(true, 105)
        assertFalse(writer.screenWaits)
        writer.queue(frame(2))
        writer.pump(200)
        writer.onWritten(true, 205)
        writer.resendLast()
        assertFalse("a control frame is not a screen", writer.screenWaits)
        assertTrue(writer.hasPending)
        writer.pump(300)
        assertArrayEquals(frame(2), transport.written.last())
    }

    @Test
    fun `sending the last frame again`() {
        writer.queue(frame(1))
        writer.pump(0)
        writer.onWritten(true, 5)
        writer.resendLast()
        writer.pump(100)
        assertArrayEquals(frame(1), transport.written[1])
        writer.clear()
        writer.resendLast()
        assertTrue(writer.idle)
    }
}
