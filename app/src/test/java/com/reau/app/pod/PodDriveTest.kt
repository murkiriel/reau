package com.reau.app.pod

import com.reau.app.aa.AaCaller
import com.reau.app.aa.NavGuidance
import java.time.LocalTime
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What drives the session in the pod mode: guidance to a screen, a ringing call to the overlay, a tick that respects the session's wake and the adapter's holds. */
class PodDriveTest {
    private fun left(meters: Int = 300) = NavGuidance(
        active = true, maneuverType = 8, distanceToManeuverMeters = meters, distanceRemainingMeters = 5_000, timeToArrivalSeconds = 600, estimatedTimeAtArrival = "17:41",
    )

    private class Rig(val pod: PodRig = PodRig(paired = true)) {
        var night = false
        val adapter = PodNavAdapter(pod.clock::read, { LocalTime.of(14, 5) }, { PodNavOptions(night = night) })
        val drive = PodDrive(pod.session, adapter, pod.clock::read)

        /** Lets [ms] pass, ticking when the drive says (and when [pod] steps), as the service's loop does. */
        fun run(ms: Long) {
            val end = pod.clock.nowMs + ms
            while (pod.clock.nowMs < end) {
                pod.run(PodRig.SLICE_MS)
                drive.tick()
            }
        }

        fun nav(fromMs: Long = 0L) = pod.received(fromMs).filter { it.opcode == 0x10 }
    }

    private fun ready(): Rig = Rig().also {
        it.pod.session.start()
        assertTrue(it.pod.runUntil { it.pod.ready() })
    }

