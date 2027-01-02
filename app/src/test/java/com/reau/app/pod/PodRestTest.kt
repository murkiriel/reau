package com.reau.app.pod

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PodSession] with nothing to show on the pod ([PodRest]): a pod that ends its link is linked to again with nothing sent on the link, one that is switched off is noticed, and one that is switched on again is not
 * missed, however long after it a route begins. The fake pod has the ways of a real one here: it is found for 30 s, and holds a link on which nothing was drawn.
 */
class PodRestTest {
    private val screen = PodScreen.Nav(0x15, PodDistance(120, PodUnit.METERS), 0, false, 0xFF, PodBottom.None)

    private fun PodRig.standing() = session.state == PodState.STANDBY

    /** A pod that had a screen for 40 s and has just ended its link for want of one. Not [paired], it never said that it took its PIN. */
    private fun atRest(paired: Boolean = true): PodRig {
        val rig = PodRig(paired = paired)
        rig.pod.holdsIdleLink = true
        rig.pod.advertisesForMs = 30_000L
        rig.pod.answerPin = paired
        rig.session.show(screen)
        assertTrue(rig.connect(pin = "123456".takeUnless { paired }))
        rig.run(40_000)
        rig.session.show(PodScreen.Clock)
        assertTrue(rig.runUntil { rig.standing() })
        return rig
    }

    /** As [atRest], and linked to again for a minute. */
    private fun linkedAtRest(): PodRig = atRest().also { rig ->
        assertTrue(rig.runUntil(10_000) { rig.ready() })
        rig.run(60_000)
    }

    /** As [linkedAtRest], and then switched off, which was noticed. */
    private fun gone(): PodRig = linkedAtRest().also { rig ->
        rig.pod.ignitionOff()
        assertTrue(rig.runUntil { rig.session.rest == PodRest.GONE })
    }

    @Test
    fun `a pod that ends its link for want of a screen is linked to again, with nothing sent but the handshake`() {
        val rig = atRest()
        val ended = rig.clock.nowMs
        val seen = rig.pod.received.size
        assertTrue(rig.runUntil(10_000) { rig.ready() })
        assertTrue("it calls at once after a link it ends: ${rig.clock.nowMs - ended} ms", rig.clock.nowMs - ended < 5_000)
        rig.run(10 * 60_000L)
        assertTrue("the link is held", rig.ready() && rig.pod.linked)
        assertTrue("with the pod on its clock", rig.pod.onClock)
        val handshake = listOf(PodProtocol.OP_HANDSHAKE, PodProtocol.OP_SET_TIME, PodProtocol.OP_PING_VERSION, PodProtocol.OP_PING_VERSION, PodProtocol.OP_SERIAL)
        assertEquals(handshake, rig.pod.received.drop(seen).map { it.opcode })
        assertEquals("by one light scan", 1, rig.pod.quietScanAts.size)
        assertEquals("and no other", 0, rig.pod.scans)
        assertEquals("told as on its clock all along", listOf(PodRest.CLOCK), rig.recorder.rests)
        assertEquals("and nothing is due on that link", Long.MAX_VALUE, rig.session.nextWakeMs())
    }

    @Test
    fun `on that link a screen goes at once, and so does a call, and the rest comes back after each`() {
        val rig = linkedAtRest()
        val connects = rig.pod.connectCalls
        rig.session.show(screen)
        rig.run(200)
        assertArrayEquals(PodProtocol.screen(screen), rig.pod.screen)
        assertEquals(PodRest.NONE, rig.session.rest)
        assertEquals("no other link was made for it", connects, rig.pod.connectCalls)
        rig.session.show(PodScreen.Clock)
        assertTrue(rig.runUntil { rig.standing() })
        assertEquals(PodRest.CLOCK, rig.session.rest)
        assertTrue(rig.runUntil { rig.ready() })
        rig.session.setCallRinging(true)
        rig.run(200)
        assertTrue(rig.pod.callOverlay)
        rig.session.setCallRinging(false)
        assertTrue(rig.runUntil { rig.standing() })
        assertEquals(PodRest.CLOCK, rig.session.rest)
    }

