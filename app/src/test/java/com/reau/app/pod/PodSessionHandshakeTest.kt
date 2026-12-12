package com.reau.app.pod

import java.time.LocalTime
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The connection and the handshake of [PodSession]: a paired pod, a new one with its PIN, a PIN that is refused, silent or never typed. */
class PodSessionHandshakeTest {
    private fun PodRig.ops(): List<Int> = pod.received.map { it.opcode }

    private fun PodRig.hexOf(opcode: Int): List<String> = pod.received.filter { it.opcode == opcode }.map { it.hex }

    // ---- A pod that is paired ----

    @Test
    fun `a paired pod gets resume, the clock, two pings and is ready`() {
        val rig = PodRig(paired = true)
        assertTrue(rig.connect())
        assertEquals(listOf(0x21, 0x50, 0x03, 0x03), rig.ops())
        assertArrayEquals(PodProtocol.resume(), rig.pod.received[0].bytes)
        assertArrayEquals(PodProtocol.setTime(14, 5), rig.pod.received[1].bytes)
        assertArrayEquals(PodProtocol.pingVersion(), rig.pod.received[2].bytes)
        assertArrayEquals(PodProtocol.pingVersion(), rig.pod.received[3].bytes)
        assertEquals(listOf(PodState.CONNECTING, PodState.HANDSHAKE, PodState.READY), rig.recorder.states)
    }

    @Test
    fun `the times of the handshake are 200 ms of calm, then +200, +350, +500 and ready at +800`() {
        val rig = PodRig(paired = true)
        rig.session.start()
        var connectedAt = -1L
        var readyAt = -1L
        while (rig.clock.nowMs < 5_000 && readyAt < 0) {
            rig.run(10)
            if (connectedAt < 0 && rig.pod.linked) connectedAt = rig.clock.nowMs
            if (readyAt < 0 && rig.ready()) readyAt = rig.clock.nowMs
        }
        val first = rig.pod.received[0].atMs
        val times = rig.pod.received.map { it.atMs - first }
        assertTrue("the first frame comes 200 ms after the link: ${first - connectedAt}", first - connectedAt in 190..260)
        assertEquals(listOf(0L, 200L, 350L, 500L), times.map { (it + 5) / 10 * 10 })
        assertTrue("ready at +800: ${readyAt - first}", readyAt - first in 790..830)
    }

    @Test
    fun `the clock that is set is the time of the wall clock, in the format asked`() {
        val rig = PodRig(paired = true, format = PodClockFormat.H12, wall = LocalTime.of(14, 5))
        assertTrue(rig.connect())
        assertEquals(PodProtocol.setTime(14, 5, PodClockFormat.H12).toList(), rig.pod.received[1].bytes.toList())
        assertEquals(0x82, rig.pod.received[1].bytes[1].toInt() and 0xFF)
    }

    @Test
    fun `the clock follows the phone's format each time it is set`() {
        val rig = PodRig(paired = true, format = PodClockFormat.H24, wall = LocalTime.of(15, 41))
        rig.session.show(PodScreen.Status(0x1C, false))
        assertTrue(rig.connect())
        assertEquals(15, rig.pod.received.first { it.opcode == 0x50 }.bytes[1].toInt())
        rig.format = PodClockFormat.ofPhone(is24Hour = false)
        rig.pod.dropByPod()
        rig.run(20)
        assertTrue(rig.runUntil { rig.ready() })
        rig.run(300)
        assertEquals(0x83, rig.pod.received.last { it.opcode == 0x50 }.bytes[1].toInt() and 0xFF)
    }

    @Test
    fun `the format of the phone`() {
        assertEquals(PodClockFormat.H24, PodClockFormat.ofPhone(true))
        assertEquals(PodClockFormat.H12, PodClockFormat.ofPhone(false))
    }

