package com.reau.app.pod

import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the screen "Dados da moto" knows of the pod: its version, its serial (for that screen alone) and whether one is kept; when the shortcut is on. */
class PodReadingsTest {
    private val serial = "ZQ7K4XW9P"
    private val readings = PodReadings()

    @Test
    fun `nothing is known at first, and the shortcut is off`() {
        val facts = readings.state.value
        assertNull(facts.version)
        assertNull(facts.serial)
        assertFalse(facts.saved)
        assertFalse(facts.answered)
        assertFalse(facts.active)
    }

    @Test
    fun `a version or a serial is an answer, and a pod kept is enough to be on`() {
        readings.setVersion("07.05.01")
        assertTrue(readings.state.value.answered)
        assertTrue(readings.state.value.active)
        val onlySerial = PodReadings().also { it.setSerial(serial) }
        assertTrue(onlySerial.state.value.answered)
        assertTrue(onlySerial.state.value.active)
        val kept = PodReadings().also { it.setSaved(true) }
        assertFalse("a pod kept has said nothing", kept.state.value.answered)
        assertTrue("but it can be forgotten", kept.state.value.active)
    }

    @Test
    fun `the version and the serial are kept as the pod said them`() {
        readings.setVersion("07.05.01")
        readings.setSerial(serial)
        assertEquals("07.05.01", readings.state.value.version)
        assertEquals(serial, readings.state.value.serial)
    }

    @Test
    fun `a serial keeps only what can be read, and one with nothing readable is none`() {
        readings.setSerial("  AB\u0001Cÿ1 ")
        assertEquals("ABC1", readings.state.value.serial)
        val none = PodReadings()
        none.setSerial("\u0000\u0001  ")
        none.setVersion("   ")
        assertNull(none.state.value.serial)
        assertNull(none.state.value.version)
    }

    @Test
    fun `clearing the answers keeps whether a pod is kept, and kept or not it is not an answer`() {
        readings.setSaved(true)
        readings.setVersion("07.05.01")
        readings.setSerial(serial)
        readings.clearAnswers()
        assertEquals(PodFacts(saved = true), readings.state.value)
        readings.setSaved(false)
        assertEquals(PodFacts(), readings.state.value)
    }

    @Test
    fun `the facts never say the serial in a text`() {
        readings.setVersion("07.05.01")
        readings.setSerial(serial)
        val facts = readings.state.value
        assertEquals("PodFacts(version=07.05.01, serial=hidden, saved=false)", facts.toString())
        assertFalse(serial in facts.toString())
        assertFalse(serial in facts.copy(saved = true).toString())
        assertFalse(serial in listOf(facts).toString())
        assertFalse(serial in mapOf("facts" to facts).toString())
        assertFalse(serial in com.reau.app.ui.MainUiState(podFacts = facts).toString())
        assertEquals("PodFacts(version=null, serial=none, saved=false)", PodFacts().toString())
    }

    @Test
    fun `the readings of the process are one`() {
        assertTrue(PodReadings.shared === PodReadings.shared)
    }

    @Test
    fun `a change to one field never writes over a change of another made meanwhile`() {
        val version = Change("the version", { it.setVersion("07.05.01") }) { it.version == "07.05.01" }
        val serialChange = Change("the serial", { it.setSerial(serial) }) { it.serial == serial }
        val forgotten = Change("the forgetting", { it.setSaved(false) }) { !it.saved }
        val all = listOf(version, serialChange, forgotten)
        for (late in all) for (between in all) {
            if (late === between) continue
            val flow = CutInFlow()
            val r = PodReadings(flow)
            r.setSaved(true)
            flow.cutIn = { between.apply(r) }
            late.apply(r)
            assertTrue("the cut-in happened", flow.cutIn == null)
            val facts = r.state.value
            assertTrue("${late.name} made while ${between.name} was made is kept", late.holds(facts))
            assertTrue("${between.name} made while ${late.name} was made is kept", between.holds(facts))
        }
    }

    @Test
    fun `clearing the answers while a pod is kept meanwhile keeps what was saved last`() {
        val flow = CutInFlow()
        val r = PodReadings(flow)
        r.setVersion("07.05.01")
        flow.cutIn = { r.setSaved(true) }
        r.clearAnswers()
        assertTrue("the cut-in happened", flow.cutIn == null)
        assertTrue("saved is never lost by a clear", r.state.value.saved)
        assertFalse("the answers are cleared", r.state.value.answered)
    }

    /** One change of the readings and what it leaves true. */
    private class Change(val name: String, val apply: (PodReadings) -> Unit, val holds: (PodFacts) -> Boolean)

    /**
     * The flow of the readings, with a cut-in: the next time a writer has read the facts, [cutIn] runs (once) before it goes on, as if another thread had written in between.
     * That puts the interleaving of two threads on one thread, in the exact order, with nothing to wait for.
     */
    @OptIn(ExperimentalForInheritanceCoroutinesApi::class)
    private class CutInFlow(private val inner: MutableStateFlow<PodFacts> = MutableStateFlow(PodFacts())) : MutableStateFlow<PodFacts> by inner {
        var cutIn: (() -> Unit)? = null

        override var value: PodFacts
            get() {
                val seen = inner.value
                cutIn?.let { cut -> cutIn = null; cut() }
                return seen
            }
            set(next) {
                inner.value = next
            }
    }
}
