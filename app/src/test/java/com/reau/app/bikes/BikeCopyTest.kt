package com.reau.app.bikes

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.pod.testAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun `what the copy does not say, or is no book, is no motorcycle`() {
        assertNull(back(book, "anything at all".toByteArray()).local(1))
        assertNull(back(book, BikeCopy.write(filled())).local(7))
    }
}
