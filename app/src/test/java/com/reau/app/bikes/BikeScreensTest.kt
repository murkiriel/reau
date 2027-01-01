package com.reau.app.bikes

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.pod.testAddress
import com.reau.app.settings.PanelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the screens are told of the motorcycles, and what choosing one does to the panel's mode. */
class BikeScreensTest {
    private val book = BikeBook(FakePrefs())
    private val name = "RE_ZZ99_000111"
    private val serial = "ZQ7K4XW9P"
    private val dash = BikeShown(1, PanelType.DASH)
    private val pod = BikeShown(2, PanelType.POD)

    @Test
    fun `the screens have each motorcycle, which is current and which is connected`() {
        book.connectedDash(name, 1)
        book.connectedPod(serial, testAddress(), 2)
        val shown = book.snapshot(live = 2)
        assertEquals(listOf(1, 2), shown.all.map { it.number })
        assertEquals(listOf(name, serial), shown.all.map { it.name })
        assertEquals(2, shown.current)
        assertEquals(2, shown.live)
        assertTrue(shown.several)
        assertFalse(book.snapshot(null).all.first().imported)
        assertFalse("one is not two", BikesShown(listOf(dash), 1).several)
    }

    @Test
    fun `with none said to be current, as after a copy on a new phone, one is shown all the same`() {
        assertNull(book.shownNow())
        book.add(Bike(0, PanelType.DASH, print = BikePrint("0".repeat(32), "1".repeat(32))))
        book.add(Bike(0, PanelType.POD, print = BikePrint("0".repeat(32), "2".repeat(32))))
        assertEquals(1, book.snapshot(null).current)
        assertTrue(book.snapshot(null).all.all { it.imported && !it.here })
    }

    @Test
    fun `nothing of a motorcycle is in its text`() {
        book.connectedDash(name, 1)
        book.rename(1, "Serra acima")
        val shown = book.snapshot(1)
        for (text in listOf(shown.toString(), shown.all.first().toString())) {
            assertFalse(text, "ZZ99" in text || "Serra" in text || "1" in text)
        }
    }

    @Test
    fun `the mode changes at once with the projection stopped, waits while it is on, and never for one of a copy`() {
        assertEquals(PanelAnswer.SWITCH, panelAnswer(pod, PanelType.DASH, stopped = true))
        assertEquals(PanelAnswer.WAIT, panelAnswer(pod, PanelType.DASH, stopped = false))
        assertEquals(PanelAnswer.STAY, panelAnswer(dash, PanelType.DASH, stopped = true))
        assertEquals(PanelAnswer.STAY, panelAnswer(pod.copy(here = false, imported = true), PanelType.DASH, stopped = true))
        assertEquals("a forgotten one is the rider's", PanelAnswer.SWITCH, panelAnswer(pod.copy(here = false), PanelType.DASH, stopped = true))
        assertEquals(PanelAnswer.STAY, panelAnswer(null, PanelType.DASH, stopped = true))
    }

    @Test
    fun `the mode that waited changes when the projection stops, unless another motorcycle became the current one`() {
        val bikes = BikesShown(listOf(dash, pod), current = 2)
        assertEquals(false to null, PanelWait.due(2, bikes, PanelType.DASH, stopped = false))
        assertEquals(true to PanelType.POD, PanelWait.due(2, bikes, PanelType.DASH, stopped = true))
        assertEquals("it has it already", true to null, PanelWait.due(2, bikes, PanelType.POD, stopped = true))
        assertEquals(true to null, PanelWait.due(2, bikes.copy(current = 1), PanelType.DASH, stopped = true))
        assertEquals("the other one's mode is not taken for it", true to null, PanelWait.due(2, bikes.copy(current = 1), PanelType.POD, stopped = true))
        assertEquals(false to null, PanelWait.due(null, bikes, PanelType.DASH, stopped = true))
        assertEquals(false to null, PanelWait.due(2, null, PanelType.DASH, stopped = true))
    }

    @Test
    fun `the panel chosen in the settings brings its motorcycle, and with none of that kind nothing changes`() {
        val used = ArrayList<Int?>()
        val shelf = object : BikeShelf {
            override fun adopt(bike: Bike) = true
            override fun move(from: Int, into: Int) = true
            override fun useReadings(number: Int?, connected: Boolean) {
                used += number
            }
            override fun forgetReadings(number: Int?) = Unit
        }
        val steps = BikeSteps(book, shelf)
        book.connectedDash(name, 1)
        steps.panelChosen(PanelType.POD)
        assertEquals(1, book.current)
        book.connectedPod(serial, testAddress(), 2)
        steps.panelChosen(PanelType.DASH)
        assertEquals(1, book.current)
        assertEquals(listOf<Int?>(1), used)
        steps.panelChosen(PanelType.POD)
        assertEquals(2, book.current)
    }
}
