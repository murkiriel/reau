package com.reau.app.pod

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [PodSession] when the link goes wrong: drops by the pod and by chance, a pod that is not there, the scan windows, the pauses between tries. */
class PodSessionLinkTest {
    private val screen = PodScreen.Nav(0x15, PodDistance(120, PodUnit.METERS), 0, false, 0xFF, PodBottom.None)

    private fun showing(): PodRig = PodRig(paired = true).also {
        it.session.show(screen)
        assertTrue(it.connect())
        it.run(500)
    }

    // ---- Pauses ----

    @Test
    fun `the pause before a try`() {
        assertEquals(1_000L, PodSession.retryDelayMs(PodDropCause.POD, 0))
        assertEquals(1_000L, PodSession.retryDelayMs(PodDropCause.POD, 1))
        assertEquals(2_000L, PodSession.retryDelayMs(PodDropCause.OTHER, 0))
        assertEquals(2_000L, PodSession.retryDelayMs(PodDropCause.LOCAL, 0))
        assertEquals(2_000L, PodSession.retryDelayMs(PodDropCause.OTHER, 1))
        assertEquals(4_000L, PodSession.retryDelayMs(PodDropCause.OTHER, 2))
        assertEquals(8_000L, PodSession.retryDelayMs(PodDropCause.OTHER, 3))
        assertEquals(15_000L, PodSession.retryDelayMs(PodDropCause.OTHER, 4))
        assertEquals(15_000L, PodSession.retryDelayMs(PodDropCause.OTHER, 5))
        assertEquals(15_000L, PodSession.retryDelayMs(PodDropCause.OTHER, 99))
        assertEquals(4_000L, PodSession.retryDelayMs(PodDropCause.POD, 2))
    }

    // ---- A link that ends while a screen is shown ----

    @Test
    fun `a link that the pod ends is connected to again after a second, and the screen comes back`() {
        val rig = showing()
        val dropAt = rig.clock.nowMs
        rig.pod.dropByPod()
        rig.run(100)
        assertEquals(PodState.RETRY_WAIT, rig.session.state)
        assertTrue(rig.runUntil { rig.ready() })
        val connectAt = rig.pod.connectAts.last()
        assertTrue("connected again after ${connectAt - dropAt} ms", connectAt - dropAt in 990..1_050)
        assertTrue(rig.runUntil { rig.pod.screen != null })
        assertArrayEquals(PodProtocol.screen(screen), rig.pod.screen)
        assertEquals(0, rig.pod.scans)
    }

    @Test
    fun `a link that is lost is connected to again after two seconds`() {
        val rig = showing()
        val dropAt = rig.clock.nowMs
        rig.pod.loseLink()
        rig.run(20)
        assertTrue(rig.runUntil { rig.ready() })
        assertTrue("${rig.pod.connectAts.last() - dropAt}", rig.pod.connectAts.last() - dropAt in 1_990..2_050)
    }

    @Test
    fun `a link that is lost and a screen written meanwhile are one story`() {
        val rig = showing()
        rig.pod.loseLink()
        rig.session.show(PodScreen.Status(0x1C, false))
        assertTrue(rig.runUntil { rig.ready() })
        assertTrue(rig.runUntil { rig.pod.screen != null })
        assertArrayEquals(PodProtocol.status(PodScreen.Status(0x1C, false)), rig.pod.screen)
    }

    @Test
    fun `the handshake after a drop is the resume of a paired pod`() {
        val rig = showing()
        rig.pod.dropByPod()
        rig.run(20)
        assertTrue(rig.runUntil { rig.ready() })
        rig.run(300)
        val resumes = rig.pod.received.filter { it.opcode == 0x21 }
        assertEquals(2, resumes.size)
        assertArrayEquals(PodProtocol.resume(), resumes[1].bytes)
    }

    @Test
    fun `a link the session ended itself is tried again after two seconds, and gets no answer from a pod that went quiet`() {
        val rig = showing()
        rig.pod.ackWrites = false
        rig.session.show(PodScreen.Nav(0x14, PodDistance(1, PodUnit.METERS), 0, false, 0xFF, PodBottom.None))
        rig.run(5_300)
        assertEquals(1, rig.pod.localDisconnects)
        assertEquals(PodState.RETRY_WAIT, rig.session.state)
        rig.pod.ackWrites = true
        val ended = rig.clock.nowMs
        rig.run(2_100)
        // The pod does not advertise after the phone ended the link: the direct connection gets nothing.
        assertEquals(PodState.CONNECTING, rig.session.state)
        assertTrue(rig.pod.connectAts.last() - ended in 0..2_100)
        rig.run(10_100)
        assertEquals("then it scans", PodState.RETRY_WAIT, rig.session.state)
        assertTrue(rig.runUntil(limitMs = 20_000) { rig.session.state == PodState.SCANNING })
    }

