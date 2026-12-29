package com.reau.app.trips

import com.reau.app.fuzz.Seeded
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the rider calls a trip and wrote of it: kept beside the trip, gone with it, and never a reason for a trip to be lost. */
class TripNotesTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var files: TripFiles
    private val store get() = files.store
    private val note = TripNote("Volta da serra", "Chuva na descida.\nPosto fechado às 22 h 🏍️")

    @Before
    fun setUp() {
        files = TripFiles(File(folder.root, "trips"))
    }

    /** What REau reads when it has just been opened. */
    private fun opened() = TripStore(files.dir) { files.clock.offset }

    /** One trip more, of a minute, over; its id. */
    private fun trip(): Long {
        files.clock.pass(TripRules.PAUSE_MS + 1_000)
        files.turnOn().ride(60).turnOff()
        return store.ids().first()
    }

    private fun names() = files.dir.list()!!.sorted()

    @Test
    fun `what was typed is kept with no blanks around it, the name in one line`() {
        assertEquals(TripNote("Volta da serra", "um\n\ndois"), TripNote.of("  Volta \n\t da   serra ", " \n um\r\n\r\ndois\n\n"))
        assertEquals(TripNote("a b", "c d"), TripNote.of("\u0000a\u0007 b\u007f", "c\td\u0085"))
        for (blank in listOf("", " ", "\n", "\t \n", "\u0000")) assertTrue(TripNote.of(blank, blank).isEmpty)
        assertFalse(TripNote.of("a", "").isEmpty)
        assertFalse(TripNote.of("", "a").isEmpty)
    }

    @Test
    fun `nothing is cut off what is kept, however long it is`() {
        val long = TripNote.of("x".repeat(500), "y".repeat(5_000))
        assertEquals(500 to 5_000, long.name.length to long.text.length)
        assertEquals(long, TripNote.read(long.content()))
    }

    @Test
    fun `cut at a length, no emoji is left in half`() {
        assertEquals("exactly as long as it may be", "x".repeat(60), TripNote.cut("x".repeat(60), 60))
        assertEquals("the pair does not fit whole", "x".repeat(59), TripNote.cut("x".repeat(59) + "🏍" + "x", 60))
        assertEquals("and here it does", "x".repeat(58) + "🏍", TripNote.cut("x".repeat(58) + "🏍" + "x", 60))
        assertEquals("", TripNote.cut("", 5))
        assertEquals("abc", TripNote.cut("abc", 3))
        assertEquals("", TripNote.cut("🏍", 0))
    }

    @Test
    fun `a full field takes nothing more, and nothing that was in it goes for what is typed`() {
        val full = "a".repeat(30) + "b".repeat(30)
        fun typed(was: String, now: String) = TripNote.typed(was, now, 60)
        assertEquals("with room, all of it", "abXc", typed("abc", "abXc"))
        assertEquals("at the end", full, typed(full, full + "c"))
        assertEquals("in the middle, where the end would have gone", full, typed(full, "a".repeat(30) + "NEW" + "b".repeat(30)))
        assertEquals("at the start", full, typed(full, "NEW$full"))
        assertEquals("as much of what was pasted as fits, where it was pasted", "a".repeat(30) + "12345" + "b".repeat(25), typed("a".repeat(30) + "b".repeat(25), "a".repeat(30) + "123456789" + "b".repeat(25)))
        assertEquals("over a part that was chosen", "a".repeat(30) + "1234567890" + "b".repeat(20), typed(full, "a".repeat(30) + "1234567890!!!" + "b".repeat(20)))
        assertEquals("into an empty one", "x".repeat(60), typed("", "x".repeat(5_000)))
        assertEquals("less is always taken", "a".repeat(30), typed(full, "a".repeat(30)))
        assertEquals("nor is half an emoji", "a".repeat(59), typed("a".repeat(59), "a".repeat(59) + "🏍"))
        assertEquals("nor of two that begin alike", "a".repeat(58) + "🏎", typed("a".repeat(58) + "🏍", "a".repeat(58) + "🏎" + "b"))
    }

    @Test
    fun `each may be typed as long as is enough for a trip, or as it is already`() {
        assertEquals(60 to 1_000, TripNote().run { nameMost to textMost })
        assertEquals(60 to 1_000, note.run { nameMost to textMost })
        assertEquals("a trip made of two had more", 123 to 2_001, TripNote("n".repeat(123), "t".repeat(2_001)).run { nameMost to textMost })
    }

    @Test
    fun `one longer than many trips made one may have is not kept, and any other is, whatever its letters are`() {
        val id = trip()
        store.notes.write(id, note)
        for (long in listOf(TripNote("n".repeat(1_501), ""), TripNote("", "t".repeat(20_001)))) {
            assertFalse(store.notes.write(id, long))
            assertEquals("the one there was stays", note, opened().entries().single().note)
        }
        val most = TripNote("ก".repeat(1_500), "가".repeat(20_000))
        assertTrue(store.notes.write(id, most))
        assertEquals(most, opened().entries().single().note)
        assertTrue("and a copy takes it", File(files.dir, "$id.note").length() <= TripNote.BYTES_KEPT)
    }

    @Test
    fun `a trip made of two has what both had, once when it is the same`() {
        assertEquals(TripNote("Ida + Volta", "sol\nchuva"), TripNote.both(TripNote("Ida", "sol"), TripNote("Volta", "chuva")))
        assertEquals("one that was cut has the same on each side", note, TripNote.both(note, note))
        assertEquals(note, TripNote.both(note, null))
        assertEquals(note, TripNote.both(null, note))
        assertEquals(note, TripNote.both(TripNote(note.name), TripNote("", note.text)))
        assertTrue(TripNote.both(null, null).isEmpty)
        val long = TripNote.both(TripNote("a".repeat(50), "c".repeat(900)), TripNote("b".repeat(50), "d".repeat(900)))
        assertEquals("all of both, also when it is more than can be typed", TripNote("a".repeat(50) + " + " + "b".repeat(50), "c".repeat(900) + "\n" + "d".repeat(900)), long)
    }

    @Test
    fun `it is read back as it was written, by the list too`() {
        val id = trip()
        assertEquals("one with no name says so", TripNote(), store.entries().single().note)
        assertNull(store.notes.of(id))
        for (what in listOf(note, TripNote("só o nome", ""), TripNote("", "só a\nobservação"), TripNote("a", "\"<&>'\\ 走る"))) {
            assertTrue(store.notes.write(id, what))
            assertEquals(what, store.notes.of(id))
            assertEquals("the list says it at once", what, store.entries().single().note)
            assertEquals("and with REau opened again", what, opened().entries().single().note)
        }
        assertEquals(listOf("$id.note", "$id.trip"), names())
    }

    @Test
    fun `an empty one takes away the one there was`() {
        val id = trip()
        store.notes.write(id, note)
        assertTrue(store.notes.write(id, TripNote.of("  ", "\n")))
        assertEquals(TripNote(), store.entries().single().note)
        assertEquals(listOf("$id.trip"), names())
        assertTrue("and there may be none already", store.notes.write(id, TripNote()))
    }

    @Test
    fun `each trip has its own`() {
        val ids = listOf(trip(), trip(), trip())
        store.notes.write(ids[0], TripNote("first"))
        store.notes.write(ids[2], TripNote("third"))
        assertEquals(listOf("third", "", "first"), store.entries().map { it.note.name })
        assertTrue(store.erase(ids[0]))
        assertEquals(listOf("third", ""), store.entries().map { it.note.name })
    }

    @Test
    fun `it goes with its trip, and all go with all of them`() {
        val ids = listOf(trip(), trip())
        for (id in ids) store.notes.write(id, note)
        assertTrue(store.erase(ids[0]))
        assertEquals(listOf("${ids[1]}.note", "${ids[1]}.trip"), names())
        assertNull(store.notes.of(ids[0]))
        File(files.dir, "5.note").writeText("of a trip of long ago")
        File(files.dir, "6.trip.new").writeText("cut in the middle")
        assertTrue(store.eraseAll())
        assertEquals("nothing at all is left", emptyList<String>(), names())
        assertEquals(0L, store.bytes())
        val again = trip()
        assertNull(store.notes.of(again))
    }

    @Test
    fun `one that cannot be erased is told of, and the trip that stays keeps its name`() {
        val id = trip()
        store.notes.write(id, note)
        val file = store.fileOf(id)
        file.delete()
        File(file, "inside").apply { parentFile!!.mkdirs() }.writeText("x")
        assertFalse(store.erase(id))
        assertEquals("the trip did not go, and neither did its name", note, store.notes.of(id))
        file.deleteRecursively()
        File(files.dir, "$id.note").delete()
        File(files.dir, "$id.note/inside").apply { parentFile!!.mkdirs() }.writeText("x")
        assertFalse("the name is left, and it is said", store.erase(id))
        assertFalse(store.eraseAll())
    }

    @Test
    fun `there is none for a trip that is gone`() {
        val id = trip()
        store.erase(id)
        assertFalse(store.notes.write(id, note))
        assertFalse("nor for one that never was", store.notes.write(5, note))
        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun `what the phone cut in the middle is taken away when REau opens again`() {
        val id = trip()
        store.notes.write(id, note)
        File(files.dir, "77.note").writeText("the trip was erased, and the phone went off")
        File(files.dir, "$id.note.new").writeText("not wh")
        File(files.dir, "nonsense.note").writeText("x")
        File(files.dir, "notes.txt").writeText("x")
        assertEquals(note, opened().entries().single().note)
        assertEquals(listOf("$id.note", "$id.trip", "notes.txt"), names())
    }

    @Test
    fun `one that cannot be written leaves the one there was`() {
        val id = trip()
        store.notes.write(id, note)
        File(files.dir, "$id.note.new").mkdirs()
        assertFalse(store.notes.write(id, TripNote("another")))
        assertEquals(note, store.notes.of(id))
        assertEquals(note, opened().entries().single().note)
        assertTrue("and the next time it goes", store.notes.write(id, TripNote("another")))
        assertEquals("another", opened().entries().single().note.name)
        assertEquals("nothing is left of the first try", listOf("$id.note", "$id.trip"), names())
    }

    @Test
    fun `any bytes in its file stop nothing`() {
        val id = trip()
        val random = Seeded.random(7)
        for (size in listOf(0, 1, 7, 400, 5_000)) {
            File(files.dir, "$id.note").writeBytes(ByteArray(size).also(random::nextBytes))
            val read = opened().entries().single()
            assertTrue(read.note.name.length + read.note.text.length <= size)
            assertEquals(59_000, read.totals.totalMs)
        }
        File(files.dir, "$id.note").run { delete(); mkdirs() }
        assertEquals("a folder in its place", TripNote(), opened().entries().single().note)
    }

    @Test
    fun `the trip being recorded may have one, and keeps it as it goes on`() {
        files.turnOn().ride(60)
        files.writer.flush()
        val id = files.writer.current!!
        assertTrue(store.notes.write(id, note))
        files.ride(60).turnOff()
        assertEquals(note to 119_000, store.entries().single().let { it.note to it.totals.totalMs })
        files.clock.pass(60_000)
        files.turnOn().ride(60).turnOff()
        assertEquals("the same trip still", note to id, store.entries().single().let { it.note to it.id })
    }

    @Test
    fun `it counts in the room that the trips take`() {
        val id = trip()
        val before = store.bytes()
        store.notes.write(id, TripNote("abc", "de"))
        assertEquals("the name, the end of its line and the note", before + 6, store.bytes())
    }

    @Test
    fun `a file is written whole or not at all`() {
        val file = File(folder.root, "some.file").apply { writeText("before") }
        assertFalse(file.writeWhole { it.write(1); error("the phone is full") })
        assertEquals("before", file.readText())
        assertTrue(file.writeWhole { it.write("after".toByteArray()) })
        assertEquals("after", file.readText())
        assertEquals(listOf("some.file"), folder.root.list()!!.toList().filter { "file" in it })
        assertFalse("with no folder there is no file", File(folder.root, "nowhere/file").writeWhole { it.write(1) })
    }

    @Test
    fun `no text of it has the rider's words`() {
        assertEquals("TripNote", note.toString())
        val id = trip()
        store.notes.write(id, note)
        assertTrue(store.notes.toString().startsWith("com.reau.app.trips.TripNotes@"))
        assertEquals("TripEntry", store.entries().single().toString())
    }
}
