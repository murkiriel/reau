package com.reau.app.bikes

import com.reau.app.pod.testAddress
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.settings.PanelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the app's own code asks of the pairings, as it asks it: a connection that the book's thread hears of, a choice, a Ligar and a Desligar, the switch and the screens. All over the stores of one phone
 * ([BikeGarage]), with the real [BikeRides], [BikeSteps], [LinkedShelf] and [BikeTurns].
 */
class LinkedShelfTest {
    private val phone = BikeGarage()
    private val first = "RE_ZZ99_000111"
    private val second = "RE_ZZ99_000222"
    private var switched = true
    private var made = true
    private var projection = Projection()
    private var opened = 0
    private var sessions = 0
    private var moves = true
    private val said = ArrayList<String>()
    private val bikes = BikesShown(current = 1)

    private val turns = BikeTurns(
        BikeTurns.Phone({ switched }, { if (made) phone.kept else null }, { projection }, { false }) { idle ->
            opened++
            BikeSwap(phone.book, phone.kept, phone.places, SwapWorld(idle) { phone.now })
        },
    )

    private val shelf = LinkedShelf(
        object : BikeShelf {
            override fun adopt(bike: Bike): Boolean = true

            override fun move(from: Int, into: Int): Boolean = moves.also { said += "move $from $into" }

            override fun useReadings(number: Int?, connected: Boolean) = Unit

            override fun forgetReadings(number: Int?) {
                said += "forget $number"
            }
        },
        turns,
    )

    private val steps get() = BikeSteps(phone.book, shelf)
    private val rides = BikeRides(phone.book, BikeSources({ phone.dash.ssid }, { phone.pod.address }, { phone.now }, steps::dashCame, steps::found))

    private fun ligar() = turns.ligar(begins = true) { projection = Projection(phase = Phase.RUNNING) }

    private fun desligar() {
        projection = Projection()
        rides.see(BikeSight())
        turns.settle()
    }

    /** The dash [name] is found and gets ready. [asked]: the phone joined it as REau asked Android to; else it joined by itself. */
    private fun connects(name: String, asked: Boolean = true) {
        phone.now += 1_000
        phone.dash.ssid = name
        if (asked) phone.dash.joinedSsid = name
        rides.see(BikeSight(dash = true, session = ++sessions))
    }

    /** The Pod at [address] takes the PIN and is linked, before it says any serial. */
    private fun links(address: String) {
        phone.pod.remember(address)
        phone.pod.markPaired()
        rides.see(BikeSight(pod = true))
    }

    /** One Ligar for each motorcycle: the one that there was, and the one added with the switch on. */
    private fun twoDashes(): Pair<Bike, Bike> {
        ligar()
        connects(first)
        desligar()
        turns.add(PanelType.DASH)
        ligar()
        connects(second)
        desligar()
        return phone.book.dashNamed(first)!! to phone.book.dashNamed(second)!!
    }

    private val whole = BikeLink(first, "12345678", proven = true)

    /** The motorcycle on the card is the one that the connection goes to. */
    private fun together(says: String, name: String) {
        assertEquals(says, name, phone.dash.ssid)
        assertEquals(says, name, phone.book.of(phone.book.current!!)!!.key.name)
    }

    @Test
    fun `with the switch off and nothing ever kept, each step is what it was without them`() {
        switched = false
        made = false
        ligar()
        connects(first)
        connects(second)
        links(testAddress())
        val (one, two) = phone.book.all()
        assertEquals("the one seen last", two.number, phone.book.current)
        steps.choose(one.number)
        assertEquals("chosen, it is the current one", one.number, phone.book.current)
        assertEquals("and the connection is not touched", second, phone.dash.ssid)
        said.clear()
        assertTrue("two that are one are made one", shelf.move(one.number, two.number))
        steps.forgetDash(first)
        assertEquals(listOf("move ${one.number} ${two.number}", "forget ${one.number}"), said)
        assertNull(shelf.chosen())
        assertNull(shelf.paired(PanelType.DASH))
        turns.switched()
        turns.add(PanelType.DASH)
        turns.stopAdding()
        desligar()
        assertEquals(bikes, turns.shown(bikes))
        assertEquals(second, phone.dash.ssid)
        assertEquals("the pairings were not even opened", 0, opened)
        assertTrue(phone.files[3].map.isEmpty())
    }

    @Test
    fun `with the switch on a choice is made once, goes to the connection, and is told to who asks`() {
        val (one, two) = twoDashes()
        together("added", second)
        ligar()
        steps.choose(one.number)
        assertEquals(one.number, phone.book.current)
        assertEquals("until the projection stops", second, phone.dash.ssid)
        assertEquals(one.number, shelf.chosen())
        assertEquals("the one in use", two.number, shelf.paired(PanelType.DASH))
        assertNull(shelf.paired(PanelType.POD))
        desligar()
        together("the one chosen", first)
        assertNull(shelf.chosen())
        assertEquals(one.number, shelf.paired(PanelType.DASH))
        var made = 0
        shelf.choose(two.number) { made++ }
        assertEquals(1, made)
    }

    @Test
    fun `two that are one have one pairing also once the switch is off, and only when all the rest went`() {
        val (one, two) = twoDashes()
        phone.kept.drop(two.number)
        switched = false
        moves = false
        assertFalse(shelf.move(one.number, two.number))
        assertTrue("it is tried again", phone.kept.has(one.number))
        moves = true
        assertTrue(shelf.move(one.number, two.number))
        assertEquals(whole, phone.kept.of(two.number))
        assertFalse(phone.kept.has(one.number))
        phone.kept.keep(one.number, whole)
        phone.files[3].own = 0
        assertFalse("not all of it went", shelf.move(one.number, two.number))
    }

    @Test
    fun `a motorcycle is added and given up as the rider asks, and with the switch off none is`() {
        val (_, two) = twoDashes()
        turns.add(PanelType.DASH)
        assertEquals("", phone.dash.ssid)
        assertEquals(PanelType.DASH, turns.shown(bikes).adding)
        turns.stopAdding()
        together("given up", second)
        assertNull(turns.shown(bikes).adding)
        turns.add(PanelType.DASH)
        switched = false
        turns.switched()
        together("the switch was turned off", second)
        assertNull("the one in use is not asked for", shelf.paired(PanelType.DASH))
        turns.add(PanelType.DASH)
        together("there is no such thing", second)
        assertFalse(phone.kept.open)
        // Turned on: the connection goes to the one that was chosen while the choice did not reach it.
        val one = phone.book.dashNamed(first)!!
        steps.choose(one.number)
        assertEquals(second, phone.dash.ssid)
        switched = true
        turns.switched()
        together("turned on", first)
        assertEquals(second, phone.kept.of(two.number)?.id)
    }

    @Test
    fun `a connection with the switch off chooses and keeps nothing by itself`() {
        val (one, two) = twoDashes()
        phone.kept.drop(two.number)
        ligar()
        steps.choose(one.number)
        switched = false
        connects(second)
        assertEquals("what it connects to is the current one, as without the switch", two.number, phone.book.current)
        assertFalse(phone.kept.has(two.number))
        desligar()
        together("the choice that waited is dropped", second)
    }
}
