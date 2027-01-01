package com.reau.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the rider chose of the way the trips are shown. */
class TripChoicesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val files by lazy { TripFiles(tmp.newFolder("trips")) }
    private val store get() = files.store

    @Test
    fun `the choice of an earlier version, a trip on the main screen, goes without a word, and the trip and its name stay`() {
        val files = TripFiles(tmp.newFolder("trips"))
        files.turnOn().ride(60).turnOff()
        val id = files.store.ids().single()
        assertTrue(files.store.notes.write(id, TripNote("Serra")))
        val old = files.dir.resolve("home.pick").apply { writeText("$id") }
        files.store.choices.dropRetired()
        assertFalse(old.exists())
        assertEquals("Serra", TripStore(files.dir, offsetMin = files.store.offsetMin).entries().single().note.name)
        files.store.choices.dropRetired()
        assertFalse("with none there, nothing is made", old.exists())
    }

    @Test
    fun `the video's camera moves until it is stopped, and Full HD is off until it is chosen, both remembered`() {
        fun choices() = TripChoices(tmp.root)
        assertTrue(choices().moving)
        assertFalse(choices().fullHd)
        choices().moving = false
        choices().fullHd = true
        assertFalse(choices().moving)
        assertTrue(choices().fullHd)
        assertFalse("one is not the other's", choices().solid)
        choices().moving = true
        choices().fullHd = false
        assertTrue(choices().moving)
        assertFalse(choices().fullHd)
        assertEquals("nothing is left of them", emptyList<String>(), tmp.root.list()!!.toList())
    }

    @Test
    fun `the places go in the picture and the video until it is turned off, and the points of attention not until chosen, both remembered`() {
        fun choices() = TripChoices(tmp.root)
        assertTrue(choices().places)
        assertFalse(choices().signs)
        choices().places = false
        choices().signs = true
        assertFalse(choices().places)
        assertTrue(choices().signs)
        choices().places = true
        choices().signs = false
        assertTrue(choices().places)
        assertFalse(choices().signs)
        assertEquals("nothing is left of them", emptyList<String>(), tmp.root.list()!!.toList())
    }
}
