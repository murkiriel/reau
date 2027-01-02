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
        assertEquals("and what is due on that link is the next question about it", rig.pod.signalAts.last() + 20L + PodQuietLink.EVERY_MS, rig.session.nextWakeMs())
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
            assertEquals("$window", rig.pod.scanAts.last() + PodScanRoom.LIGHT_EVERY_MS, rig.pod.quietScanAts.first())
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
    fun `with no pod kept nothing is looked for either, for what is found may be another's`() {
        val rig = linkedAtRest()
        rig.pod.podKept = false
        val windows = rig.pod.quietScanAts.size
        rig.pod.loseLink()
        rig.run(60 * 60_000L)
        assertEquals(PodState.STANDBY to PodRest.CLOCK, rig.session.state to rig.session.rest)
        rig.pod.ignition()
        rig.session.show(screen)
        assertTrue(rig.runUntil { rig.ready() })
        rig.pod.ignitionOff()
        rig.run(10_000)
        rig.session.show(PodScreen.Clock)
        rig.run(29 * 60_000L)
        assertEquals("lost with a screen, it has the half hour", PodState.SCANNING to PodRest.NONE, rig.session.state to rig.session.rest)
        assertEquals(windows, rig.pod.quietScanAts.size)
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

    // ── lost with something to show that is over before the pod is back ────

    private fun PodRig.turnBluetooth(on: Boolean) {
        pod.bluetoothOn = on
        session.bluetoothChanged(on)
    }

    /** With a screen on, and the pod switched off long enough ago for its link to have fallen. */
    private fun lostWithScreen(): PodRig = linkedAtRest().also { rig ->
        rig.session.show(screen)
        rig.run(10_000)
        rig.pod.ignitionOff()
        rig.run(10_000)
        assertEquals("nothing is told of a pod that has something to show", PodRest.NONE, rig.session.rest)
    }

    /** How the search of a screen can be left with nothing to show, the bike switched off all the while. */
    private val leftWithNothing = listOf<Pair<String, () -> PodRig>>(
        "a call of 5 seconds, minutes after the bike was switched off" to {
            gone().also { rig ->
                rig.run(5 * 60_000L)
                rig.session.setCallRinging(true)
                rig.run(5_000)
                rig.session.setCallRinging(false)
            }
        },
        "a route ended on the phone three minutes after the bike was switched off" to {
            lostWithScreen().also { rig ->
                rig.run(3 * 60_000L)
                rig.session.show(PodScreen.Clock)
            }
        },
        "a route of 10 seconds" to {
            gone().also { rig ->
                rig.run(5 * 60_000L)
                rig.session.show(screen)
                rig.run(10_000)
                rig.session.show(PodScreen.Clock)
            }
        },
        "a route that ends with the Bluetooth off" to {
            linkedAtRest().also { rig ->
                rig.session.show(screen)
                rig.run(10_000)
                rig.turnBluetooth(on = false)
                rig.pod.ignitionOff()
                rig.run(60_000)
                rig.session.show(PodScreen.Clock)
                rig.run(60_000)
                rig.turnBluetooth(on = true)
            }
        },
    )

    @Test
    fun `lost with something to show that is over since, the pod is looked for with no end, and linked to when the bike is switched on`() {
        for ((way, left) in leftWithNothing) {
            val rig = left()
            assertTrue(way, rig.runUntil(PodSession.SCAN_WINDOW_MS + 100) { rig.standing() })
            assertEquals("$way: told as not there", PodRest.GONE, rig.session.rest)
            val hurried = rig.pod.scans
            rig.run(45 * 60_000L)
            assertTrue(way, rig.standing())
            assertEquals("$way: the radio rests as with any pod at rest", hurried, rig.pod.scans)
            val connects = rig.pod.connectCalls
            val seen = rig.pod.received.size
            rig.pod.ignition()
            assertTrue(way, rig.runUntil(20_000) { rig.ready() })
            assertEquals(way, connects + 1, rig.pod.connectCalls)
            assertEquals("$way: the link is what there is to tell", PodRest.NONE, rig.session.rest)
            rig.run(60_000)
            assertTrue("$way: with the pod on its clock", rig.ready() && rig.pod.onClock)
            assertEquals("$way: and nothing sent but the handshake", 5, rig.pod.received.size - seen)
            assertFalse("$way: it never gave up", PodState.GAVE_UP in rig.recorder.states)
            rig.session.show(screen)
            rig.run(200)
            assertArrayEquals(way, PodProtocol.screen(screen), rig.pod.screen)
        }
    }

    @Test
    fun `it is told as gone before it is a standby, which alone would be a pod that is fine`() {
        for ((way, left) in leftWithNothing) {
            val rig = left()
            assertTrue(way, rig.runUntil(PodSession.SCAN_WINDOW_MS + 100) { rig.standing() })
            val told = rig.recorder.both.takeLast(3)
            val search = told.first().first
            assertTrue("$way: $search", search in listOf(PodState.SCANNING, PodState.RETRY_WAIT, PodState.BLUETOOTH_OFF))
            assertEquals(way, listOf(search to PodRest.NONE, search to PodRest.GONE, PodState.STANDBY to PodRest.GONE), told)
            assertEquals(way, 1, rig.log.count { it.endsWith("pod: lost, and no screen waits for it; still looked for, with nothing to show") })
        }
    }

    @Test
    fun `the window that is open when the screen is over is seen to its end, and the light ones go on at the same pace`() {
        val rig = gone()
        rig.pod.hasKnownPod = false
        rig.run(5 * 60_000L)
        rig.session.show(screen)
        val opened = rig.clock.nowMs
        assertEquals(opened, rig.pod.scanAts.single())
        rig.run(10_000)
        rig.session.show(PodScreen.Clock)
        val light = rig.pod.quietScanAts.size
        rig.run(4_990)
        assertEquals(PodState.SCANNING to true, rig.session.state to rig.pod.scanning)
        rig.run(10)
        assertEquals(PodState.STANDBY to false, rig.session.state to rig.pod.scanning)
        rig.run(60_000)
        assertEquals(listOf(30_000L, 60_000L), rig.pod.quietScanAts.drop(light).map { it - opened })
    }

    @Test
    fun `switched on in that window, the pod is found by it`() {
        val rig = gone()
        rig.pod.hasKnownPod = false
        rig.session.show(screen)
        rig.run(10_000)
        rig.session.show(PodScreen.Clock)
        val light = rig.pod.quietScanAts.size
        rig.pod.ignition()
        assertTrue(rig.runUntil(4_000) { rig.ready() })
        assertEquals(light, rig.pod.quietScanAts.size)
    }

    @Test
    fun `over in a pause of that search, the light one takes it up there, and begins when the next window would`() {
        val rig = gone()
        rig.pod.hasKnownPod = false
        rig.session.show(screen)
        val opened = rig.clock.nowMs
        rig.run(20_000)
        assertEquals(PodState.SCANNING to false, rig.session.state to rig.pod.scanning)
        rig.session.show(PodScreen.Clock)
        val light = rig.pod.quietScanAts.size
        rig.run(10)
        assertTrue(rig.standing())
        rig.run(11_000)
        assertEquals(listOf(30_000L), rig.pod.quietScanAts.drop(light).map { it - opened })
    }

    @Test
    fun `over while a try is waited for, the next one is the light search's`() {
        val rig = linkedAtRest()
        rig.session.show(screen)
        rig.run(10_000)
        rig.pod.loseLink()
        assertTrue(rig.runUntil { rig.session.state == PodState.RETRY_WAIT })
        val due = rig.session.nextWakeMs()
        val connects = rig.pod.connectCalls
        rig.session.show(PodScreen.Clock)
        rig.run(due - rig.clock.nowMs - 10)
        assertEquals("the pause is seen to its end", PodState.RETRY_WAIT, rig.session.state)
        rig.run(20)
        assertTrue(rig.standing())
        assertEquals("with no direct try", connects, rig.pod.connectCalls)
        assertTrue(rig.runUntil(5_000) { rig.ready() })
        assertEquals("nor a scan of the other kind", 0, rig.pod.scans)
    }

    @Test
    fun `over while the Bluetooth is off, the first search once it is on is the light one`() {
        val rig = lostWithScreen()
        rig.turnBluetooth(on = false)
        rig.run(10_000)
        rig.session.show(PodScreen.Clock)
        rig.run(10_000)
        val (hurried, light) = rig.pod.scans to rig.pod.quietScanAts.size
        rig.turnBluetooth(on = true)
        rig.run(1_000)
        assertTrue(rig.standing())
        assertEquals(hurried to light + 1, rig.pod.scans to rig.pod.quietScanAts.size)
    }

    @Test
    fun `the search of a Ligar keeps its half hour, a call in it or not, and so does the one of the next Ligar`() {
        for (before in listOf(false, true)) for (call in listOf(false, true)) {
            val rig = if (before) linkedAtRest().also { it.session.stop() } else PodRig(paired = true)
            rig.pod.hasKnownPod = false
            rig.pod.ignitionOff(noticedMs = 0L)
            rig.run(100)
            val quiet = rig.pod.quietScanAts.size
            rig.session.start()
            rig.run(5 * 60_000L)
            if (call) rig.session.setCallRinging(true)
            rig.run(5_000)
            rig.session.setCallRinging(false)
            rig.run(PodSession.SEARCH_LIMIT_MS - 5 * 60_000L - 5_000L - 10L)
            assertEquals("$before $call", PodState.SCANNING, rig.session.state)
            rig.run(20)
            assertEquals("$before $call", PodState.GAVE_UP to PodFailure.NOT_FOUND, rig.session.state to rig.session.failure)
            assertEquals("no light scan in it", quiet, rig.pod.quietScanAts.size)
        }
    }

    @Test
    fun `half an hour with a screen that waits is given up, as it always was`() {
        val rig = lostWithScreen()
        rig.run(31 * 60_000L)
        assertEquals(PodState.GAVE_UP to PodFailure.NOT_FOUND, rig.session.state to rig.session.failure)
    }

    @Test
    fun `a search left with nothing to show has no half hour, and the next screen has a whole one`() {
        val rig = lostWithScreen()
        rig.run(29 * 60_000L)
        rig.session.show(PodScreen.Clock)
        rig.run(5 * 60_000L)
        assertTrue(rig.standing())
        rig.session.show(screen)
        rig.run(29 * 60_000L)
        assertEquals(PodState.SCANNING, rig.session.state)
    }

    @Test
    fun `nor is it given up when the half hour ends in the window that is being seen to its end`() {
        var across = 0
        for (failsInMs in 300L..7_300L step 1_000L) {
            val rig = lostWithScreen()
            val limit = rig.recorder.stateTimes.last { it.first == PodState.RETRY_WAIT }.second + PodSession.SEARCH_LIMIT_MS
            // Found some times and not linked to, the windows after that are no more where the ones of always are.
            rig.run(10 * 60_000L)
            rig.pod.refuseConnect = true
            rig.pod.connectDelayMs = failsInMs
            rig.pod.ignition()
            rig.run(limit - rig.clock.nowMs - 2_000)
            assertEquals(PodState.SCANNING, rig.session.state)
            if (rig.pod.scanning && rig.pod.scanAts.last() + PodSession.SCAN_WINDOW_MS > limit) across++
            rig.session.show(PodScreen.Clock)
            rig.run(PodSession.SCAN_WINDOW_MS)
            assertTrue("$failsInMs", rig.standing())
        }
        assertTrue("$across", across > 0)
    }

    @Test
    fun `a pod not known to be paired goes on as it was, with its half hour and no light scan`() {
        val rig = atRest(paired = false)
        rig.session.show(screen)
        rig.pod.ignitionOff(noticedMs = 0L)
        rig.run(10_000)
        rig.session.show(PodScreen.Clock)
        rig.run(25 * 60_000L)
        assertFalse(rig.standing())
        assertEquals(PodRest.NONE, rig.session.rest)
        rig.run(10 * 60_000L)
        assertEquals(PodState.GAVE_UP, rig.session.state)
        assertTrue(rig.pod.quietScanAts.isEmpty())
    }

    @Test
    fun `a link that had to be ended from this side before there was anything to show leaves no search of half an hour either`() {
        val rig = PodRig(paired = true)
        rig.pod.holdsIdleLink = true
        assertTrue(rig.connect())
        rig.pod.ackWrites = false
        assertTrue(rig.runUntil { rig.standing() })
        assertEquals(1, rig.pod.localDisconnects)
        rig.pod.ackWrites = true
        assertTrue(rig.runUntil(20_000) { rig.session.rest == PodRest.GONE })
        assertFalse(PodState.RETRY_WAIT in rig.recorder.states)
        rig.run(40 * 60_000L)
        rig.pod.ignition()
        assertTrue(rig.runUntil(31_000) { rig.ready() })
    }

    @Test
    fun `nor is a pod not known to be paired looked for then, to show its PIN again with nothing to show after it`() {
        val rig = PodRig(paired = false)
        rig.pod.answerPin = false
        assertTrue(rig.connect(pin = "123456"))
        rig.pod.ackWrites = false
        assertTrue(rig.runUntil { rig.standing() })
        assertEquals(1, rig.pod.localDisconnects)
        rig.pod.ackWrites = true
        rig.pod.ignition()
        rig.run(60 * 60_000L)
        assertEquals(PodState.STANDBY to PodRest.CLOCK, rig.session.state to rig.session.rest)
        assertEquals("asked for once, by the rider's own Ligar", 1, rig.recorder.pinAsks.size)
    }

    // ── scans that cannot see ──────────────────────────────────────────────

    @Test
    fun `a window in which nothing could be seen says nothing of the pod, and the next that can does`() {
        fun PodRig.blind() = log.count { it.endsWith("pod: the light scan could not look for it (refused, or the phone's Location is off)") }
        val rig = linkedAtRest()
        rig.pod.scanSees = false
        rig.pod.ignitionOff()
        val windows = rig.pod.quietScanAts.size
        rig.run(10 * 60_000L)
        assertEquals("told as it was", PodRest.CLOCK, rig.session.rest)
        assertTrue("and looked for all the same: some phones do bring a result", rig.pod.quietScanAts.size - windows in 19..21)
        assertEquals("with one line", 1, rig.blind())
        rig.pod.scanSees = true
        assertTrue(rig.runUntil(31_000) { rig.session.rest == PodRest.GONE })
        rig.pod.scanSees = false
        rig.run(5 * 60_000L)
        assertEquals("gone, and as it was again", PodRest.GONE, rig.session.rest)
        assertEquals(1, rig.blind())
        rig.pod.scanSees = true
        rig.pod.ignition()
        assertTrue(rig.runUntil(31_000) { rig.ready() })
        rig.run(60_000)
        rig.pod.scanSees = false
        rig.pod.ignitionOff()
        rig.run(5 * 60_000L)
        assertEquals("and one for the next time it is looked for", 2, rig.blind())
    }

    // ── Android's measure of the scans, the two searches together ──────────

    /** The most scans, of both searches, that began in any 30 s. */
    private fun PodRig.mostScans(): Int = (pod.scanAts + pod.quietScanAts).let { all -> all.maxOf { from -> all.count { it in from until from + 30_000L } } }

    @Test
    fun `no more than five scans begin in any 30 seconds, whatever asks for them`() {
        val asked = lostWithScreen()
        repeat(40) {
            asked.turnBluetooth(on = false)
            asked.run(500)
            asked.turnBluetooth(on = true)
            asked.run(1_000)
        }
        assertEquals(PodScanRoom.MOST, asked.mostScans())
        val mixed = gone()
        mixed.pod.hasKnownPod = false
        repeat(40) { n ->
            mixed.session.show(if (n % 2 == 0) screen else PodScreen.Clock)
            mixed.turnBluetooth(on = false)
            mixed.run(700)
            mixed.turnBluetooth(on = true)
            mixed.run(900)
        }
        assertEquals(PodScanRoom.MOST, mixed.mostScans())
    }

    @Test
    fun `a window with no room for its scan waits for it, and is a whole one then`() {
        val rig = lostWithScreen()
        rig.run(60_000)
        val before = rig.pod.scans
        repeat(7) {
            rig.turnBluetooth(on = false)
            rig.run(100)
            rig.turnBluetooth(on = true)
            rig.run(100)
        }
        val all = rig.pod.scanAts.drop(before - 1)
        val room = all[all.size - PodScanRoom.MOST] + PodScanRoom.IN_MS
        assertEquals(PodState.SCANNING to false, rig.session.state to rig.pod.scanning)
        assertEquals(room, rig.session.nextWakeMs())
        val scans = rig.pod.scans
        assertTrue(rig.runUntil(40_000) { rig.pod.scans > scans })
        assertEquals(room, rig.pod.scanAts.last())
        rig.run(PodSession.SCAN_WINDOW_MS - 10)
        assertTrue(rig.pod.scanning)
        rig.run(10)
        assertFalse(rig.pod.scanning)
    }
}
