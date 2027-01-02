package com.reau.app.bikes

import com.reau.app.pod.testAddress
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.savePairing
import com.reau.app.settings.PanelType
import com.reau.app.ui.AddStep
import com.reau.app.ui.PairingUi
import com.reau.app.ui.addMinutesLeft
import com.reau.app.ui.addSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The first start with a pairing for each motorcycle, of one that updates from when it was a switch of the settings ([BikeSwap.takeOn]), with no pairing lost; and the page "Adicionar moto". Over the stores of one phone
 * ([BikeGarage]).
 */
class BikeAddTest {
    private val phone = BikeGarage()
    private val first = "RE_ZZ99_000111"
    private val second = "RE_ZZ99_000222"
    private val other = testAddress()
    private var comesBack = false
    private var projection = Projection()

    private val turns = BikeTurns(
        BikeTurns.Phone({ true }, { phone.kept }, { projection }, { comesBack }) { idle -> BikeSwap(phone.book, phone.kept, phone.places, SwapWorld(idle) { phone.now }) },
    )

    /** As it was with the switch off: one dash and one Pod in their places, the motorcycles in the book and nothing of the pairings kept. */
    private fun asBefore(vararg dashes: String, pod: Boolean = false) {
        for (name in dashes) {
            phone.dash.ssid = name
            phone.dash.password = "pass-$name"
            phone.dash.joinedSsid = name
            phone.book.connectedDash(name, phone.now)
        }
        if (pod) {
            phone.pod.remember(other)
            phone.pod.markPaired()
            phone.book.connectedPod("ZQ7K4XW9P", other, phone.now)
        }
    }

    /** What the connection reads and what is kept, by the Wi-Fi name or the address, with the password: nothing of it may be lost. */
    private fun pairings(): Set<BikeLink> = (phone.inUse.filterNotNull() + phone.book.all().mapNotNull { phone.kept.of(it.number) }).toSet()

    private fun dashLink(name: String) = BikeLink(name, "pass-$name", proven = true)

    private fun updates() {
        turns.begin()
        turns.begin()
    }

    @Test
    fun `with one Dash, nothing changes and its pairing is kept`() {
        asBefore(first)
        updates()
        assertEquals(listOf(dashLink(first), null), phone.inUse)
        assertEquals(setOf(dashLink(first)), pairings())
        assertTrue(phone.kept.takenOn)
        assertFalse(phone.kept.open)
    }

    @Test
    fun `with one Pod, nothing changes and its pairing is kept`() {
        asBefore(pod = true)
        updates()
        assertEquals(listOf(null, BikeLink(other, proven = true)), phone.inUse)
        assertEquals(1, phone.book.all().count { phone.kept.has(it.number) })
    }

    @Test
    fun `with a Dash and a Pod, both stay as they are, whichever is current`() {
        asBefore(first, pod = true)
        val pairs = phone.inUse
        for (bike in phone.book.all()) {
            phone.book.current = bike.number
            phone.kept.takenOn = false
            updates()
            assertEquals(pairs, phone.inUse)
        }
        assertEquals(pairs.filterNotNull().toSet(), pairings())
    }

    @Test
    fun `with no motorcycle there is nothing to do, and it is not done again`() {
        updates()
        assertEquals(listOf(null, null), phone.inUse)
        assertTrue(phone.kept.takenOn)
        assertNull(phone.book.current)
    }

    @Test
    fun `with another Dash current than the one in the connection, the connection goes to it, as the switch did, and the typed password is kept`() {
        asBefore(first, second)
        val one = phone.book.dashNamed(first)!!
        val two = phone.book.dashNamed(second)!!
        phone.book.current = one.number
        updates()
        assertEquals(first, phone.dash.ssid)
        assertEquals("the one that was in use is not lost", dashLink(second), phone.kept.of(two.number))
        assertEquals(one.number, phone.book.current)
        assertNull(phone.kept.wanted)
    }

