package com.reau.app.service

import com.reau.app.pod.PodPinDesk
import com.reau.app.pod.PodFacts
import com.reau.app.pod.PodReadings
import com.reau.app.pod.PodRest
import com.reau.app.pod.PodRig
import com.reau.app.pod.PodState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the pod mode's sides do with what the session says: links to the machine, the PIN to the desk, a pairing kept only when the pod confirmed it, lines for the log. */
class PodSideEventsTest {
    private class Setup(paired: Boolean = false) {
        val rig = PodRig(paired = paired)
        val reported = ArrayList<ProjectionEvent>()
        val desk = PodPinDesk()
        var kept = 0
        var wakes = 0
        val lines = ArrayList<String>()
        val readings = PodReadings()
        val events = PodSideEvents(
            { reported += it }, desk, rig.session::submitPin, { kept++ }, { wakes++ }, { lines += it }, rig.clock::read, { rig.session.failure }, readings,
        ).also { rig.session.events = it }
        val links get() = reported.filterIsInstance<ProjectionEvent.PodChanged>().map { it.link }
        val lastChange get() = reported.filterIsInstance<ProjectionEvent.PodChanged>().last()

        /** What the machine was told after the first [from] times, the same one said again left out. */
        fun toldAfter(from: Int): List<ProjectionEvent> {
            val all = ArrayList<ProjectionEvent>()
            for (one in reported.drop(from)) if (one != all.lastOrNull()) all += one
            return all
        }
    }

    @Test
    fun `a paired pod goes from scanning to ready, each step told to the machine and the desk never asks`() {
        val s = Setup(paired = true)
        assertTrue(s.rig.connect())
        assertEquals(PodLink.READY, s.links.last())
        assertEquals(listOf(PodLink.CONNECTING, PodLink.READY), s.links.filter { it == PodLink.CONNECTING || it == PodLink.READY }.distinct())
        assertNull(s.desk.asking.value)
        assertEquals("a pairing that was kept is not kept again", 0, s.kept)
        assertTrue(s.wakes > 0)
    }

    @Test
    fun `a new pod asks for its PIN on the desk, the rider's PIN goes through it, and the pairing is kept when the pod confirms`() {
        val s = Setup()
        s.rig.session.start()
        assertTrue(s.rig.runUntil { s.desk.asking.value != null })
        assertEquals(PodLink.PIN_NEEDED, s.links.last())
        assertEquals(3, s.desk.asking.value)
        assertTrue(s.desk.submit("123456"))
        assertTrue(s.rig.runUntil { s.rig.ready() })
        assertEquals(1, s.kept)
        assertNull("the desk is closed once the pod does not ask", s.desk.asking.value)
        assertEquals(PodLink.READY, s.links.last())
        assertTrue(s.lines.any { it.startsWith("paired") })
    }

    @Test
    fun `a pod that does not say it took the PIN goes on, but the pairing is not kept`() {
        val s = Setup()
        s.rig.pod.answerPin = false
        s.rig.session.start()
        assertTrue(s.rig.runUntil { s.desk.asking.value != null })
        assertTrue(s.desk.submit("123456"))
        assertTrue(s.rig.runUntil { s.rig.ready() })
        assertEquals(0, s.kept)
        assertTrue(s.lines.any { it.startsWith("not kept as paired") })
    }

    @Test
    fun `a PIN the pod refuses opens the desk again with fewer tries`() {
        val s = Setup()
        s.rig.pod.pin = "654321"
        s.rig.session.start()
        assertTrue(s.rig.runUntil { s.desk.asking.value != null })
        assertTrue(s.desk.submit("111111"))
        assertTrue(s.rig.runUntil { s.desk.asking.value == 2 })
        assertEquals(PodLink.PIN_NEEDED, s.links.last())
        assertEquals(0, s.kept)
    }

    @Test
    fun `a link that falls after being ready is a loss in the summary, and the pod's own standby is not`() {
        val s = Setup(paired = true)
        assertTrue(s.rig.connect())
        s.events.onState(PodState.RETRY_WAIT)
        s.events.onState(PodState.READY)
        s.events.onState(PodState.STANDBY)
        assertEquals("summary: ready 2 time(s), lost 1 time(s), gave up none, frames 7, ready for 0 s, last state STANDBY", s.events.summary(frames = 7))
    }