    @Test
    fun `the first frame waits the settling time of 200 ms`() {
        val rig = PodRig(paired = true)
        rig.session.start()
        assertTrue(rig.runUntil { rig.pod.linked })
        val linkedAt = rig.clock.nowMs
        rig.run(150)
        assertTrue("nothing yet", rig.pod.received.isEmpty())
        rig.run(100)
        assertEquals(1, rig.pod.received.size)
        assertTrue(rig.pod.received[0].atMs - linkedAt >= PodSession.SETTLE_MS)
    }

    @Test
    fun `a known pod is connected to straight, with no scan`() {
        val rig = PodRig(paired = true)
        assertTrue(rig.connect())
        assertEquals(0, rig.pod.scans)
        assertEquals(1, rig.pod.connectCalls)
    }

    @Test
    fun `the pod's answers to the pings are read and the version is told`() {
        val rig = PodRig(paired = true)
        assertTrue(rig.connect())
        rig.run(100)
        assertEquals("two answers, one link: told once", listOf("01.02.01"), rig.recorder.versions)
    }

    @Test
    fun `no two writes start less than 80 ms apart in the handshake`() {
        val rig = PodRig(paired = true)
        assertTrue(rig.connect())
        rig.pod.writeStarts.zipWithNext().forEach { (a, b) -> assertTrue("${b - a}", b - a >= 80) }
    }

    // ---- A new pod ----

    @Test
    fun `a new pod is looked for, found, asked to show its PIN and then asked for it`() {
        val rig = PodRig(paired = false)
        rig.session.start()
        assertEquals(PodState.SCANNING, rig.session.state)
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        assertEquals(1, rig.pod.scans)
        assertFalse("the scan stops when the pod is found", rig.pod.scanning)
        assertEquals(listOf(0x21), rig.ops())
        assertArrayEquals(PodProtocol.showPin(), rig.pod.received[0].bytes)
        assertTrue(rig.pod.showingPin)
        assertEquals(listOf(3), rig.recorder.pinAsks)
        assertEquals(listOf(PodState.SCANNING, PodState.CONNECTING, PodState.HANDSHAKE, PodState.PIN_NEEDED), rig.recorder.states)
    }

    @Test
    fun `the PIN is asked 300 ms after the pod was told to show it`() {
        val rig = PodRig(paired = false)
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        val asked = rig.clock.nowMs
        assertTrue("${asked - rig.pod.received[0].atMs}", asked - rig.pod.received[0].atMs in 290..330)
    }

    @Test
    fun `the right PIN pairs the pod and goes on to the clock, the pings and ready`() {
        val rig = PodRig(paired = false)
        assertTrue(rig.connect(pin = "123456"))
        assertEquals(listOf(0x21, 0x20, 0x50, 0x03, 0x03), rig.ops())
        assertArrayEquals(PodProtocol.pin("123456"), rig.pod.received[1].bytes)
        assertEquals(1, rig.recorder.paired)
        assertTrue(rig.session.paired)
        assertTrue(rig.pod.pairedWith)
        assertEquals(PodState.READY, rig.session.state)
    }

    @Test
    fun `a wrong PIN is asked again with one try fewer`() {
        val rig = PodRig(paired = false)
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        assertTrue(rig.session.submitPin("000000"))
        rig.run(200)
        assertEquals(PodState.PIN_NEEDED, rig.session.state)
        assertEquals(listOf(3, 2), rig.recorder.pinAsks)
        assertFalse(rig.session.paired)
        assertTrue(rig.session.submitPin("123456"))
        assertTrue(rig.runUntil { rig.ready() })
        assertTrue(rig.session.paired)
    }

    @Test
    fun `three wrong PINs end the session`() {
        val rig = PodRig(paired = false)
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        repeat(3) {
            assertTrue("try $it", rig.session.submitPin("111111"))
            rig.run(300)
        }
        assertEquals(PodState.GAVE_UP, rig.session.state)
        assertEquals(PodFailure.PIN_REFUSED, rig.session.failure)
        assertFalse(rig.pod.linked)
        assertEquals(listOf(3, 2, 1), rig.recorder.pinAsks)
        assertFalse(rig.session.paired)
        assertEquals(0, rig.recorder.paired)
    }