    @Test
    fun `guidance becomes the screen of the adapter, written to the pod at once`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(left())
        rig.run(200)
        val expected = PodProtocol.screen(rig.adapter.screen(left()))
        assertArrayEquals(expected, rig.nav(at).first().bytes)
    }

    @Test
    fun `a route announced with no maneuver writes no frame at all, and the first maneuver is the first one`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(NavGuidance(active = true))
        rig.run(3_000)
        assertTrue("nothing was sent for an empty route: ${rig.nav(at)}", rig.nav(at).isEmpty())
        rig.drive.onGuidance(left())
        rig.run(200)
        val first = rig.nav(at).first().bytes
        assertArrayEquals(PodProtocol.screen(rig.adapter.screen(left())), first)
        assertTrue("not the empty frame (unknown icon)", first[2] != PodManeuverMap.UNKNOWN.toByte())
    }

    @Test
    fun `a maneuver with no distance writes no frame for minutes, and its first frame is the one with the distance`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        // The turn left of the table test: icon 0x14, the distance (30 m) sixteen seconds late; and Maps' departure that never has one.
        val turnLeft = NavGuidance(active = true, maneuverType = 7)
        val depart = NavGuidance(active = true, maneuverType = 1, distanceRemainingMeters = 998_181)
        repeat(4) {
            rig.drive.onGuidance(turnLeft)
            rig.run(4_000)
            rig.drive.onGuidance(depart)
            rig.run(4_000)
        }
        assertTrue("no frame of a maneuver at an invented 0 m: ${rig.nav(at)}", rig.nav(at).isEmpty())
        rig.drive.onGuidance(turnLeft.copy(distanceToManeuverMeters = 30))
        // The pod drops the link after some seconds with no screen, as it does with no route: the session finds it again, and the screen goes out when it is back.
        assertTrue(rig.pod.runUntil { rig.pod.ready() })
        rig.run(2_000)
        val first = rig.nav(at).first().bytes
        assertEquals(0x14, first[2].toInt())
        assertEquals(30, first[4].toInt())
        assertEquals(1, first[5].toInt())
    }

    @Test
    fun `a maneuver with no distance in the middle of a route leaves the screen on the pod, repeated each second, and never a 0 m`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(left(120))
        rig.run(1_500)
        val sofar = rig.nav(at).size
        rig.drive.onGuidance(NavGuidance(active = true, maneuverType = 7))
        rig.run(6_000)
        val frames = rig.nav(at)
        assertTrue("the watchdog goes on being fed: ${frames.size - sofar} more frames", frames.size - sofar >= 5)
        assertTrue("every frame is the arrow with its 120 m", frames.all { it.bytes[2].toInt() == 0x15 && it.bytes[4].toInt() == 120 })
    }

    @Test
    fun `the last maneuver is kept for the stats line, and a new run forgets it`() {
        val rig = ready()
        assertEquals(null, rig.drive.lastNav)
        rig.drive.onGuidance(left(300))
        val nav = rig.drive.lastNav
        assertEquals(0x15, nav?.icon)
        assertEquals(PodDistance(300, PodUnit.METERS), nav?.distance)
        rig.drive.onGuidance(NavGuidance.INACTIVE)
        assertEquals("the last maneuver stays while another screen shows", nav, rig.drive.lastNav)
        rig.drive.reset()
        assertEquals(null, rig.drive.lastNav)
    }

    @Test
    fun `the guidance is written without waiting for the next tick`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(left())
        rig.pod.run(150)
        assertTrue("the frame went with no tick in between", rig.nav(at).isNotEmpty())
    }

    @Test
    fun `the same screen is not asked for again, and the session repeats it by itself every second`() {
        val rig = ready()
        rig.drive.onGuidance(left())
        val at = rig.pod.clock.nowMs
        rig.run(10_000)
        assertTrue("frames: ${rig.nav(at).size}", rig.nav(at).size in 9..11)
        assertEquals(PodState.READY, rig.pod.session.state)
    }

    @Test
    fun `a call that rings is told to the session, and one that was answered is not ringing`() {
        val rig = ready()
        rig.drive.onCaller(AaCaller("x"))
        rig.run(300)
        assertTrue(rig.pod.received().any { it.opcode == 0x40 && it.second == 0x05 })
        val before = rig.pod.received().count { it.opcode == 0x40 }
        rig.drive.onCaller(AaCaller("x", inCall = true))
        rig.run(3_000)
        assertEquals("an answered call is not drawn as ringing", before, rig.pod.received().count { it.opcode == 0x40 })
        rig.drive.onCaller(null)
        rig.drive.onCaller(AaCaller("y"))
        rig.run(300)
        assertTrue(rig.pod.received().count { it.opcode == 0x40 } > before)
    }

    @Test
    fun `the tick comes back when the session wants, at least 10 ms and at most a second`() {
        val rig = Rig()
        assertEquals("nothing started: the longest", PodDrive.MAX_WAIT_MS, rig.drive.tick())
        rig.pod.session.start()
        val wait = rig.drive.tick()
        assertTrue("$wait", wait in PodDrive.MIN_WAIT_MS..PodDrive.MAX_WAIT_MS)
        assertEquals("the scan window is 15 s, so the second is the cap", PodDrive.MAX_WAIT_MS, wait)
    }

    @Test
    fun `the wait is a second at most and 10 ms at least`() {
        assertEquals(1_000L, PodDrive.MAX_WAIT_MS)
        assertEquals(10L, PodDrive.MIN_WAIT_MS)
    }

    @Test
    fun `a session due before the cap sets the wait`() {
        val rig = Rig()
        rig.pod.session.start()
        assertTrue(rig.pod.runUntil { rig.pod.session.state == PodState.HANDSHAKE })
        val due = rig.pod.session.nextWakeMs()
        val wait = rig.drive.tick()
        assertEquals(minOf(PodDrive.MAX_WAIT_MS, maxOf(PodDrive.MIN_WAIT_MS, due - rig.pod.clock.nowMs)), wait)
    }

    @Test
    fun `a session due in a few milliseconds is waited for at least 10`() {
        val rig = Rig()
        rig.pod.session.start()
        assertTrue(rig.pod.runUntil { rig.pod.session.state == PodState.HANDSHAKE })
        val due = rig.pod.session.nextWakeMs()
        rig.pod.clock.nowMs = due - 3
        assertEquals(PodDrive.MIN_WAIT_MS, rig.drive.tick())
    }

    @Test
    fun `the adapter's hold ends with the clock, with no new guidance - the status screen goes back to the pod's clock`() {
        val rig = ready()
        rig.drive.onGuidance(left())
        rig.run(1_000)
        rig.drive.onGuidance(NavGuidance.INACTIVE_BY_STATUS)
        rig.run(1_500)
        assertTrue("the status screen is up", rig.nav(rig.pod.clock.nowMs - 1_500).isNotEmpty())
        val at = rig.pod.clock.nowMs
        rig.run(PodNavAdapter.WAIT_MS + 3_000)
        // After the wait nothing more is sent, and the pod goes back to its clock by itself.
        assertTrue("frames after the hold: ${rig.nav(at + PodNavAdapter.WAIT_MS + 1_500).size}", rig.nav(at + PodNavAdapter.WAIT_MS + 1_500).isEmpty())
    }

    @Test
    fun `a change of the options reaches the next screen`() {
        val rig = ready()
        rig.drive.onGuidance(left())
        rig.run(1_100)
        val day = rig.nav().last().bytes
        rig.night = true
        rig.drive.onGuidance(left(250))
        rig.run(300)
        val night = rig.nav().last().bytes
        assertFalse(day.contentEquals(night))
    }

    @Test
    fun `a reset forgets the route, the ringing call and the screen asked, for the next run`() {
        val rig = ready()
        rig.drive.onGuidance(left())
        rig.drive.onCaller(AaCaller("x"))
        rig.run(500)
        rig.drive.reset()
        rig.pod.session.stop()
        rig.pod.pod.ignition()
        rig.pod.session.start()
        assertTrue(rig.pod.runUntil { rig.pod.ready() })
        val at = rig.pod.clock.nowMs
        rig.run(3_000)
        assertTrue("nothing of the last run is sent again: ${rig.pod.received(at).map { it.hex }}", rig.pod.received(at).none { it.opcode == 0x10 || it.opcode == 0x40 })
    }

    @Test
    fun `before the session starts, a guidance or a call changes nothing and breaks nothing`() {
        val rig = Rig()
        rig.drive.onGuidance(left())
        rig.drive.onCaller(AaCaller("x"))
        assertEquals(PodState.IDLE, rig.pod.session.state)
        assertTrue(rig.pod.received().isEmpty())
    }
}