    @Test
    fun `at rest the pod is told as on its clock through every link made again, none of them a loss nor one more time ready`() {
        val s = Setup(paired = true)
        assertTrue(s.rig.connect())
        assertTrue(s.rig.runUntil { s.rig.session.state == PodState.STANDBY })
        val from = s.reported.size
        s.rig.run(60_000)
        assertTrue("linked again, and the link ended by the pod, some times", s.rig.pod.podDrops > 2)
        val told = s.toldAfter(from)
        val clock = ProjectionEvent.PodChanged(PodLink.READY, onClock = true)
        assertEquals("with a link up and with none, in turns", setOf<ProjectionEvent>(clock, clock.copy(quietLink = true)), told.toSet())
        assertTrue("each link that was up is told as such: $told", told.count { it != clock } in s.rig.pod.podDrops - 1..s.rig.pod.podDrops)
        val line = s.events.summary(frames = 0)
        assertTrue(line, "ready 1 time(s), lost 0 time(s)" in line)
    }

    @Test
    fun `a pod switched off with nothing to show is told as gone, and as linked once it is back, with one loss counted`() {
        val s = Setup(paired = true)
        s.rig.pod.holdsIdleLink = true
        assertTrue(s.rig.connect())
        s.rig.run(20_000)
        val from = s.reported.size
        s.rig.pod.ignitionOff()
        s.rig.run(10 * 60_000L)
        s.rig.pod.ignition()
        assertTrue(s.rig.runUntil { s.rig.ready() })
        s.rig.run(20_000)
        val told = listOf(
            ProjectionEvent.PodChanged(PodLink.READY, onClock = true),
            ProjectionEvent.PodChanged(PodLink.SCANNING, goneAtRest = true),
            ProjectionEvent.PodChanged(PodLink.CONNECTING, goneAtRest = true),
            ProjectionEvent.PodChanged(PodLink.READY),
        )
        assertEquals(told, s.toldAfter(from))
        val line = s.events.summary(frames = 0)
        assertTrue(line, "ready 2 time(s), lost 1 time(s)" in line)
        // 20 s linked, the 22 s it takes to tell that the pod is gone, and 20 s linked again: the ten minutes away are not in it.
        assertTrue(line, Regex("ready for (\\d+) s").find(line)!!.groupValues[1].toInt() in 60..65)
    }

    @Test
    fun `a pod lost with something to show that is over since is told as gone at once, and never as on its clock on the way`() {
        val s = Setup(paired = true)
        s.rig.pod.holdsIdleLink = true
        assertTrue(s.rig.connect())
        s.rig.session.show(com.reau.app.pod.PodScreen.Compass(com.reau.app.pod.PodCompass.N, false))
        s.rig.run(20_000)
        val from = s.reported.size
        s.rig.pod.ignitionOff()
        s.rig.run(2 * 60_000L)
        s.rig.session.show(com.reau.app.pod.PodScreen.Clock)
        s.rig.run(10 * 60_000L)
        s.rig.pod.ignition()
        assertTrue(s.rig.runUntil { s.rig.ready() })
        val told = s.toldAfter(from).filterIsInstance<ProjectionEvent.PodChanged>()
        val gone = told.indexOf(ProjectionEvent.PodChanged(PodLink.SCANNING, goneAtRest = true))
        assertTrue("$told", told.take(gone).none { it.goneAtRest || it.onClock || it.link == PodLink.READY })
        assertEquals(
            listOf(
                ProjectionEvent.PodChanged(PodLink.SCANNING, goneAtRest = true),
                ProjectionEvent.PodChanged(PodLink.CONNECTING, goneAtRest = true),
                ProjectionEvent.PodChanged(PodLink.READY),
            ),
            told.drop(gone),
        )
        val line = s.events.summary(frames = 0)
        assertTrue("one loss: $line", "ready 2 time(s), lost 1 time(s)" in line)
    }