    @Test
    fun `a process that ends at any writing of the first start does it again, and no pairing is lost`() {
        var left = 0
        var cut = true
        while (cut) {
            val garage = BikeAddTest()
            garage.asBefore(first, second, pod = true)
            val one = garage.phone.book.dashNamed(first)!!
            garage.phone.book.current = one.number
            val held = garage.pairings().toSet()
            garage.phone.writes.left = left
            runCatching { garage.turns.begin() }
            cut = garage.phone.writes.left == 0
            garage.phone.restart()
            garage.turns.begin()
            val now = garage.pairings()
            assertTrue("after $left writings: $held in $now", now.map { it.id to it.password }.containsAll(held.map { it.id to it.password }))
            assertEquals("after $left writings", first, garage.phone.dash.ssid)
            assertTrue("after $left writings", garage.phone.kept.takenOn)
            left++
        }
        assertTrue("$left", left > 3)
    }

    @Test
    fun `with the switch on before and two of one panel, nothing moves`() {
        asBefore(first)
        updates()
        turns.add(PanelType.DASH)
        asBefore(second)
        phone.swap.came(phone.book.dashNamed(second)!!)
        phone.book.current = phone.book.dashNamed(second)!!.number
        // As the version with the switch left it.
        phone.kept.takenOn = false
        val held = pairings()
        updates()
        assertEquals(held, pairings())
        assertEquals(second, phone.dash.ssid)
    }

    @Test
    fun `one being added at the time of the update goes on, and what was in use comes back when it is given up`() {
        asBefore(first)
        updates()
        turns.add(PanelType.DASH)
        phone.kept.takenOn = false
        updates()
        assertTrue(phone.kept.adding!!.live(phone.now))
        assertEquals("", phone.dash.ssid)
        assertTrue(phone.kept.takenOn)
        turns.stopAdding()
        assertEquals(listOf(dashLink(first), null), phone.inUse)
    }

    @Test
    fun `with the name of another known dash typed while one is being added, the update does not give the addition up`() {
        asBefore(first, second)
        updates()
        phone.book.current = phone.book.dashNamed(second)!!.number
        turns.add(PanelType.DASH)
        phone.dash.ssid = first
        phone.kept.takenOn = false
        updates()
        assertTrue(phone.kept.adding!!.live(phone.now))
        assertEquals(first, phone.dash.ssid)
    }

    @Test
    fun `with a projection that the system cut and may bring back, it waits for the stop`() {
        asBefore(first, second)
        phone.book.current = phone.book.dashNamed(first)!!.number
        comesBack = true
        turns.begin()
        assertFalse(phone.kept.takenOn)
        assertEquals(second, phone.dash.ssid)
        projection = Projection(phase = Phase.RUNNING)
        turns.settle()
        assertFalse("something is on", phone.kept.takenOn)
        projection = Projection()
        turns.settle()
        assertTrue(phone.kept.takenOn)
        assertEquals(first, phone.dash.ssid)
    }

    @Test
    fun `an addition whose time ran out is told once, and one given up or connected is not`() {
        asBefore(first)
        updates()
        val bikes = BikesShown()
        turns.add(PanelType.DASH)
        assertEquals(phone.now, turns.shown(bikes).addingSinceMs)
        turns.stopAdding()
        assertFalse(turns.shown(bikes).addingOver)
        turns.add(PanelType.DASH)
        phone.now += BikeAddition.MOST_MS
        turns.settle()
        assertNull(turns.shown(bikes).adding)
        assertTrue(turns.shown(bikes).addingOver)
        assertEquals(listOf(dashLink(first), null), phone.inUse)
        turns.heardAddOver()
        assertFalse(turns.shown(bikes).addingOver)
        turns.add(PanelType.DASH)
        phone.now += BikeAddition.MOST_MS
        turns.settle()
        turns.add(PanelType.DASH)
        assertFalse("another one began", turns.shown(bikes).addingOver)
    }

    /** As "Adicionar moto" writes a name typed: the screen's pairing, which has the place's password, with that name. */
    private fun types(name: String) {
        savePairing(phone.dash, PairingUi(name, phone.dash.ssidPrefix, phone.dash.password))
    }

    @Test
    fun `a name typed while one is being added goes to the new one, and the one before keeps its pairing when it is given up or its time runs out`() {
        val ends = listOf<() -> Unit>({ turns.stopAdding() }, { phone.now += BikeAddition.MOST_MS; turns.settle() })
        asBefore(first)
        updates()
        val before = phone.book.dashNamed(first)!!
        for (typed in listOf(second, first)) {
            for (end in ends) {
                turns.add(PanelType.DASH)
                types(typed)
                assertEquals(typed, phone.dash.ssid)
                assertEquals("while it is added, after $typed", dashLink(first), phone.kept.of(before.number))
                end()
                assertEquals("after $typed", listOf(dashLink(first), null), phone.inUse)
                assertEquals("after $typed", setOf(dashLink(first)), pairings())
            }
        }
    }

