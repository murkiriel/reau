package com.reau.app.bikes

import com.reau.app.pod.testAddress
import com.reau.app.settings.PanelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BikeSwapTest {
    private val phone = BikeGarage()
    private val first = "RE_ZZ99_000111"
    private val second = "RE_ZZ99_000222"
    private val third = "RE_ZZ99_000333"

    /** The rider's first dash, connected by the published app, and the second one, added with the switch on. */
    private fun twoDashes(): Pair<Bike, Bike> {
        val one = phone.rideDash(first, "secret one", listOf(7, 8))
        phone.places.keepAll()
        assertTrue(phone.swap.add(PanelType.DASH))
        return one to phone.rideDash(second, points = listOf(9))
    }

    @Test
    fun `the motorcycle chosen goes in use with all of its pairing, and the other one's is kept whole`() {
        val (one, two) = twoDashes()
        assertEquals("the one added is in use", BikeLink(second, "12345678", true, listOf(9)), phone.inUse[0])
        phone.choose(one)
        assertEquals(BikeLink(first, "secret one", true, listOf(7, 8)), phone.inUse[0])
        assertEquals("joined before: Android is not asked again", listOf(first), phone.dash.joinedSsids)
        phone.choose(two)
        assertEquals(BikeLink(second, "12345678", true, listOf(9)), phone.inUse[0])
        assertEquals("one change for each, and for the place left empty", 3, phone.swapped.size)
        assertFalse(phone.kept.open)
    }

    @Test
    fun `chosen with the projection on, nothing changes until it stops`() {
        val (one, two) = twoDashes()
        phone.swapped.clear()
        phone.idle = false
        phone.choose(one)
        assertEquals(one.number, phone.book.current)
        phone.swap.settle(on = true)
        assertEquals("the connection reads the same", second, phone.dash.ssid)
        assertTrue(phone.swapped.isEmpty())
        phone.idle = true
        phone.swap.settle(on = true)
        assertEquals(first, phone.dash.ssid)
        assertEquals(listOf(PanelType.DASH), phone.swapped)
        // Chosen and then the other one again: nothing is left to be done.
        phone.idle = false
        phone.choose(two)
        phone.choose(one)
        phone.idle = true
        phone.swap.settle(on = true)
        assertEquals(first, phone.dash.ssid)
        assertFalse(phone.kept.open)
    }

    @Test
    fun `the one in use connects after the choice, or again, and the choice stays`() {
        val (one, two) = twoDashes()
        phone.idle = false
        phone.choose(one)
        repeat(2) {
            phone.rideDash(second, points = listOf(9))
            assertEquals("the one chosen is the current one all the same", one.number, phone.book.current)
            assertEquals("and the connection is with the other one until it stops", second, phone.dash.ssid)
        }
        phone.swap.settle(on = true)
        assertEquals(BikeLink(first, "secret one", true, listOf(7, 8)), phone.inUse[0])
        assertEquals(one.number, phone.book.current)
        assertFalse(phone.kept.open)
        phone.choose(two)
        assertEquals(BikeLink(second, "12345678", true, listOf(9)), phone.inUse[0])
        // With nothing chosen, the one that connects is the current one.
        phone.rideDash(first)
        assertEquals(one.number, phone.book.current)
    }

    @Test
    fun `the process ends between a connection and the choice that it found waiting, and the choice is done`() {
        val (one, _) = twoDashes()
        phone.idle = false
        phone.choose(one)
        phone.book.connectedDash(second, phone.now)
        phone.restart()
        assertEquals(first, phone.dash.ssid)
        assertEquals(one.number, phone.book.current)
        assertFalse(phone.kept.open)
    }

    @Test
    fun `with the switch off nothing is chosen, filled or kept, whatever there is`() {
        val (one, _) = twoDashes()
        phone.book.current = one.number
        val before = phone.files.map { LinkedHashMap(it.map) }
        phone.writes.left = 0
        phone.swap.settle(on = false)
        phone.dash.forget()
        phone.swap.settle(on = false)
        assertEquals("an empty place stays empty", "", phone.dash.ssid)
        assertEquals(before[3], phone.files[3].map)
    }

    @Test
    fun `turned off in the middle, the one in use stays and an addition is undone when it can be`() {
        val one = phone.rideDash(first, "secret one")
        phone.places.keepAll()
        phone.swap.add(PanelType.DASH)
        phone.idle = false
        phone.swap.settle(on = false)
        assertEquals("still looking", "", phone.dash.ssid)
        assertTrue("to be undone", phone.kept.open)
        assertNull(phone.swap.adding)
        phone.idle = true
        phone.swap.settle(on = false)
        assertEquals(BikeLink(first, "secret one", true), phone.inUse[0])
        assertFalse(phone.kept.open)
        phone.idle = false
        phone.choose(phone.rideDash(second).also { phone.idle = false })
        phone.choose(one)
        phone.swap.settle(on = false)
        phone.idle = true
        phone.swap.settle(on = false)
        assertEquals("a choice that waited is dropped", second, phone.dash.ssid)
        assertFalse("for good: turned on again, nothing of it is done", phone.kept.open)
    }

    @Test
    fun `the process may end at any writing, and no pairing is lost nor is a place left empty`() {
        for (left in 0..MOST_WRITINGS) BikeSwapTest().run {
            val (one, two) = twoDashes()
            phone.writes.left = left
            phone.choose(one)
            phone.swap.add(PanelType.DASH)
            phone.tryDash(third)
            phone.choose(two)
            phone.swap.add(PanelType.DASH)
            phone.swap.giveUp()
            phone.swap.settle(on = true)
            phone.idle = false
            phone.choose(one)
            phone.tryDash(second, points = listOf(9))
            phone.swap.settle(on = true)
            if (left == MOST_WRITINGS) assertTrue("all of it was tried", phone.writes.left > 0)
            phone.restart()
            comesBack("after $left writings", one, two)
        }
    }

    private fun comesBack(says: String, one: Bike, two: Bike) {
        val current = phone.book.of(phone.book.current!!)!!.key.name
        assertTrue(says, phone.dash.ssid in if (phone.swap.adding == null) listOf(current) else listOf("", third))
        phone.choose(one)
        assertEquals(says, BikeLink(first, "secret one", true, listOf(7, 8)), phone.inUse[0])
        phone.choose(two)
        assertEquals(says, BikeLink(second, "12345678", true, listOf(9)), phone.inUse[0])
        phone.book.dashNamed(third)?.let {
            phone.choose(it)
            assertEquals(says, BikeLink(third, "12345678", true), phone.inUse[0])
        }
        assertFalse(says, phone.kept.open)
    }

    @Test
    fun `what was paired before the switch is kept as it is, and the others by what the book has of them`() {
        val one = phone.rideDash(first, "secret one", listOf(7))
        val two = phone.rideDash(second, "secret two", listOf(9))
        phone.files[3].map.clear()
        val pod = phone.ridePod(testAddress(), "ZQ7K4XW9P")!!
        phone.files[3].map.clear()
        val before = phone.inUse
        phone.places.keepAll()
        assertEquals("nothing of what is in use changed", before, phone.inUse)
        assertEquals(BikeLink(second, "secret two", true, listOf(9)), phone.kept.of(two.number))
        assertEquals(BikeLink(testAddress(), proven = true), phone.kept.of(pod.number))
        assertEquals("joined before: with the panel's own password", BikeLink(first, proven = true), phone.kept.of(one.number))
        phone.choose(one)
        assertEquals("12345678", phone.dash.password)
        phone.choose(two)
        assertEquals("secret two", phone.dash.password)
        // Kept once: what is kept is not made again of less.
        phone.choose(one)
        phone.places.keepAll()
        assertEquals("secret two", phone.kept.of(two.number)?.password)
    }

    @Test
    fun `one forgotten takes nothing of the others`() {
        val (one, two) = twoDashes()
        phone.dash.forget()
        phone.kept.forget(two.number)
        phone.book.forget(two.number)
        assertFalse(phone.kept.has(two.number))
        phone.swap.settle(on = true)
        assertEquals("the place of the one forgotten stays empty: it is the current one still", "", phone.dash.ssid)
        phone.choose(one)
        assertEquals(BikeLink(first, "secret one", true, listOf(7, 8)), phone.inUse[0])
        phone.choose(two)
        assertEquals("with no pairing, it takes no place", first, phone.dash.ssid)
        assertFalse(phone.kept.open)
    }

    @Test
    fun `while one is added its place is empty and a search passes over the ones already paired`() {
        val (one, two) = twoDashes()
        assertEquals(emptyMap<PanelType, Set<String>>(), phone.swap.passedOver)
        assertTrue(phone.swap.add(PanelType.DASH))
        assertEquals("", phone.dash.ssid)
        assertEquals("with the panel's own password", "12345678", phone.dash.password)
        assertEquals("asked as never joined", "", phone.dash.joinedSsid)
        assertEquals(PanelType.DASH, phone.swap.adding)
        assertEquals(mapOf(PanelType.DASH to setOf(first, second)), phone.swap.passedOver)
        phone.swap.settle(on = true)
        assertEquals("nothing fills it", "", phone.dash.ssid)
        val three = phone.rideDash(third)
        assertNull(phone.swap.adding)
        assertEquals(three.number, phone.book.current)
        phone.choose(one)
        phone.choose(three)
        assertEquals(third, phone.dash.ssid)
        phone.choose(two)
        assertEquals(second, phone.dash.ssid)
    }

    @Test
    fun `an addition given up, or left open, puts back what was in use`() {
        val (_, two) = twoDashes()
        phone.swap.add(PanelType.DASH)
        phone.dash.ssid = third
        phone.now += BikeAddition.MOST_MS - 1
        phone.swap.settle(on = true)
        assertEquals("one only found does not end it", third, phone.dash.ssid)
        phone.now += 1
        phone.swap.settle(on = true)
        assertEquals("left open", second, phone.dash.ssid)
        assertEquals(two.number, phone.book.current)
        phone.swap.add(PanelType.DASH)
        phone.now -= 1
        phone.swap.settle(on = true)
        assertEquals("the clock went back: it is not known since when it is open", second, phone.dash.ssid)
        phone.swap.add(PanelType.DASH)
        phone.choose(two)
        assertEquals("the rider chose the one he had", second, phone.dash.ssid)
        assertFalse(phone.kept.open)
    }

    @Test
    fun `given up while it connects, it is undone when it stops, and if it did connect it is kept`() {
        val (one, two) = twoDashes()
        phone.swap.add(PanelType.DASH)
        phone.idle = false
        phone.dash.ssid = third
        phone.choose(one)
        assertEquals(third, phone.dash.ssid)
        assertEquals("the search that is on goes on passing over them", mapOf(PanelType.DASH to setOf(first, second)), phone.swap.passedOver)
        phone.idle = true
        phone.swap.settle(on = true)
        assertEquals(first, phone.dash.ssid)
        assertEquals(emptyMap<PanelType, Set<String>>(), phone.swap.passedOver)
        phone.swap.add(PanelType.DASH)
        phone.idle = false
        phone.choose(two)
        val three = phone.rideDash(third)
        phone.swap.settle(on = true)
        assertEquals("another one was chosen since", two.number, phone.book.current)
        assertEquals(second, phone.dash.ssid)
        assertFalse(phone.kept.open)
        phone.choose(three)
        assertEquals(BikeLink(third, "12345678", true), phone.inUse[0])
    }

    @Test
    fun `a Pod that took the PIN and said no serial is the one added`() {
        val one = phone.ridePod(testAddress(), "ZQ7K4XW9P")!!
        assertTrue(phone.swap.add(PanelType.POD))
        assertNull(phone.pod.address)
        assertEquals(mapOf(PanelType.POD to setOf(testAddress())), phone.swap.passedOver)
        // Found, and the PIN not taken: not yet.
        phone.pod.remember(testAddress(33))
        phone.swap.settle(on = true)
        assertEquals(PanelType.POD, phone.swap.adding)
        phone.ridePod(testAddress(33))
        phone.swap.settle(on = true)
        assertNull(phone.swap.adding)
        val two = phone.book.podAt(testAddress(33))!!
        assertEquals(two.number, phone.book.current)
        phone.choose(one)
        assertEquals(BikeLink(testAddress(), proven = true), phone.inUse[1])
        phone.choose(two)
        assertEquals("resumed, and not a new pairing", BikeLink(testAddress(33), proven = true), phone.inUse[1])
    }

    @Test
    fun `a Pod that took the PIN is never let go, also with no motorcycle yet`() {
        val one = phone.ridePod(testAddress(), "ZQ7K4XW9P")!!
        phone.ridePod(testAddress(33))
        phone.choose(one)
        assertEquals(testAddress(), phone.pod.address)
        val two = phone.book.podAt(testAddress(33))!!
        assertEquals(BikeLink(testAddress(33), proven = true), phone.kept.of(two.number))
    }

    @Test
    fun `given up, a Pod that took the PIN and said no serial is kept and is not chosen for the rider`() {
        val one = phone.ridePod(testAddress(), "ZQ7K4XW9P")!!
        phone.swap.add(PanelType.POD)
        phone.idle = false
        phone.swap.giveUp()
        phone.ridePod(testAddress(33))
        phone.swap.settle(on = true)
        assertEquals("what was in use comes back", testAddress(), phone.pod.address)
        assertEquals(one.number, phone.book.current)
        assertEquals(BikeLink(testAddress(33), proven = true), phone.kept.of(phone.book.podAt(testAddress(33))!!.number))
        assertFalse(phone.kept.open)
    }

    @Test
    fun `turned on, the connection goes to the motorcycle chosen while the choice did not reach it`() {
        val one = phone.rideDash(first, "secret one", listOf(7))
        val two = phone.rideDash(second)
        phone.files[3].map.clear()
        phone.book.current = one.number
        phone.idle = false
        phone.swap.turnedOn()
        assertEquals("not with the projection on", second, phone.dash.ssid)
        phone.idle = true
        phone.swap.settle(on = true)
        assertEquals(first, phone.dash.ssid)
        assertEquals("the one that was in use is kept", second, phone.kept.of(two.number)?.id)
        // A name that is of none the book has is the rider's latest word.
        phone.dash.ssid = third
        phone.swap.turnedOn()
        assertEquals(third, phone.dash.ssid)
        assertNull(phone.places.owner(PanelType.DASH))
    }

    @Test
    fun `a password that cannot be read holds all that would keep the factory's in its stead, until it can`() {
        val (one, two) = twoDashes()
        phone.choose(one)
        val dash = phone.files[1].map
        val own = dash["password"]
        dash["password"] = null
        assertEquals("as the connection reads it", "12345678", phone.dash.password)
        val whole = phone.kept.of(one.number)
        phone.swap.came(one)
        assertEquals("connected", whole, phone.kept.of(one.number))
        phone.choose(two)
        assertEquals("it is tried again", first to true, phone.dash.ssid to phone.kept.open)
        assertEquals(whole, phone.kept.of(one.number))
        assertFalse(phone.swap.add(PanelType.DASH))
        phone.kept.drop(one.number)
        phone.places.keepAll()
        assertFalse("nor is one made of it", phone.kept.has(one.number))
        dash["password"] = own
        phone.swap.settle(on = true)
        assertEquals(second, phone.dash.ssid)
        assertEquals(BikeLink(first, "secret one", true, listOf(7, 8)), phone.kept.of(one.number))
        // With no name it is of no dash, and holds nothing.
        phone.dash.swap("")
        dash["password"] = null
        assertTrue(phone.swap.add(PanelType.DASH))
    }

    @Test
    fun `nothing is kept of a book that waits, nor made of less than what is in use`() {
        val one = phone.rideDash(first, "secret one", listOf(7))
        phone.files[3].map.clear()
        phone.book.heedStart(broken = true)
        phone.swap.begin(on = true)
        assertTrue(phone.files[3].map.isEmpty())
        phone.book.heedStart(broken = false)
        phone.book.migrated = false
        phone.swap.begin(on = true)
        assertTrue(phone.files[3].map.isEmpty())
        phone.book.migrated = true
        phone.files[1].map["ssid"] = null
        phone.swap.begin(on = true)
        assertFalse("its name cannot be read now", phone.kept.has(one.number))
        phone.files[1].map["ssid"] = first
        phone.swap.begin(on = false)
        assertFalse("with the switch off", phone.kept.has(one.number))
        phone.swap.begin(on = true)
        assertEquals(BikeLink(first, "secret one", true, listOf(7)), phone.kept.of(one.number))
    }

    @Test
    fun `a panel of the other kind, chosen in the settings, gives up the addition`() {
        twoDashes()
        assertFalse("nothing is being added", phone.swap.adds(PanelType.DASH))
        phone.swap.add(PanelType.DASH)
        assertTrue(phone.swap.adds(PanelType.DASH))
        assertEquals("", phone.dash.ssid)
        assertFalse(phone.swap.adds(PanelType.POD))
        assertEquals(second, phone.dash.ssid)
        assertNull(phone.swap.adding)
    }

    @Test
    fun `the two kinds of panel have each its place`() {
        val (one, _) = twoDashes()
        val pod = phone.ridePod(testAddress(), "ZQ7K4XW9P")!!
        phone.swap.settle(on = true)
        assertEquals("a Pod that connects leaves the dash as it is", second, phone.dash.ssid)
        assertTrue(phone.swap.add(PanelType.DASH))
        phone.swap.came(pod)
        assertEquals("the Pod is not the dash being added", PanelType.DASH, phone.swap.adding)
        phone.choose(one)
        assertEquals(listOf(first, testAddress()), phone.inUse.map { it?.id })
    }

    @Test
    fun `a name typed that never connected gives way, and takes no kept pairing with it`() {
        val (one, two) = twoDashes()
        phone.dash.ssid = first
        assertFalse("typed over the other one: not joined like that", phone.inUse[0]!!.proven)
        phone.choose(two)
        assertEquals(BikeLink(second, "12345678", true, listOf(9)), phone.inUse[0])
        assertEquals("secret one", phone.kept.of(one.number)?.password)
        phone.dash.ssid = third
        phone.swap.settle(on = true)
        assertEquals("what the rider typed stays until he chooses", third, phone.dash.ssid)
        phone.choose(one)
        assertEquals(BikeLink(first, "secret one", true, listOf(7, 8)), phone.inUse[0])
        // Its name alone, as a search finds it once another one was forgotten: chosen, it is its whole pairing that goes in.
        phone.dash.forget()
        phone.dash.ssid = first
        phone.choose(one)
        assertEquals(BikeLink(first, "secret one", true, listOf(7, 8)), phone.inUse[0])
    }

    @Test
    fun `the name of one already paired, typed while another is added, is not the one added`() {
        val (one, two) = twoDashes()
        phone.swap.add(PanelType.DASH)
        phone.dash.ssid = first
        phone.swap.settle(on = true)
        assertEquals(PanelType.DASH, phone.swap.adding)
        assertEquals(two.number, phone.book.current)
        assertEquals("secret one", phone.kept.of(one.number)?.password)
    }

    @Test
    fun `an empty place is filled by the current motorcycle alone`() {
        val (_, two) = twoDashes()
        phone.dash.ssid = ""
        phone.swap.settle(on = true)
        assertEquals(second, phone.dash.ssid)
        phone.ridePod(testAddress(), "ZQ7K4XW9P")
        phone.dash.ssid = ""
        phone.swap.settle(on = true)
        assertEquals("the current one is a Pod", "", phone.dash.ssid)
        phone.choose(two)
        assertEquals(second, phone.dash.ssid)
    }

    @Test
    fun `what cannot be read now is left as it is, and done when it can`() {
        val (one, two) = twoDashes()
        val name = phone.files[1].map.entries.first { it.value == second }.key
        phone.files[1].map[name] = null
        phone.choose(one)
        assertNull("not written over", phone.files[1].map[name])
        assertFalse(phone.swap.add(PanelType.DASH))
        phone.files[1].map[name] = second
        phone.swap.settle(on = true)
        assertEquals(first, phone.dash.ssid)
        // With nothing chosen either: no place is emptied of what it may have.
        phone.files[1].map[name] = null
        assertFalse(phone.swap.add(PanelType.DASH))
        assertTrue(name in phone.files[1].map)
        assertNull(phone.swap.adding)
        phone.files[1].map[name] = first
        // Nothing of the book is taken for gone while it waits.
        phone.book.heedStart(broken = true)
        phone.choose(two)
        assertEquals(first, phone.dash.ssid)
        assertFalse(phone.swap.add(PanelType.DASH))
        phone.book.heedStart(broken = false)
        phone.swap.settle(on = true)
        assertEquals(second, phone.dash.ssid)
        // The one chosen cannot be read: none is added before it is gone to.
        val record = phone.files[0].map.entries.first { first in "${it.value}" }.key
        val bike = phone.files[0].map[record]
        phone.idle = false
        phone.choose(one)
        phone.files[0].map[record] = null
        phone.idle = true
        assertFalse(phone.swap.add(PanelType.DASH))
        assertEquals(second, phone.dash.ssid)
        phone.files[0].map[record] = bike
        phone.swap.settle(on = true)
        assertEquals(first, phone.dash.ssid)
    }

    @Test
    fun `a pairing kept that cannot be read gives way to what the book has, and is not written over by less`() {
        val (one, two) = twoDashes()
        val record = phone.files[3].map.entries.first { "secret one" in "${it.value}" }.key
        val kept = phone.files[3].map[record]
        phone.files[3].map[record] = null
        phone.places.keepAll()
        assertNull("nor made again of less", phone.files[3].map[record])
        phone.choose(one)
        assertEquals("the panel's own password, nearly always the right one", BikeLink(first, "12345678"), phone.inUse[0])
        phone.choose(two)
        assertNull("still there", phone.files[3].map[record])
        assertTrue(phone.kept.has(one.number))
        phone.files[3].map[record] = kept
        phone.choose(one)
        assertEquals(BikeLink(first, "secret one", true, listOf(7, 8)), phone.inUse[0])
    }

    @Test
    fun `an addition that cannot be written does not begin`() {
        val (_, two) = twoDashes()
        for (left in 0..1) {
            phone.writes.left = left
            assertFalse(phone.swap.add(PanelType.DASH))
            assertEquals("as it was, for the connection of this process", second, phone.dash.ssid)
            phone.restart()
            assertNull(phone.swap.adding)
            assertEquals(second, phone.dash.ssid)
        }
        phone.idle = false
        assertFalse("with the projection on", phone.swap.add(PanelType.DASH))
        assertEquals(two.number, phone.book.current)
        assertEquals(second, phone.dash.ssid)
    }

    @Test
    fun `the place that did not reach the disk is written again, and the choice waits until it does`() {
        val (one, _) = twoDashes()
        phone.files[1].own = 0
        phone.choose(one)
        repeat(2) {
            assertEquals("for the connection of this process", first, phone.dash.ssid)
            assertEquals("the disk has the other one still", one.number, phone.kept.wanted)
            phone.swap.settle(on = true)
        }
        phone.restart()
        assertEquals(first, phone.dash.ssid)
        assertFalse(phone.kept.open)
    }

    @Test
    fun `no pairing leaves its place before it is kept, and what is kept is always the last there was`() {
        val (one, two) = twoDashes()
        phone.dash.joinedPoints = listOf(9, 10)
        phone.choose(one)
        phone.choose(two)
        assertEquals("another access point of it since it was kept", listOf(9, 10), phone.dash.joinedPoints)
        // Only what is kept takes no writings, and the app ends right after the next one of the dash's: the choice has one in the book before.
        phone.kept.drop(two.number)
        for ((left, step) in listOf(1 to { phone.swap.add(PanelType.DASH) }, 2 to { phone.choose(one) })) {
            phone.files[3].own = 0
            phone.writes.left = left
            step()
            phone.restart()
            assertEquals(BikeLink(second, "12345678", true, listOf(9, 10)), phone.inUse[0])
            assertEquals(BikeLink(first, "secret one", true, listOf(7, 8)), phone.kept.of(one.number))
            phone.kept.drop(two.number)
        }
    }

    @Test
    fun `what was in use comes back also with another motorcycle on the card`() {
        twoDashes()
        phone.ridePod(testAddress(), "ZQ7K4XW9P")
        phone.swap.add(PanelType.DASH)
        phone.swap.giveUp()
        phone.swap.settle(on = true)
        assertEquals(second, phone.dash.ssid)
        // One that could not be undone is not begun over: what was in use before it would not be known any more.
        phone.swap.add(PanelType.DASH)
        phone.files[1].own = 0
        assertFalse(phone.swap.add(PanelType.DASH))
        phone.restart()
        assertEquals(second, phone.dash.ssid)
        assertFalse(phone.kept.open)
        // None can begin now: nothing changes, and no motorcycle is made of a Pod that the book does not have.
        phone.pod.remember(testAddress(33))
        phone.pod.markPaired()
        phone.idle = false
        assertFalse(phone.swap.add(PanelType.POD))
        assertNull(phone.book.podAt(testAddress(33)))
    }

    @Test
    fun `a name alone takes nothing from the pairing that is kept, and gives way to it before the next Ligar reads it`() {
        val (one, two) = twoDashes()
        val whole = BikeLink(first, "secret one", true, listOf(7, 8))
        // The other one is forgotten, and a search finds this one by its name.
        phone.dash.forget()
        phone.kept.forget(two.number)
        phone.book.forget(two.number)
        phone.dash.ssid = first
        phone.idle = false
        phone.swap.came(phone.book.connectedDash(first, phone.now)!!)
        assertFalse("the phone joined it by itself: REau asked nothing", phone.inUse[0]!!.proven)
        assertEquals(whole, phone.kept.of(one.number))
        phone.idle = true
        phone.swap.settle(on = false)
        assertFalse("with the switch off it stays", phone.inUse[0]!!.proven)
        phone.swap.settle(on = true)
        assertEquals("Android is not asked again", whole, phone.inUse[0])
        // The same with another motorcycle on the card. And with nothing better kept, or nothing to be done, nothing is written.
        phone.ridePod(testAddress(), "ZQ7K4XW9P")
        phone.dash.forget()
        phone.dash.ssid = first
        phone.swap.settle(on = true)
        assertEquals(whole, phone.inUse[0])
        val writes = phone.writes.left
        phone.swap.settle(on = true)
        phone.dash.joinedSsid = ""
        phone.kept.keep(one.number, phone.inUse[0]!!)
        phone.swap.settle(on = true)
        assertEquals("the two of this test alone", writes - 2, phone.writes.left)
    }

    @Test
    fun `one that the phone joined by itself the first time is kept as it is, and whole once REau asks for it`() {
        twoDashes()
        phone.swap.add(PanelType.DASH)
        phone.dash.ssid = third
        val three = phone.book.connectedDash(third, phone.now)!!.also(phone.swap::came)
        assertEquals(BikeLink(third, "12345678"), phone.kept.of(three.number))
        phone.rideDash(third, points = listOf(5))
        assertEquals(BikeLink(third, "12345678", true, listOf(5)), phone.kept.of(three.number))
    }

    @Test
    fun `two that are one have one pairing, the newer one's`() {
        val (one, two) = twoDashes()
        assertTrue(phone.kept.join(one.number, two.number))
        assertEquals("its own", second, phone.kept.of(two.number)?.id)
        assertFalse(phone.kept.has(one.number))
        phone.kept.keep(one.number, BikeLink(first))
        phone.kept.drop(two.number)
        assertTrue(phone.kept.join(one.number, two.number))
        assertEquals(first, phone.kept.of(two.number)?.id)
        // One that is there and cannot be read now is not written over.
        val record = phone.files[3].map.entries.first { first in "${it.value}" }.key
        phone.files[3].map[record] = null
        phone.kept.keep(one.number, BikeLink(second))
        assertTrue(phone.kept.join(one.number, two.number))
        assertNull(phone.files[3].map[record])
        assertTrue(phone.kept.has(two.number))
        phone.writes.left = 0
        phone.kept.keep(one.number, BikeLink(first))
        assertFalse("not gone from the disk", phone.kept.join(one.number, two.number))
    }

    private companion object {
        const val MOST_WRITINGS = 60
    }
}