    @Test
    fun `a pod switched off is told as gone after one window, and looked for in light windows of 15 seconds with pauses of 15, with no end`() {
        val rig = linkedAtRest()
        val off = rig.clock.nowMs
        rig.pod.ignitionOff(noticedMs = 5_000L)
        assertTrue(rig.runUntil { rig.session.rest == PodRest.GONE })
        val took = rig.clock.nowMs - off
        assertTrue("the link's end is noticed, the pause of 2 s and the window: $took ms", took in 22_000L..22_100L)
        assertFalse("the radio rests in the pause", rig.pod.scanning)
        val windows = rig.pod.quietScanAts.size
        rig.run(60 * 60_000L)
        assertTrue(rig.standing())
        val gaps = rig.pod.quietScanAts.drop(windows - 1).zipWithNext { a, b -> b - a }
        assertTrue("$gaps", gaps.size >= 119 && gaps.all { it == 30_000L })
        assertEquals("never the scan of a screen that waits", 0, rig.pod.scans)
        assertEquals("nor a link ended from this side", 0, rig.pod.localDisconnects)
        assertEquals(listOf(PodRest.CLOCK, PodRest.GONE), rig.recorder.rests)
        fun said(line: String) = rig.log.count { it.endsWith(line) }
        assertEquals("one line for each time it is looked for, this one and the one before it", 2, said("pod: nothing to show, looking for it with a light scan"))
        assertEquals("and one for the hour", 1, said("pod: not found in 15 s, switched off or far; still looked for, with nothing to show"))
    }

    @Test
    fun `a pod switched on again is linked to within the 30 seconds it can be found for, at whatever moment of the windows`() {
        for (moment in 0L..30_000L step 2_500L) {
            val rig = gone()
            rig.run(5 * 60_000L + moment)
            val on = rig.clock.nowMs
            rig.pod.ignition()
            assertTrue("$moment", rig.runUntil(30_000) { rig.ready() })
            assertTrue("$moment: ${rig.clock.nowMs - on} ms", rig.clock.nowMs - on < 20_000)
            assertEquals("the link is what there is to tell", PodRest.NONE, rig.session.rest)
            assertTrue("$moment", rig.pod.onClock)
        }
    }

    @Test
    fun `switched off and on with no route, the pod shows at once the route that begins minutes later`() {
        val rig = gone()
        rig.run(10 * 60_000L)
        rig.pod.ignition()
        rig.run(5 * 60_000L)
        rig.session.show(screen)
        rig.run(200)
        assertArrayEquals(PodProtocol.screen(screen), rig.pod.screen)
        assertEquals(1, rig.log.count { Regex("pod: back after \\d+ s with nothing to show \\(light scans: \\d+\\)$") in it })
    }

    @Test
    fun `a pod that ends one quiet link after the other is linked to less and less often, and told as on its clock all the while`() {
        val rig = atRest()
        rig.pod.holdsIdleLink = false
        rig.run(10 * 60_000L)
        // A link lasts the 5 s of the pod's own watchdog and takes a second and a half to make: what is left between two scans is the pause.
        val pauses = rig.pod.quietScanAts.zipWithNext { a, b -> (b - a - 6_500L) / 500L * 500L }
        assertEquals(listOf(1_000L, 4_000L, 8_000L, 15_000L, 15_000L), pauses.take(5))
        assertTrue("never the 30 s it can be found for: $pauses", pauses.all { it <= 15_000L })
        assertEquals(listOf(PodRest.CLOCK), rig.recorder.rests)
        rig.pod.holdsIdleLink = true
        assertTrue(rig.runUntil { rig.ready() })
        rig.run(PodRestSearch.SHORT_LINK_MS)
        rig.pod.dropByPod()
        assertTrue(rig.runUntil { rig.standing() })
        assertEquals("a link that was held begins the count again", rig.clock.nowMs + PodSession.RETRY_POD_MS, rig.session.nextWakeMs())
    }

    @Test
    fun `no more than four light scans begin in any 30 seconds, however often the Bluetooth goes off and on`() {
        val rig = gone()
        repeat(40) {
            rig.pod.bluetoothOn = false
            rig.session.bluetoothChanged(false)
            rig.run(500)
            rig.pod.bluetoothOn = true
            rig.session.bluetoothChanged(true)
            rig.run(1_000)
        }
        val starts = rig.pod.quietScanAts
        assertEquals("$starts", 4, starts.maxOf { from -> starts.count { it in from until from + 30_000L } })
    }