    @Test
    fun `the new one that connects after its name was typed keeps that name, and the one before keeps its pairing`() {
        asBefore(first)
        updates()
        val before = phone.book.dashNamed(first)!!
        turns.add(PanelType.DASH)
        types(second)
        phone.dash.joinedSsid = second
        phone.book.connectedDash(second, phone.now)
        phone.swap.came(phone.book.dashNamed(second)!!)
        assertEquals(second, phone.kept.of(phone.book.dashNamed(second)!!.number)!!.id)
        assertEquals(dashLink(first), phone.kept.of(before.number))
        assertNull(phone.kept.adding)
    }

    /** The motorcycles whose panel's mode was asked back by an addition that ran out of time. */
    private val back = ArrayList<Int>()

    @Test
    fun `when the time runs out the current motorcycle's panel comes back too, and not when given up`() {
        val mine = BikeTurns(
            BikeTurns.Phone({ true }, { phone.kept }, { projection }, { false }) { idle ->
                val world = SwapWorld(idle) { phone.now }
                world.expired = {
                    back += it.number
                    assertNotNull("the mode is written while the addition is still kept", phone.kept.adding)
                }
                BikeSwap(phone.book, phone.kept, phone.places, world)
            },
        )
        asBefore(first)
        updates()
        val current = phone.book.current!!
        mine.add(PanelType.POD)
        mine.stopAdding()
        phone.now += BikeAddition.MOST_MS
        mine.settle()
        assertEquals("given up", emptyList<Int>(), back)
        mine.add(PanelType.POD)
        projection = Projection(phase = Phase.RUNNING)
        phone.now += BikeAddition.MOST_MS
        mine.settle()
        assertEquals("something is on", emptyList<Int>(), back)
        projection = Projection()
        mine.settle()
        assertEquals(listOf(current), back)
        assertEquals(PanelType.DASH, phone.book.of(current)!!.type)
        mine.add(PanelType.DASH)
        mine.endLate()
        assertTrue("with time left the Ligar takes the new one", phone.kept.adding!!.live(phone.now))
        phone.now += BikeAddition.MOST_MS
        mine.endLate()
        assertNull(phone.kept.adding)
        assertEquals(listOf(current, current), back)
        assertEquals(dashLink(first), phone.inUse[0])
    }

    @Test
    fun `the look at the end of the time has a little over, and one that comes early asks again`() {
        asBefore(first)
        updates()
        assertNull(turns.addEndsIn(phone.now))
        turns.add(PanelType.DASH)
        val since = phone.now
        assertEquals(BikeAddition.MOST_MS + 1_000, turns.addEndsIn(since))
        assertEquals("a millisecond early", 1_001L, turns.addEndsIn(since + BikeAddition.MOST_MS - 1))
        assertNull("over: nothing to wait for", turns.addEndsIn(since + BikeAddition.MOST_MS))
        turns.stopAdding()
        assertNull(turns.addEndsIn(since))
    }

    @Test
    fun `a name not whole left in the field does not keep the search from filling it in, and a whole one stays`() {
        asBefore(first)
        updates()
        turns.add(PanelType.DASH)
        projection = Projection(phase = Phase.RUNNING)
        for (partial in listOf("", "R", "RE", "RE_")) {
            phone.dash.ssid = partial
            turns.learned(phone.dash, second)
            assertEquals("'$partial'", second, phone.dash.ssid)
        }
        turns.learned(phone.dash, first)
        assertEquals(second, phone.dash.ssid)
    }

    /** As an app of before left two dashes: the second in the place, with the phone's one password, and the first current, with nothing kept. */
    private fun twoWithOnePassword(password: String) {
        asBefore(first, second)
        phone.dash.password = password
        phone.book.current = phone.book.dashNamed(first)!!.number
    }

    @Test
    fun `the current one enters with the password in use, which was the one of any dash before each had its own`() {
        twoWithOnePassword("mine of both ")
        updates()
        assertEquals(first, phone.dash.ssid)
        assertEquals("mine of both ", phone.dash.password)
    }

