package com.reau.app.service

import com.reau.app.pod.PodPinDesk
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
        val events = PodSideEvents(
            { reported += it }, desk, rig.session::submitPin, { kept++ }, { wakes++ }, { lines += it }, { rig.session.failure },
        ).also { rig.session.events = it }
        val links get() = reported.filterIsInstance<ProjectionEvent.PodChanged>().map { it.link }
        val lastChange get() = reported.filterIsInstance<ProjectionEvent.PodChanged>().last()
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
        assertEquals("summary: ready 2 time(s), lost 1 time(s), last state STANDBY", s.events.summary())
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
        s.rig.session.stop()
        assertEquals("summary: ready 1 time(s), lost 0 time(s), last state IDLE", s.events.summary())
        s.events.reset()
        assertEquals("summary: ready 0 time(s), lost 0 time(s), last state IDLE", s.events.summary())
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
}