    @Test
    fun `a light scan keeps its distance from the scans of the other search too, the first one and the ones after it`() {
        for (window in 1..2) {
            val rig = PodRig(paired = true)
            rig.pod.hasKnownPod = false
            rig.pod.advertising = false
            rig.session.start()
            assertTrue(rig.runUntil { rig.pod.scans == window })
            rig.pod.ignition()
            assertTrue(rig.runUntil(5_000) { rig.ready() })
            rig.pod.loseLink()
            assertTrue(rig.runUntil { rig.pod.quietScanAts.isNotEmpty() })
            assertEquals("$window", rig.pod.scanAts.last() + PodRestSearch.SCAN_EVERY_MS, rig.pod.quietScanAts.first())
        }
    }

    @Test
    fun `found and not linked to three times in a row, the pod is told as gone, until a link is made`() {
        val rig = atRest()
        val connects = rig.pod.connectCalls
        rig.pod.refuseConnect = true
        assertTrue(rig.runUntil(30_000) { rig.session.rest == PodRest.GONE })
        assertEquals(3, rig.pod.connectCalls - connects)
        rig.pod.refuseConnect = false
        assertTrue(rig.runUntil(30_000) { rig.ready() })
        assertEquals(listOf(PodRest.CLOCK, PodRest.GONE, PodRest.NONE), rig.recorder.rests)
        assertFalse("the pauses of the other search are not for it", PodState.RETRY_WAIT in rig.recorder.states)
    }

    @Test
    fun `the tries that failed before a link are not counted with the ones after it`() {
        val rig = atRest()
        repeat(2) {
            val connects = rig.pod.connectCalls
            rig.pod.refuseConnect = true
            assertTrue(rig.runUntil { rig.pod.connectCalls == connects + PodRestSearch.MAX_MISSES - 1 && rig.standing() })
            rig.pod.refuseConnect = false
            assertTrue(rig.runUntil(30_000) { rig.ready() })
            rig.run(60_000)
            rig.pod.loseLink()
            assertTrue(rig.runUntil { rig.standing() })
        }
        assertEquals(listOf(PodRest.CLOCK), rig.recorder.rests)
    }

    @Test
    fun `the tries that failed at rest do not make a route wait`() {
        val rig = atRest()
        rig.pod.refuseConnect = true
        assertTrue(rig.runUntil(30_000) { rig.session.rest == PodRest.GONE })
        assertTrue(rig.runUntil(30_000) { rig.session.state == PodState.CONNECTING })
        rig.session.show(screen)
        assertTrue(rig.runUntil { rig.session.state == PodState.RETRY_WAIT })
        assertEquals("the pause of a first failure", rig.clock.nowMs + PodSession.RETRY_FIRST_MS, rig.session.nextWakeMs())
    }

    @Test
    fun `a pod not known to be paired is left alone, for it would show its PIN at each link`() {
        val rig = atRest(paired = false)
        val connects = rig.pod.connectCalls
        val seen = rig.pod.received.size
        assertTrue(rig.session.pairingPresumed)
        assertEquals("nothing is due", Long.MAX_VALUE, rig.session.nextWakeMs())
        rig.run(60 * 60_000L)
        assertTrue(rig.standing())
        assertEquals("told as it always was", PodRest.CLOCK, rig.session.rest)
        assertTrue(rig.pod.quietScanAts.isEmpty())
        rig.session.onPodFound()
        assertTrue("nor by what an old scan found, told late", rig.standing())
        assertEquals(connects, rig.pod.connectCalls)
        assertEquals(seen, rig.pod.received.size)
    }