    @Test
    fun `a PIN the pod does not answer for 3 seconds goes on but is not a pairing`() {
        val rig = PodRig(paired = false)
        rig.pod.answerPin = false
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        assertTrue(rig.session.submitPin("123456"))
        rig.run(2_900)
        assertEquals(PodState.PIN_NEEDED, rig.session.state)
        rig.run(200)
        assertEquals("accepted at 3 s", PodState.HANDSHAKE, rig.session.state)
        assertTrue(rig.runUntil(limitMs = 3_000) { rig.ready() })
        assertFalse("not confirmed", rig.session.paired)
        assertTrue(rig.session.pairingPresumed)
        assertEquals(listOf(false), rig.recorder.pairedConfirmed)
        assertEquals("no ping while the answer is awaited", listOf(0x21, 0x20, 0x50, 0x03, 0x03), rig.ops())
    }

    @Test
    fun `the PIN is taken only when the pod asks for it and it is 1 to 6 digits`() {
        val rig = PodRig(paired = false)
        assertFalse("not started", rig.session.submitPin("123456"))
        rig.session.start()
        assertFalse("scanning", rig.session.submitPin("123456"))
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        assertFalse("empty", rig.session.submitPin(""))
        assertFalse("too long", rig.session.submitPin("1234567"))
        assertFalse("letters", rig.session.submitPin("12ab56"))
        assertTrue(rig.session.submitPin("123456"))
        assertFalse("twice while the answer is awaited", rig.session.submitPin("123456"))
    }

    @Test
    fun `the PIN is not taken once the pod is ready`() {
        val rig = PodRig(paired = true)
        assertTrue(rig.connect())
        assertFalse(rig.session.submitPin("123456"))
    }

    @Test
    fun `a version ping goes every 2 seconds while the PIN is awaited`() {
        val rig = PodRig(paired = false)
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        rig.run(10_000)
        val pings = rig.pod.received.count { it.opcode == 0x03 }
        assertTrue("pings: $pings", pings in 4..6)
        assertEquals(PodState.PIN_NEEDED, rig.session.state)
    }

    @Test
    fun `two minutes without a PIN end the session`() {
        val rig = PodRig(paired = false)
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        rig.run(119_000)
        assertEquals(PodState.PIN_NEEDED, rig.session.state)
        rig.run(2_000)
        assertEquals(PodState.GAVE_UP, rig.session.state)
        assertEquals(PodFailure.PIN_TIMEOUT, rig.session.failure)
        assertFalse(rig.pod.linked)
    }