    @Test
    fun `after the ignition is switched off and on the pod is found by the scan and the screen comes back`() {
        val rig = showing()
        rig.pod.ackWrites = false
        rig.session.show(PodScreen.Nav(0x14, PodDistance(1, PodUnit.METERS), 0, false, 0xFF, PodBottom.None))
        rig.run(5_300)
        rig.pod.ackWrites = true
        assertTrue(rig.runUntil(limitMs = 40_000) { rig.session.state == PodState.SCANNING })
        rig.pod.ignition()
        assertTrue(rig.runUntil { rig.ready() })
        assertTrue(rig.runUntil { rig.pod.screen != null })
        assertEquals(1, rig.pod.scans)
    }

    @Test
    fun `a link the session ended itself after a long route has the whole half hour of the search`() {
        val rig = showing()
        rig.run(40 * 60_000L)
        rig.pod.ackWrites = false
        assertTrue(rig.runUntil(6_500) { rig.session.state == PodState.RETRY_WAIT })
        val ended = rig.clock.nowMs
        assertTrue(rig.runUntil(31 * 60_000L) { rig.session.state == PodState.GAVE_UP })
        assertEquals(PodSession.SEARCH_LIMIT_MS, (rig.clock.nowMs - ended) / 100 * 100)
    }

    @Test
    fun `writes that fail in the handshake are a failure like the others, with pauses that grow`() {
        for (show in listOf(screen, PodScreen.Clock)) {
            val rig = PodRig(paired = true)
            rig.pod.failWrites = true
            rig.session.show(show)
            rig.session.start()
            val pauses = List(5) { before ->
                assertTrue(rig.runUntil { rig.pod.localDisconnects > before })
                assertEquals("$show", PodState.RETRY_WAIT, rig.session.state)
                rig.pod.ignition()
                rig.session.nextWakeMs() - rig.clock.nowMs
            }
            assertEquals("$show", listOf(2_000L, 4_000L, 8_000L, 15_000L, 15_000L), pauses)
        }
    }

    @Test
    fun `once found by the scan the pod is connected to straight after a drop, not scanned for`() {
        val rig = PodRig(paired = true)
        rig.pod.refuseConnect = true
        rig.session.start()
        rig.run(1_000)
        rig.pod.refuseConnect = false
        assertTrue(rig.runUntil { rig.ready() })
        assertEquals(1, rig.pod.scans)
        val connects = rig.pod.connectAts.size
        rig.session.show(screen)
        rig.run(100)
        rig.pod.dropByPod()
        rig.run(20)
        assertTrue(rig.runUntil { rig.ready() })
        assertEquals("no new scan", 1, rig.pod.scans)
        assertEquals(connects + 1, rig.pod.connectAts.size)
    }

    @Test
    fun `a connection that is refused is tried again by scanning`() {
        val rig = PodRig(paired = true)
        rig.pod.refuseConnect = true
        rig.session.start()
        rig.run(1_000)
        assertEquals(PodState.RETRY_WAIT, rig.session.state)
        rig.pod.refuseConnect = false
        assertTrue(rig.runUntil { rig.ready() })
        assertEquals(1, rig.pod.scans)
    }

    @Test
    fun `a connection that never answers is given up after 10 seconds`() {
        val rig = PodRig(paired = true)
        rig.pod.advertising = false
        rig.session.start()
        rig.run(9_900)
        assertEquals(PodState.CONNECTING, rig.session.state)
        rig.run(200)
        assertEquals(PodState.RETRY_WAIT, rig.session.state)
        assertEquals(1, rig.pod.localDisconnects.coerceAtLeast(1))
    }

    @Test
    fun `a pod that drops every link during the handshake is tried with growing pauses up to 15 seconds`() {
        val rig = PodRig(paired = true)
        rig.pod.dropAfterLinkMs = 300
        rig.session.start()
        rig.run(150_000)
        val gaps = rig.pod.connectAts.zipWithNext().map { (a, b) -> b - a }
        assertTrue("connections: ${rig.pod.connectAts.size}", rig.pod.connectAts.size >= 8)
        // Each gap is the pause plus the 0.6 s a connection lasts before the pod drops it (the 10 ms steps add a little).
        val pauses = gaps.take(6).map { (it - 600 + 50) / 100 * 100 }
        assertEquals(listOf(1_000L, 4_000L, 8_000L, 15_000L, 15_000L, 15_000L), pauses)
        assertTrue("capped: $gaps", gaps.drop(3).all { it - 600 in 15_000..15_100 })
        assertEquals(0, rig.pod.received.count { it.opcode == 0x10 })
    }

