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
        /** The delays the drive asked its loop to come back in, for a new maneuver held for its distance. */
        val wakes = ArrayList<Long>()
        val drive = PodDrive(pod.session, adapter, pod.clock::read, { wakes += it })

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
    fun `a position that comes alone after the inactive of the arrival writes no navigation frame, and never the unknown icon`() {
        val rig = ready()
        // The sequence of the simulation: the destination at 0 m, the inactive, and a position 1 ms later (active, no type, 0 m).
        val destination = NavGuidance(active = true, maneuverType = 39, distanceToManeuverMeters = 0, distanceRemainingMeters = 0)
        rig.drive.onGuidance(destination)
        rig.run(1_500)
        rig.drive.onGuidance(NavGuidance.INACTIVE_BY_STATUS)
        rig.drive.onGuidance(NavGuidance(active = true, distanceToManeuverMeters = 0, distanceRemainingMeters = 0))
        val at = rig.pod.clock.nowMs
        rig.run(15_000)
        assertTrue("a navigation frame after the end: ${rig.nav(at)}", rig.nav(at).isEmpty())
        assertTrue("no frame with the unknown icon, ever", rig.nav().none { it.bytes[2] == PodManeuverMap.UNKNOWN.toByte() })
        // A real new route is on the pod at once.
        rig.drive.onGuidance(left(450))
        rig.run(5_000)
        assertEquals(0x15.toByte(), rig.nav(at).last().bytes[2])
    }

    @Test
    fun `a new route after the end, in the order of the records, writes its arrow with its distance and never the unknown icon`() {
        val rig = ready()
        rig.drive.onGuidance(NavGuidance(active = true, maneuverType = 39, distanceToManeuverMeters = 0, distanceRemainingMeters = 0))
        rig.run(1_500)
        rig.drive.onGuidance(NavGuidance.INACTIVE_BY_STATUS)
        rig.run(500)
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(NavGuidance(active = true))
        rig.run(40)
        rig.drive.onGuidance(NavGuidance(active = true, maneuverType = 8))
        rig.run(60)
        rig.drive.onGuidance(NavGuidance(active = true, maneuverType = 8, distanceToManeuverMeters = 450, distanceRemainingMeters = 5_000))
        rig.run(3_000)
        val frames = rig.nav(at)
        assertTrue("the arrow of the new route is written: $frames", frames.isNotEmpty())
        assertEquals(0x15.toByte(), frames.first().bytes[2])
        assertTrue("no frame with the unknown icon", frames.none { it.bytes[2] == PodManeuverMap.UNKNOWN.toByte() })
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

    // ---- A new maneuver waits for its distance ----

    private fun turn(type: Int, meters: Int) = NavGuidance(
        active = true, maneuverType = type, distanceToManeuverMeters = meters, distanceRemainingMeters = 5_000, timeToArrivalSeconds = 600, estimatedTimeAtArrival = "17:41",
    )

    /** The navigation frames from [fromMs] as (time, icon, metres), the metres only for the small distances of these tests. */
    private fun Rig.frames(fromMs: Long) = nav(fromMs).map { Triple(it.atMs, it.bytes[2].toInt() and 0xFF, it.bytes[4].toInt() and 0xFF) }

    /** A rig with a turn right (0x15) 300 m away on the pod's screen. */
    private fun onTurnRight(): Rig = ready().also {
        it.drive.onGuidance(turn(8, 300))
        it.run(500)
    }

    @Test
    fun `a new maneuver with the old distance, and the new distance a moment later, never draws the new arrow with the old distance`() {
        val rig = onTurnRight()
        val at = rig.pod.clock.nowMs
        // Android Auto's order: the type first (the distance is still the old one), the distance 60 ms later.
        rig.drive.onGuidance(turn(7, 300))
        rig.run(60)
        rig.drive.onGuidance(turn(7, 80))
        rig.run(500)
        val frames = rig.frames(at)
        assertTrue("no frame of the new arrow with the old distance: $frames", frames.none { it.second == 0x14 && it.third == 44 })
        val first = frames.first { it.second == 0x14 }
        assertEquals("the new arrow goes with its distance", 80, first.third)
        assertTrue("as soon as the distance came: ${first.first - at}", first.first - at in 50L..130L)
        assertTrue("no hold to come back for: ${rig.wakes}", PodDrive.SWITCH_HOLD_MS !in rig.wakes)
    }

    @Test
    fun `a distance said again sends the new arrow at once, at the distance it said`() {
        val rig = onTurnRight()
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(turn(7, 300))
        rig.run(1_000)
        assertTrue("it waits: ${rig.frames(at)}", rig.frames(at).none { it.second == 0x14 })
        val again = rig.pod.clock.nowMs
        rig.drive.onDistanceSettled()
        rig.run(500)
        val first = rig.frames(again).first { it.second == 0x14 }
        assertEquals(300 and 0xFF, first.third)
        assertTrue("with no hold after the wait: ${first.first - again}", first.first - again < 60)
    }

    @Test
    fun `a distance said again with nothing waiting asks the pod for nothing, and ends no hold`() {
        val rig = onTurnRight()
        val sent = rig.drive.lastNav
        rig.drive.onDistanceSettled()
        assertEquals(sent, rig.drive.lastNav)
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(turn(7, 290))
        rig.drive.onDistanceSettled()
        rig.run(100)
        assertTrue("the arrow that came with another distance is held as ever: ${rig.frames(at)}", rig.frames(at).none { it.second == 0x14 })
        rig.run(150)
        assertTrue(rig.frames(at).any { it.second == 0x14 })
    }

    @Test
    fun `a distance said again with nothing waiting does not make the last screen last longer`() {
        val rig = onTurnRight()
        val at = rig.pod.clock.nowMs
        rig.run(8_000)
        rig.drive.onDistanceSettled()
        // The distance goes missing: the last one stays for 10 s, counted from the guidance that said it.
        rig.drive.onGuidance(turn(8, -1))
        rig.run(4_000)
        val last = rig.frames(at).last().first - at
        assertTrue("$last", last in 8_000L..9_600L)
    }

    @Test
    fun `a new arrow with its distance and no other after it goes after 150 ms`() {
        val rig = onTurnRight()
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(turn(7, 290))
        rig.run(150L - 20)
        assertTrue("not yet at ${150L - 20} ms: ${rig.frames(at)}", rig.frames(at).none { it.second == 0x14 })
        rig.run(200)
        val first = rig.frames(at).first { it.second == 0x14 }
        assertTrue("at 150 ms and not much later: ${first.first - at}", first.first - at in 150L..150L + 60)
    }

    @Test
    fun `another distance during the hold ends it at once`() {
        val rig = onTurnRight()
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(turn(7, 90))
        rig.run(60)
        rig.drive.onGuidance(turn(7, 80))
        rig.run(500)
        val first = rig.frames(at).first { it.second == 0x14 }
        assertEquals(80, first.third)
        assertTrue("about 60 ms: ${first.first - at}", first.first - at in 50L..130L)
    }

    @Test
    fun `a new maneuver whose distance does not come stays behind the last screen, repeated, and goes when the wait ends`() {
        val rig = onTurnRight()
        rig.wakes.clear()
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(turn(7, 300))
        assertEquals("the loop is asked back at the end of the wait", listOf(PodDistanceWait.LIMIT_MS), rig.wakes)
        rig.drive.onGuidance(turn(7, 300).copy(timeToArrivalSeconds = 590))
        assertEquals("and only once", 1, rig.wakes.size)
        rig.run(PodDistanceWait.LIMIT_MS - 100)
        val held = rig.frames(at)
        assertTrue("the old screen goes on being written: $held", held.isNotEmpty() && held.all { it.second == 0x15 })
        rig.run(1_500)
        val first = rig.frames(at).first { it.second == 0x14 }
        assertTrue("${first.first - at}", first.first - at in PodDistanceWait.LIMIT_MS..PodDistanceWait.LIMIT_MS + 100)
    }

    @Test
    fun `the tick never waits past the end of a wait for a distance`() {
        val rig = onTurnRight()
        rig.drive.onGuidance(turn(7, 300))
        rig.pod.clock.nowMs += PodDistanceWait.LIMIT_MS - 40
        assertTrue(rig.drive.tick() <= 40)
    }

    @Test
    fun `only the distance changing is sent at once, with no wait`() {
        val rig = onTurnRight()
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(turn(8, 250))
        rig.run(100)
        val first = rig.frames(at).first { it.third == 250 }
        assertTrue("sent at once: ${first.first - at}", first.first - at < 60)
        assertTrue("no loop to bring forward", rig.wakes.isEmpty())
    }

    @Test
    fun `a held maneuver asks the loop to come back at the end of the hold, once, and the tick never waits past it`() {
        val rig = onTurnRight()
        rig.wakes.clear()
        rig.drive.onGuidance(turn(7, 290))
        assertEquals(listOf(PodDrive.SWITCH_HOLD_MS), rig.wakes)
        rig.pod.clock.nowMs += 40
        assertTrue("the tick comes back by the end of the hold", rig.drive.tick() <= PodDrive.SWITCH_HOLD_MS - 40)
        rig.drive.onGuidance(turn(7, 290))
        assertEquals("still the same hold, no second ask", 1, rig.wakes.size)
    }

    @Test
    fun `the first maneuver of a run, and any after the clock or the compass, has no arrow to change and goes at once`() {
        val rig = ready()
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(turn(7, 300))
        rig.run(120)
        assertTrue("the first arrow: no wait ${rig.frames(at)}", rig.frames(at).any { it.second == 0x14 })
        assertTrue(rig.wakes.isEmpty())
    }

    @Test
    fun `a screen that is not a maneuver ends the hold and goes at once`() {
        val rig = onTurnRight()
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(turn(7, 290))
        rig.run(40)
        rig.drive.onGuidance(NavGuidance(active = true, rerouting = true))
        rig.run(60)
        assertTrue("the recalculating icon within 100 ms: ${rig.nav(at).map { it.hex }}", rig.nav(at).any { it.bytes[2].toInt() == PodManeuverMap.RECALCULATING })
        rig.run(500)
        assertTrue("the held maneuver never went", rig.frames(at).none { it.second == 0x14 })
    }

    @Test
    fun `going back to the maneuver on the pod during the hold sends nothing new`() {
        val rig = onTurnRight()
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(turn(7, 290))
        rig.run(40)
        rig.drive.onGuidance(turn(8, 280))
        rig.run(500)
        assertTrue("never the other arrow: ${rig.frames(at)}", rig.frames(at).none { it.second == 0x14 })
    }

    @Test
    fun `the maneuver after a recalculation waits for its distance too`() {
        val rig = onTurnRight()
        rig.drive.onGuidance(NavGuidance(active = true, rerouting = true))
        rig.run(500)
        val at = rig.pod.clock.nowMs
        // The old maneuver comes back with the old distance, and the new one 100 ms later.
        rig.drive.onGuidance(turn(8, 40))
        rig.run(100)
        rig.drive.onGuidance(turn(7, 380))
        rig.run(500)
        val frames = rig.frames(at)
        assertTrue("the old arrow with 40 m never reached the pod: $frames", frames.none { it.second == 0x15 && it.third == 40 })
        assertEquals("the first frame is the new arrow with its 380 m", Pair(0x14, 380 and 0xFF), frames.first().let { it.second to it.third })
    }

    @Test
    fun `a reset forgets a held maneuver`() {
        val rig = onTurnRight()
        rig.drive.onGuidance(turn(7, 290))
        rig.drive.reset()
        rig.pod.clock.nowMs += 200
        rig.drive.tick()
        assertEquals(null, rig.drive.lastNav)
        assertTrue("nothing of the held maneuver went: ${rig.frames(0)}", rig.frames(rig.pod.clock.nowMs - 150).none { it.second == 0x14 })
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
