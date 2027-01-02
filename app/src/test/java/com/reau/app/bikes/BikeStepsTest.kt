package com.reau.app.bikes

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.pod.PodFacts
import com.reau.app.pod.testAddress
import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import com.reau.app.settings.PanelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BikeStepsTest {
    private val book = BikeBook(FakePrefs())
    private val said = ArrayList<String>()
    private var broken = false
    private var name = "RE_ZZ99_000111"

    private val shelf = object : BikeShelf {
        override fun adopt(bike: Bike): Boolean {
            check(!broken)
            said += "adopt ${bike.number}"
            return true
        }

        override fun move(from: Int, into: Int): Boolean {
            said += "move $from $into"
            return true
        }

        override fun useReadings(number: Int?, connected: Boolean) {
            said += "use $number $connected"
        }

        override fun forgetReadings(number: Int?) {
            said += "forget $number"
        }
    }
    private val steps = BikeSteps(book, shelf)
    private val rides = BikeRides(book, BikeSources({ name }, { null }, { 7 }, steps::dashCame, steps::found))

    @Test
    fun `at the start the readings are held from the first moment, also with no motorcycle yet`() {
        steps.start { said += "migrate" }
        assertEquals(listOf("use null false", "migrate", "use null false"), said)
        said.clear()
        steps.start { error("the migration failed") }
        assertEquals(listOf("use null false", "use null false"), said)
    }

    @Test
    fun `a connection is told to the shelf before what it held goes into its set, and the first of a type takes what is loose`() {
        rides.see(BikeSight(dash = true))
        assertEquals(listOf("adopt 1", "use 1 false", "use 1 true"), said)
        said.clear()
        name = "RE_ZZ99_000222"
        rides.see(BikeSight())
        rides.see(BikeSight(dash = true))
        assertEquals(listOf("use 2 false", "use 2 true"), said)
    }

    @Test
    fun `whatever fails when it is found, what was held is let go`() {
        broken = true
        rides.see(BikeSight(dash = true))
        assertEquals(listOf("use null true"), said)
        assertEquals("the trips are still of it", 1, rides.live)
    }

    @Test
    fun `a drop and a return that nobody saw pass are another look, and until then no motorcycle is told`() {
        rides.see(BikeSight(dash = true, session = 1))
        assertEquals(1, rides.liveAt(1))
        assertNull("a session that was not looked at yet", rides.liveAt(2))
        said.clear()
        name = "RE_ZZ99_000222"
        rides.see(BikeSight(dash = true, session = 2))
        assertEquals(2, rides.liveAt(2))
        assertTrue("use 2 true" in said)
    }

    @Test
    fun `what the connection publishes is what is looked at`() {
        val dash = Projection(phase = Phase.RUNNING, dash = DashLink.READY)
        assertEquals(BikeSight(dash = true, session = 3), bikeSight(dash, PodFacts(serial = "ZQ7K4XW9P", version = "1"), 3))
        assertEquals(BikeSight(), bikeSight(dash.copy(dash = DashLink.OFF), PodFacts(), 0))
        assertEquals(BikeSight(), bikeSight(dash.copy(phase = Phase.STOPPED), PodFacts(), 0))
        val pod = Projection(phase = Phase.RUNNING, podMode = true, pod = PodLink.READY)
        assertEquals(BikeSight(pod = true, serial = "ZQ7K4XW9P", version = "1"), bikeSight(pod, PodFacts(serial = "ZQ7K4XW9P", version = "1"), 0))
    }

    @Test
    fun `forgetting a dash that the book does not have takes what is of none, and no motorcycle's`() {
        val kept = book.connectedDash(name, 1)!!
        steps.forgetDash("RE_ZZ99_000999")
        assertEquals(listOf("forget null"), said)
        said.clear()
        steps.forgetDash(name)
        assertEquals(listOf("forget 1"), said)
        assertFalse(book.of(kept.number)!!.here)
    }

    @Test
    fun `a Pod is forgotten by its address, or else by its serial, and choosing a dash shows its readings`() {
        val pod = book.connectedPod("ZQ7K4XW9P", testAddress(), 1)!!.number
        val dash = book.connectedDash(name, 2)!!.number
        steps.choose(pod)
        assertTrue(said.isEmpty())
        assertEquals(pod, book.current)
        steps.choose(dash)
        assertEquals(listOf("use $dash false"), said)
        steps.choose(99)
        assertEquals(dash, book.current)
        steps.forgetPod(null, "ZQ7K4XW9P")
        assertFalse(book.of(pod)!!.here)
    }

    /** The shelf where each motorcycle keeps its own pairing: it is told of each step, and may have a motorcycle of its own for a panel. */
    private inner class Linked(var inUse: Int? = null, var chosen: () -> Int? = { null }) : BikeShelf by shelf {
        override fun choose(number: Int, become: () -> Unit) {
            said += "choose $number, now ${book.current}"
            become()
            said += "now ${book.current}"
        }

        override fun came(bike: Bike) {
            said += "came ${bike.number}, now ${book.current}"
        }

        override fun forgot(number: Int?) {
            said += "forgot $number, here ${number?.let(book::of)?.here}"
        }

        override fun chosen(): Int? = chosen.invoke()

        override fun paired(type: PanelType): Int? = inUse
    }

    @Test
    fun `the pairings are told of a choice as it is made, of a connection once all is done, and of one forgotten once the book has it so`() {
        val steps = BikeSteps(book, Linked())
        val one = book.connectedDash(name, 1)!!
        val two = book.connectedDash("RE_ZZ99_000222", 2)!!
        steps.choose(one.number)
        assertEquals(listOf("choose 1, now 2", "now 1", "use 1 false"), said)
        said.clear()
        steps.found(two)
        assertEquals(listOf("use 2 false", "came 2, now 1"), said)
        said.clear()
        steps.forgetDash(name)
        assertEquals(listOf("forget 1", "forgot 1, here false"), said)
        said.clear()
        steps.forgetDash("RE_ZZ99_000999")
        steps.forgetPod(testAddress(), null)
        assertEquals("nothing known was forgotten, and that is said too", listOf("forget null", "forgot null, here null", "forgot null, here null"), said)
    }

    @Test
    fun `with a dash chosen that the connection does not go to yet, its readings stay on the screen when the one in use comes`() {
        val one = book.connectedDash(name, 1)!!
        val two = book.connectedDash("RE_ZZ99_000222", 2)!!
        val pod = book.connectedPod("ZQ7K4XW9P", testAddress(), 3)!!
        val linked = Linked()
        val steps = BikeSteps(book, linked)
        for (chosen in listOf(two.number, one.number, pod.number, 99, null)) {
            linked.chosen = { chosen }
            steps.dashCame(one.number)
            assertEquals("$chosen", listOfNotNull("use 1 true", "use 2 false".takeIf { chosen == two.number }), said)
            said.clear()
        }
        linked.chosen = { error("the pairings failed") }
        steps.dashCame(null)
        assertEquals("what it said has its set all the same", listOf("use null true"), said)
    }

    @Test
    fun `a panel chosen in the settings is the motorcycle that it connects to, and without that the one seen last`() {
        val one = book.connectedDash(name, 1)!!
        val two = book.connectedDash("RE_ZZ99_000222", 2)!!
        val pod = book.connectedPod("ZQ7K4XW9P", testAddress(), 3)!!
        val linked = Linked(inUse = one.number)
        BikeSteps(book, linked).panelChosen(PanelType.DASH)
        assertEquals(one.number, book.current)
        book.current = pod.number
        linked.inUse = null
        BikeSteps(book, linked).panelChosen(PanelType.DASH)
        assertEquals(two.number, book.current)
        book.current = pod.number
        steps.panelChosen(PanelType.DASH)
        assertEquals("with the switch off", two.number, book.current)
    }
}
