package com.reau.app.pod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The desk where the pod's PIN is asked for and answered: it holds no PIN, only passes it on, and forgets the answer when it closes. */
class PodPinDeskTest {
    @Test
    fun `it asks nothing until the session opens it, and gives the rider's PIN to the answer of that opening`() {
        val desk = PodPinDesk()
        assertNull(desk.asking.value)
        assertFalse("nothing asks for a PIN", desk.submit("123456"))
        val got = ArrayList<String>()
        desk.open(3) { got += it; true }
        assertEquals(3, desk.asking.value)
        assertTrue(desk.submit("123456"))
        assertEquals(listOf("123456"), got)
    }

    @Test
    fun `a PIN the session did not take is false, and the desk stays open for another`() {
        val desk = PodPinDesk()
        desk.open(3) { false }
        assertFalse(desk.submit("12"))
        assertEquals(3, desk.asking.value)
    }

    @Test
    fun `opened again after a refusal, it says the new number of tries`() {
        val desk = PodPinDesk()
        desk.open(3) { true }
        desk.open(2) { true }
        assertEquals(2, desk.asking.value)
    }

    @Test
    fun `closed, it asks nothing and does not give a PIN to the old answer`() {
        val desk = PodPinDesk()
        var called = false
        desk.open(3) { called = true; true }
        desk.close()
        assertNull(desk.asking.value)
        assertFalse(desk.submit("123456"))
        assertFalse(called)
    }

    @Test
    fun `the desk of the process is one`() {
        assertTrue(PodPinDesk.shared === PodPinDesk.shared)
    }
}
