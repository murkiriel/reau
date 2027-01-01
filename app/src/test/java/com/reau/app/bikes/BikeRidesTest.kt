package com.reau.app.bikes

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.pod.testAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BikeRidesTest {
    private val book = BikeBook(FakePrefs())
    private var name = "RE_ZZ99_000111"
    private var address: String? = testAddress()
    private val dashes = ArrayList<Int?>()
    private val found = ArrayList<Int>()
    private val rides = BikeRides(book, BikeSources({ name }, { address }, { 7 }, { dashes += it }, { found += it.number }))

    @Test
    fun `a dash is known when it is ready, once for each connection`() {
        rides.see(BikeSight())
        assertNull(rides.live)
        rides.see(BikeSight(dash = true))
        name = "RE_ZZ99_000222"
        rides.see(BikeSight(dash = true))
        assertEquals("a name typed with the dash connected changes nothing", 1, rides.live)
        rides.see(BikeSight())
        assertNull(rides.live)
        rides.see(BikeSight(dash = true))
        assertEquals(2, rides.live)
        assertEquals(listOf<Int?>(1, 2), dashes)
        assertEquals(2, book.current)
    }

    @Test
    fun `the prefix of every dash's name is no motorcycle`() {
        name = "RE_"
        rides.see(BikeSight(dash = true))
        assertNull(rides.live)
        assertEquals(listOf<Int?>(null), dashes)
        assertEquals(0, book.all().size)
    }

    @Test
    fun `a Pod is current once its serial comes, and until then it is the one of its address`() {
        rides.see(BikeSight(pod = true))
        assertNull("an address that the book does not have is no motorcycle", rides.live)
        assertEquals(0, book.all().size)
        rides.see(BikeSight(pod = true, serial = "ZQ7K4XW9P"))
        assertEquals(1, rides.live)
        assertEquals(1, book.current)
        rides.see(BikeSight(pod = true, serial = "ZQ7K4XW9P", version = "07.05.01"))
        assertEquals("07.05.01", book.of(1)!!.version)
        rides.see(BikeSight())
        book.current = null
        rides.see(BikeSight(pod = true))
        assertEquals("by its address", 1, rides.live)
        assertNull("but not yet current", book.current)
        assertEquals(listOf(1), found)
    }

    @Test
    fun `a Pod with no serial is told to who waits for one, and a failure there hides no motorcycle`() {
        book.connectedPod("ZQ7K4XW9P", testAddress(), 7)
        var told = 0
        val heard = BikeRides(book, BikeSources({ "" }, { address }, { 7 }, {}, {}, podCame = {
            told++
            error("the pairings cannot be opened")
        }))
        heard.see(BikeSight(pod = true))
        assertEquals(1, heard.live)
        heard.see(BikeSight(pod = true, serial = "ZQ7K4XW9P"))
        assertEquals("its serial says which it is", 1, told)
    }

    @Test
    fun `a Pod that comes again with no serial while it was being deleted is the rider's again`() {
        val (gone, other) = listOf(testAddress() to "ZQ7K4XW9P", testAddress(9) to "ZQ7K4XW9Q").map { (at, serial) -> book.connectedPod(serial, at, 7)!!.number }
        val rides = BikeRides(book, BikeSources({ "" }, { address }, { 7 }, {}, {}))
        book.leaving = other
        rides.see(BikeSight(pod = true))
        assertEquals("another one does not stop it", other, book.leaving)
        book.leaving = gone
        rides.see(BikeSight())
        rides.see(BikeSight(pod = true))
        assertEquals(null, book.leaving)
    }
}