    @Test
    fun `the tries of the PIN are counted again on a new connection`() {
        val rig = PodRig(paired = false)
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        assertTrue(rig.session.submitPin("000000"))
        rig.run(300)
        rig.pod.dropByPod()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED && rig.recorder.pinAsks.size == 3 })
        assertEquals(listOf(3, 2, 3), rig.recorder.pinAsks)
    }

    @Test
    fun `a refused PIN gives the rider two more minutes`() {
        val rig = PodRig(paired = false)
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        rig.run(100_000)
        // The pod is told something each 2 s (the pings), so it keeps the link.
        assertTrue(rig.session.submitPin("000000"))
        rig.run(300)
        rig.run(100_000)
        assertEquals(PodState.PIN_NEEDED, rig.session.state)
    }

    @Test
    fun `an answer to the PIN with a bad CRC is ignored`() {
        val rig = PodRig(paired = false)
        rig.pod.answerPin = false
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        assertTrue(rig.session.submitPin("000000"))
        val bad = PodProtocol.seal(byteArrayOf(0x20, 0)).also { it[19] = (it[19].toInt() xor 1).toByte() }
        rig.pod.say(bad)
        rig.run(100)
        assertEquals("a corrupt refusal does not count", listOf(3), rig.recorder.pinAsks)
    }

    @Test
    fun `an acceptance when no PIN was sent is ignored`() {
        val rig = PodRig(paired = false)
        rig.pod.answerPin = false
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        rig.pod.say(PodProtocol.seal(byteArrayOf(0x20, 1)))
        rig.run(500)
        assertEquals(PodState.PIN_NEEDED, rig.session.state)
        assertFalse(rig.session.paired)
    }

    @Test
    fun `a pod that dropped the link during the PIN is connected to again and shows the PIN again`() {
        val rig = PodRig(paired = false)
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        rig.pod.dropByPod()
        rig.run(100)
        assertEquals(PodState.RETRY_WAIT, rig.session.state)
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED && rig.pod.received.count { it.opcode == 0x21 } == 2 })
        assertEquals(listOf("21 01"), rig.hexOf(0x21).map { it.substring(0, 5) }.distinct())
    }

    // ---- The first connection ----

    @Test
    fun `a pod found by the scan is connected to when it shows up late`() {
        val rig = PodRig(paired = false)
        rig.pod.advertising = false
        rig.session.start()
        rig.run(20_000)
        assertEquals(PodState.SCANNING, rig.session.state)
        rig.pod.ignition()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
    }

    @Test
    fun `the session is not started twice`() {
        val rig = PodRig(paired = false)
        rig.session.start()
        rig.session.start()
        rig.run(100)
        assertEquals(1, rig.pod.scans)
    }

    @Test
    fun `stopping ends the link and everything`() {
        val rig = PodRig(paired = true)
        assertTrue(rig.connect())
        rig.session.stop()
        assertEquals(PodState.IDLE, rig.session.state)
        assertFalse(rig.pod.linked)
        val frames = rig.pod.received.size
        rig.run(10_000)
        assertEquals(frames, rig.pod.received.size)
        assertEquals(PodState.IDLE, rig.session.state)
        assertNull(rig.session.failure)
    }

    @Test
    fun `stopping while scanning stops the scan`() {
        val rig = PodRig(paired = false)
        rig.pod.advertising = false
        rig.session.start()
        rig.run(1_000)
        rig.session.stop()
        assertFalse(rig.pod.scanning)
        assertEquals(PodState.IDLE, rig.session.state)
    }

    @Test
    fun `a stopped session can be started again`() {
        val rig = PodRig(paired = true)
        assertTrue(rig.connect())
        rig.session.stop()
        rig.pod.ignition()
        assertTrue(rig.connect())
        assertEquals(2, rig.pod.received.count { it.opcode == 0x21 })
    }

    @Test
    fun `a presumed pairing asks for the PIN again on the next connection`() {
        val rig = PodRig(paired = false)
        rig.pod.answerPin = false
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        assertTrue(rig.session.submitPin("123456"))
        assertTrue(rig.runUntil { rig.ready() })
        rig.session.show(PodScreen.Status(0x1C, false))
        rig.run(100)
        rig.pod.dropByPod()
        assertTrue(rig.runUntil(limitMs = 20_000) { rig.session.state == PodState.PIN_NEEDED && rig.pod.received.count { it.opcode == 0x21 } == 2 })
        assertEquals(listOf("21 01", "21 01"), rig.hexOf(0x21).map { it.substring(0, 5) })
    }

    @Test
    fun `a PIN that is answered is a confirmed pairing`() {
        val rig = PodRig(paired = false)
        assertTrue(rig.connect(pin = "123456"))
        assertEquals(listOf(true), rig.recorder.pairedConfirmed)
        assertFalse(rig.session.pairingPresumed)
    }

    @Test
    fun `a pod that is paired after the PIN is resumed, not asked again, on the next connection`() {
        val rig = PodRig(paired = false)
        assertTrue(rig.connect(pin = "123456"))
        rig.session.show(PodScreen.Status(0x1C, false))
        rig.run(100)
        rig.pod.dropByPod()
        assertTrue(rig.runUntil(limitMs = 20_000) { rig.pod.received.count { it.opcode == 0x21 } == 2 })
        assertEquals(listOf("21 01", "21 00"), rig.hexOf(0x21).map { it.substring(0, 5) })
    }
}
