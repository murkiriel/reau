package com.reau.app.service

import com.reau.app.data.KeystoreBackedPrefsTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The count behind the Tripper Pod full screen's one-time keyboard tip: an opening in which the tip was seen is counted ([PodHintStore.count]) and the tip shows while the store is not [PodHintStore.over]; the first
 * 3 such openings show it, none after, "Got it" turns it off for good, and the count survives a new store on the same file. Asking whether it shows writes nothing.
 */
class PodHintStoreTest {
    /** One opening of the screen as it goes: the tip shows when the store is not over, and the opening is counted when it was seen. */
    private fun opening(prefs: android.content.SharedPreferences, seen: Boolean = true): Boolean {
        val store = PodHintStore(prefs)
        val shows = !store.over
        if (shows && seen) store.count()
        return shows
    }

    @Test
    fun `the tip shows in the first three seen openings and in no other`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        assertEquals(3, PodHintStore.OPENINGS)
        assertEquals(listOf(true, true, true, false, false, false), (1..6).map { opening(prefs) })
    }

    @Test
    fun `an opening in which the tip was not seen spends no turn`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        repeat(10) { assertTrue(opening(prefs, seen = false)) }
        assertEquals(listOf(true, true, true, false), (1..4).map { opening(prefs) })
    }

    @Test
    fun `asking whether the tip shows writes nothing, and counting after the turns are over changes nothing`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        repeat(5) { assertFalse(PodHintStore(prefs).over) }
        assertTrue("nothing was written", prefs.all.isEmpty())
        val store = PodHintStore(prefs)
        repeat(3) { store.count() }
        assertTrue(store.over)
        repeat(3) { store.count() }
        assertEquals(3, prefs.getInt("opened", -1))
        assertTrue(store.over)
    }

    @Test
    fun `got it turns the tip off for good, in the first opening or in the third`() {
        for (before in 0..2) {
            val prefs = KeystoreBackedPrefsTest.FakePrefs()
            repeat(before) { opening(prefs) }
            assertTrue(opening(prefs, seen = false))
            PodHintStore(prefs).turnOff()
            assertTrue(PodHintStore(prefs).over)
            repeat(4) { assertFalse("opening ${it + 1} after got it", opening(prefs)) }
        }
    }

    @Test
    fun `the tip stays on screen a few seconds and is seen after a couple`() {
        assertTrue(PodHintStore.SHOWN_MS in 4_000L..8_000L)
        assertTrue(PodHintStore.SEEN_MS in 1_000L..3_000L && PodHintStore.SEEN_MS < PodHintStore.SHOWN_MS)
    }
}
