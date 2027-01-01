package com.reau.app.bikes

import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.settings.PanelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BikeTurnsTest {
    private val phone = BikeGarage()
    private val first = "RE_ZZ99_000111"
    private val second = "RE_ZZ99_000222"
    private var switched = true
    private var made = true
    private var projection = Projection()
    private var opened = 0
    private var asked = 0
    private var comesBack = false

    private val turns = BikeTurns(
        BikeTurns.Phone({ switched }, { if (made) phone.kept else null }, { projection }, { comesBack.also { asked++ } }) { idle ->
            opened++
            BikeSwap(phone.book, phone.kept, phone.places, SwapWorld(idle) { phone.now })
        },
    )

    private fun twoDashes(): Pair<Bike, Bike> {
        val one = phone.rideDash(first, "secret one")
        phone.places.keepAll()
        phone.swap.add(PanelType.DASH)
        return one to phone.rideDash(second)
    }

    private fun choose(bike: Bike) = turns.step { choose(bike.number) { phone.book.current = bike.number } }

    @Test
    fun `with the switch off nothing is opened, done or passed over`() {
        val (one, _) = twoDashes()
        switched = false
        for (everOn in listOf(false, true)) {
            made = everOn
            val before = phone.files.map { LinkedHashMap(it.map) }
            assertNull(choose(one))
            turns.ligar(begins = true) {}
            assertEquals(emptySet<String>(), turns.passedOver(PanelType.DASH))
            assertFalse(turns.open)
            assertEquals(before, phone.files.map { it.map })
        }
        assertEquals("the pairings were not even opened", 0, opened)
        turns.learned(phone.dash, first)
        assertEquals("a name found is written, as always", first, phone.dash.ssid)
    }

    @Test
    fun `turned off with something open, it is undone, and then nothing more is opened`() {
        twoDashes()
        turns.step { add(PanelType.DASH) }
        assertEquals(setOf(first, second), turns.passedOver(PanelType.DASH))
        switched = false
        assertTrue(turns.open)
        turns.step { settle(it) }
        assertEquals(second, phone.dash.ssid)
        assertEquals(emptySet<String>(), turns.passedOver(PanelType.DASH))
        assertFalse(turns.open)
        opened = 0
        assertNull(turns.step { settle(it) })
        assertEquals(0, opened)
    }

    @Test
    fun `what is forgotten goes from what was kept also with the switch off`() {
        val (one, two) = twoDashes()
        switched = false
        turns.forgotten(one.number)
        assertEquals(listOf(false, true), listOf(one, two).map { phone.kept.has(it.number) })
        made = false
        opened = 0
        turns.forgotten(two.number)
        assertEquals("it never was on: there is nothing to open", 0, opened)
    }

    @Test
    fun `nothing changes from a Ligar until its projection has stopped for good`() {
        val (one, two) = twoDashes()
        turns.ligar(begins = true) {
            choose(one)
            assertEquals("the Ligar has read the pairing", second, phone.dash.ssid)
            projection = Projection(phase = Phase.RUNNING)
        }
        turns.step { settle(it) }
        assertEquals(second, phone.dash.ssid)
        projection = Projection(phase = Phase.STOPPED, stopping = true)
        turns.step { settle(it) }
        assertEquals("still letting go of it", second, phone.dash.ssid)
        projection = Projection()
        turns.step { settle(it) }
        assertEquals(first, phone.dash.ssid)
        // A Ligar right after the Desligar does first what waited.
        projection = Projection(phase = Phase.RUNNING)
        choose(two)
        projection = Projection()
        turns.ligar(begins = false) { assertEquals("not a Ligar: the stop is carried out first", first, phone.dash.ssid) }
        turns.ligar(begins = true) { assertEquals(second, phone.dash.ssid) }
    }

    @Test
    fun `a Ligar is said from the tap until the worker took it up, whatever comes of it, and never for good`() {
        var now = 1_000L
        val asked = LigarAsked { now }
        val (one, _) = twoDashes()
        val turns = BikeTurns(
            BikeTurns.Phone({ true }, { phone.kept }, { projection }, { false }) { idle -> BikeSwap(phone.book, phone.kept, phone.places, SwapWorld(idle) { phone.now }) },
            asked,
        )
        assertFalse(asked.on)
        asked.begin()
        turns.ligar(begins = false) {}
        assertTrue("the stop before it does not end it", asked.on)
        turns.step { choose(one.number) { phone.book.current = one.number } }
        assertEquals("it holds no pairing: what waits is done before the Ligar reads it", first, phone.dash.ssid)
        turns.ligar(begins = true) { assertTrue(turns.starting) }
        assertFalse(asked.on)
        asked.begin()
        assertTrue(runCatching { turns.ligar(begins = true) { error("no sides") } }.isFailure)
        assertFalse("one that failed", asked.on)
        asked.begin()
        now += LigarAsked.MOST_MS - 1
        assertTrue(asked.on)
        now++
        assertFalse("one that never got to the worker", asked.on)
    }

    /** The rider chose [bike] with the projection on, and the system ended the process: the next one begins with nothing on. */
    private fun cutWithChosen(bike: Bike, back: Boolean) {
        projection = Projection(phase = Phase.RUNNING)
        choose(bike)
        projection = Projection()
        comesBack = back
        turns.begin()
    }

    @Test
    fun `a projection that the system cut and brings back goes on with its motorcycle, and the choice waits for its end`() {
        val (one, two) = twoDashes()
        cutWithChosen(one, back = true)
        assertEquals("it may come back", second, phone.dash.ssid)
        turns.ligar(begins = true, goesOn = true) { projection = Projection(phase = Phase.RUNNING) }
        assertEquals(second, phone.dash.ssid)
        projection = Projection()
        turns.step { settle(it) }
        assertEquals(first, phone.dash.ssid)
        // It was to come back and did not: the rider's own Ligar does what waited.
        cutWithChosen(two, back = true)
        assertEquals(first, phone.dash.ssid)
        turns.ligar(begins = true) { assertEquals(second, phone.dash.ssid) }
    }

    @Test
    fun `one that does not come back is over, and so is one that comes back with the other kind of panel`() {
        val (one, two) = twoDashes()
        cutWithChosen(one, back = false)
        assertEquals(first, phone.dash.ssid)
        cutWithChosen(two, back = true)
        comesBack = false
        turns.ligar(begins = true, goesOn = true) { assertEquals(second, phone.dash.ssid) }
        // With nothing chosen, or the switch off, it is not even asked; an addition left open is undone all the same.
        asked = 0
        turns.step { add(PanelType.DASH) }
        phone.now += BikeAddition.MOST_MS
        comesBack = true
        turns.begin()
        assertEquals(second, phone.dash.ssid)
        switched = false
        phone.kept.wanted = one.number
        turns.begin()
        assertEquals(second, phone.dash.ssid)
        assertFalse(phone.kept.open)
        assertEquals(0, asked)
    }

    @Test
    fun `a Ligar that fails leaves the pairings free`() {
        val (one, _) = twoDashes()
        assertTrue(runCatching { turns.ligar(begins = true) { error("the service could not start") } }.isFailure)
        choose(one)
        assertEquals(first, phone.dash.ssid)
    }

    @Test
    fun `a Ligar whose pairings fail begins all the same, and so does a search`() {
        val broken = BikeTurns(BikeTurns.Phone({ true }, { null }, { projection }, { false }) { error("the file cannot be opened") })
        var began = false
        broken.ligar(begins = true) { began = true }
        assertTrue(began)
        assertEquals(emptySet<String>(), broken.passedOver(PanelType.DASH))
    }

    @Test
    fun `with one being forgotten, the one chosen waits for it`() {
        val (one, two) = twoDashes()
        projection = Projection(phase = Phase.RUNNING)
        choose(one)
        turns.holdForForget()
        projection = Projection()
        turns.step { settle(it) }
        assertEquals("it is this one's that goes", second, phone.dash.ssid)
        phone.dash.forget()
        phone.book.forget(two.number)
        turns.forgotten(two.number)
        assertEquals(first, phone.dash.ssid)
        assertFalse(phone.kept.has(two.number))
        // The one in use and chosen: nothing takes its place.
        turns.holdForForget()
        phone.dash.forget()
        turns.step { settle(it) }
        assertEquals("not put back in the middle", "", phone.dash.ssid)
        phone.book.forget(one.number)
        turns.forgotten(one.number)
        assertEquals("", phone.dash.ssid)
    }

    @Test
    fun `a name found by a search that began with none does not go over a motorcycle's`() {
        val (one, _) = twoDashes()
        choose(one)
        turns.learned(phone.dash, second)
        assertEquals(first, phone.dash.ssid)
        turns.step { add(PanelType.DASH) }
        turns.learned(phone.dash, "RE_ZZ99_000333")
        assertEquals("RE_ZZ99_000333", phone.dash.ssid)
    }

    @Test
    fun `what a search passes over is known from the first time, without another step`() {
        twoDashes()
        phone.swap.add(PanelType.DASH)
        assertEquals(setOf(first, second), turns.passedOver(PanelType.DASH))
        assertEquals(emptySet<String>(), turns.passedOver(PanelType.POD))
        assertEquals("looked at once", 1, opened)
    }
}