    @Test
    fun `only the current one takes the password in use, and the other dashes with nothing kept stay with the factory's`() {
        twoWithOnePassword("mine of both ")
        val third = "RE_ZZ99_000333"
        phone.book.connectedDash(third, phone.now)
        phone.book.current = phone.book.dashNamed(first)!!.number
        updates()
        assertEquals("mine of both ", phone.kept.of(phone.book.dashNamed(first)!!.number)!!.password)
        assertEquals("", phone.kept.of(phone.book.dashNamed(third)!!.number)!!.password)
    }

    @Test
    fun `a password never goes to another dash once they were kept apart`() {
        // As the version with the switch left it: the first has one of its own kept, and the second is in the place with another.
        asBefore(first)
        updates()
        turns.add(PanelType.DASH)
        asBefore(second)
        phone.swap.came(phone.book.dashNamed(second)!!)
        val third = "RE_ZZ99_000333"
        phone.book.connectedDash(third, phone.now)
        phone.kept.takenOn = false
        updates()
        assertEquals("", phone.kept.of(phone.book.dashNamed(third)!!.number)!!.password)
        // And after the first start, whatever is in the place.
        val fourth = "RE_ZZ99_000444"
        phone.dash.password = "only of the second"
        phone.book.connectedDash(fourth, phone.now)
        updates()
        assertEquals("", phone.kept.of(phone.book.dashNamed(fourth)!!.number)!!.password)
        // Nor to the current one when all the kept ones happen to have that same password: they are apart all the same.
        for (bike in phone.book.all()) phone.kept.of(bike.number)?.let { phone.kept.keep(bike.number, it.copy(password = "only of the second")) }
        val fifth = "RE_ZZ99_000555"
        phone.book.connectedDash(fifth, phone.now)
        phone.book.current = phone.book.dashNamed(fifth)!!.number
        updates()
        assertEquals("", phone.kept.of(phone.book.dashNamed(fifth)!!.number)!!.password)
    }

    @Test
    fun `a process that ends in the middle of keeping them still gives each the password in use`() {
        var left = 0
        var cut = true
        while (cut) {
            val garage = BikeAddTest()
            garage.twoWithOnePassword("mine")
            garage.phone.writes.left = left
            runCatching { garage.turns.begin() }
            cut = garage.phone.writes.left == 0
            garage.phone.restart()
            garage.turns.begin()
            assertEquals("after $left writings", first to "mine", garage.phone.dash.ssid to garage.phone.dash.password)
            left++
        }
    }

    @Test
    fun `an addition that cannot begin says so`() {
        asBefore(first)
        updates()
        projection = Projection(phase = Phase.RUNNING)
        assertFalse(turns.add(PanelType.DASH))
        assertNull(phone.kept.adding)
        projection = Projection()
        assertTrue(turns.add(PanelType.DASH))
    }

    @Test
    fun `the first step is the new dash's Wi-Fi seen, and for the Pod the projection on`() {
        val (done, now, todo) = Triple(AddStep.DONE, AddStep.NOW, AddStep.TODO)
        assertEquals(listOf(now, todo, todo), addSteps(PanelType.DASH, found = false, on = false))
        assertEquals(listOf(done, now, todo), addSteps(PanelType.DASH, found = true, on = false))
        assertEquals(listOf(now, done, todo), addSteps(PanelType.DASH, found = false, on = true))
        assertEquals(listOf(done, done, now), addSteps(PanelType.DASH, found = true, on = true))
        assertEquals(listOf(now, todo, todo), addSteps(PanelType.POD, found = true, on = false))
        assertEquals(listOf(done, done, now), addSteps(PanelType.POD, found = false, on = true))
    }

    @Test
    fun `the minutes left are counted from the 30 of the addition, the last one whole`() {
        val since = 1_000_000L
        assertEquals(30, addMinutesLeft(since, since))
        assertEquals(28, addMinutesLeft(since, since + 2 * 60_000))
        assertEquals(1, addMinutesLeft(since, since + BikeAddition.MOST_MS - 1))
        assertEquals(0, addMinutesLeft(since, since + BikeAddition.MOST_MS))
        assertEquals("the clock set back", 0, addMinutesLeft(since, since - 1))
        assertEquals("none", 0, addMinutesLeft(0, since + BikeAddition.MOST_MS))
    }
}
