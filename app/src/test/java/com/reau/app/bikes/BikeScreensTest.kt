package com.reau.app.bikes

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.pod.testAddress
import com.reau.app.settings.PanelType
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripTotals
import com.reau.app.ui.BikeGroups
import com.reau.app.ui.bikeGroups
import com.reau.app.ui.forgetDashShown
import com.reau.app.ui.forgetPodShown
import com.reau.app.ui.podDataOpens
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
        assertFalse("one is not two", BikesShown(listOf(dash), 1).several)
    }

    @Test
    fun `with none said to be current, as after a copy on a new phone, one is shown all the same`() {
        assertNull(book.shownNow())
        book.add(Bike(0, PanelType.DASH, print = BikePrint("0".repeat(32), "1".repeat(32))))
        book.add(Bike(0, PanelType.POD, print = BikePrint("0".repeat(32), "2".repeat(32))))
        assertEquals(1, book.snapshot(null).current)
        assertTrue(book.snapshot(null).all.none { it.here })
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
    fun `the mode is always the one of the motorcycle chosen, at once with the projection stopped and after it while it is on`() {
        assertEquals(PanelAnswer.SWITCH, panelAnswer(pod, PanelType.DASH, stopped = true))
        assertEquals(PanelAnswer.WAIT, panelAnswer(pod, PanelType.DASH, stopped = false))
        assertEquals(PanelAnswer.STAY, panelAnswer(dash, PanelType.DASH, stopped = true))
        assertEquals("forgotten, or brought by a copy", PanelAnswer.SWITCH, panelAnswer(pod.copy(here = false), PanelType.DASH, stopped = true))
        assertEquals(PanelAnswer.SWITCH, panelAnswer(dash.copy(here = false), PanelType.POD, stopped = true))
        assertEquals(PanelAnswer.WAIT, panelAnswer(dash.copy(here = false), PanelType.POD, stopped = false))
        assertEquals(PanelAnswer.STAY, panelAnswer(null, PanelType.DASH, stopped = true))
    }

    @Test
    fun `the motorcycle on show is of the panel in use, whichever the book has as current, and none with none of it`() {
        book.connectedPod(serial, testAddress(), 1)
        book.connectedDash(name, 2)
        for ((panel, number) in listOf(PanelType.DASH to 2, PanelType.POD to 1)) {
            book.panel = { panel }
            assertEquals("$panel", number, book.snapshot(null).current)
            assertEquals("$panel", panel, book.snapshot(null).shown?.type)
            assertEquals("the one there was is still known", 2, book.snapshot(null).before)
        }
        book.remove(1)
        assertNull("the panel in use has none yet", book.snapshot(null).shown)
        assertEquals(1, book.snapshot(null).all.size)
        book.panel = { PanelType.DASH }
        assertEquals(2, book.snapshot(null).current)
    }

    @Test
    fun `a panel chosen brings also one that was forgotten or never connected, after the ones paired, and the one just chosen stays`() {
        val steps = BikeSteps(book, shelf)
        val dash = book.connectedDash(name, 9)!!.number
        val made = book.ensurePod(testAddress())!!.number
        book.forget(made)
        steps.panelChosen(PanelType.POD)
        assertEquals("the update made it, and it never connected", made, book.current)
        val copied = book.add(Bike(0, PanelType.POD, print = BikePrint("0".repeat(32), "2".repeat(32)), seenAtMs = 5))!!.number
        steps.panelChosen(PanelType.DASH)
        assertEquals(dash, book.current)
        steps.panelChosen(PanelType.POD)
        assertEquals("the last one seen", copied, book.current)
        steps.panelChosen(PanelType.DASH)
        val paired = book.add(Bike(0, PanelType.POD, BikeKey("ZQ7K4XW9Q")))!!.number
        steps.panelChosen(PanelType.POD)
        assertEquals("before them, the one that is paired here", paired, book.current)
        steps.choose(made)
        steps.panelChosen(PanelType.POD)
        assertEquals("what was chosen is what changed the panel", made, book.current)
    }

    private val shelf = object : BikeShelf {
        override fun adopt(bike: Bike) = true
        override fun move(from: Int, into: Int) = true
        override fun useReadings(number: Int?, connected: Boolean) = Unit
        override fun forgetReadings(number: Int?) = Unit
    }

    @Test
    fun `under each card are the groups of its own panel alone, and with no card the ones of the mode`() {
        assertEquals(BikeGroups.DASH, bikeGroups(PanelType.DASH, podMode = false))
        assertEquals("nothing of the Pod to pair or forget", BikeGroups.DASH_KEPT, bikeGroups(PanelType.DASH, podMode = true))
        assertEquals(BikeGroups.POD, bikeGroups(PanelType.POD, podMode = true))
        assertEquals("no Wi-Fi to forget", BikeGroups.POD_KEPT, bikeGroups(PanelType.POD, podMode = false))
        assertEquals("where the dash's name is typed", BikeGroups.DASH, bikeGroups(null, podMode = false))
        assertEquals("where the Pod is paired", BikeGroups.POD, bikeGroups(null, podMode = true))
    }

    @Test
    fun `with a Pod that said nothing the page opens when there is any motorcycle to choose or delete`() {
        assertFalse(podDataOpens(null))
        assertFalse("a new install", podDataOpens(BikesShown()))
        book.connectedDash(name, 1)
        assertTrue(podDataOpens(book.snapshot(null)))
    }

    @Test
    fun `one left alone is said apart only with trips of one that was deleted`() {
        book.connectedDash(name, 1)
        assertFalse(book.snapshot(null).several)
        assertTrue(book.snapshot(null, apart = true).several)
        assertFalse("with none there is nothing to tell it from", BikesShown(emptyList(), apart = true).several)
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
    fun `under another motorcycle's card the dash is not offered to be forgotten, also when both are paired`() {
        val two = BikesShown(listOf(dash, pod, BikeShown(3, PanelType.DASH)), current = 3, paired = mapOf(PanelType.DASH to 1, PanelType.POD to 2), linked = true)
        assertFalse("the one connected would go, and the one on the card stay", forgetDashShown(two))
        assertFalse("also without the switch", forgetDashShown(two.copy(linked = false)))
        assertFalse("while the choice waits for the projection to stop", forgetDashShown(two.copy(pending = true)))
        assertTrue(forgetDashShown(two.copy(current = 1)))
        assertTrue("a name typed that is of none known", forgetDashShown(two.copy(paired = mapOf(PanelType.POD to 2))))
        assertTrue("one alone is as before", forgetDashShown(BikesShown(listOf(dash), current = 1)))
        assertTrue(forgetDashShown(null))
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

    @Test
    fun `the shortcut names the motorcycle chosen once it has a nickname or there are two`() {
        val dash = BikeShown(1, PanelType.DASH, name = "RE_A")
        val named = BikeShown(2, PanelType.DASH, nickname = "Red", here = false)
        val pod = BikeShown(3, PanelType.POD)
        assertNull("alone and with no nickname, the panel's name as ever", BikesShown(listOf(dash), current = 1).onTile(PanelType.DASH))
        assertEquals(named, BikesShown(listOf(named), current = 2).onTile(PanelType.DASH))
        assertEquals("the chosen one, not the one that is paired", named, BikesShown(listOf(dash, named), current = 2, paired = mapOf(PanelType.DASH to 1)).onTile(PanelType.DASH))
        assertEquals(pod, BikesShown(listOf(dash, pod), current = 3).onTile(PanelType.POD))
        assertNull("of the other panel", BikesShown(listOf(dash, pod), current = 3).onTile(PanelType.DASH))
        assertNull(BikesShown(listOf(dash, pod)).onTile(PanelType.DASH))
    }

    @Test
    fun `both panels' shortcuts ask for that name`() {
        val ui = java.io.File("src/main/java/com/reau/app/ui")
        assertTrue("podData?.sub ?: bikeTileName(PanelType.DASH) ?: SsidMask" in java.io.File(ui, "MainParts.kt").readText())
        assertTrue("}.let { tile -> bikeTileName(PanelType.POD)?.let { tile.copy(sub = it) } ?: tile }" in java.io.File(ui, "PodDataTile.kt").readText())
        assertTrue("return bikes?.onTile(type)?.let { bikeTitle(it) }" in java.io.File(ui, "BikeAdd.kt").readText())
    }
}
