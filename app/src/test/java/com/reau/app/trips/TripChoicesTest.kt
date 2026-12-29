package com.reau.app.trips

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The one trip on the main screen: chosen by the rider alone, with a name, and gone from there when the trip or its name is. */
class TripChoicesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val files by lazy { TripFiles(tmp.newFolder("trips")) }
    private val store get() = files.store

    /** Two trips of a minute, an hour apart, each with a name. */
    private fun two(files: TripFiles = this.files): Pair<Long, Long> {
        val store = files.store
        files.turnOn().ride(60).turnOff()
        files.clock.pass(3_600_000)
        files.turnOn().ride(60).turnOff()
        val (second, first) = store.ids()
        assertTrue(store.notes.write(first, TripNote("Serra")))
        assertTrue(store.notes.write(second, TripNote("Praia")))
        return first to second
    }

    private fun again() = TripStore(files.dir, store.offsetMin)

    @Test
    fun `none is chosen until the rider chooses one, and choosing another changes it`() {
        val (first, second) = two()
        assertNull(store.homeTrip())
        assertFalse(store.choices.hasHome)
        assertTrue(store.chooseHome(first))
        assertEquals(first to "Serra", again().homeTrip()!!.let { it.id to it.note.name })
        assertTrue(store.chooseHome(second))
        assertEquals("Praia", again().homeTrip()!!.note.name)
        store.choices.drop(first)
        assertEquals("another's going leaves it", second, store.choices.home)
        store.choices.drop(second)
        assertNull(store.homeTrip())
    }

    @Test
    fun `one with no name, or that is not here, cannot be chosen`() {
        val (first, second) = two()
        assertTrue(store.chooseHome(second))
        assertTrue(store.notes.write(first, TripNote(text = "only a note")))
        assertFalse(store.chooseHome(first))
        assertFalse(store.chooseHome(12L))
        assertEquals(second, store.choices.home)
    }

    @Test
    fun `erased, all erased, or its name taken away, it is on the main screen no more, and a name given again does not put it back`() {
        val (first, second) = two()
        for (gone in listOf<() -> Boolean>({ store.erase(first) }, { store.eraseAll() })) {
            store.chooseHome(first)
            assertTrue(gone())
            assertNull(store.choices.home)
            assertNull(store.homeTrip())
        }
        assertEquals(emptyList<Long>(), store.ids())
        // One whose trip went by another way is let go of too.
        store.choices.home = 12L
        assertTrue(store.eraseAll())
        assertFalse(store.choices.hasHome)
        files.turnOn().ride(60).turnOff()
        val third = store.ids().single()
        for (emptied in listOf(TripNote(), TripNote(text = "only a note"))) {
            assertTrue(store.notes.write(third, TripNote("Volta")))
            assertTrue(store.chooseHome(third))
            assertTrue(store.notes.write(third, emptied))
            assertNull("$second", store.choices.home)
            assertTrue(store.notes.write(third, TripNote("Volta")))
            assertNull(store.homeTrip())
        }
    }

    @Test
    fun `a file gone by any other way is no error, and nothing is chosen after`() {
        val (first, _) = two()
        store.chooseHome(first)
        assertTrue(store.fileOf(first).delete())
        assertNull(again().homeTrip())
        assertNull(store.choices.home)
        for (broken in listOf("not a number", "")) {
            files.dir.resolve("home.pick").writeText(broken)
            assertTrue(store.choices.hasHome)
            assertNull(store.homeTrip())
            assertFalse("no place is held for it again", store.choices.hasHome)
        }
    }

    @Test
    fun `made one, what had either of the two is on the main screen, and cut in two, the first part stays there`() {
        for (chosen in 0..1) {
            val files = TripFiles(tmp.newFolder("joined$chosen"))
            val store = files.store
            val (first, second) = two(files)
            assertTrue(store.chooseHome(listOf(first, second)[chosen]))
            assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, second)))
            assertEquals(first, store.choices.home)
            assertEquals("Serra + Praia", store.homeTrip()!!.note.name)
            val half = store.read(first)!!.points.let { it[it.size / 2].tMs }
            assertTrue(TripEditor(store, null).edit(TripEdit.Cut(first, half)))
            assertEquals(2, store.ids().size)
            assertEquals(first, store.homeTrip()!!.id)
        }
    }

    @Test
    fun `a join that does not go leaves the choice where it was`() {
        val (first, second) = two()
        assertTrue(store.chooseHome(second))
        assertFalse(TripEditor(store, null, erase = { false }).edit(TripEdit.Join(first, second)))
        assertEquals(second, store.choices.home)
    }

    @Test
    fun `it is in no copy of the trips, and bringing one back chooses none`() {
        val (first, _) = two()
        store.chooseHome(first)
        val copy = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        assertFalse(String(copy, Charsets.ISO_8859_1).contains("home.pick"))
        val other = TripStore(tmp.newFolder("other"), store.offsetMin)
        TripCopy(other).read(ByteArrayInputStream(copy))
        assertEquals(2, other.ids().size)
        assertNull(other.choices.home)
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
}
