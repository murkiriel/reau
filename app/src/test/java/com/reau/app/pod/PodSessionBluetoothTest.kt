package com.reau.app.pod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [PodSession] with the phone's Bluetooth off: it waits instead of scanning for nothing, and goes on the moment the Bluetooth is on. */
class PodSessionBluetoothTest {
    private val screen = PodScreen.Nav(0x15, PodDistance(120, PodUnit.METERS), 0, false, 0xFF, PodBottom.None)

    private fun off(paired: Boolean = true): PodRig = PodRig(paired = paired).also { it.pod.bluetoothOn = false }

    @Test
    fun `a start with the Bluetooth off waits, with no scan and no connection, and says so once`() {
        val rig = off()
        rig.session.start()
        rig.run(1_000)
        assertEquals(PodState.BLUETOOTH_OFF, rig.session.state)
        assertEquals(0, rig.pod.scans)
        assertEquals(0, rig.pod.connectCalls)
        assertEquals(1, rig.log.count { it.endsWith("pod: Bluetooth is off, waiting for it") })
        assertTrue("only the look at the Bluetooth is due, not a scan", rig.session.nextWakeMs() - rig.clock.nowMs <= PodSession.BLUETOOTH_POLL_MS)
    }

    @Test
    fun `no time limit runs while it waits, after 31 minutes it has not given up, and the Bluetooth coming on starts the search`() {
        val rig = off(paired = false)
        rig.session.start()
        rig.run(31 * 60_000L)
        assertEquals(PodState.BLUETOOTH_OFF, rig.session.state)
        assertEquals(0, rig.pod.scans)
        rig.pod.bluetoothOn = true
        rig.session.bluetoothChanged(true)
        assertEquals("the scan starts at once, not at a timeout", PodState.SCANNING, rig.session.state)
        assertEquals(1, rig.pod.scans)
        assertTrue(rig.log.any { it.endsWith("pod: Bluetooth turned on, scanning again") })
        assertTrue("the pod is found and connected", rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
        assertEquals("the search limit counts from the Bluetooth coming on", null, rig.session.failure)
    }

    @Test
    fun `a pod found before the Bluetooth went off is not trusted, the search after it scans`() {
        val rig = PodRig(paired = true)
        assertTrue(rig.pod.hasKnownPod)
        rig.pod.bluetoothOn = false
        rig.session.start()
        assertEquals(PodState.BLUETOOTH_OFF, rig.session.state)
        rig.pod.bluetoothOn = true
        rig.session.bluetoothChanged(true)
        assertEquals(1, rig.pod.scans)
        assertEquals(0, rig.pod.connectCalls)
        assertTrue(rig.runUntil { rig.ready() })
    }

    @Test
    fun `the Bluetooth going off while the pod is ready clears the link, as a loss does, and says Bluetooth off and not searching`() {
        val rig = PodRig(paired = true)
        rig.session.show(screen)
        assertTrue(rig.connect())
        rig.run(500)
        val states = rig.recorder.states.size
        rig.pod.bluetoothOn = false
        rig.session.bluetoothChanged(false)
        assertEquals(PodState.BLUETOOTH_OFF, rig.session.state)
        assertEquals(listOf(PodState.BLUETOOTH_OFF), rig.recorder.states.drop(states))
        assertEquals("the link was ended from this side", 1, rig.pod.localDisconnects)
        assertFalse(rig.pod.linked)
        assertTrue(rig.log.any { it.endsWith("pod: Bluetooth turned off") })
        // Nothing is written, nothing tried, for as long as it waits.
        val writes = rig.pod.writeStarts.size
        rig.run(60_000)
        assertEquals(writes, rig.pod.writeStarts.size)
        assertEquals(PodState.BLUETOOTH_OFF, rig.session.state)
        assertEquals(0, rig.pod.scans)
    }

    @Test
    fun `the Bluetooth going off drops the write in flight and what was queued, so no timer of the old link is left`() {
        val rig = PodRig(paired = true)
        rig.session.show(screen)
        assertTrue(rig.connect())
        rig.pod.ackWrites = false
        rig.run(1_500)
        assertTrue("a write is waiting for its end, with the watchdog due", rig.session.nextWakeMs() != Long.MAX_VALUE)
        rig.pod.bluetoothOn = false
        rig.session.bluetoothChanged(false)
        assertEquals("only the look at the Bluetooth is due, none of the old link's timers", rig.clock.nowMs + PodSession.BLUETOOTH_POLL_MS, rig.session.nextWakeMs())
        rig.run(10_000)
        assertEquals("the old watchdog did not end anything", PodState.BLUETOOTH_OFF, rig.session.state)
    }

    @Test
    fun `off then on again reconnects and brings the screen back`() {
        val rig = PodRig(paired = true)
        rig.session.show(screen)
        assertTrue(rig.connect())
        rig.pod.bluetoothOn = false
        rig.session.bluetoothChanged(false)
        rig.pod.advertising = true
        rig.run(5_000)
        rig.pod.bluetoothOn = true
        rig.session.bluetoothChanged(true)
        assertTrue(rig.runUntil { rig.ready() })
        assertTrue(rig.runUntil { rig.pod.screen != null })
        assertTrue(rig.session.failure == null)
    }

    @Test
    fun `a change of the Bluetooth that changes nothing is not heard, and an idle or given-up session ignores it`() {
        val idle = PodRig()
        idle.session.bluetoothChanged(false)
        idle.session.bluetoothChanged(true)
        assertEquals(PodState.IDLE, idle.session.state)
        assertTrue(idle.recorder.states.isEmpty())

        val rig = PodRig(paired = true)
        rig.session.show(screen)
        assertTrue(rig.connect())
        rig.session.bluetoothChanged(true)
        assertTrue("on while ready: nothing happens", rig.ready())

        rig.pod.bluetoothOn = false
        rig.session.bluetoothChanged(false)
        val told = rig.recorder.states.size
        rig.session.bluetoothChanged(false)
        assertEquals("off twice is told once", told, rig.recorder.states.size)
        assertEquals("and said once", 1, rig.log.count { it.endsWith("pod: Bluetooth turned off") })

        val gave = PodRig(paired = false)
        gave.pod.advertising = false
        gave.session.start()
        gave.run(31 * 60_000L)
        assertEquals(PodState.GAVE_UP, gave.session.state)
        gave.session.bluetoothChanged(false)
        gave.session.bluetoothChanged(true)
        assertEquals("a session that gave up begins again only at start()", PodState.GAVE_UP, gave.session.state)
    }

    @Test
    fun `the Bluetooth off in the middle of a scan stops the scan, and a retry that finds it off waits`() {
        val rig = PodRig(paired = false)
        rig.pod.advertising = false
        rig.session.start()
        rig.run(1_000)
        assertTrue(rig.pod.scanning)
        rig.pod.bluetoothOn = false
        rig.session.bluetoothChanged(false)
        assertFalse("the scan is stopped", rig.pod.scanning)
        assertEquals(PodState.BLUETOOTH_OFF, rig.session.state)

        // A link that failed, whose pause ends with the Bluetooth off.
        val retry = PodRig(paired = true)
        retry.session.show(screen)
        assertTrue(retry.connect())
        retry.pod.loseLink()
        retry.run(100)
        assertEquals(PodState.RETRY_WAIT, retry.session.state)
        retry.pod.bluetoothOn = false
        retry.run(3_000)
        assertEquals("the pause ended with it off: waits, no connection or scan", PodState.BLUETOOTH_OFF, retry.session.state)
        assertEquals(0, retry.pod.scans)
    }

    /** A screen shown and taken away: the pod ends the link by itself and the session is in STANDBY. Not [paired], the pod never said that it took its PIN. */
    private fun standby(paired: Boolean = true): PodRig {
        val rig = PodRig(paired = paired)
        rig.pod.answerPin = paired
        rig.session.show(screen)
        assertTrue(rig.connect(pin = "123456".takeUnless { paired }))
        rig.run(1_000)
        rig.session.show(PodScreen.Clock)
        assertTrue(rig.runUntil(8_000) { rig.session.state == PodState.STANDBY })
        return rig
    }

    @Test
    fun `on standby with the pod looked for, the Bluetooth off is told and nothing is looked for, and on again it goes on from there`() {
        val rig = standby()
        val scans = rig.pod.scans
        rig.pod.bluetoothOn = false
        rig.session.bluetoothChanged(false)
        assertEquals(PodState.BLUETOOTH_OFF, rig.session.state)
        assertEquals("the pod is at rest all the same", PodRest.CLOCK, rig.session.rest)
        rig.run(10_000)
        assertTrue(rig.pod.quietScanAts.isEmpty())
        rig.pod.bluetoothOn = true
        rig.session.bluetoothChanged(true)
        assertEquals(PodState.STANDBY, rig.session.state)
        assertTrue(rig.runUntil(5_000) { rig.ready() })
        assertEquals("by the light scan and no other", listOf(scans, 1), listOf(rig.pod.scans, rig.pod.quietScanAts.size))
        assertEquals(listOf(PodRest.CLOCK), rig.recorder.rests)
    }

    @Test
    fun `a pod that was gone when the Bluetooth went off is gone when it is on again, until it is found`() {
        val rig = standby()
        rig.pod.advertising = false
        assertTrue(rig.runUntil { rig.session.rest == PodRest.GONE })
        assertTrue(rig.runUntil { rig.pod.scanning })
        rig.pod.bluetoothOn = false
        rig.session.bluetoothChanged(false)
        assertFalse("the light scan is stopped", rig.pod.scanning)
        rig.run(40_000)
        rig.pod.bluetoothOn = true
        rig.session.bluetoothChanged(true)
        assertEquals(PodState.STANDBY, rig.session.state)
        assertEquals(PodRest.GONE, rig.session.rest)
        rig.pod.ignition()
        assertTrue(rig.runUntil(5_000) { rig.ready() })
        assertEquals(listOf(PodRest.CLOCK, PodRest.GONE, PodRest.NONE), rig.recorder.rests)
    }

    @Test
    fun `on standby the Bluetooth that went off with its broadcast lost is noticed when the next window is due, and no scan is asked for`() {
        val rig = standby()
        rig.pod.bluetoothOn = false
        assertTrue(rig.runUntil(PodSession.RETRY_POD_MS + 100) { rig.session.state == PodState.BLUETOOTH_OFF })
        assertTrue(rig.pod.quietScanAts.isEmpty())
        rig.pod.bluetoothOn = true
        assertTrue(rig.runUntil(10_000) { rig.ready() })
    }

    @Test
    fun `on standby with a pod not known to be paired, the Bluetooth off and on is no loss, no search and no state change, and a screen asked for after it connects`() {
        val rig = standby(paired = false)
        val states = rig.recorder.states.size
        val scans = rig.pod.scans
        val connects = rig.pod.connectCalls
        rig.pod.bluetoothOn = false
        rig.session.bluetoothChanged(false)
        rig.run(10_000)
        rig.pod.bluetoothOn = true
        rig.session.bluetoothChanged(true)
        rig.run(10_000)
        assertEquals(PodState.STANDBY, rig.session.state)
        assertEquals("not told to the machine, so no loss is counted", states, rig.recorder.states.size)
        assertEquals(scans, rig.pod.scans)
        assertEquals(connects, rig.pod.connectCalls)
        assertFalse(rig.log.any { it.contains("Bluetooth turned") })
        rig.session.show(screen)
        assertTrue("it asks its PIN again", rig.runUntil { rig.session.state == PodState.PIN_NEEDED })
    }

    @Test
    fun `a screen asked for on standby while the Bluetooth is off waits for it, and the Bluetooth coming on connects`() {
        val rig = standby()
        rig.pod.bluetoothOn = false
        rig.session.bluetoothChanged(false)
        rig.session.show(screen)
        assertEquals(PodState.BLUETOOTH_OFF, rig.session.state)
        rig.pod.bluetoothOn = true
        rig.session.bluetoothChanged(true)
        assertTrue(rig.runUntil { rig.ready() })
    }

    @Test
    fun `a ready link with no screen wanted goes back to standby when the Bluetooth is on again, and to a search when a screen is wanted by then`() {
        val rig = PodRig(paired = true)
        assertTrue(rig.connect())
        rig.pod.bluetoothOn = false
        rig.session.bluetoothChanged(false)
        assertEquals(PodState.BLUETOOTH_OFF, rig.session.state)
        rig.pod.bluetoothOn = true
        rig.session.bluetoothChanged(true)
        assertEquals(PodState.STANDBY, rig.session.state)
        assertEquals("on its clock, and not as one that was lost with a screen", listOf(PodRest.CLOCK), rig.recorder.rests)
        assertEquals(0, rig.pod.scans)

        val wanted = PodRig(paired = true)
        assertTrue(wanted.connect())
        wanted.pod.bluetoothOn = false
        wanted.session.bluetoothChanged(false)
        wanted.session.show(screen)
        wanted.pod.bluetoothOn = true
        wanted.session.bluetoothChanged(true)
        assertEquals(PodState.SCANNING, wanted.session.state)
    }

    private fun PodRig.turnOff() {
        pod.bluetoothOn = false
        session.bluetoothChanged(false)
    }

    @Test
    fun `with nothing to show the Bluetooth off leaves the pod on its clock, and with a screen it is gone when the screen is over, the Bluetooth off all the while`() {
        val quiet = PodRig(paired = true)
        assertTrue(quiet.connect())
        quiet.turnOff()
        val told = listOf(PodState.READY to PodRest.CLOCK, PodState.BLUETOOTH_OFF to PodRest.CLOCK)
        assertEquals("told before the state, which alone would be a loss with a screen", told, quiet.recorder.both.takeLast(2))
        quiet.run(60_000)
        assertEquals("and no more is known of it meanwhile", told.last(), quiet.recorder.both.last())

        val route = PodRig(paired = true)
        route.session.show(screen)
        assertTrue(route.connect())
        route.turnOff()
        route.run(60_000)
        assertEquals(PodRest.NONE, route.session.rest)
        route.session.show(PodScreen.Clock)
        route.run(10)
        assertEquals(PodState.BLUETOOTH_OFF to PodRest.GONE, route.session.state to route.session.rest)
        route.session.show(screen)
        route.run(60_000)
        assertEquals("and the next screen waits for it again", PodState.BLUETOOTH_OFF to PodRest.NONE, route.session.state to route.session.rest)
    }

    @Test
    fun `with the Bluetooth off a pod that was not linked to since Ligar is not at rest, and one not known to be paired is, and is not looked for after it`() {
        val never = off()
        never.session.start()
        never.run(60_000)
        assertEquals(PodState.BLUETOOTH_OFF to PodRest.NONE, never.session.state to never.session.rest)
        val presumed = PodRig(paired = false)
        presumed.pod.answerPin = false
        assertTrue(presumed.connect(pin = "123456"))
        presumed.turnOff()
        presumed.run(60_000)
        assertEquals(PodState.BLUETOOTH_OFF to PodRest.CLOCK, presumed.session.state to presumed.session.rest)
        presumed.pod.bluetoothOn = true
        presumed.session.bluetoothChanged(true)
        presumed.pod.ignition()
        presumed.run(60_000)
        assertEquals(PodState.STANDBY to PodRest.CLOCK, presumed.session.state to presumed.session.rest)
        assertEquals("its PIN is not shown again with nothing to show after it", 1, presumed.recorder.pinAsks.size)
    }

    @Test
    fun `a pod at rest that is forgotten while the Bluetooth is off is not looked for when it is on again, and neither is any other`() {
        val rig = standby()
        val scans = rig.pod.scans
        rig.turnOff()
        rig.pod.podKept = false
        rig.pod.bluetoothOn = true
        rig.session.bluetoothChanged(true)
        rig.pod.ignition()
        rig.run(5 * 60_000L)
        assertEquals(PodState.STANDBY, rig.session.state)
        assertEquals(listOf(scans, 0), listOf(rig.pod.scans, rig.pod.quietScanAts.size))
    }

    @Test
    fun `with the broadcast lost, the session finds the Bluetooth on by looking at it every five seconds, never sooner`() {
        assertEquals(5_000L, PodSession.BLUETOOTH_POLL_MS)
        val rig = PodRig(paired = true)
        rig.session.show(screen)
        assertTrue(rig.connect())
        rig.pod.bluetoothOn = false
        rig.session.bluetoothChanged(false)
        val offAt = rig.clock.nowMs
        // The link the phone ended: the pod advertises again only after the ignition.
        rig.pod.advertising = true
        rig.run(5_500)
        assertEquals("the look at 5 s found it still off: it keeps waiting, with no scan", PodState.BLUETOOTH_OFF, rig.session.state)
        assertEquals(0, rig.pod.scans)
        rig.pod.bluetoothOn = true
        rig.run(3_000)
        assertEquals("on, but not looked at before the next 5 s", PodState.BLUETOOTH_OFF, rig.session.state)
        rig.run(2_000 + 100)
        assertTrue("found by the look at 10 s, at ${rig.clock.nowMs - offAt} ms", rig.session.state != PodState.BLUETOOTH_OFF)
        assertTrue(rig.log.any { it.endsWith("pod: Bluetooth found on by the check, not by the broadcast") })
        assertTrue(rig.runUntil { rig.ready() })
    }

    @Test
    fun `the check at the start finds the Bluetooth on too`() {
        val rig = off()
        rig.session.start()
        rig.run(2_000)
        assertEquals(PodState.BLUETOOTH_OFF, rig.session.state)
        rig.pod.bluetoothOn = true
        assertTrue(rig.runUntil(5_500) { rig.session.state != PodState.BLUETOOTH_OFF })
        assertTrue(rig.runUntil { rig.ready() })
    }
}
