package com.reau.app.bikes

import com.reau.app.data.KeystoreBackedPrefs
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.data.KeystoreBackedPrefsTest.SoftCipher
import com.reau.app.settings.PanelType
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BikeBookTest {
    private val raw = FakePrefs()
    private val book = BikeBook(KeystoreBackedPrefs(raw, SoftCipher()))

    private val name = "RE_ZZ99_000111"
    private val serial = "ZQ7K4XW9P"
    private val address = com.reau.app.pod.testAddress()

    @Test
    fun `each dash and each Pod is a motorcycle of its own, with no limit, and the last one connected is the current`() {
        val numbers = (1..12).map { book.connectedDash("RE_ZZ99_0001%02d".format(it), it.toLong())!!.number }
        assertEquals((1..12).toList(), numbers)
        assertEquals(12, book.current)
        assertEquals(1, book.connectedDash("RE_ZZ99_000101", 99)!!.number)
        assertEquals(1, book.current)
        assertEquals(12, book.all().size)
        assertEquals(13, book.connectedPod(serial, address, 100)!!.number)
        assertEquals(PanelType.POD, book.of(13)!!.type)
    }

    @Test
    fun `nothing of the book is in the clear on the disk, and no text of it says a thing`() {
        book.connectedDash(name, 1)
        book.connectedPod(serial, address, 2)
        book.rename(1, "Apelido")
        val kept = raw.map.toString()
        for (secret in listOf(name, serial, address, "Apelido")) assertFalse(secret, secret in kept)
        val bike = book.of(1)!!
        val said = "$bike ${bike.key} ${BikeKnown(name, address, PanelType.DASH)} ${BikeSight(serial = serial)}"
        for (secret in listOf(name, serial, address, "Apelido", "1")) assertFalse(secret, secret in said)
    }

    @Test
    fun `a number is never given again, also with a value that can no longer be read`() {
        book.connectedDash(name, 1)
        raw.map["bike.1"] = "v1:damaged"
        raw.map.remove("next")
        assertTrue(book.all().isEmpty())
        assertEquals(2, book.connectedDash("RE_ZZ99_000222", 2)!!.number)
        assertEquals("v1:damaged", raw.map["bike.1"])
    }

    @Test
    fun `two at once never make two of one motorcycle, nor give one number twice`() {
        val go = CountDownLatch(1)
        val threads = (0 until 8).map { i ->
            thread {
                go.await()
                book.connectedDash("RE_ZZ99_00000${i % 4}", i.toLong())
            }
        }
        go.countDown()
        threads.forEach { it.join() }
        assertEquals(listOf(1, 2, 3, 4), book.all().map { it.number })
    }

    @Test
    fun `the second waits for the first to have written before it takes a number`() {
        // Each writing waits for another to be at the same point: only with no lock can two be there at once, and then both took the same number.
        val both = CountDownLatch(2)
        val real = FakePrefs()
        val meeting = object : android.content.SharedPreferences by real {
            override fun edit(): android.content.SharedPreferences.Editor {
                val editor = real.edit()
                return object : android.content.SharedPreferences.Editor by editor {
                    private val self get() = this

                    override fun putString(key: String, value: String?) = self.also { editor.putString(key, value) }
                    override fun putInt(key: String, value: Int) = self.also { editor.putInt(key, value) }

                    override fun commit(): Boolean {
                        both.countDown()
                        both.await(500, java.util.concurrent.TimeUnit.MILLISECONDS)
                        return synchronized(real) { editor.commit() }
                    }
                }
            }
        }
        val slow = BikeBook(meeting)
        listOf(name, "RE_ZZ99_000222").map { thread { slow.connectedDash(it, 1) } }.forEach { it.join() }
        assertEquals(listOf(1, 2), slow.all().map { it.number })
    }

    @Test
    fun `the Pod is known by its address until its serial comes, and another serial is another motorcycle`() {
        val migrated = book.ensurePod(address)!!
        assertNull(book.current)
        assertEquals(migrated.number, book.podAt(address)!!.number)
        assertEquals(migrated.number, book.connectedPod(serial, address, 1)!!.number)
        assertEquals(serial, book.of(migrated.number)!!.key.name)
        val other = book.connectedPod("OTHER1234", address, 2)!!
        assertNotEquals(migrated.number, other.number)
        assertEquals("the address is of one Pod alone", other.number, book.podAt(address)!!.number)
        assertEquals(migrated.number, book.connectedPod(serial, "", 3)!!.number)
    }

    @Test
    fun `a Pod known by its address and brought by a copy under its serial is made one when it connects, and again if it did not go`() {
        val there = BikeBook(FakePrefs()).apply {
            connectedPod(serial, address, 1)
            rename(1, "Da cópia")
        }
        val migrated = book.ensurePod(address)!!.number
        val brought = BikeReturn(book, BikeCopy.read(BikeCopy.write(there))).local(1)!!
        assertNotEquals(migrated, brought)
        val kept = book.connectedPod(serial, address, 2)!!
        assertEquals(migrated, kept.number)
        val moves = ArrayList<Pair<Int, Int>>()
        book.joinTwins(kept) { from, into -> moves.add(from to into) && false }
        assertEquals("it stays while what is its could not be moved", 2, book.all().size)
        book.current = brought
        book.joinTwins(book.connectedPod(serial, address, 3)!!.also { book.current = brought }) { from, into -> moves.add(from to into) }
        assertEquals("and once more after it is taken out", List(3) { brought to migrated }, moves)
        assertEquals(listOf(migrated), book.all().map { it.number })
        assertEquals("Da cópia", book.of(migrated)!!.nickname)
        assertEquals(migrated, book.current)
        assertTrue("its number is not given again", book.connectedDash(name, 4)!!.number > brought)
    }

    @Test
    fun `a dash that a copy brought twice, and one forgotten before, are all made one`() {
        val hex = BikePrints.salt()
        val salt = BikePrints.salt()
        val a = book.add(Bike(0, PanelType.DASH, print = BikePrint(hex, BikePrints.of(name, hex))))!!
        val b = book.add(Bike(0, PanelType.DASH, print = BikePrint(salt, BikePrints.of(name, salt))))!!
        val other = book.add(Bike(0, PanelType.DASH, print = BikePrint(salt, BikePrints.of("RE_ZZ99_000999", salt))))!!
        val kept = book.connectedDash(name, 1)!!
        assertEquals(a.number, kept.number)
        assertEquals(listOf(b.number), book.twinsOf(kept).map { it.number })
        book.joinTwins(kept) { _, _ -> true }
        assertEquals(listOf(a.number, other.number), book.all().map { it.number })
    }

    @Test
    fun `a forgotten panel leaves no name, serial nor address, keeps its nickname and is known when it comes again`() {
        val dash = book.connectedDash(name, 1)!!.number
        val pod = book.connectedPod(serial, address, 2)!!.number
        val byAddress = book.ensurePod(com.reau.app.pod.testAddress(9))!!.number
        book.rename(dash, "Himalayan")
        listOf(dash, pod, byAddress).forEach { assertTrue(book.forget(it)) }
        for (number in listOf(dash, pod, byAddress)) assertEquals(BikeKey(), book.of(number)!!.key)
        assertEquals("Himalayan", book.of(dash)!!.nickname)
        assertEquals(dash, book.connectedDash(name, 3)!!.number)
        assertEquals(pod, book.connectedPod(serial, address, 4)!!.number)
        assertEquals(byAddress, book.connectedPod("THIRD0001", com.reau.app.pod.testAddress(9), 5)!!.number)
        assertEquals(3, book.all().size)
    }

    @Test
    fun `what a panel shows is the current motorcycle, or else the last one of its type`() {
        val a = book.connectedDash(name, 5)!!.number
        val b = book.connectedDash("RE_ZZ99_000222", 9)!!.number
        val pod = book.connectedPod(serial, address, 2)!!.number
        assertEquals(b, book.shownOf(PanelType.DASH)!!.number)
        assertEquals(pod, book.shownOf(PanelType.POD)!!.number)
        book.current = a
        assertEquals(a, book.shownOf(PanelType.DASH)!!.number)
    }

    @Test
    fun `a writing that does not go gives no motorcycle and changes none`() {
        val prefs = FailingPrefs()
        val failing = BikeBook(prefs)
        val kept = failing.connectedDash(name, 1)!!
        prefs.left = 0
        assertNull(failing.connectedDash("RE_ZZ99_000222", 2))
        assertNull(failing.connectedDash(name, 3))
        prefs.restart()
        assertEquals(1L, failing.of(kept.number)!!.seenAtMs)
        assertEquals(1, failing.all().size)
    }

    @Test
    fun `with something unreadable no motorcycle is made for a panel, for five starts, and then it is made beside it`() {
        book.connectedDash(name, 1)
        val kept = raw.map["bike.1"]
        raw.map["bike.1"] = "v1:damaged"
        assertTrue(book.unreadable)
        repeat(5) {
            book.heedStart(book.unreadable)
            assertTrue(book.waits)
            assertNull(book.connectedDash(name, 2))
            assertNull(book.connectedPod(serial, address, 2))
            assertNull(book.ensurePod(address))
        }
        book.heedStart(book.unreadable)
        assertFalse(book.waits)
        assertEquals(2, book.connectedDash(name, 3)!!.number)
        assertEquals("nothing is erased", "v1:damaged", raw.map["bike.1"])
        raw.map["bike.1"] = kept
        book.heedStart(book.unreadable)
        assertFalse(book.waits)
        assertTrue(raw.map.keys.none { it.startsWith("unread.") })
    }

    @Test
    fun `a name or an address that is kept and cannot be read is told apart from none`() {
        val prefs = FakePrefs()
        com.reau.app.dash.DashPairing(KeystoreBackedPrefs(prefs, SoftCipher())).ssid = name
        com.reau.app.pod.PodStore(KeystoreBackedPrefs(prefs, SoftCipher())).remember(address)
        val lost = KeystoreBackedPrefs(prefs, SoftCipher(2))
        assertTrue(com.reau.app.dash.DashPairing(lost).ssidUnreadable)
        assertFalse("none was typed", com.reau.app.dash.DashPairing(lost).passwordUnreadable)
        com.reau.app.dash.DashPairing(KeystoreBackedPrefs(prefs, SoftCipher())).password = "my own one"
        assertTrue(com.reau.app.dash.DashPairing(lost).passwordUnreadable)
        assertFalse(com.reau.app.dash.DashPairing(KeystoreBackedPrefs(prefs, SoftCipher())).passwordUnreadable)
        assertTrue(com.reau.app.pod.PodStore(lost).addressUnreadable)
        assertFalse(com.reau.app.dash.DashPairing(FakePrefs()).ssidUnreadable)
        assertFalse(com.reau.app.pod.PodStore(KeystoreBackedPrefs(prefs, SoftCipher())).addressUnreadable)
    }

    @Test
    fun `a book begun anew gives no number that trips, places or readings have`() {
        book.floor = { 7 }
        assertEquals(8, book.connectedDash(name, 1)!!.number)
        assertEquals(9, book.connectedDash("RE_ZZ99_000222", 2)!!.number)
    }

    @Test
    fun `the book is out of the backup, with every shared preference of the app`() {
        val rules = java.io.File("src/main/res/xml/data_extraction_rules.xml").readText()
        assertEquals(2, Regex("<exclude domain=\"sharedpref\" path=\"\\.\" />").findAll(rules).count())
        assertTrue(java.io.File("src/main/java/com/reau/app/bikes/BikeBook.kt").readText().contains("KeystoreBackedPrefs.open("))
    }
}
