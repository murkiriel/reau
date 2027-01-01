package com.reau.app.bikes

import com.reau.app.dash.DashPairing
import com.reau.app.pod.PodStore
import com.reau.app.pod.testAddress
import com.reau.app.settings.PanelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BikeLinkTest {
    private val prefs = FailingPrefs()
    private val store = BikeLinkStore(prefs)

    @Test
    fun `a pairing comes back as it was kept, whatever is in the password`() {
        val links = listOf(
            BikeLink("RE_ZZ99_000111", " pass\nword ", true, listOf(-5, 7)), BikeLink("RE_ZZ99_000111"), BikeLink(testAddress(), proven = true),
        )
        links.forEachIndexed { at, link ->
            assertTrue(store.keep(at + 1, link))
            assertEquals(link, store.of(at + 1))
        }
        assertEquals(listOf(true, false), listOf(store.has(3), store.has(4)))
        assertTrue(store.drop(3) && store.drop(4))
        assertNull(store.of(3))
        assertNull("not a pairing", BikeLink.of("RE_ZZ99_000111\n1"))
        assertNull(BikeLink.of("\n1\n\n"))
    }

    @Test
    fun `its text says nothing of it`() {
        val link = BikeLink("RE_ZZ99_000111", "secret", true, listOf(5))
        assertEquals("BikeLink", link.toString())
        assertEquals("BikeAddition", BikeAddition(PanelType.DASH, 1, 2).toString())
    }

    @Test
    fun `what is to be done is kept until it is done`() {
        assertFalse(store.open)
        store.wanted = 2
        assertEquals(2, store.wanted)
        assertTrue(store.open)
        store.wanted = null
        assertFalse(store.open)
        val addition = BikeAddition(PanelType.POD, 3, 1_000)
        assertTrue(store.add(addition))
        prefs.restart()
        assertEquals(addition, store.adding)
        assertTrue(store.open)
        assertTrue(store.add(null))
        assertNull(store.adding)
        prefs.left = 0
        assertFalse(store.add(addition))
        assertFalse(store.keep(1, BikeLink("RE_ZZ99_000111")))
    }

    @Test
    fun `one forgotten takes with it the choice of it, and no other's`() {
        store.wanted = 2
        store.forget(1)
        assertEquals(2, store.wanted)
        store.forget(2)
        assertNull(store.wanted)
        assertFalse(store.open)
    }

    @Test
    fun `an addition is open for its time alone, by a clock that goes forward`() {
        val addition = BikeAddition(PanelType.DASH, 0, 1_000)
        assertEquals(
            listOf(false, true, true, false), listOf(999L, 1_000L, 999L + BikeAddition.MOST_MS, 1_000L + BikeAddition.MOST_MS).map(addition::live),
        )
        assertFalse("given up", addition.copy(sinceMs = 0).live(5))
    }

    @Test
    fun `a dash takes the place of another in one writing, and what is the phone's stays`() {
        val dash = DashPairing(prefs)
        dash.ssid = "RE_ZZ99_000111"
        dash.password = "secret one"
        dash.joinedSsid = "RE_ZZ99_000111"
        dash.joinedPoints = listOf(7)
        dash.joinsHeard = true
        dash.ssidPrefix = "RE_ZZ"
        prefs.left = 1
        assertTrue(dash.swap("RE_ZZ99_000222", "", joined = false, points = listOf(9)))
        assertEquals("one writing for it all", 0, prefs.left)
        assertEquals(listOf("RE_ZZ99_000222", "12345678", "", "[]", "[9]"), listOf(dash.ssid, dash.password, dash.joinedSsid, "${dash.joinedSsids}", "${dash.joinedPoints}"))
        assertEquals(listOf(true, "RE_ZZ"), listOf(dash.joinsHeard, dash.ssidPrefix))
        assertFalse("not on the disk", dash.swap("RE_ZZ99_000333", "", joined = true))
        prefs.left = 1
        dash.swap("")
        assertEquals("as one forgotten: nothing of it is there", setOf("joins_heard", "ssid_prefix"), prefs.map.keys.toSet())
    }

    @Test
    fun `a Pod takes the place of another in one writing, and who asks whether there is one is told`() {
        val told = ArrayList<Boolean>()
        val pod = PodStore(prefs) { told += it }
        prefs.left = 1
        assertTrue(pod.swap(testAddress(33), paired = true))
        assertEquals(listOf(0, testAddress(33), true), listOf(prefs.left, pod.address, pod.paired))
        assertFalse(pod.swap(null, paired = false))
        assertNull(pod.address)
        assertFalse(pod.paired)
        assertEquals(listOf(false, true, false), told)
    }
}
