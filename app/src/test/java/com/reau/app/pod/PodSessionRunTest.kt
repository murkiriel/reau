package com.reau.app.pod

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [PodSession] once the pod is ready: the screens and the keepalive, the calls, the pod's clock, the NACKs and the writes that fail. */
class PodSessionRunTest {
    private fun left(meters: Int = 300) = PodScreen.Nav(0x14, PodDistance(meters, PodUnit.METERS), 0, false, 0xFF, PodBottom.None)
    private val right = PodScreen.Nav(0x15, PodDistance(120, PodUnit.METERS), 0, false, 0xFF, PodBottom.None)

    private fun ready(): PodRig = PodRig(paired = true).also { assertTrue(it.connect()) }

    private fun PodRig.navFrames(fromMs: Long = 0L): List<PodRx> = received(fromMs).filter { it.opcode == 0x10 }

    // ---- Screens and the keepalive ----

    @Test
    fun `a screen asked for before the pod is ready is the first thing written after the handshake`() {
        val rig = PodRig(paired = true)
        rig.session.show(left())
        assertTrue(rig.connect())
        rig.run(200)
        assertEquals("the serial is asked before the first screen", listOf(0x21, 0x50, 0x03, 0x03, 0x30, 0x10), rig.pod.received.map { it.opcode }.take(6))
        assertArrayEquals(PodProtocol.screen(left()), rig.navFrames().first().bytes)
    }

    @Test
    fun `a screen asked for when ready is written at once`() {
        val rig = ready()
        val at = rig.clock.nowMs
        rig.session.show(left())
        rig.run(100)
        val frames = rig.navFrames(at)
        assertEquals(1, frames.size)
        assertTrue(frames[0].atMs - at <= 100)
        assertArrayEquals(PodProtocol.screen(left()), frames[0].bytes)
    }

    @Test
    fun `the screen goes again every second, for a minute`() {
        val rig = ready()
        rig.session.show(left())
        val at = rig.clock.nowMs
        rig.run(60_000)
        val frames = rig.navFrames(at)
        assertTrue("frames: ${frames.size}", frames.size in 59..61)
        frames.zipWithNext().forEach { (a, b) -> assertTrue("${b.atMs - a.atMs}", b.atMs - a.atMs in 990..1_050) }
        frames.forEach { assertArrayEquals(PodProtocol.screen(left()), it.bytes) }
        assertEquals(PodState.READY, rig.session.state)
        assertEquals(0, rig.pod.podDrops)
    }