    @Test
    fun `a new run begins with nothing known of the pod of the last one`() {
        val s = Setup(paired = true)
        s.events.onState(PodState.STANDBY)
        s.events.onRest(PodRest.GONE)
        assertEquals(ProjectionEvent.PodChanged(PodLink.SCANNING, goneAtRest = true), s.lastChange)
        s.events.reset()
        s.events.onState(PodState.STANDBY)
        assertEquals(ProjectionEvent.PodChanged(PodLink.READY, onClock = true), s.lastChange)
        s.events.reset()
        s.events.onState(PodState.READY)
        val line = s.events.summary(frames = 0)
        assertTrue(line, "ready 1 time(s), lost 0 time(s)" in line)
    }

    @Test
    fun `the PIN asked for wakes the tick and opens the desk with the tries the session said`() {
        val s = Setup()
        s.events.onPinNeeded(2)
        assertEquals(2, s.desk.asking.value)
        assertEquals(1, s.wakes)
    }

    @Test
    fun `a PIN that is not typed in time is a session that gave up, told to the machine with why, and the desk closes`() {
        val s = Setup()
        s.rig.session.start()
        assertTrue(s.rig.runUntil { s.desk.asking.value != null })
        assertTrue(s.rig.runUntil(limitMs = 130_000) { s.rig.session.state == PodState.GAVE_UP })
        assertEquals(ProjectionEvent.PodChanged(PodLink.GAVE_UP, com.reau.app.pod.PodFailure.PIN_TIMEOUT), s.lastChange)
        assertNull(s.desk.asking.value)
    }

    @Test
    fun `three refused PINs give up with that reason, and a new start of the session begins again with no reason`() {
        val s = Setup()
        s.rig.pod.pin = "654321"
        s.rig.session.start()
        repeat(3) { n ->
            assertTrue(s.rig.runUntil { s.desk.asking.value == 3 - n })
            assertTrue(s.desk.submit("111111"))
        }
        assertTrue(s.rig.runUntil { s.rig.session.state == PodState.GAVE_UP })
        assertEquals(ProjectionEvent.PodChanged(PodLink.GAVE_UP, com.reau.app.pod.PodFailure.PIN_REFUSED), s.lastChange)
        s.rig.session.stop()
        s.rig.pod.ignition()
        s.rig.session.start()
        assertEquals("no reason carried over", null, s.lastChange.failure)
        assertTrue("it looks for the pod again (the known one is tried first)", s.lastChange.link == PodLink.SCANNING || s.lastChange.link == PodLink.CONNECTING)
    }

    @Test
    fun `a PIN sent twice is taken once, so the card keeps what the session did not take`() {
        val s = Setup()
        s.rig.session.start()
        assertTrue(s.rig.runUntil { s.desk.asking.value != null })
        assertTrue(s.desk.submit("123456"))
        assertFalse("the second tap, before the pod answers", s.desk.submit("123456"))
        assertFalse("not digits", s.desk.submit("12ab"))
    }

    @Test
    fun `stopping the mode is not a loss, and a reset starts the counts again`() {
        val s = Setup(paired = true)
        assertTrue(s.rig.connect())
        s.rig.clock.nowMs += 7_000
        s.rig.session.stop()
        assertEquals("summary: ready 1 time(s), lost 0 time(s), gave up none, frames 0, ready for 7 s, last state IDLE", s.events.summary(frames = 0))
        s.events.reset()
        assertEquals("summary: ready 0 time(s), lost 0 time(s), gave up none, frames 0, ready for 0 s, last state IDLE", s.events.summary(frames = 0))
    }

