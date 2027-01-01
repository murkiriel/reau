package com.reau.app.bikes

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.pod.testAddress
import com.reau.app.settings.PanelType
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripTotals
import com.reau.app.ui.forgetPodShown
import com.reau.app.ui.stillPaired
import com.reau.app.ui.tripMayMove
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
    fun `without the switch nothing is said of an addition or of a pairing that waits`() {
        book.connectedDash(name, 1)
        val shown = book.snapshot(live = null)
        assertEquals(listOf(false, null, false), listOf(shown.linked, shown.adding, shown.pending))
        assertEquals("one that was left open when it was turned off", shown.copy(adding = PanelType.DASH), shown.linkedBy(false, PanelType.DASH, 2))
    }

    @Test
    fun `a choice waits while the connection is with another one, and not when it is with that one already`() {
        val shown = BikesShown(listOf(dash, pod, dash.copy(number = 3)), current = 3, paired = mapOf(PanelType.DASH to 1, PanelType.POD to 2))
        assertEquals(listOf(false, true, false, false), listOf(null, 3, 1, 2).map { shown.linkedBy(true, null, it).pending })
        assertTrue(shown.linkedBy(true, null, null).linked)
        assertEquals(PanelType.POD, shown.linkedBy(true, PanelType.POD, null).adding)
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

    @Test
    fun `under another motorcycle's card the Pod is not offered to be forgotten`() {
        val two = BikesShown(listOf(dash, pod, BikeShown(3, PanelType.POD)), current = 2, paired = mapOf(PanelType.POD to 2))
        assertTrue(forgetPodShown(two))
        assertFalse("another Pod", forgetPodShown(two.copy(current = 3)))
        assertFalse("a Dash", forgetPodShown(two.copy(current = 1)))
        assertTrue("one may be paired that is not known", forgetPodShown(two.copy(paired = emptyMap())))
        assertTrue(forgetPodShown(two.copy(current = 1, paired = emptyMap())))
        assertTrue("one alone is as before", forgetPodShown(BikesShown(listOf(pod), current = 2)))
        assertTrue(forgetPodShown(null))
    }

    @Test
    fun `one of the same type that is not the paired one says which REau still connects to`() {
        val other = BikeShown(3, PanelType.DASH)
        val bikes = BikesShown(listOf(dash, pod, other), current = 3, paired = mapOf(PanelType.DASH to 1, PanelType.POD to 2))
        assertEquals(dash, stillPaired(bikes))
        assertNull(stillPaired(bikes.copy(current = 1)))
        assertNull(stillPaired(bikes.copy(current = 2)))
        assertNull("none paired", stillPaired(bikes.copy(paired = emptyMap())))
        assertNull(stillPaired(null))
    }

    @Test
    fun `a trip is said to be of another motorcycle only when the recorder is done with it and it is the rider's`() {
        val bikes = BikesShown(listOf(dash, pod), current = 1)
        val trip = TripEntry(1, 0, 0, TripTotals(), bike = 1)
        assertTrue(tripMayMove(trip, held = false, bikes))
        assertTrue(tripMayMove(TripEntry(1, 0, 0, TripTotals()), held = false, bikes))
        assertFalse(tripMayMove(trip, held = true, bikes))
        assertFalse(tripMayMove(TripEntry(1, 0, 0, TripTotals(), received = true), held = false, bikes))
        assertFalse("of one that cannot be read now", tripMayMove(TripEntry(1, 0, 0, TripTotals(), bike = 9), held = false, bikes))
        assertFalse(tripMayMove(trip, held = false, BikesShown(listOf(dash), current = 1)))
        assertFalse(tripMayMove(trip, held = false, null))
    }

    @Test
    fun `one with no nickname and no name is numbered only when another of its panel is the same`() {
        val print = BikePrint("0".repeat(32), "1".repeat(32))
        book.add(Bike(0, PanelType.POD, print = print))
        book.connectedDash(name, 1)
        assertFalse(book.snapshot(null).all.any { it.numbered })
        book.add(Bike(0, PanelType.POD, print = print))
        assertEquals(listOf(true, false, true), book.snapshot(null).all.map { it.numbered })
        book.rename(1, "Serra")
        assertFalse("the other is the only one now", book.snapshot(null).all.any { it.numbered })
    }
}