    @Test
    fun `a route that begins after more than half an hour at rest has the whole of its search, and not what was left of it`() {
        for ((name, rig) in listOf("left alone on its clock" to atRest(paired = false), "gone" to gone())) {
            rig.pod.advertising = false
            rig.pod.hasKnownPod = false
            rig.run(31 * 60_000L)
            rig.session.show(screen)
            rig.run(29 * 60_000L)
            assertEquals(name, PodState.SCANNING, rig.session.state)
            rig.run(2 * 60_000L)
            assertEquals(name, PodState.GAVE_UP, rig.session.state)
            assertEquals(name, PodFailure.NOT_FOUND, rig.session.failure)
        }
    }

    @Test
    fun `a route in the middle of a light window begins the search of a lost pod, with a scan of its own that goes on`() {
        val rig = gone()
        rig.pod.hasKnownPod = false
        rig.run(5 * 60_000L)
        assertTrue(rig.runUntil { rig.pod.scanning })
        val light = rig.pod.quietScanAts.size
        rig.session.show(screen)
        assertEquals(PodState.SCANNING, rig.session.state)
        assertEquals(PodRest.NONE, rig.session.rest)
        assertTrue("it was not stopped with the light one", rig.pod.scanning)
        rig.run(5 * 60_000L)
        assertEquals("no light scan beside it", light, rig.pod.quietScanAts.size)
        rig.pod.ignition()
        assertTrue(rig.runUntil(40_000) { rig.pod.screen != null })
    }

    @Test
    fun `a route in the middle of a light window that connects directly ends the light scan`() {
        val rig = gone()
        assertTrue(rig.runUntil { rig.pod.scanning })
        rig.session.show(screen)
        assertEquals(PodState.CONNECTING, rig.session.state)
        assertFalse(rig.pod.scanning)
    }

    @Test
    fun `a route that begins while the quiet link is being made is shown on that link`() {
        for (state in listOf(PodState.CONNECTING, PodState.HANDSHAKE)) {
            val rig = atRest()
            assertTrue(rig.runUntil { rig.session.state == state })
            val connects = rig.pod.connectCalls
            rig.session.show(screen)
            assertEquals(state, rig.session.state)
            assertEquals("$state", PodRest.NONE, rig.session.rest)
            assertTrue(rig.runUntil(5_000) { rig.pod.screen != null })
            assertEquals("$state", connects, rig.pod.connectCalls)
        }
    }

    @Test
    fun `switched off by the rider at any moment of the rest, nothing goes on, and the next start connects`() {
        val moments = listOf<(PodRig) -> Boolean>(
            { it.standing() }, { it.pod.scanning }, { it.session.state == PodState.CONNECTING }, { it.session.state == PodState.HANDSHAKE }, { it.ready() },
        )
        for ((n, moment) in moments.withIndex()) {
            val rig = atRest()
            assertTrue("$n", rig.runUntil { moment(rig) })
            rig.session.stop()
            fun tries() = rig.pod.quietScanAts.size + rig.pod.scans + rig.pod.connectCalls
            val before = tries()
            rig.pod.ignition()
            rig.run(2 * 60_000L)
            assertEquals("$n", PodState.IDLE, rig.session.state)
            assertEquals("$n", PodRest.NONE, rig.session.rest)
            assertFalse("$n", rig.pod.scanning)
            assertEquals("$n", before, tries())
            rig.pod.ignition()
            assertTrue("$n", rig.connect())
            assertEquals("$n", PodRest.NONE, rig.session.rest)
        }
    }

    @Test
    fun `a link at rest lost by chance is made again, with the pod told as on its clock`() {
        val rig = linkedAtRest()
        rig.pod.loseLink()
        assertTrue(rig.runUntil { rig.standing() })
        assertTrue(rig.log.last(), rig.log.last().endsWith("pod: link lost with nothing to show"))
        assertTrue(rig.runUntil(10_000) { rig.ready() })
        assertEquals(listOf(PodRest.CLOCK), rig.recorder.rests)
    }

    @Test
    fun `a quiet link that had to be ended from this side leaves the pod silent, and it is told as gone`() {
        val rig = atRest()
        rig.pod.ackWrites = false
        assertTrue(rig.runUntil(40_000) { rig.session.rest == PodRest.GONE })
        assertEquals(1, rig.pod.localDisconnects)
        assertTrue(rig.standing())
        assertFalse("no search of the other kind for it", PodState.RETRY_WAIT in rig.recorder.states)
    }
}
