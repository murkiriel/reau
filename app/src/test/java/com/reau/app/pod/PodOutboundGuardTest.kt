package com.reau.app.pod

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nothing leaves for the pod that starts with a byte of the channel that updates its software, or that is not a whole sealed frame. */
class PodOutboundGuardTest {
    private val allowed = setOf(0x03, 0x10, 0x20, 0x21, 0x30, 0x40, 0x50)

    private class Stub : PodTransport {
        override var listener: PodTransport.Listener? = null
        override val hasKnownPod = true
        val written = ArrayList<ByteArray>()
        override fun startScan() = Unit
        override fun stopScan() = Unit
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun write(frame: ByteArray): Boolean {
            written += frame
            return true
        }
    }

    private fun sealed(opcode: Int, vararg rest: Int): ByteArray = PodProtocol.seal(byteArrayOf(opcode.toByte(), *rest.map { it.toByte() }.toByteArray()))

    @Test
    fun `the allowed first bytes are the seven the protocol uses`() {
        assertEquals(allowed, PodProtocol.OUTBOUND_OPCODES)
    }

    @Test
    fun `every first byte from 00 to FF is sendable only when it is one of the seven, whatever follows`() {
        val random = java.util.Random(1211)
        var checked = 0
        for (op in 0..255) {
            repeat(8) {
                val rest = IntArray(17) { random.nextInt(256) }
                val frame = sealed(op, *rest)
                assertEquals("op $op", op in allowed, PodProtocol.isSendable(frame))
                checked++
            }
        }
        assertEquals(2048, checked)
    }

    @Test
    fun `the update channel is refused in every form`() {
        for (op in listOf(0x02) + (0x04..0x0A)) {
            assertFalse("op $op", PodProtocol.isSendable(sealed(op)))
            assertFalse("op $op with data", PodProtocol.isSendable(sealed(op, 1, 2, 3)))
        }
    }

    @Test
    fun `a first byte of the update channel in any other place is no reason to refuse`() {
        val values = listOf(0x02) + (0x04..0x0A)
        for (v in values) {
            val nav = PodProtocol.nav(PodScreen.Nav(v, PodDistance(v, PodUnit.METERS), 0, false, v, PodBottom.None))
            assertTrue("icon, distance and small arrow $v", PodProtocol.isSendable(nav))
            assertTrue("PIN digits", PodProtocol.isSendable(PodProtocol.setTime(v, v)))
        }
        // A CRC byte may be 02 or 0A too: find frames where it is.
        var crcHigh = 0
        for (distance in 0..4_000) {
            val f = PodProtocol.nav(PodScreen.Nav(0x14, PodDistance(distance, PodUnit.METERS), 0, false, 0xFF, PodBottom.None))
            val tail = listOf(f[18].toInt() and 0xFF, f[19].toInt() and 0xFF)
            if (tail.any { it == 0x02 || it in 0x04..0x0A }) {
                crcHigh++
                assertTrue(PodProtocol.isSendable(f))
            }
        }
        assertTrue("there were such frames: $crcHigh", crcHigh > 20)
    }

    @Test
    fun `a frame of the wrong size or with a wrong CRC is refused, even with an allowed first byte`() {
        val good = PodProtocol.pingVersion()
        assertTrue(PodProtocol.isSendable(good))
        assertFalse(PodProtocol.isSendable(good.copyOf(19)))
        assertFalse(PodProtocol.isSendable(good + byteArrayOf(0)))
        assertFalse(PodProtocol.isSendable(ByteArray(0)))
        for (i in 0 until 20) assertFalse("byte $i", PodProtocol.isSendable(good.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }))
    }

    @Test
    fun `every frame the protocol builds is sendable`() {
        val frames = listOf(
            PodProtocol.showPin(), PodProtocol.resume(), PodProtocol.pingVersion(), PodProtocol.serialRequest(), PodProtocol.pin("123456"),
            PodProtocol.setTime(10, 20), PodProtocol.call(PodCallState.RINGING),
            PodProtocol.status(PodScreen.Status(0x1C, false)), PodProtocol.compass(PodScreen.Compass(PodCompass.N, false)),
        ) + PodCallState.entries.map { PodProtocol.call(it) }
        for (f in frames) assertTrue(f.joinToString(" ") { "%02X".format(it) }, PodProtocol.isSendable(f))
    }

    @Test
    fun `the writer drops what the guard refuses, in order, and writes the rest`() {
        val transport = Stub()
        val log = ArrayList<String>()
        val writer = PodWriter(transport, { log += it })
        writer.queue(sealed(0x02, 1))
        writer.queue(sealed(0x05))
        writer.queue(PodProtocol.pingVersion())
        writer.queue(PodProtocol.pingVersion().copyOf(19))
        writer.setScreen(sealed(0x0A, 9))
        var now = 0L
        repeat(5) {
            writer.pump(now)
            writer.onWritten(true, now)
            now += 100
        }
        assertEquals(1, transport.written.size)
        assertArrayEquals(PodProtocol.pingVersion(), transport.written[0])
        assertEquals(4, writer.refused)
        assertEquals(4, log.size)
        assertTrue(writer.idle)
    }

    @Test
    fun `a refused screen is dropped and a good one behind it is written`() {
        val transport = Stub()
        val writer = PodWriter(transport)
        writer.setScreen(sealed(0x07, 1))
        writer.pump(0)
        assertEquals(0, transport.written.size)
        assertEquals(1, writer.refused)
        assertFalse(writer.screenWaits)
        writer.setScreen(PodProtocol.status(PodScreen.Status(0x1C, false)))
        writer.pump(0)
        assertEquals(1, transport.written.size)
    }

    @Test
    fun `a refused frame does not count as a failed write`() {
        val transport = Stub()
        val writer = PodWriter(transport)
        writer.queue(sealed(0x04))
        writer.pump(0)
        assertEquals(0, writer.failures)
        assertTrue(writer.idle)
        assertEquals(PodWriter.NEVER, writer.inFlightSinceMs)
    }

    @Test
    fun `a session never sends a frame of the update channel, whatever the pod says`() {
        val rig = PodRig(paired = true)
        assertTrue(rig.connect())
        rig.session.show(PodScreen.Status(0x1C, false))
        rig.run(300)
        val before = rig.pod.writeStarts.size
        for (op in listOf(0x02) + (0x04..0x0A)) rig.pod.say(PodProtocol.seal(byteArrayOf(op.toByte(), 1)))
        rig.run(500)
        val sent = rig.pod.received.map { it.opcode }.toSet()
        assertTrue("only the allowed first bytes went out: $sent", sent.all { it in allowed })
        assertTrue(rig.pod.writeStarts.size >= before)
    }
}
