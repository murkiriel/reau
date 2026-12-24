package com.reau.app.pod

import com.reau.app.aa.NavGuidance
import java.time.LocalTime
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Pod's arrow test inside the drive (13/12/2026): while a test guidance is given, it is the screen of the Pod and Android Auto's waits behind it; when the test ends the Pod gets
 * Android Auto's guidance again. With no test (the release's only answer) the drive is what it always was.
 */
class PodDriveTrialTest {
    private fun guidance(type: Int, meters: Int) = NavGuidance(
        active = true, maneuverType = type, distanceToManeuverMeters = meters, distanceRemainingMeters = 5_000, timeToArrivalSeconds = 600, estimatedTimeAtArrival = "17:41",
    )

    private class Rig {
        val pod = PodRig(paired = true)
        var test: NavGuidance? = null
        val adapter = PodNavAdapter(pod.clock::read, { LocalTime.of(14, 5) }, { PodNavOptions() })
        val drive = PodDrive(pod.session, adapter, pod.clock::read) { test }

        fun run(ms: Long) {
            val end = pod.clock.nowMs + ms
            while (pod.clock.nowMs < end) {
                pod.run(PodRig.SLICE_MS)
                drive.tick()
            }
        }

        fun nav(from: Long) = pod.received(from).filter { it.opcode == 0x10 }

        fun lastNav(from: Long) = pod.received(from).filter { it.opcode == 0x10 }.lastOrNull()?.bytes
    }

    private fun ready(): Rig = Rig().also {
        it.pod.session.start()
        assertTrue(it.pod.runUntil { it.pod.ready() })
    }

    @Test
    fun `a test guidance becomes the Pod's screen at the next tick, by the adapter's own rules`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        rig.test = guidance(type = 8, meters = 300)
        rig.run(1_500)
        val expected = PodProtocol.screen(PodNavAdapter(rig.pod.clock::read, { LocalTime.of(14, 5) }, { PodNavOptions() }).screen(guidance(8, 300)))
        assertArrayEquals(expected, rig.lastNav(at))
    }

    @Test
    fun `Android Auto's guidance waits behind the test and is the Pod's again when the test ends`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        rig.test = guidance(type = 8, meters = 200)
        rig.run(1_500)
        // A real turn left arrives while the test holds the screen: it is kept, and not shown.
        rig.drive.onGuidance(guidance(type = 7, meters = 120))
        rig.run(3_000)
        assertEquals("still the test's turn right with 200 m", 0x15, rig.lastNav(at)!![2].toInt())
        assertEquals(200, rig.lastNav(at)!![4].toInt() and 0xFF)
        val later = rig.pod.clock.nowMs
        rig.test = null
        rig.run(2_000)
        assertEquals("Android Auto's own: the turn left, 120 m", 0x14, rig.lastNav(later)!![2].toInt())
        assertEquals(120, rig.lastNav(later)!![4].toInt())
    }

    @Test
    fun `a real guidance of the same arrow behind the test never reaches the Pod, not even for one frame`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        rig.test = guidance(type = 8, meters = 200)
        rig.run(1_500)
        // The same arrow, so there is no wait for its distance: only the test's hold keeps it off the Pod.
        rig.drive.onGuidance(guidance(type = 8, meters = 120))
        rig.run(3_000)
        assertTrue("no frame with the real 120 m: ${rig.nav(at).map { it.hex }}", rig.nav(at).none { it.bytes[4].toInt() == 120 })
    }

    @Test
    fun `a distance Android Auto says again is nothing to the test on the screen`() {
        val rig = ready()
        rig.test = guidance(type = 8, meters = 200)
        rig.run(1_500)
        // Two steps with the same distance: the second waits, by the adapter's own rule.
        rig.test = guidance(type = 7, meters = 200)
        rig.run(500)
        val at = rig.pod.clock.nowMs
        rig.drive.onDistanceSettled()
        rig.run(1_000)
        assertTrue("still the step before: ${rig.nav(at).map { it.hex }}", rig.nav(at).isNotEmpty() && rig.nav(at).all { it.bytes[2].toInt() == 0x15 })
    }

    @Test
    fun `the steps of the test follow one another, each at the next tick`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        rig.test = guidance(type = 8, meters = 300)
        rig.run(1_500)
        assertEquals(0x15, rig.lastNav(at)!![2].toInt())
        rig.test = guidance(type = 7, meters = 60)
        rig.run(1_500)
        assertEquals(0x14, rig.lastNav(at)!![2].toInt())
        assertEquals(60, rig.lastNav(at)!![4].toInt())
    }

    @Test
    fun `a test that ends with no guidance of Android Auto leaves the Pod on its idle screen`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        rig.test = guidance(type = 8, meters = 300)
        rig.run(1_500)
        rig.test = null
        rig.run(12_000)
        assertEquals("the pod's clock, no route", PodScreen.Clock, rig.adapter.refresh())
        assertTrue(rig.pod.received(at).isNotEmpty())
    }

    @Test
    fun `a real guidance that came between two ticks is the Pod's again when the test is stopped before it showed a step`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        rig.test = guidance(type = 8, meters = 200)
        rig.drive.onGuidance(guidance(type = 7, meters = 120))
        rig.test = null
        rig.run(2_000)
        assertEquals("Android Auto's turn left, 120 m", 0x14, rig.lastNav(at)!![2].toInt())
        assertEquals(120, rig.lastNav(at)!![4].toInt())
    }

    @Test
    fun `a real guidance that comes after the test ended, before the tick, finds an adapter that forgot the test's route`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        rig.test = guidance(type = 8, meters = 200)
        rig.run(1_500)
        rig.test = null
        // A maneuver with no distance: with the test's route still in the adapter it would keep the test's 200 m; with none it shows nothing.
        rig.drive.onGuidance(NavGuidance(active = true, maneuverType = 8))
        rig.run(3_000)
        val later = rig.pod.clock.nowMs
        rig.run(3_000)
        assertTrue("no frame of the test's turn goes on after it ended: ${rig.nav(later).map { it.bytes[4] }}", rig.nav(later).isEmpty())
    }

    @Test
    fun `with no test the drive does what it always did`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(guidance(type = 8, meters = 200))
        rig.run(200)
        assertEquals(0x15, rig.lastNav(at)!![2].toInt())
        rig.drive.onGuidance(guidance(type = 7, meters = 60))
        rig.run(200)
        assertEquals(0x14, rig.lastNav(at)!![2].toInt())
    }

    @Test
    fun `a new run forgets the real guidance held behind a test, and never gives it back`() {
        val rig = ready()
        rig.test = guidance(type = 8, meters = 200)
        rig.run(1_500)
        rig.drive.onGuidance(guidance(type = 7, meters = 120))
        rig.drive.reset()
        val at = rig.pod.clock.nowMs
        rig.test = null
        rig.run(3_000)
        assertEquals("nothing of the old guidance is shown", null, rig.drive.lastNav)
        assertTrue("no maneuver frame after the reset: ${rig.pod.received(at).filter { it.opcode == 0x10 }.map { it.bytes[2] }}", rig.nav(at).isEmpty())
    }
}
