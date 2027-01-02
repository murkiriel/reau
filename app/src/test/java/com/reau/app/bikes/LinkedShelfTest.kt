package com.reau.app.bikes

import android.content.SharedPreferences
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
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
 * What the app's own code asks of the pairings, as it asks it: a connection that the book's thread hears of, a choice, an "Esquecer", a Ligar and a Desligar, the screens. All over the stores of one phone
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
    private var rides = rides()

    private fun rides() = BikeRides(phone.book, BikeSources({ phone.dash.ssid }, { phone.pod.address }, { phone.now }, steps::dashCame, steps::found, steps::podCame))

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

    private fun restarts() {
        phone.restart(switched)
        projection = Projection()
        rides = rides()
        turns.begin()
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
        turns.forgets(PanelType.DASH)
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

    /** One paired, another being added, and the switch turned off with the projection on, before the new one connects. */
    private fun addedWithTheSwitchOff() {
        ligar()
        connects(first)
        desligar()
        turns.add(PanelType.DASH)
        ligar()
        switched = false
        turns.switched()
    }

    @Test
    fun `the one added that connects with the switch off is in use and on the card, whatever is done next`() {
        for (on in listOf(false, true)) LinkedShelfTest().run {
            addedWithTheSwitchOff()
            connects(second)
            assertFalse("the addition has its motorcycle", phone.kept.open)
            switched = on
            turns.switched()
            desligar()
            together("switch on again: $on", second)
            restarts()
            together("and at the next start", second)
            switched = true
            turns.switched()
            assertEquals("the other one is there to be chosen", phone.book.dashNamed(first)!!.number, phone.book.all().first { phone.kept.has(it.number) }.number)
            steps.choose(phone.book.dashNamed(first)!!.number)
            assertEquals(whole, phone.inUse[0])
        }
    }

    @Test
    fun `added with the switch off, it stays in use when another panel is chosen before the projection stops`() {
        addedWithTheSwitchOff()
        connects(second)
        val pod = phone.book.connectedPod("ZQ7K4XW9P", testAddress(), phone.now)!!
        steps.choose(pod.number)
        desligar()
        assertEquals(second, phone.dash.ssid)
        // Back to the dash in the settings: the last one seen is the one in use.
        steps.panelChosen(PanelType.DASH)
        together("the dash again", second)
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

    /** The process ends between a connection written in the book and the addition that it ends. */
    private fun cutAsItConnects(asked: Boolean) {
        ligar()
        connects(first)
        desligar()
        turns.add(PanelType.DASH)
        ligar()
        phone.dash.ssid = second
        if (asked) phone.dash.joinedSsid = second
        phone.book.connectedDash(second, phone.now)
    }

    @Test
    fun `cut as the one added connects, it is in use and on the card, also when the phone had joined it by itself, and after half an hour`() {
        for (asked in listOf(true, false)) for (waits in listOf(0L, BikeAddition.MOST_MS)) LinkedShelfTest().run {
            cutAsItConnects(asked)
            phone.now += waits
            restarts()
            together("asked: $asked, after $waits", second)
            assertFalse(phone.kept.open)
            steps.choose(phone.book.dashNamed(first)!!.number)
            assertEquals("the other one's pairing is whole", whole, phone.inUse[0])
        }
    }

    @Test
    fun `one left open for too long is said until it is undone, since what is on looks for a new one until then`() {
        twoDashes()
        turns.add(PanelType.DASH)
        ligar()
        phone.now += BikeAddition.MOST_MS
        assertEquals("as the search goes on passing over the others", setOf(first, second), turns.passedOver(PanelType.DASH))
        assertEquals(PanelType.DASH, turns.shown(bikes).adding)
        desligar()
        assertNull(turns.shown(bikes).adding)
        assertEquals(emptySet<String>(), turns.passedOver(PanelType.DASH))
        together("undone", second)
        // With nothing on, the next Ligar undoes it: it is not said.
        turns.add(PanelType.DASH)
        phone.now += BikeAddition.MOST_MS
        assertNull(turns.shown(bikes).adding)
        // Given up with the projection on, it is not said either, and the search is the same until it stops.
        turns.add(PanelType.DASH)
        ligar()
        turns.stopAdding()
        assertNull(turns.shown(bikes).adding)
        assertEquals(setOf(first, second), turns.passedOver(PanelType.DASH))
    }

    @Test
    fun `a choice waits only while something is on, and with nothing on the next Ligar goes to it`() {
        val (one, two) = twoDashes()
        val paired = bikes.copy(paired = mapOf(PanelType.DASH to two.number))
        ligar()
        steps.choose(one.number)
        assertTrue(turns.shown(paired).pending)
        // The system ended the process, and the projection did not come back: what waited is not done by a process that does not know that it will not.
        projection = Projection()
        assertEquals(one.number, phone.kept.wanted)
        assertFalse("the projection is off: nothing waits for it to stop", turns.shown(paired).pending)
        projection = Projection(phase = Phase.RUNNING)
        assertTrue("it did come back", turns.shown(paired).pending)
        projection = Projection()
        turns.ligar(begins = true) { together("the rider's Ligar", first) }
    }

    @Test
    fun `a Pod that is linked and says no serial is the one added, at once and for the trips too`() {
        ligar()
        links(testAddress())
        rides.see(BikeSight(pod = true, serial = "ZQ7K4XW9P"))
        desligar()
        val one = phone.book.podAt(testAddress())!!
        turns.add(PanelType.POD)
        ligar()
        // Linked before the PIN is known to be taken: it is not yet.
        phone.pod.remember(testAddress(33))
        rides.see(BikeSight(pod = true))
        assertNull(rides.live)
        assertEquals(PanelType.POD, turns.shown(bikes).adding)
        phone.pod.markPaired()
        rides.see(BikeSight(pod = true, version = "07.05.01"))
        val two = phone.book.podAt(testAddress(33))!!
        assertEquals(two.number, rides.live)
        assertEquals(two.number, phone.book.current)
        assertNull("it is not being added any more", turns.shown(bikes).adding)
        assertEquals(BikeLink(testAddress(33), proven = true), phone.kept.of(two.number))
        // The serial comes after all: it is the same motorcycle.
        rides.see(BikeSight(pod = true, serial = "ZQ7K4XW9Q", version = "07.05.01"))
        assertEquals(two.number, rides.live)
        desligar()
        assertEquals(listOf(one.number, two.number), phone.book.all().map { it.number })
        assertEquals(testAddress(33), phone.pod.address)
        steps.choose(one.number)
        assertEquals(BikeLink(testAddress(), proven = true), phone.inUse[1])
    }

    @Test
    fun `with none being added, a Pod that says no serial makes no motorcycle and takes no choice back`() {
        ligar()
        links(testAddress())
        assertNull(rides.live)
        assertTrue(phone.book.all().isEmpty())
        rides.see(BikeSight(pod = true, serial = "ZQ7K4XW9P"))
        desligar()
        turns.add(PanelType.DASH)
        ligar()
        links(testAddress(33))
        assertEquals("the one being added has the other panel", PanelType.DASH, turns.shown(bikes).adding)
        assertEquals(1, phone.book.count)
        // Given up with the projection on, the one that comes is not chosen for the rider, and nothing changes in the middle.
        desligar()
        turns.stopAdding()
        phone.pod.swap(testAddress(), true)
        turns.add(PanelType.POD)
        ligar()
        turns.stopAdding()
        links(testAddress(33))
        assertEquals("what is on reads the same", testAddress(33), phone.pod.address)
        assertEquals(phone.book.podAt(testAddress())!!.number, phone.book.current)
        desligar()
        assertEquals(testAddress(), phone.pod.address)
    }

    /** A Pod that was paired and forgotten: the book still knows its serial when it comes again. */
    private fun forgottenPod(): Bike {
        ligar()
        links(testAddress())
        rides.see(BikeSight(pod = true, serial = "ZQ7K4XW9P"))
        desligar()
        turns.forgets(PanelType.POD)
        phone.pod.forget()
        steps.forgetPod(testAddress(), "ZQ7K4XW9P")
        return phone.book.all().single()
    }

    @Test
    fun `one that was forgotten and is added again is the same motorcycle, and none is made while its serial does not come`() {
        val one = forgottenPod()
        turns.add(PanelType.POD)
        ligar()
        links(testAddress())
        assertEquals("the serial may still say that it is that one", PanelType.POD, turns.shown(bikes).adding)
        assertEquals(listOf(one), phone.book.all())
        rides.see(BikeSight(pod = true, serial = "ZQ7K4XW9P"))
        assertEquals(one.number, rides.live)
        assertNull(turns.shown(bikes).adding)
        desligar()
        assertEquals(listOf(one.number), phone.book.all().map { it.number })
        assertEquals(BikeLink(testAddress(), proven = true), phone.kept.of(one.number))
        // With none said until the end, it is another one.
        turns.forgets(PanelType.POD)
        phone.pod.forget()
        steps.forgetPod(testAddress(), "ZQ7K4XW9P")
        turns.add(PanelType.POD)
        ligar()
        links(testAddress(33))
        desligar()
        assertEquals(phone.book.podAt(testAddress(33))!!.number, phone.book.current)
        assertFalse(phone.kept.open)
    }

    /** The rider forgets the dash in use: what the app does, in its order. */
    private fun forgetsDash() {
        turns.forgets(PanelType.DASH)
        val name = phone.dash.ssid
        phone.dash.forget()
        steps.forgetDash(name)
    }

    @Test
    fun `the process may end at any writing of an Esquecer, and the one forgotten does not come back by itself, nor does another lose anything`() {
        var ended = 0
        for (left in 0..MOST_WRITINGS) LinkedShelfTest().run {
            val (_, two) = twoDashes()
            phone.writes.left = left
            forgetsDash()
            if (phone.writes.left > 0) ended++
            val gone = phone.files[1].disk("ssid") != second
            restarts()
            if (gone) {
                assertEquals("after $left writings", "", phone.dash.ssid)
                assertFalse("after $left writings", phone.kept.has(two.number))
            } else {
                assertEquals("not begun, after $left writings: it is all there", BikeLink(second, "12345678", proven = true), phone.inUse[0])
            }
            steps.choose(phone.book.dashNamed(first)!!.number)
            assertEquals("after $left writings", whole, phone.inUse[0])
        }
        assertTrue("all of it was tried", ended > 0)
    }

    @Test
    fun `one chosen while it was in use and then forgotten does not come back by its name, wherever the process ends`() {
        var gone = 0
        for (left in 0..MOST_WRITINGS) LinkedShelfTest().run {
            val (_, two) = twoDashes()
            ligar()
            steps.choose(two.number)
            assertEquals("until the projection stops", two.number, phone.kept.wanted)
            turns.holdForForget()
            desligar()
            phone.writes.left = left
            forgetsDash()
            val went = phone.files[1].disk("ssid") != second
            restarts()
            if (went) {
                gone++
                assertEquals("after $left writings", "", phone.dash.ssid)
                assertFalse("after $left writings", phone.kept.has(two.number))
            } else {
                assertEquals("not begun, after $left writings: it is all there", BikeLink(second, "12345678", proven = true), phone.inUse[0])
            }
        }
        assertTrue("$gone", gone > 1)
    }

    @Test
    fun `chosen while another one was being added, it is the one that the connection goes to, also with the switch off and on meanwhile`() {
        val (one, two) = twoDashes()
        turns.add(PanelType.DASH)
        ligar()
        steps.choose(one.number)
        switched = false
        turns.switched()
        switched = true
        turns.switched()
        assertEquals(one.number, phone.book.current)
        assertEquals("it waits again, and the screen says so", one.number, shelf.chosen())
        desligar()
        together("once it stops", first)
        // With none chosen, the one from before the addition comes back and nothing waits.
        turns.add(PanelType.DASH)
        ligar()
        switched = false
        turns.switched()
        switched = true
        turns.switched()
        assertNull(shelf.chosen())
        desligar()
        together("given up", first)
        assertTrue(phone.kept.has(two.number))
    }

    @Test
    fun `what is forgotten takes what is kept of it alone, by the panel in use, and the others wait`() {
        val (one, two) = twoDashes()
        ligar()
        links(testAddress())
        rides.see(BikeSight(pod = true, serial = "ZQ7K4XW9P"))
        desligar()
        val pod = phone.book.podAt(testAddress())!!
        switched = false
        turns.forgets(PanelType.POD)
        assertEquals(listOf(true, true, false), listOf(one, two, pod).map { phone.kept.has(it.number) })
        switched = true
        steps.choose(one.number)
        assertEquals("one is being forgotten", second, phone.dash.ssid)
        phone.pod.forget()
        steps.forgetPod(testAddress(), "ZQ7K4XW9P")
        together("and then it goes on", first)
        // A Pod that the book does not have is not put in it to be forgotten.
        phone.pod.remember(testAddress(33))
        phone.pod.markPaired()
        turns.forgets(PanelType.POD)
        assertNull(phone.book.podAt(testAddress(33)))
        // What is kept cannot be looked at: the panel is forgotten all the same.
        val broken = BikeTurns(BikeTurns.Phone({ true }, { null }, { projection }, { false }) { error("the file cannot be opened") })
        broken.forgets(PanelType.DASH)
    }

    @Test
    fun `whatever fails while one is forgotten, the others do not wait for it for good`() {
        val (one, two) = twoDashes()
        val broken = object : BikeShelf by shelf {
            override fun forgetReadings(number: Int?) = error("the readings cannot be written")
        }
        turns.holdForForget()
        assertTrue(runCatching { BikeSteps(phone.book, broken).forgetDash(second) }.isFailure)
        assertFalse("its pairing kept goes all the same", phone.kept.has(two.number))
        steps.choose(one.number)
        together("after a dash", first)
        val unread = BikeBook(object : SharedPreferences by FakePrefs() {
            override fun getAll(): Map<String, *> = error("the book cannot be read")
        })
        turns.holdForForget()
        assertTrue(runCatching { BikeSteps(unread, shelf).forgetPod(testAddress(), null) }.isFailure)
        phone.dash.ssid = second
        steps.choose(one.number)
        assertEquals("after a Pod", first, phone.dash.ssid)
    }

    private companion object {
        const val MOST_WRITINGS = 12
    }
}

/** The pairing of each motorcycle turned on, or off, as it was when it was a switch of the settings: the paths with it off are still the ones of a release's code. */
private fun BikeTurns.switched() {
    step { on -> if (on) turnedOn() else settle(on = false) }
}