    @Test
    fun `a ready pod that then drops starts the pauses over`() {
        val rig = showing()
        repeat(3) {
            rig.pod.dropByPod()
            val at = rig.clock.nowMs
            rig.run(20)
            assertTrue(rig.runUntil { rig.ready() })
            assertTrue("${rig.pod.connectAts.last() - at}", rig.pod.connectAts.last() - at in 990..1_050)
            rig.run(500)
        }
    }

    // ---- A pod that is not there ----

    @Test
    fun `the scan is 15 seconds on and 15 seconds off`() {
        val rig = PodRig(paired = false)
        rig.pod.advertising = false
        rig.session.start()
        rig.run(95_000)
        assertEquals(4, rig.pod.scans)
        assertEquals(listOf(0L, 30_000L, 60_000L, 90_000L), rig.pod.scanAts.map { it / 10 * 10 })
        assertEquals(PodState.SCANNING, rig.session.state)
    }

    @Test
    fun `the scan is off in the pause`() {
        val rig = PodRig(paired = false)
        rig.pod.advertising = false
        rig.session.start()
        rig.run(14_000)
        assertTrue(rig.pod.scanning)
        rig.run(2_000)
        assertFalse(rig.pod.scanning)
        rig.run(14_000)
        assertTrue(rig.pod.scanning)
    }

    @Test
    fun `the pod that shows up in the pause is found in the next window`() {
        val rig = PodRig(paired = false)
        rig.pod.advertising = false
        rig.session.start()
        rig.run(20_000)
        rig.pod.ignition()
        rig.run(5_000)
        assertEquals(PodState.SCANNING, rig.session.state)
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        assertTrue(rig.clock.nowMs in 30_000..32_000)
    }

    @Test
    fun `after 30 minutes without the pod the session gives up`() {
        val rig = PodRig(paired = false)
        rig.pod.advertising = false
        rig.session.start()
        rig.run(30 * 60_000L - 1_000)
        assertEquals(PodState.SCANNING, rig.session.state)
        rig.run(2_000)
        assertEquals(PodState.GAVE_UP, rig.session.state)
        assertEquals(PodFailure.NOT_FOUND, rig.session.failure)
        assertFalse(rig.pod.scanning)
        rig.pod.ignition()
        rig.run(60_000)
        assertEquals(PodState.GAVE_UP, rig.session.state)
    }

    @Test
    fun `a session that gave up can start again`() {
        val rig = PodRig(paired = false)
        rig.pod.advertising = false
        rig.session.start()
        rig.run(31 * 60_000L)
        assertEquals(PodState.GAVE_UP, rig.session.state)
        rig.pod.ignition()
        rig.session.start()
        assertNull(rig.session.failure)
        assertTrue(rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
    }

    // ---- Chance ----

    @Test
    fun `a ride of ten minutes with drops of every kind ends with the latest screen on the pod`() {
        for (seed in 1..6) {
            val random = java.util.Random(seed * 7919L)
            val rig = PodRig(paired = true)
            rig.session.show(screen)
            assertTrue(rig.connect())
            var latest = screen
            for (second in 1..600) {
                latest = PodScreen.Nav(0x14 + random.nextInt(4), PodDistance(second, PodUnit.METERS), 0, false, 0xFF, PodBottom.None)
                rig.session.show(latest)
                when (random.nextInt(40)) {
                    0 -> rig.pod.dropByPod()
                    1 -> rig.pod.loseLink()
                    2 -> rig.pod.silentLoss()
                    3 -> rig.pod.ignition()
                }
                rig.run(1_000)
            }
            rig.pod.ignition()
            assertTrue("seed $seed: ${rig.session.state}", rig.runUntil(limitMs = 120_000) { rig.ready() && rig.pod.screen != null && rig.pod.linked })
            rig.run(1_500)
            assertArrayEquals("seed $seed", PodProtocol.screen(latest), rig.pod.screen)
            assertNull("seed $seed", rig.session.failure)
        }
    }

    @Test
    fun `the states go through the order of a drop and a return`() {
        val rig = showing()
        rig.recorder.states.clear()
        rig.pod.dropByPod()
        rig.run(20)
        assertTrue(rig.runUntil { rig.ready() })
        assertEquals(listOf(PodState.RETRY_WAIT, PodState.CONNECTING, PodState.HANDSHAKE, PodState.READY), rig.recorder.states)
    }
}