    @Test
    fun `a new screen is written at once and the keepalive counts from it`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(1_500)
        val at = rig.clock.nowMs
        rig.session.show(right)
        rig.run(100)
        val frames = rig.navFrames(at)
        assertEquals(1, frames.size)
        assertArrayEquals(PodProtocol.screen(right), frames[0].bytes)
        rig.run(1_100)
        assertEquals(2, rig.navFrames(at).size)
    }

    @Test
    fun `the same screen asked again is not written again before the second is up`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(200)
        val frames = rig.navFrames().size
        repeat(5) {
            rig.session.show(left())
            rig.run(50)
        }
        assertEquals(frames, rig.navFrames().size)
    }

    @Test
    fun `several screens within a moment leave only the last one`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(50)
        val at = rig.clock.nowMs
        for (m in 100..500 step 100) rig.session.show(left(m))
        rig.run(300)
        val frames = rig.navFrames(at)
        assertTrue("frames: ${frames.size}", frames.size <= 2)
        assertArrayEquals(PodProtocol.screen(left(500)), frames.last().bytes)
    }

    @Test
    fun `two writes never start less than 80 ms apart, however fast the screens come`() {
        val rig = ready()
        for (i in 1..200) {
            rig.session.show(left(i))
            rig.run(13)
        }
        rig.run(300)
        rig.pod.writeStarts.zipWithNext().forEach { (a, b) -> assertTrue("${b - a}", b - a >= 80) }
        assertTrue(rig.pod.writeStarts.size > 20)
        assertArrayEquals(PodProtocol.screen(left(200)), rig.navFrames().last().bytes)
    }

    @Test
    fun `one write is in flight at a time`() {
        val rig = ready()
        rig.run(300) // the serial request, written when the link became ready
        rig.pod.ackWrites = false
        rig.session.show(left())
        rig.run(4_000)
        // The first write never ended: nothing else may start (not the keepalive either).
        assertEquals(1, rig.navFrames().size)
        assertEquals(PodState.READY, rig.session.state)
    }

    @Test
    fun `a write that never ends is a dead link after 5 seconds`() {
        val rig = ready()
        rig.pod.ackWrites = false
        rig.session.show(left())
        rig.run(5_500)
        assertEquals(1, rig.pod.localDisconnects)
        assertEquals(PodState.RETRY_WAIT, rig.session.state)
    }

    @Test
    fun `the clock is no screen and nothing is written, not even a keepalive`() {
        val rig = ready()
        rig.run(300) // the serial request, written when the link became ready
        val frames = rig.pod.received.size
        rig.run(4_000)
        assertEquals(frames, rig.pod.received.size)
        assertEquals(PodState.READY, rig.session.state)
    }

    @Test
    fun `going back to the clock stops the frames and the pod is on its clock after its own watchdog`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(3_000)
        assertFalse(rig.pod.onClock)
        rig.session.show(PodScreen.Clock)
        rig.run(100)
        val frames = rig.pod.received.size
        assertTrue(rig.runUntil(6_000) { rig.session.state == PodState.STANDBY })
        assertEquals(frames, rig.pod.received.size)
        assertTrue(rig.pod.onClock)
        assertEquals(1, rig.pod.podDrops)
    }

    @Test
    fun `a screen asked for on standby connects at once`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(1_000)
        rig.session.show(PodScreen.Clock)
        assertTrue(rig.runUntil { rig.session.state == PodState.STANDBY })
        assertEquals(0, rig.pod.localDisconnects)
        rig.session.show(left())
        assertEquals(PodState.CONNECTING, rig.session.state)
        assertTrue(rig.runUntil { rig.navFrames().size > 2 && rig.pod.screen != null })
        assertEquals(PodState.READY, rig.session.state)
    }

    @Test
    fun `back from the clock, the same screen as before is written again`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(300)
        rig.session.show(PodScreen.Clock)
        rig.run(100)
        val at = rig.clock.nowMs
        rig.session.show(left())
        rig.run(300)
        assertEquals(1, rig.navFrames(at).size)
    }

    @Test
    fun `a screen asked for when the clock was quiet for a long while does not cut the link at once`() {
        val rig = ready()
        rig.pod.watchdogMs = 600_000
        rig.run(30_000)
        rig.session.show(left())
        rig.run(1_500)
        assertEquals(PodState.READY, rig.session.state)
        assertEquals(0, rig.pod.localDisconnects)
        assertTrue(rig.navFrames().isNotEmpty())
    }

    @Test
    fun `a screen is a frame the pod draws, and the pod's own watchdog never fires in a long run`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(120_000)
        assertEquals(0, rig.pod.podDrops)
        assertArrayEquals(PodProtocol.screen(left()), rig.pod.screen)
    }

    @Test
    fun `the compass and the status screens go out as their own frames`() {
        val rig = ready()
        rig.session.show(PodScreen.Compass(PodCompass.SE, true))
        rig.run(200)
        assertArrayEquals(PodProtocol.compass(PodScreen.Compass(PodCompass.SE, true)), rig.pod.screen)
        rig.session.show(PodScreen.Status(0x1C, false))
        rig.run(200)
        assertArrayEquals(PodProtocol.status(PodScreen.Status(0x1C, false)), rig.pod.screen)
    }

    @Test
    fun `a NAV ack from the pod changes nothing`() {
        val rig = ready()
        rig.pod.answerNav = false
        rig.session.show(left())
        rig.run(5_000)
        assertEquals(PodState.READY, rig.session.state)
    }

    // ---- Calls ----

    @Test
    fun `a call that rings sends 40 05 every second and holds the screen`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(1_500)
        val at = rig.clock.nowMs
        rig.session.setCallRinging(true)
        rig.run(5_000)
        assertTrue("no screen while it rings", rig.navFrames(at).isEmpty())
        val calls = rig.received(at).filter { it.opcode == 0x40 }
        assertTrue("calls: ${calls.size}", calls.size in 5..6)
        calls.forEach { assertArrayEquals(PodProtocol.call(PodCallState.RINGING), it.bytes) }
        calls.zipWithNext().forEach { (a, b) -> assertTrue("${b.atMs - a.atMs}", b.atMs - a.atMs in 990..1_050) }
        assertTrue(rig.pod.callOverlay)
        assertEquals(PodState.READY, rig.session.state)
    }

    @Test
    fun `when the call ends the screen is back at once`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(300)
        rig.session.setCallRinging(true)
        rig.run(300)
        val at = rig.clock.nowMs
        rig.session.setCallRinging(false)
        rig.run(150)
        val frames = rig.navFrames(at)
        assertEquals(1, frames.size)
        assertArrayEquals(PodProtocol.screen(left()), frames[0].bytes)
        assertFalse(rig.pod.callOverlay)
    }

    @Test
    fun `a screen that comes while the call rings waits for the end`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(500)
        rig.session.setCallRinging(true)
        rig.run(500)
        val at = rig.clock.nowMs
        rig.session.show(right)
        rig.run(2_000)
        assertTrue(rig.navFrames(at).isEmpty())
        rig.session.setCallRinging(false)
        rig.run(150)
        assertArrayEquals(PodProtocol.screen(right), rig.navFrames(at).single().bytes)
    }

    @Test
    fun `a call that rings before the pod is ready is the first thing after the handshake`() {
        val rig = PodRig(paired = true)
        rig.session.show(left())
        rig.session.setCallRinging(true)
        assertTrue(rig.connect())
        rig.run(1_200)
        val ops = rig.pod.received.map { it.opcode }
        assertEquals("the serial first, then the call", listOf(0x30, 0x40), ops.slice(4..5))
        assertFalse(0x10 in ops)
    }

    @Test
    fun `the call states that draw nothing known are never sent`() {
        val rig = ready()
        rig.session.show(left())
        rig.session.setCallRinging(true)
        rig.run(2_000)
        rig.session.setCallRinging(false)
        rig.run(2_000)
        assertEquals(setOf(0x05), rig.pod.received.filter { it.opcode == 0x40 }.map { it.second }.toSet())
    }

    @Test
    fun `a ring that is set twice is one ring`() {
        val rig = ready()
        rig.session.setCallRinging(true)
        rig.session.setCallRinging(true)
        rig.run(300)
        assertEquals(1, rig.pod.received.count { it.opcode == 0x40 })
    }

    @Test
    fun `a call with no screen asked for keeps the link`() {
        val rig = ready()
        rig.session.setCallRinging(true)
        rig.run(20_000)
        assertEquals(PodState.READY, rig.session.state)
        assertEquals(0, rig.pod.podDrops)
        rig.session.setCallRinging(false)
        assertTrue(rig.runUntil(8_000) { rig.session.state == PodState.STANDBY })
    }

    @Test
    fun `a call that rings while on standby connects`() {
        val rig = ready()
        assertTrue(rig.runUntil(8_000) { rig.session.state == PodState.STANDBY })
        rig.session.setCallRinging(true)
        assertEquals(PodState.CONNECTING, rig.session.state)
        assertTrue(rig.runUntil { rig.pod.callOverlay })
    }

    // ---- NACKs and writes that fail ----

    @Test
    fun `a NACK sends the last frame again`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(300)
        val at = rig.clock.nowMs
        rig.pod.say(PodProtocol.seal(byteArrayOf(0x02)))
        rig.run(300)
        val frames = rig.navFrames(at)
        assertEquals(1, frames.size)
        assertArrayEquals(PodProtocol.screen(left()), frames[0].bytes)
    }

    @Test
    fun `a NACK of a control frame sends that frame again, not a screen`() {
        val rig = PodRig(paired = true)
        rig.session.start()
        assertTrue(rig.runUntil { rig.pod.received.size == 1 })
        rig.run(20)
        rig.pod.say(PodProtocol.seal(byteArrayOf(0x02)))
        rig.run(150)
        assertEquals(listOf(0x21, 0x21), rig.pod.received.take(2).map { it.opcode })
    }

    @Test
    fun `a pod that NACKs everything never gets its link ended by the phone`() {
        val rig = ready()
        rig.pod.nackEverything = true
        rig.session.show(left())
        rig.run(20_000)
        assertEquals(0, rig.pod.localDisconnects)
        assertEquals(PodState.READY, rig.session.state)
        assertTrue("the keepalive goes on: ${rig.navFrames().size}", rig.navFrames().size >= 20)
        assertTrue(rig.log.any { it.contains("not sent again") })
    }

    @Test
    fun `two NACKs do not`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(300)
        repeat(2) {
            rig.pod.say(PodProtocol.seal(byteArrayOf(0x02)))
            rig.run(300)
        }
        assertEquals(0, rig.pod.localDisconnects)
        assertEquals(PodState.READY, rig.session.state)
    }

    @Test
    fun `NACKs far apart do not add up, each one gets its frame again`() {
        val rig = ready()
        rig.pod.answerNav = false
        rig.session.show(left())
        rig.run(300)
        repeat(6) {
            // Just after a keepalive, so that the next one is far off and any frame in the next 150 ms is the one sent again.
            val seen = rig.pod.received.count { it.opcode == 0x10 }
            assertTrue(rig.runUntil(limitMs = 5_000) { rig.pod.received.count { f -> f.opcode == 0x10 } > seen })
            rig.run(100)
            val before = rig.pod.received.count { it.opcode == 0x10 }
            rig.pod.say(PodProtocol.seal(byteArrayOf(0x02)))
            rig.run(150)
            assertEquals("NACK ${it + 1}", before + 1, rig.pod.received.count { f -> f.opcode == 0x10 })
            rig.run(5_000)
        }
        assertEquals(0, rig.pod.localDisconnects)
        assertEquals(PodState.READY, rig.session.state)
    }

    @Test
    fun `a good answer between NACKs starts the count over, so each NACK gets its frame again`() {
        val rig = ready()
        rig.pod.answerNav = false
        rig.session.show(left())
        rig.run(300)
        repeat(4) {
            val seen = rig.pod.received.count { it.opcode == 0x10 }
            assertTrue(rig.runUntil(limitMs = 5_000) { rig.pod.received.count { f -> f.opcode == 0x10 } > seen })
            rig.run(100)
            val before = rig.pod.received.count { it.opcode == 0x10 }
            rig.pod.say(PodProtocol.seal(byteArrayOf(0x02)))
            rig.run(150)
            assertEquals("NACK ${it + 1}", before + 1, rig.pod.received.count { f -> f.opcode == 0x10 })
            rig.pod.say(PodProtocol.seal(byteArrayOf(0x10)))
            rig.run(150)
        }
        assertEquals(0, rig.pod.localDisconnects)
    }

    @Test
    fun `three writes that fail in a row end the link`() {
        val rig = ready()
        rig.pod.failWrites = true
        rig.session.show(left())
        rig.run(1_000)
        assertEquals(1, rig.pod.localDisconnects)
        assertEquals(PodState.RETRY_WAIT, rig.session.state)
    }

    @Test
    fun `the third write that fails ends the link and the second does not`() {
        val rig = ready()
        rig.pod.failWrites = true
        rig.session.show(left())
        rig.run(130)
        assertEquals("two failures so far", 0, rig.pod.localDisconnects)
        rig.run(70)
        assertEquals("the third", 1, rig.pod.localDisconnects)
    }

    @Test
    fun `the third NACK is not answered with the frame again and the count starts over`() {
        val rig = ready()
        rig.pod.answerNav = false
        rig.session.show(left())
        rig.run(300)
        var frames = rig.navFrames().size
        repeat(2) {
            rig.pod.say(PodProtocol.seal(byteArrayOf(0x02)))
            rig.run(150)
            assertEquals("resent after NACK ${it + 1}", ++frames, rig.navFrames().size)
        }
        rig.pod.say(PodProtocol.seal(byteArrayOf(0x02)))
        rig.run(150)
        assertEquals("not resent after the third", frames, rig.navFrames().size)
        assertEquals(0, rig.pod.localDisconnects)
        assertEquals(1, rig.log.count { it.contains("not sent again") })
        // The count started over: the next NACK is the first again and the frame goes again.
        rig.pod.say(PodProtocol.seal(byteArrayOf(0x02)))
        rig.run(150)
        assertEquals(frames + 1, rig.navFrames().size)
    }

    @Test
    fun `a clock that is set back does not freeze the session`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(1_500)
        fun navCount() = rig.pod.received.count { it.opcode == 0x10 }
        val before = navCount()
        rig.pod.clockSetBack(60_000)
        rig.run(3_500)
        val frames = navCount() - before
        assertTrue("the keepalive went on: $frames", frames in 3..4)
        assertEquals(PodState.READY, rig.session.state)
        assertTrue("the wake is on the scale of the clock", rig.session.nextWakeMs() > rig.clock.nowMs)
        assertTrue(rig.session.nextWakeMs() <= rig.clock.nowMs + PodSession.KEEPALIVE_MS)
    }

    @Test
    fun `a clock that is set back does not make a timer fire early`() {
        val rig = PodRig(paired = false)
        rig.pod.advertising = false
        rig.session.start()
        rig.run(10_000)
        rig.pod.clockSetBack(100_000)
        rig.run(4_000)
        assertTrue("the scan window of 15 s goes on from where it was", rig.pod.scanning)
        assertEquals(1, rig.pod.scans)
        rig.run(2_000)
        assertFalse(rig.pod.scanning)
    }

    @Test
    fun `the state can be read from another thread while the session works`() {
        val rig = ready()
        rig.session.show(left())
        var seen: PodState? = null
        val reader = Thread { seen = rig.session.state }
        reader.start()
        reader.join()
        assertEquals(PodState.READY, seen)
    }

    @Test
    fun `a call that rings with a screen still waiting to be written holds that screen too`() {
        val rig = ready()
        rig.run(300) // the serial request, written when the link became ready
        rig.session.show(left(1))
        rig.session.show(left(2))
        rig.session.setCallRinging(true)
        rig.run(2_500)
        assertEquals("only the first screen was written", 1, rig.navFrames().size)
        assertEquals(3, rig.pod.received.count { it.opcode == 0x40 })
    }

    @Test
    fun `a write that fails once is tried again`() {
        val rig = ready()
        rig.pod.failWrites = true
        rig.session.show(left())
        rig.run(100)
        rig.pod.failWrites = false
        rig.run(1_000)
        assertEquals(0, rig.pod.localDisconnects)
        assertArrayEquals(PodProtocol.screen(left()), rig.pod.screen)
    }

    @Test
    fun `a write that the transport refuses to start counts as a failure`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(200)
        // The link goes away under the session without a callback: writes are refused.
        rig.pod.silentLoss()
        rig.run(1_500)
        assertEquals(PodState.RETRY_WAIT, rig.session.state)
    }

    @Test
    fun `a stale write callback is ignored`() {
        val rig = ready()
        rig.session.onWritten(true)
        rig.session.onWritten(false)
        rig.run(100)
        assertEquals(PodState.READY, rig.session.state)
    }

    @Test
    fun `a reply of a kind nobody knows is ignored`() {
        val rig = ready()
        rig.session.show(left())
        rig.pod.say(PodProtocol.seal(byteArrayOf(0x77, 1, 2)))
        rig.pod.say(ByteArray(0))
        rig.pod.say(PodProtocol.seal(byteArrayOf(0x30, 'A'.code.toByte())))
        rig.run(1_000)
        assertEquals(PodState.READY, rig.session.state)
    }

    // ---- What the pod says ----

    @Test
    fun `the version the pod says is kept with its three bytes`() {
        val rig = PodRig(paired = true)
        assertEquals(null, rig.session.podVersion)
        assertTrue(rig.connect())
        rig.run(100)
        assertEquals(PodReply.Version(1, 2, 1), rig.session.podVersion)
        rig.pod.say(PodProtocol.seal(byteArrayOf(0x03, 0x12, 0x10, 0x01)))
        rig.run(50)
        assertEquals("12.10.01", rig.session.podVersion?.text)
        assertEquals("told to the events when it changes", listOf("01.02.01", "12.10.01"), rig.recorder.versions)
    }

    @Test
    fun `the version is told once a link, however many pings are answered, and again for a new link`() {
        val rig = PodRig(paired = false)
        rig.session.show(left())
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        rig.run(20_000) // the version pings of the wait for the PIN: one every 2 s
        assertEquals(listOf("01.02.01"), rig.recorder.versions)
        assertTrue(rig.log.none { it.contains("version 01.02.01") })
        assertTrue(rig.session.submitPin("123456"))
        assertTrue(rig.runUntil { rig.ready() })
        assertEquals("the same link, the same version: no new line", listOf("01.02.01"), rig.recorder.versions)
        rig.pod.dropByPod()
        assertTrue(rig.runUntil { !rig.ready() })
        assertTrue(rig.runUntil(30_000) { rig.ready() })
        assertEquals("a new link says it again", listOf("01.02.01", "01.02.01"), rig.recorder.versions)
    }

    @Test
    fun `the serial is never logged`() {
        val rig = ready()
        rig.pod.say(PodProtocol.seal(byteArrayOf(0x30) + "QX7431AB9".toByteArray()))
        rig.run(100)
        assertTrue(rig.log.none { it.contains("QX7431AB9") })
        assertEquals(PodState.READY, rig.session.state)
    }

    // ---- The serial ----

    private fun PodRig.serialRequests(): List<PodRx> = received().filter { it.opcode == PodProtocol.OP_SERIAL }

    @Test
    fun `the serial is not in a log, not in what the Pod's store says, not in the reply's text - only the encrypted book keeps it`() {
        val rig = ready()
        rig.run(500)
        val serial = checkNotNull(rig.session.podSerial)
        assertTrue(rig.log.none { serial in it })
        assertTrue(rig.recorder.versions.none { serial in it })
        assertEquals("Serial(hidden)", PodReply.Serial(serial).toString())
        assertFalse(serial in PodStore(com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs()).describe())
        assertFalse(serial in PodProtocol.parse(PodProtocol.seal(byteArrayOf(0x30) + serial.toByteArray())).toString())
    }

    @Test
    fun `the serial is asked once when the link becomes ready, after the pings and before the first screen, and the answer is kept`() {
        val rig = PodRig(paired = true)
        rig.session.show(left())
        assertTrue(rig.connect())
        rig.run(1_000)
        val asks = rig.serialRequests()
        assertEquals(1, asks.size)
        val pings = rig.received().filter { it.opcode == PodProtocol.OP_PING_VERSION }
        assertTrue("after the version pings", pings.isNotEmpty() && pings.all { it.atMs <= asks.single().atMs })
        val firstScreen = rig.navFrames().first()
        assertTrue("before the first screen", asks.single().atMs <= firstScreen.atMs)
        assertEquals("TESTSER01", rig.session.podSerial)
        assertTrue("never in the log", rig.log.none { it.contains("TESTSER01") })
    }

    @Test
    fun `the serial is not asked again on the same link`() {
        val rig = PodRig(paired = true)
        rig.session.show(left())
        assertTrue(rig.connect())
        rig.run(20_000)
        rig.run(5_000)
        rig.session.setCallRinging(true)
        rig.run(3_000)
        assertEquals(1, rig.serialRequests().size)
    }

    @Test
    fun `the serial is asked again after the link is made again`() {
        val rig = PodRig(paired = true)
        rig.session.show(left()) // a screen wanted: the link is made again after it falls
        assertTrue(rig.connect())
        rig.run(500)
        assertEquals(1, rig.serialRequests().size)
        rig.pod.dropByPod()
        assertTrue(rig.runUntil { !rig.ready() })
        assertTrue(rig.runUntil(30_000) { rig.ready() })
        rig.run(500)
        assertEquals(2, rig.serialRequests().size)
    }

    @Test
    fun `a pod that does not answer the serial is no error, and nothing changes`() {
        val rig = PodRig(paired = true)
        rig.pod.answerSerial = false
        assertTrue(rig.connect())
        rig.session.show(left())
        rig.run(10_000)
        assertEquals(1, rig.serialRequests().size)
        assertNull(rig.session.podSerial)
        assertEquals(PodState.READY, rig.session.state)
        assertNull(rig.session.failure)
        assertTrue(rig.navFrames().isNotEmpty())
    }

    @Test
    fun `the serial is not asked while the PIN is awaited`() {
        val rig = PodRig(paired = false)
        rig.session.start()
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        rig.run(10_000)
        assertEquals(0, rig.serialRequests().size)
        assertNull(rig.session.podSerial)
    }

    @Test
    fun `the counters tell the screens written, the ones a newer screen took the place of, and none refused`() {
        val rig = ready()
        rig.run(300)
        val before = rig.session.counters()
        rig.session.show(left(1)) // written at once
        rig.session.show(left(2)) // waits for the write in flight
        rig.session.show(left(3)) // takes its place
        rig.run(500)
        val now = rig.session.counters()
        assertEquals("the first and the last screens were written", 2, now.frames - before.frames)
        assertEquals("the middle one was taken", 1, now.dropped - before.dropped)
        assertEquals(0, now.refused - before.refused)
        assertEquals(0, now.failed - before.failed)
    }

    @Test
    fun `an empty answer does not erase the serial that was kept`() {
        val rig = ready()
        rig.run(500)
        assertEquals("TESTSER01", rig.session.podSerial)
        rig.pod.say(PodProtocol.seal(byteArrayOf(0x30)))
        rig.run(100)
        assertEquals("TESTSER01", rig.session.podSerial)
    }

    @Test
    fun `a 02 is logged as unexpected and the opcodes of the update channel are logged and never answered`() {
        val rig = ready()
        val sent = rig.pod.writeStarts.size
        for (op in 0x04..0x0A) rig.pod.say(PodProtocol.seal(byteArrayOf(op.toByte(), 1)))
        rig.run(300)
        assertEquals("nothing was written in answer", sent, rig.pod.writeStarts.size)
        assertEquals(7, rig.log.count { it.contains("UNEXPECTED first byte") && it.contains("not answered") })
        val lastFrame = rig.pod.received.last().bytes
        rig.pod.say(PodProtocol.seal(byteArrayOf(0x02, 1)))
        rig.run(300)
        assertEquals("the only thing that goes is the last frame again", sent + 1, rig.pod.writeStarts.size)
        assertArrayEquals(lastFrame, rig.pod.received.last().bytes)
        assertTrue(PodProtocol.isSendable(rig.pod.received.last().bytes))
        assertEquals(1, rig.log.count { it.contains("UNEXPECTED 02") && it.contains("not answered") })
    }

    // ---- The wake time ----

    @Test
    fun `nothing is due when idle, ready on the clock only the question about the link, and on standby only the light scans`() {
        val rig = PodRig(paired = true)
        assertEquals(Long.MAX_VALUE, rig.session.nextWakeMs())
        assertTrue(rig.connect())
        val ready = rig.clock.nowMs
        rig.run(100) // the serial request, written when the link became ready, is over
        assertEquals("ready on the clock", ready + PodQuietLink.EVERY_MS, rig.session.nextWakeMs())
        rig.pod.advertisesForMs = 0L
        assertTrue(rig.runUntil(8_000) { rig.session.state == PodState.STANDBY })
        for (wait in listOf(PodSession.RETRY_POD_MS, PodSession.SCAN_WINDOW_MS, PodSession.SCAN_PAUSE_MS, PodSession.SCAN_WINDOW_MS)) {
            assertEquals(rig.clock.nowMs + wait, rig.session.nextWakeMs())
            rig.run(wait)
        }
        assertEquals("two windows, and the pause between them", 2, rig.pod.quietScanAts.size)
    }

    @Test
    fun `with a screen the next wake is the keepalive`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(200)
        val last = rig.pod.writeStarts.last()
        assertEquals(last + PodSession.KEEPALIVE_MS, rig.session.nextWakeMs())
    }

    @Test
    fun `while scanning the next wake is the end of the window and then the end of the pause`() {
        val rig = PodRig(paired = false)
        rig.pod.advertising = false
        rig.session.start()
        assertEquals(PodSession.SCAN_WINDOW_MS, rig.session.nextWakeMs())
        rig.run(PodSession.SCAN_WINDOW_MS + 100)
        assertEquals(PodSession.SCAN_WINDOW_MS + PodSession.SCAN_PAUSE_MS, rig.session.nextWakeMs())
    }

    /** Drives the rig only by the times the session and the fake pod say they are due, for [ms] of virtual time. */
    private fun PodRig.jump(ms: Long) {
        val end = clock.nowMs + ms
        var guard = 0
        while (guard++ < 100_000) {
            val next = minOf(session.nextWakeMs(), pod.nextEventMs(), end)
            clock.nowMs = maxOf(next, clock.nowMs)
            pod.step()
            session.tick()
            pod.step()
            if (clock.nowMs >= end) return
        }
        error("no end")
    }

    @Test
    fun `driven only by its wake times the handshake frames start at the exact times of the steps`() {
        val rig = PodRig(paired = true)
        rig.session.start()
        rig.jump(2_000)
        // The link comes up at 300 ms; the calm of 200 ms; then the steps at +0, +200, +350 and +500; ready at +800.
        assertEquals(listOf(500L, 700L, 850L, 1_000L, 1_300L), rig.pod.writeStarts) // the last is the serial request, at ready
        assertTrue(rig.ready())
        assertNull(rig.session.failure)
    }

    @Test
    fun `driven only by its wake times the screen goes every second exactly`() {
        val rig = PodRig(paired = true)
        rig.session.show(left())
        rig.session.start()
        rig.jump(6_000)
        val screens = rig.pod.writeStarts.drop(5) // after the handshake and the serial request (at ready, 1 300 ms)
        assertEquals(listOf(1_385L, 2_385L, 3_385L, 4_385L, 5_385L), screens)
    }

    @Test
    fun `driven only by its wake times a call goes every second exactly`() {
        val rig = PodRig(paired = true)
        rig.session.setCallRinging(true)
        rig.session.start()
        rig.jump(4_500)
        assertEquals(listOf(1_385L, 2_300L, 3_300L, 4_300L), rig.pod.writeStarts.drop(5))
    }

    @Test
    fun `driven only by its wake times the scan windows and the pauses are exact`() {
        val rig = PodRig(paired = false)
        rig.pod.advertising = false
        rig.session.start()
        rig.jump(100_000)
        assertEquals(listOf(0L, 30_000L, 60_000L, 90_000L), rig.pod.scanAts)
    }

    @Test
    fun `driven only by its wake times a connection that never answers is dropped at 10 seconds and then retried`() {
        val rig = PodRig(paired = true)
        rig.pod.advertising = false
        rig.session.start()
        rig.jump(50_000)
        // 0: connect; 10 s: given up, 2 s pause; 12 s: the scan (the pod is silent), windows of 15 s.
        assertEquals(listOf(0L), rig.pod.connectAts)
        assertEquals(12_000L, rig.pod.scanAts.first())
        assertEquals(42_000L, rig.pod.scanAts[1])
    }

    @Test
    fun `driven only by its wake times the PIN waits and the pings are exact`() {
        val rig = PodRig(paired = false)
        rig.session.start()
        rig.jump(10_000)
        assertEquals(PodState.PIN_NEEDED, rig.session.state)
        assertEquals(listOf(0x21, 0x03, 0x03, 0x03, 0x03), rig.pod.received.map { it.opcode })
        // The ping comes 2 s after the end of the last write, which the fake ends 5 ms after it starts.
        assertEquals(PodSession.PING_MS + rig.pod.writeDelayMs, rig.pod.writeStarts[2] - rig.pod.writeStarts[1])
    }

    @Test
    fun `a PIN that is not answered is taken as accepted at the exact time`() {
        val rig = PodRig(paired = false)
        rig.pod.answerPin = false
        rig.session.start()
        rig.jump(1_500)
        assertEquals(PodState.PIN_NEEDED, rig.session.state)
        rig.session.submitPin("123456")
        val sentAt = rig.clock.nowMs
        rig.jump(3_500)
        val accepted = rig.recorder.stateTimes.last { it.first == PodState.HANDSHAKE }.second
        assertEquals(sentAt + 3_000L, accepted)
    }

    @Test
    fun `driven only by its wake times a write that never ends is cut at exactly 5 seconds`() {
        val rig = ready()
        rig.pod.ackWrites = false
        rig.session.show(left())
        val startedAt = rig.clock.nowMs
        rig.jump(8_000)
        val cutAt = rig.recorder.stateTimes.last { it.first == PodState.RETRY_WAIT }.second
        assertEquals(startedAt + 5_000L, cutAt)
    }

    @Test
    fun `the next wake is always after now, even when a tick is overdue`() {
        val rig = ready()
        rig.session.show(left())
        rig.run(200)
        rig.clock.nowMs += 5_000
        assertTrue(rig.session.nextWakeMs() > rig.clock.nowMs)
    }
}
