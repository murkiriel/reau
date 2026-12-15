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
        assertEquals(Long.MAX_VALUE, rig.session.nextWakeMs())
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
        assertEquals("nothing is due until the Bluetooth is on", Long.MAX_VALUE, rig.session.nextWakeMs())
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
}
