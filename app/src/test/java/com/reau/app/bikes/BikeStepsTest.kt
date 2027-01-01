package com.reau.app.bikes

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.pod.PodFacts
import com.reau.app.pod.testAddress
import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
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
    private val rides = BikeRides(book, BikeSources({ name }, { null }, { 7 }, { shelf.useReadings(it, true) }, steps::found))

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
}
