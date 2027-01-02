package com.reau.app.bikes

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.pod.testAddress
import com.reau.app.settings.PanelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BikeCopyTest {
    private val book = BikeBook(FakePrefs())
    private val name = "RE_ZZ99_000111"
    private val serial = "ZQ7K4XW9P"
    private val address = testAddress()

    private fun filled() = book.apply {
        connectedDash(name, 1)
        connectedPod(serial, address, 2)
        rename(1, "Serra acima")
    }

    private fun back(to: BikeBook, bytes: ByteArray) = BikeReturn(to, BikeCopy.read(bytes))

    @Test
    fun `the copy has no name, serial nor address in the clear`() {
        val bytes = BikeCopy.write(filled()).decodeToString()
        for (secret in listOf(name, serial, address, "ZZ99", "Serra acima")) assertFalse(secret, secret in bytes)
        assertEquals(2, BikeCopy.read(bytes.toByteArray()).size)
    }

    @Test
    fun `that a motorcycle with trips was deleted goes in the copy, as a line that is no motorcycle`() {
        val before = BikeCopy.write(filled())
        assertFalse(BikeCopy.isApart(before))
        book.apart = true
        val bytes = BikeCopy.write(book, listOf(7, 5))
        assertTrue(BikeCopy.isApart(bytes))
        assertEquals("all the rest is as it was", before.decodeToString() + "apart\ntrips 7 5\n", bytes.decodeToString())
        assertEquals(setOf(7L, 5L), BikeCopy.trips(bytes))
        assertEquals("one that does not say", emptySet<Long>(), BikeCopy.trips(before))
        val many = BikeCopy.write(book, List(100_000) { 1_800_000_000_000 + it })
        assertTrue("what is read of it has a limit", many.size < 128 * 1024 + before.size)
        assertEquals(BikeCopy.read(before).map { it.number to it.nickname }, BikeCopy.read(bytes).map { it.number to it.nickname })
    }

    @Test
    fun `a number that turned out to be another's while the copy was read is looked for again`() {
        val there = BikeBook(FakePrefs()).apply { connectedDash(name, 1) }
        val bytes = BikeCopy.write(there)
        val here = BikeBook(FakePrefs())
        val read = back(here, bytes)
        val brought = read.local(1)!!
        // It connects while the copy is being brought back: the one of the panel takes the place of the one brought.
        val paired = here.add(Bike(0, PanelType.DASH, BikeKey(name)))!!
        here.joinTwins(paired) { _, _ -> true }
        assertFalse(here.has(brought))
        assertEquals(paired.number, read.local(1))
        assertEquals(1, here.all().size)
    }

    @Test
    fun `on the same phone each motorcycle is itself, and no other is made`() {
        val there = back(filled(), BikeCopy.write(book))
        assertEquals(1, there.local(1))
        assertEquals(2, there.local(2))
        assertEquals(2, book.all().size)
    }

    @Test
    fun `on another phone it comes under a number of that phone, and is the same one when it connects`() {
        val bytes = BikeCopy.write(filled())
        val other = BikeBook(FakePrefs()).apply { connectedDash("RE_ZZ99_000999", 1) }
        val there = back(other, bytes)
        val dash = there.local(1)!!
        val pod = there.local(2)!!
        assertEquals(listOf(2, 3), listOf(dash, pod))
        assertEquals("Serra acima", other.of(dash)!!.nickname)
        assertEquals("the same copy read again makes no more", dash, back(other, bytes).local(1))
        assertEquals(dash, other.connectedDash(name, 5)!!.number)
        assertEquals(pod, other.connectedPod(serial, address, 6)!!.number)
        assertEquals(3, other.all().size)
    }

    @Test
    fun `one already connected there is found, and gets the nickname it has not`() {
        val bytes = BikeCopy.write(filled())
        val other = BikeBook(FakePrefs()).apply { connectedDash("RE_ZZ99_000999", 1); connectedDash(name, 2) }
        assertEquals(2, back(other, bytes).local(1))
        assertEquals("Serra acima", other.of(2)!!.nickname)
    }

    @Test
    fun `two copies, and a forgotten panel with an old one, make no motorcycle twice`() {
        val first = BikeCopy.write(filled())
        val second = BikeCopy.write(book)
        val other = BikeBook(FakePrefs())
        back(other, first).apply { local(1); local(2) }
        back(other, second).apply { local(1); local(2) }
        assertEquals(2, other.all().size)
        assertEquals(first.decodeToString(), second.decodeToString())
        book.forget(1)
        assertEquals(1, back(book, first).local(1))
        assertEquals(2, book.all().size)
    }

    @Test
    fun `a line with a salt or a hash that is none is no motorcycle, and a book with one is still read`() {
        val hex = "0123456789abcdef0123456789abcdef"
        for ((salt, hash) in listOf("" to hex, hex to "", "xy" to hex, hex to hex.dropLast(1), hex.uppercase() to hex)) {
            assertTrue(salt, BikeCopy.read("1 DASH $salt $hash 0 \n".toByteArray()).isEmpty())
        }
        assertEquals(1, BikeCopy.read("1 DASH $hex $hex 0 \n".toByteArray()).size)
        val prefs = FakePrefs()
        prefs.map["bike.1"] = listOf("DASH", "", "", "", hex, "0", "0", "", "").joinToString("\n")
        val damaged = BikeBook(prefs)
        assertNull(damaged.of(1)!!.print)
        assertEquals(2, damaged.connectedDash(name, 1)!!.number)
    }

    @Test
    fun `copies bring no more than fifty motorcycles to a book`() {
        val hex = "0123456789abcdef0123456789abcdef"
        fun lines(from: Int) = (from until from + 80).joinToString("") { "$it POD $hex %032x 0 \n".format(it) }.toByteArray()
        assertEquals(MOST_IMPORTED, BikeCopy.read(lines(1)).size)
        val other = BikeBook(FakePrefs())
        back(other, lines(1)).also { there -> (1..80).forEach(there::local) }
        back(other, lines(500)).also { there -> (500..580).forEach(there::local) }
        assertEquals(MOST_IMPORTED, other.all().size)
    }

    @Test
    fun `what the copy does not say, or is no book, is no motorcycle`() {
        assertNull(back(book, "anything at all".toByteArray()).local(1))
        assertNull(back(book, BikeCopy.write(filled())).local(7))
    }

    /** A book whose prints are counted as they are worked out. */
    private val worked = java.util.Collections.synchronizedList(ArrayList<String>())
    private val counted = BikeBook(FakePrefs(), BikePrintWork { key, salt -> worked += key; BikePrints.of(key, salt) }).apply {
        connectedDash(name, 1)
        connectedPod(serial, address, 2)
    }

    @Test
    fun `a print is worked out once, ahead of the copy or in it, and is the same`() {
        BikeCopy.ready(counted)
        assertEquals(2, worked.size)
        val bytes = BikeCopy.write(counted)
        assertEquals(bytes.decodeToString(), BikeCopy.write(counted).decodeToString())
        assertEquals("none again", 2, worked.size)
        assertEquals(BikePrints.of(name, counted.salt), BikeCopy.read(bytes).first().print?.hash)
    }

    @Test
    fun `who asks for a print that is being worked out waits for that one`() {
        val begun = java.util.concurrent.CountDownLatch(1)
        val go = java.util.concurrent.CountDownLatch(1)
        val times = java.util.concurrent.atomic.AtomicInteger()
        val work = BikePrintWork { key, _ ->
            times.incrementAndGet()
            begun.countDown()
            go.await()
            key.reversed()
        }
        val said = java.util.Collections.synchronizedList(ArrayList<String>())
        fun ask() = kotlin.concurrent.thread { said += work.of("ab", "s") }
        val first = ask()
        begun.await()
        val second = ask()
        while (second.state != Thread.State.BLOCKED && second.state != Thread.State.WAITING) Thread.sleep(1)
        go.countDown()
        listOf(first, second).forEach { it.join() }
        assertEquals(listOf("ba", "ba"), said.toList())
        assertEquals(1, times.get())
    }

    @Test
    fun `a motorcycle that is forgotten or deleted goes from the memory too`() {
        BikeCopy.ready(counted)
        assertEquals(2, counted.prints.count)
        counted.put(counted.of(1)!!.copy(nickname = "Serra"))
        assertEquals("a nickname takes none", 2, counted.prints.count)
        counted.put(counted.of(1)!!.copy(key = BikeKey()))
        assertEquals(1, counted.prints.count)
        counted.remove(2)
        assertEquals(0, counted.prints.count)
    }

    @Test
    fun `it can be given up between two of them`() {
        var asked = 0
        val gone = runCatching { BikeCopy.write(counted) { if (++asked == 2) throw java.util.concurrent.CancellationException() } }
        assertTrue(gone.exceptionOrNull() is java.util.concurrent.CancellationException)
        assertEquals(listOf(name), worked.toList())
    }
}
