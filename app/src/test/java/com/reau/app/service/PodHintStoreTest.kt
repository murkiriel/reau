package com.reau.app.service

import com.reau.app.data.KeystoreBackedPrefsTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The count behind the Tripper Pod full screen's one-time keyboard tip: the first 3 openings show it, none after, "Got it" turns it off for good, and the count survives a new store on the same file. */
class PodHintStoreTest {
    @Test
    fun `the tip shows in the first three openings and in no other`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        assertEquals(3, PodHintStore.OPENINGS)
        val shown = (1..6).map { PodHintStore(prefs).takeTurn() }
        assertEquals(listOf(true, true, true, false, false, false), shown)
    }

    @Test
    fun `an opening that is not counted twice - asking again after the turn is over changes nothing`() {
        val store = PodHintStore(KeystoreBackedPrefsTest.FakePrefs())
        assertFalse(store.over)
        repeat(3) { assertTrue(store.takeTurn()) }
        assertTrue(store.over)
        assertFalse(store.takeTurn())
        assertTrue(store.over)
    }

    @Test
    fun `got it turns the tip off for good, in the first opening or in the third`() {
        for (before in 0..2) {
            val prefs = KeystoreBackedPrefsTest.FakePrefs()
            repeat(before) { PodHintStore(prefs).takeTurn() }
            assertTrue(PodHintStore(prefs).takeTurn())
            PodHintStore(prefs).turnOff()
            assertTrue(PodHintStore(prefs).over)
            repeat(4) { assertFalse("opening ${it + 1} after got it", PodHintStore(prefs).takeTurn()) }
        }
    }

    @Test
    fun `a tip that is still on its turns is not over, and the tip stays on screen a few seconds`() {
        val store = PodHintStore(KeystoreBackedPrefsTest.FakePrefs())
        assertFalse(store.over)
        assertTrue(PodHintStore.SHOWN_MS in 4_000L..8_000L)
    }
}