    @Test
    fun `no line says the pod's address, serial or PIN`() {
        val s = Setup()
        s.rig.session.start()
        assertTrue(s.rig.runUntil { s.desk.asking.value != null })
        s.desk.submit("123456")
        assertTrue(s.rig.runUntil { s.rig.ready() })
        assertFalse(s.lines.any { "123456" in it || Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}").containsMatchIn(it) })
    }

    @Test
    fun `the summary counts the time the pod was ready, not the time it was lost or searched for`() {
        val s = Setup(paired = true)
        s.events.onState(PodState.SCANNING)
        s.rig.clock.nowMs += 4_000
        s.events.onState(PodState.READY)
        s.rig.clock.nowMs += 12_000
        s.events.onState(PodState.RETRY_WAIT)
        s.rig.clock.nowMs += 9_000
        s.events.onState(PodState.READY)
        s.rig.clock.nowMs += 3_500
        s.events.onState(PodState.IDLE)
        s.rig.clock.nowMs += 60_000
        assertEquals("summary: ready 2 time(s), lost 1 time(s), gave up none, frames 40, ready for 15 s, last state IDLE", s.events.summary(frames = 40))
    }

    @Test
    fun `a link still ready when the summary is written counts up to now`() {
        val s = Setup(paired = true)
        s.events.onState(PodState.READY)
        s.rig.clock.nowMs += 20_000
        assertTrue(s.events.summary(frames = 1), "ready for 20 s" in s.events.summary(frames = 1))
    }

    @Test
    fun `a session that gave up says why in the summary, and a new run forgets it`() {
        val s = Setup()
        s.rig.session.start()
        assertTrue(s.rig.runUntil { s.desk.asking.value != null })
        repeat(3) {
            assertTrue(s.rig.runUntil { s.desk.asking.value != null })
            assertTrue(s.desk.submit("000000"))
            s.rig.run(4_000)
        }
        assertEquals(PodState.GAVE_UP, s.rig.session.state)
        assertTrue(s.events.summary(frames = 0), "gave up PIN_REFUSED" in s.events.summary(frames = 0))
        s.events.reset()
        assertTrue(s.events.summary(frames = 0), "gave up none" in s.events.summary(frames = 0))
    }

    @Test
    fun `the summary has no address, serial or PIN, only counts`() {
        val s = Setup(paired = true)
        assertTrue(s.rig.connect())
        s.rig.clock.nowMs += 3_000
        val line = s.events.summary(frames = 3)
        assertEquals("summary: ready 1 time(s), lost 0 time(s), gave up none, frames 3, ready for 3 s, last state READY", line)
    }

    @Test
    fun `a pod that goes back to its clock and comes back is one stretch ready, from the first ready state`() {
        val s = Setup(paired = true)
        s.events.onState(PodState.READY)
        s.rig.clock.nowMs += 5_000
        s.events.onState(PodState.STANDBY)
        s.rig.clock.nowMs += 5_000
        s.events.onState(PodState.READY)
        s.rig.clock.nowMs += 2_000
        s.events.onState(PodState.IDLE)
        assertTrue(s.events.summary(frames = 0), "ready for 12 s" in s.events.summary(frames = 0))
    }

    @Test
    fun `a new run does not carry the time the pod was ready in the one before`() {
        val s = Setup(paired = true)
        s.events.onState(PodState.READY)
        s.rig.clock.nowMs += 15_000
        s.events.onState(PodState.IDLE)
        assertTrue("ready for 15 s" in s.events.summary(frames = 0))
        s.events.reset()
        assertTrue(s.events.summary(frames = 0), "ready for 0 s" in s.events.summary(frames = 0))
    }

    @Test
    fun `the version and the serial the pod says go to the readings, and the serial is in no line`() {
        val s = Setup(paired = true)
        s.rig.pod.serial = "ZQ7K4XW9P"
        assertTrue(s.rig.connect())
        s.rig.run(500)
        assertEquals("01.02.01", s.readings.state.value.version)
        assertEquals("ZQ7K4XW9P", s.readings.state.value.serial)
        assertTrue("the version is a line", s.lines.any { it == "the pod's version is 01.02.01" })
        assertTrue("the serial is in no line of the events, nor that it came", (s.lines + s.events.summary(0)).none { "ZQ7K4XW9P" in it || "serial" in it.lowercase() })
        assertTrue("nor in the session's", s.rig.log.none { "ZQ7K4XW9P" in it })
    }

    @Test
    fun `a pod that does not answer the serial leaves it unsaid, and the version still comes`() {
        val s = Setup(paired = true)
        s.rig.pod.answerSerial = false
        assertTrue(s.rig.connect())
        s.rig.run(500)
        assertNull(s.readings.state.value.serial)
        assertTrue(s.readings.state.value.answered)
    }

    @Test
    fun `a new run begins with no answers, the pod kept staying kept`() {
        val s = Setup(paired = true)
        assertTrue(s.rig.connect())
        s.rig.run(500)
        s.readings.setSaved(true)
        assertTrue(s.readings.state.value.answered)
        s.events.reset()
        assertEquals(PodFacts(saved = true), s.readings.state.value)
    }
}
