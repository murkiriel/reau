package com.reau.app.trips

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The places that the rider marks on the way: their file, the recorder, whose trip each is, and what goes out of them. */
class TripPlacesTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var rig: TripRig
    private val store get() = rig.store
    private val file by lazy { File(rig.dir, "places.mark") }

    @Before
    fun setUp() {
        rig = TripRig(File(folder.root, "trips"))
        rig.dir.mkdirs()
    }

    private fun mark(atMs: Long, name: String = "", latE7: Int = 100_000_000, lonE7: Int = 200_000_000) = TripPlaceMark(atMs, -180, latE7, lonE7, name)

    /** A ride of [seconds] with a mark half way; the id of the trip. */
    private fun marked(seconds: Int = 120): Long {
        rig.turnOn(TripRig.DASH).ride(seconds / 2)
        assertEquals(TripMarked.MARKED, rig.recorder.mark().how)
        rig.ride(seconds / 2).turnOff()
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        return store.ids().first()
    }

    // The file.

    @Test
    fun `a mark comes back from its line, with whatever name, and says nothing as a text`() {
        for (name in listOf("", "Casa azul", "duas\nlinhas % + 🏍️")) {
            val mark = mark(5, name)
            assertFalse(mark.line(), '\n' in mark.line())
            assertEquals(mark, TripPlaceMark.read(mark.line()))
        }
        assertEquals("TripPlaceMark", mark(5, "Casa").toString())
        assertEquals(TripNote.NAME_MOST, TripPlaceMark.read(mark(5, "a".repeat(90)).line())!!.name.length)
    }

    @Test
    fun `a damaged line, one of another version or no place on the Earth is passed over, and the others count`() {
        val good = mark(5).line()
        val bad = listOf("", "1 2 3", "2" + good.drop(1), "1 910000000 0 7 0 ", "1 0 1810000000 8 0 ", good + "zz", "lixo")
        for (line in bad) assertNull(line, TripPlaceMark.read(line))
        file.writeText((bad + good + mark(9).line()).joinToString("\n"))
        assertEquals(listOf(5L, 9L), store.marks.all().map { it.atMs })
    }

    @Test
    fun `what cannot be read stays as it is when more is written`() {
        val later = "2 something a later REau wrote"
        file.writeText("$later\n${mark(5).line()}\n")
        assertTrue(store.marks.add(listOf(mark(9))))
        assertTrue(store.marks.remove(listOf(5)))
        assertEquals("$later\n${mark(9).line()}\n", file.readText())
    }

    @Test
    fun `a file past its most is neither read nor written over, and none grows past it`() {
        val small = TripMarksFile(rig.dir, mostBytes = 100)
        assertTrue(small.add(listOf(mark(5), mark(9))))
        val had = file.readText()
        assertFalse(small.add(listOf(mark(11), mark(13))))
        assertEquals(had, file.readText())
        file.writeText(had.repeat(4))
        val large = file.readText()
        assertTrue(small.all().isEmpty())
        assertFalse(small.add(listOf(mark(15))))
        assertFalse(small.remove(listOf(5)))
        assertEquals(large, file.readText())
        assertEquals(1024 * 1024, TripMarksFile.MOST_BYTES)
    }

    @Test
    fun `one moment has one mark, and with the last taken away there is no file`() {
        assertTrue(store.marks.add(listOf(mark(5), mark(5, "outro"))))
        assertEquals(1, store.marks.all().size)
        assertEquals("the file has it once too", 1, file.readLines().size)
        assertEquals(file.length(), store.marks.bytes())
        assertTrue(store.marks.remove(listOf(5)))
        assertFalse(file.exists())
    }

    // The recorder.

    @Test
    fun `it is marked at the time of the reading, which is within the trip`() {
        rig.turnOn(TripRig.DASH).ride(60)
        val read = rig.reading()
        rig.clock.pass(5_000)
        val marking = rig.recorder.mark()
        assertEquals(TripMarked.MARKED, marking.how)
        val id = store.ids().single()
        val kept = store.marks.all().single()
        assertEquals(marking.mark, kept)
        assertEquals(TripPlaceMark.of(read, kept.atMs, -180), kept)
        rig.turnOff()
        val trip = rig.trips.single()
        assertTrue(kept.atMs in trip.id..trip.endMs)
        assertEquals(listOf(kept), store.marksOf(id))
    }

    @Test
    fun `the screens are told`() {
        rig.turnOn(TripRig.DASH).ride(60)
        val before = rig.status.value.changes
        rig.recorder.mark()
        assertTrue(rig.status.value.changes > before)
    }

    @Test
    fun `with no good reading of now there is nothing to mark`() {
        rig.turnOn(TripRig.DASH)
        assertEquals(TripMarked.NO_POSITION, rig.recorder.mark().how)
        rig.ride(60)
        rig.clock.pass(TripRules.FRESH_MS + 1_000)
        assertEquals(TripMarked.NO_POSITION, rig.recorder.mark().how)
        rig.ride(5).turnOff()
        assertEquals(TripMarked.NO_POSITION, rig.recorder.mark().how)
        assertFalse(file.exists())
    }

    @Test
    fun `with the bike that has not moved there is no trip to mark in`() {
        rig.turnOn(TripRig.DASH).stand(20)
        assertEquals(TripMarked.NO_TRIP, rig.recorder.mark().how)
        assertFalse(file.exists())
    }

    @Test
    fun `two taps in less than three seconds are one mark`() {
        rig.turnOn(TripRig.DASH).ride(60)
        val first = rig.recorder.mark().mark!!
        rig.ride(2)
        assertEquals(first, rig.recorder.mark().mark)
        assertEquals(1, store.marks.all().size)
        rig.ride(1)
        assertEquals(TripMarked.MARKED, rig.recorder.mark().how)
        assertEquals(2, store.marks.all().size)
    }

    @Test
    fun `a trip has no more than its most`() {
        rig.turnOn(TripRig.DASH).ride(60)
        val id = store.ids().single()
        assertEquals(500, MOST_MARKS)
        assertTrue(store.marks.add((1..MOST_MARKS).map { mark(id + it) }))
        assertEquals(TripMarked.NOT_KEPT, rig.recorder.mark().how)
        assertEquals(MOST_MARKS, store.marks.all().size)
    }

    @Test
    fun `a file that cannot be written is said, and the recording goes on`() {
        rig.turnOn(TripRig.DASH).ride(60)
        file.mkdirs()
        assertEquals(TripMarked.NOT_KEPT, rig.recorder.mark().how)
        rig.ride(30)
        assertEquals(TripMoment.MOVING, rig.moment)
    }

    @Test
    fun `what is marked at the stop where the ride ends is of that trip`() {
        rig.turnOn(TripRig.DASH).ride(120).stand(40)
        val mark = rig.recorder.mark().mark!!
        rig.turnOff()
        val trip = rig.trips.single()
        assertTrue("after its last point", mark.atMs > trip.endMs)
        assertEquals(listOf(mark), store.marksOf(trip.id))
    }

    /** A ride of less than what is kept, with a place marked on it; its id. */
    private fun short(): Long {
        rig.turnOn(TripRig.DASH).ride(8)
        assertEquals(TripMarked.MARKED, rig.recorder.mark().how)
        rig.turnOff()
        return rig.trips.single().also { assertTrue("${it.totals.meters}", it.totals.meters < TripRules.LEAST_TRIP_M) }.id
    }

    @Test
    fun `a trip too short to be kept is kept with a place marked on it, and so is the next one not`() {
        val id = short()
        assertEquals(1, store.marksOf(id).size)
        assertTrue("its file is done with", store.isSettled(id))
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        rig.turnOn(TripRig.DASH).ride(8).turnOff()
        assertEquals(listOf(id), store.ids())
        assertEquals(listOf(id), rig.trips.map { it.id })
    }

    @Test
    fun `a short one with a place marked stays also when the phone ended REau in the middle of it`() {
        rig.turnOn(TripRig.DASH).ride(8)
        rig.recorder.mark()
        rig.ride(2).killed()
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        rig.turnOn(TripRig.DASH)
        assertEquals(1, store.marksOf(rig.trips.single().id).size)
        assertTrue(store.isSettled(rig.trips.single().id))
    }

    @Test
    fun `a copy brings the short one with its place, and not one with none or one received`() {
        val id = short()
        val bytes = copy()
        val none = zip(entries(bytes).filterNot { it.first == "reau/places.mark" })
        val received = zip(listOf("reau/$id${TripOrigins.RECEIVED}" to ByteArray(0)) + entries(bytes))
        for (bad in listOf(none, received)) {
            assertEquals(TripsLack.SHORT, bring(bad).why)
            assertTrue(other.ids().isEmpty())
        }
        assertFalse(bring(bytes).lacking)
        assertEquals(listOf(id), other.entries().map { it.id })
        assertEquals(store.marks.all(), other.marksOf(id))
    }

    @Test
    fun `with the last trip erased, nothing more is marked in it, its file closed or not`() {
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        val id = store.ids().single()
        rig.turnOn(TripRig.DASH).stand(5)
        assertEquals("it may still go on", id, rig.status.value.markable)
        assertTrue(rig.recorder.erase(id))
        assertNull(rig.status.value.markable)
        assertEquals(TripMarked.NO_TRIP, rig.recorder.mark().how)
        assertFalse(file.exists())
        rig.ride(60)
        assertEquals(TripMarked.MARKED, rig.recorder.mark().how)
        assertTrue("another trip", store.ids().single() > id)
    }

    // A mark taken back.

    private fun unmark(id: Long, status: TripStatus = TripStatus(), afterMs: Long = TripRules.PAUSE_MS + 120_000, at: TripStore = store): Boolean =
        at.unmark(at.marksOf(id).first().atMs, status, at.entry(id)!!.endMs + afterMs)

    @Test
    fun `a short trip that is over goes with the last of its marks taken back, and not the place where the bike was left`() {
        val id = short()
        val spot = store.parked.read()
        assertTrue(unmark(id))
        assertTrue(store.ids().isEmpty())
        assertTrue(store.marks.all().isEmpty())
        assertEquals(spot?.atMs, store.parked.read()?.atMs)
    }

    @Test
    fun `it stays while the recorder has it or may go on with it`() {
        val id = short()
        val mark = store.marksOf(id).single()
        val statuses = listOf(TripStatus(current = id), TripStatus(held = id), TripStatus(markable = id))
        for (status in statuses) {
            assertTrue(unmark(id, status))
            assertEquals("$id", listOf(id), store.ids())
            assertTrue(store.marks.add(listOf(mark)))
        }
        assertTrue("ended a moment ago, with REau off", unmark(id, afterMs = TripRules.PAUSE_MS))
        assertEquals(listOf(id), store.ids())
    }

    @Test
    fun `it stays with another mark, long enough, received, a part of one, damaged or with a mark that cannot be read`() {
        val id = short()
        val first = store.marksOf(id).single()
        assertTrue(store.marks.add(listOf(mark(first.atMs + 1))))
        assertTrue(unmark(id))
        assertEquals("another mark", listOf(id), store.ids())
        val bytes = store.fileOf(id).readBytes()
        fun stays(what: String, spoil: () -> Unit, mend: () -> Unit) {
            spoil()
            assertFalse(what, store.eraseLeftover(id, Long.MAX_VALUE / 2))
            assertEquals(what, listOf(id), store.ids())
            mend()
        }
        assertTrue(store.marks.remove(listOf(first.atMs + 1)))
        stays("received", { store.origins.mark(id, TripOrigins.RECEIVED) }, { store.origins.erase(id) })
        stays("a part", { store.partials.mark(id, TripNote()) }, { store.partials.erase(id) })
        stays("damaged", { store.fileOf(id).appendBytes(ByteArray(TripFormat.RECORD_BYTES) { -1 }) }, { store.fileOf(id).writeBytes(bytes) })
        stays("of a later version", { file.appendText("9 of later\n") }, { file.delete() })
        assertTrue("with nothing in the way", store.eraseLeftover(id, Long.MAX_VALUE / 2))
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        val long = marked()
        assertTrue(long != id)
        assertTrue(unmark(long))
        assertEquals("150 m or more", listOf(long), store.ids())
    }

    @Test
    fun `one left by Desligar and then Desfazer goes at a Ligar after the pause, and not at one within it`() {
        val id = short()
        assertTrue(unmark(id, afterMs = 5_000))
        rig.turnOn(TripRig.DASH).turnOff()
        assertEquals("within the pause", listOf(id), store.ids())
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        rig.turnOn(TripRig.DASH)
        assertTrue(store.ids().isEmpty())
    }

    @Test
    fun `a Ligar erases nothing with another mark, received, a part, damaged, long, made of others or with a mark that cannot be read`() {
        val id = short()
        val first = store.marksOf(id).single()
        val bytes = store.fileOf(id).readBytes()
        assertTrue(store.marks.add(listOf(mark(first.atMs + 1))))
        assertTrue(store.marks.remove(listOf(first.atMs)))
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        fun stays(what: String, spoil: () -> Unit, mend: () -> Unit) {
            spoil()
            rig.turnOn(TripRig.DASH).turnOff()
            assertEquals(what, listOf(id), store.ids())
            mend()
        }
        stays("another mark", {}, {})
        assertTrue(store.marks.remove(listOf(first.atMs + 1)))
        stays("received", { store.origins.mark(id, TripOrigins.RECEIVED) }, { store.origins.erase(id) })
        stays("a part", { store.partials.mark(id, TripNote()) }, { store.partials.erase(id) })
        stays("damaged", { store.fileOf(id).appendBytes(ByteArray(TripFormat.RECORD_BYTES) { -1 }) }, { store.fileOf(id).writeBytes(bytes) })
        stays("made of others", { store.seams.fileOf(id).writeText("x") }, { store.seams.erase(id) })
        stays("of a later version", { file.appendText("9 of later\n") }, { file.delete() })
        rig.turnOn(TripRig.DASH)
        assertTrue("with nothing in the way", store.ids().isEmpty())
    }

    @Test
    fun `a Ligar erases neither a long one nor one joined with it, its short piece's mark gone`() {
        val id = short()
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        val long = marked()
        assertTrue(store.marks.remove(store.marks.all().map { it.atMs }))
        rig.turnOn(TripRig.DASH).turnOff()
        assertEquals("the short one alone", listOf(long), store.ids())
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        rig.turnOn(TripRig.DASH).ride(8)
        rig.recorder.mark()
        rig.turnOff()
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        assertTrue(long != id)
        val short = store.ids().first()
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(long, short)))
        assertTrue(store.marks.remove(store.marks.all().map { it.atMs }))
        rig.turnOn(TripRig.DASH).turnOff()
        assertEquals(listOf(long), store.ids())
        assertTrue(store.seams.fileOf(long).isFile)
    }

    @Test
    fun `one that the rider named or wrote on is never taken for left behind`() {
        val id = short()
        assertTrue(store.marks.remove(store.marks.all().map { it.atMs }))
        for (note in listOf(TripNote("Serra", ""), TripNote("", "choveu"))) {
            assertTrue(store.notes.write(id, note))
            assertFalse(store.eraseLeftover(id, Long.MAX_VALUE / 2))
        }
        assertTrue(store.notes.erase(id))
        assertTrue(store.eraseLeftover(id, Long.MAX_VALUE / 2))
    }

    @Test
    fun `with a file of marks that cannot be read nothing is erased, and it is read once for the decision`() {
        val id = short()
        file.writeBytes(ByteArray(TripMarksFile.MOST_BYTES + 1))
        assertFalse(store.eraseLeftover(id, Long.MAX_VALUE / 2))
        assertEquals(listOf(id), store.ids())
        val source = File("src/main/java/com/reau/app/trips/TripLeftovers.kt").readText()
        val decision = source.substringAfter("fun TripStore.isLeftover(").substringBefore("fun TripStore.eraseLeftovers(")
        assertEquals(1, Regex("""marks\.""").findAll(decision).count())
        assertTrue("isKept(id, entry.totals.meters) { places }" in decision)
    }

    @Test
    fun `while a copy comes back nothing is taken for left behind, also with two of them`() {
        val id = short()
        val bytes = copy()
        var seen = 0
        fun stays() {
            other.eraseLeftovers(Long.MAX_VALUE / 2)
            assertEquals("its mark comes last", listOf(id), other.ids())
            assertTrue(other.marks.all().isEmpty())
            seen++
        }
        TripCopy(other).read({ ByteArrayInputStream(bytes) }) {
            stays()
            TripCopy(other).read({ ByteArrayInputStream(byteArrayOf(1, 2, 3)) })
            stays()
        }
        assertEquals(2, seen)
        assertEquals(0, other.restoring.get())
        assertTrue(other.marks.remove(other.marks.all().map { it.atMs }))
        TripCopy(other).read({ throw java.io.IOException() })
        assertEquals("not left counted by a failure", 0, other.restoring.get())
        other.eraseLeftovers(Long.MAX_VALUE / 2)
        assertTrue(other.ids().isEmpty())
    }

    @Test
    fun `a copy whose places cannot be kept leaves no short trip out of sight`() {
        val id = short()
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        val long = marked()
        assertEquals(listOf(long, id), store.ids())
        val bytes = copy()
        File(folder.root, "another/trips/${TripMarksFile.NAME}.new").mkdirs()
        val back = bring(bytes)
        assertEquals(TripsLack.ROOM, back.why)
        assertEquals(1, back.added)
        assertEquals(listOf(long), other.ids())
    }

    // Whose each is.

    @Test
    fun `a mark is of the trip under way at its time, also after two are joined and separated again`() {
        val first = marked()
        val second = marked()
        val (a, b) = store.marksOf(first).single() to store.marksOf(second).single()
        val before = file.readText()
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, second)))
        assertEquals(listOf(a, b), store.marksOf(first))
        assertTrue(TripEditor(store, null).edit(TripEdit.Separate(first, fromStart = true)))
        assertEquals(listOf(a), store.marksOf(first))
        assertEquals(listOf(b), store.marksOf(second))
        assertEquals("neither touched the file", before, file.readText())
    }

    @Test
    fun `a mark of a trip that begins soon after another is of that one alone`() {
        rig.turnOn(TripRig.DASH).ride(120).turnOff()
        val first = store.ids().single()
        val end = store.entry(first)!!.endMs
        val second = end + 60_000
        store.fileOf(first).copyTo(store.fileOf(second))
        val mark = mark(second + 5_000)
        assertTrue("within the pause of the first", mark.atMs < end + TripRules.PAUSE_MS)
        assertTrue(store.marks.add(listOf(mark)))
        assertTrue(store.marksOf(first).isEmpty())
        assertEquals(listOf(mark), store.marksOf(second))
    }

    @Test
    fun `long after a trip, or before it, is of no trip`() {
        val id = marked()
        val end = rig.trips.single().endMs
        store.marks.add(listOf(mark(id - 1), mark(end + TripRules.PAUSE_MS), mark(end + TripRules.PAUSE_MS + 1)))
        assertEquals(listOf(end + TripRules.PAUSE_MS), store.marksOf(id).map { it.atMs }.filter { it > end || it < id })
    }

    @Test
    fun `a trip received from someone else has none`() {
        val id = marked()
        assertTrue(store.origins.mark(id, TripOrigins.RECEIVED))
        assertTrue(store.marksOf(id).isEmpty())
    }

    @Test
    fun `erasing a trip takes its marks alone, and erasing all of them the file`() {
        val first = marked()
        val second = marked()
        val kept = store.marksOf(second)
        assertTrue(store.bytes() >= file.length() && file.length() > 0)
        val with = store.bytes()
        val marks = file.length()
        file.renameTo(File(folder.root, "aside"))
        assertEquals("its size is counted", with - marks, store.bytes())
        File(folder.root, "aside").renameTo(file)
        assertTrue(store.eraseAsked(first))
        assertEquals(kept, store.marks.all())
        assertTrue(store.eraseAll())
        assertFalse(file.exists())
    }

    @Test
    fun `with no trip left the file goes`() {
        val id = marked()
        store.marks.add(listOf(mark(1)))
        assertTrue(store.eraseAsked(id))
        assertFalse(file.exists())
    }

    // The GPX file.

    private fun gpx(meters: Int, named: Boolean = true): String {
        val out = ByteArrayOutputStream()
        TripExport(store, meters, if (named) { n -> "Lugar $n" } else null).write(rig.trips.first(), out)
        return out.toString("UTF-8")
    }

    private fun zipped(meters: Int): Map<String, String> {
        val out = ByteArrayOutputStream()
        TripExport(store, meters, { n -> "Lugar $n" }).writeZip(rig.trips, out, "todos")
        val entries = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes().decodeToString()
            }
        }
        return entries
    }

    private fun names(text: String) = Regex("<wpt [^>]*><time>[^<]*</time><name>([^<]*)</name></wpt>").findAll(text).map { it.groupValues[1] }.toList()

    @Test
    fun `each mark is a wpt with its time and name, before the track`() {
        marked()
        val mark = store.marks.all().single()
        val text = gpx(0)
        val point = " <wpt lat=\"${"%.7f".format(java.util.Locale.ROOT, mark.latE7 / 1e7)}\" lon=\"20.${"0".repeat(7)}\"><time>${Instant.ofEpochMilli(mark.atMs)}</time><name>Lugar 1</name></wpt>\n <trk>"
        assertTrue(text, point in text)
        store.marks.remove(listOf(mark.atMs))
        store.marks.add(listOf(mark.copy(name = "A & B")))
        assertEquals(listOf("A &amp; B"), names(gpx(0)))
        assertTrue("and none where no name is given for them", "<wpt" !in gpx(0, named = false))
    }

    @Test
    fun `in the file of all of them they come after what is said of the file and before every track, numbered on from trip to trip`() {
        marked()
        marked()
        val files = zipped(0)
        val all = files.getValue("todos.gpx")
        assertTrue(all, all.indexOf("</metadata>") in 0 until all.indexOf("<wpt"))
        assertTrue(all.lastIndexOf("<wpt") < all.indexOf("<trk>"))
        assertEquals(listOf("Lugar 1", "Lugar 2"), names(all))
        assertEquals(listOf(listOf("Lugar 1"), listOf("Lugar 1")), files.filterKeys { it != "todos.gpx" }.values.map(::names))
    }

    private fun sent(marks: List<TripPlaceMark>, meters: Int): List<TripPlaceMark> {
        val trip = rig.trips.single()
        val reading = store.read(trip.id)!!
        return TripSent.of(trip, reading, TripHiding(TripHiding.endsOf(reading.points), meters), marks)!!.places
    }

    /** A mark where the bike was, [seconds] after the start of the trip. */
    private fun at(seconds: Int): TripPlaceMark {
        val trip = rig.trips.single()
        val points = store.read(trip.id)!!.points
        val point = points.minBy { kotlin.math.abs(it.tMs - seconds * 1_000) }
        return mark(trip.id + point.tMs, latE7 = point.latE7, lonE7 = point.lonE7)
    }

    @Test
    fun `a mark in a hidden area does not go, whenever it was made`() {
        rig.turnOn(TripRig.DASH).ride(300).turnOff()
        val middle = at(150)
        val start = at(2)
        assertEquals(listOf(start, middle), sent(listOf(start, middle), 0))
        assertEquals(listOf(middle), sent(listOf(start, middle), 200))
        val there = middle.copy(latE7 = start.latE7, lonE7 = start.lonE7)
        assertTrue("seen by its time, hidden by its place", sent(listOf(there), 200).isEmpty())
    }

    @Test
    fun `a mark whose time is in no part that is seen does not go, wherever it is`() {
        rig.turnOn(TripRig.DASH).ride(300).turnOff()
        val elsewhere = at(150).copy(atMs = at(2).atMs)
        assertTrue(sent(listOf(elsewhere), 200).isEmpty())
        assertEquals(1, sent(listOf(elsewhere), 0).size)
    }

    @Test
    fun `what was marked at the last stop goes only with the end of the trip seen`() {
        rig.turnOn(TripRig.DASH).ride(300).turnOff()
        val trip = rig.trips.single()
        val after = at(150).copy(atMs = trip.endMs + 60_000)
        assertEquals(listOf(after), sent(listOf(after), 0))
        assertTrue(sent(listOf(after), 200).isEmpty())
    }

    @Test
    fun `a trip with nothing to be seen takes no mark`() {
        marked(30)
        assertFalse("<wpt" in gpx(2_000))
        assertTrue(zipped(2_000).isEmpty())
    }

    @Test
    fun `what REau writes it reads, the marks left as points of no way`() {
        marked()
        val tracks = ArrayList<TripGpxTrack>()
        val read = TripGpxReader({ 0 }) { tracks += it }.read(ByteArrayInputStream(gpx(0).toByteArray()))
        assertTrue(read.loose)
        assertFalse(read.lacking)
        assertEquals(1, tracks.size)
    }

    // The copy.

    private fun copy(): ByteArray = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
    private val other by lazy { TripStore(File(folder.root, "another/trips")) { 0 } }

    private fun bring(bytes: ByteArray) = TripCopy(other).read({ ByteArrayInputStream(bytes) })

    private fun zip(entries: List<Pair<String, ByteArray>>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
            }
        }
    }.toByteArray()

    private fun entries(bytes: ByteArray) = ArrayList<Pair<String, ByteArray>>().also { all ->
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                all += entry.name to zip.readBytes()
            }
        }
    }

    @Test
    fun `a copy takes the marks first and brings them back, once`() {
        marked()
        marked()
        val bytes = copy()
        assertEquals("reau/places.mark", entries(bytes).first().first)
        assertFalse(bring(bytes).lacking)
        assertEquals(store.marks.all(), other.marks.all())
        val kept = File(folder.root, "another/trips/places.mark").readText()
        bring(bytes)
        assertEquals(kept, File(folder.root, "another/trips/places.mark").readText())
    }

    @Test
    fun `a copy of before, with no marks, still counts`() {
        marked()
        val without = zip(entries(copy()).filterNot { it.first == "reau/places.mark" })
        val back = bring(without)
        assertEquals(1, back.added)
        assertFalse(back.lacking)
        assertTrue(other.marks.all().isEmpty())
    }

    @Test
    fun `with nothing marked the copy has no file of marks`() {
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        assertTrue(entries(copy()).none { "places" in it.first })
    }

    @Test
    fun `only the lines that read and are of a trip that is here come`() {
        val id = marked()
        val mine = store.marks.all().single()
        val dirty = "lixo\n${mine.line()}\n${mine.line()}\n2 later\n${mark(7).line()}\n".toByteArray()
        val bytes = zip(entries(copy()).map { if (it.first == "reau/places.mark") it.first to dirty else it })
        assertFalse(bring(bytes).lacking)
        assertEquals(listOf(mine), other.marks.all())
        assertEquals(listOf(mine), other.marksOf(id))
    }

    @Test
    fun `no more come than a trip may have`() {
        val id = marked()
        store.marks.add((1..MOST_MARKS + 5).map { mark(id + it) })
        val back = bring(copy())
        assertTrue(back.lacking)
        assertEquals(TripsLack.LIMIT, back.why)
        assertEquals(MOST_MARKS, other.marks.all().size)
    }

    private val theirs by lazy { File(folder.root, "another/trips/places.mark") }

    @Test
    fun `the marks of a copy are read from its own file of them alone, once`() {
        val id = marked()
        val mine = store.marks.all().single()
        val end = rig.trips.single().endMs
        fun lines(atMs: Long) = "${mark(atMs).line()}\n".toByteArray()
        // Two of the same name cannot be written: the second is written under another of as many letters, and renamed in the bytes.
        val two = zip(listOf("x/places.mark" to lines(id + 1)) + entries(copy()) + listOf("places.mark" to lines(id + 2), "reau/places.marx" to lines(end)))
        val bytes = two.toString(Charsets.ISO_8859_1).replace("reau/places.marx", "reau/places.mark").toByteArray(Charsets.ISO_8859_1)
        assertEquals(2, entries(bytes).count { it.first == "reau/places.mark" })
        assertFalse(bring(bytes).lacking)
        assertEquals(listOf(mine), other.marks.all())
    }

    @Test
    fun `a file of marks with more lines than is read, or larger than it may be, is said to lack`() {
        val id = marked()
        val mine = store.marks.all().single()
        fun with(content: String) = zip(entries(copy()).map { if (it.first == "reau/places.mark") it.first to content.toByteArray() else it })
        assertEquals(20_000, TripMarksFile.MOST_LINES)
        val back = bring(with("x\n".repeat(TripMarksFile.MOST_LINES - 1) + "${mine.line()}\n${mark(id + 7).line()}\n"))
        assertEquals(1, back.added)
        assertEquals(TripsLack.LIMIT, back.why)
        assertEquals("the lines up to the most are read", listOf(mine), other.marks.all())
        assertTrue(other.eraseAll())
        val huge = bring(with("${mine.line()}\n" + "x\n".repeat(TripMarksFile.MOST_BYTES)))
        assertEquals("the trips come all the same", 1, huge.added)
        assertEquals(TripsLack.LIMIT, huge.why)
        assertFalse(theirs.exists())
    }

    @Test
    fun `no file of an export has a mark of a hidden end, neither one trip's nor the file of all of them`() {
        rig.turnOn(TripRig.DASH).ride(300).turnOff()
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        rig.turnOn(TripRig.DASH).ride(300).turnOff()
        val id = store.ids().last()
        val points = store.read(id)!!.points
        fun at(seconds: Int, name: String) = points.minBy { kotlin.math.abs(it.tMs - seconds * 1_000) }
            .let { mark(id + it.tMs, name, it.latE7, it.lonE7) }
        assertTrue(store.marks.add(listOf(at(2, "ponta"), at(150, "meio"))))
        assertEquals("with nothing hidden both go", listOf("ponta", "meio"), names(zipped(0).getValue("todos.gpx")))
        val files = zipped(200)
        assertTrue("todos.gpx" in files && files.size == 3)
        assertEquals(listOf("meio"), files.values.flatMap(::names).distinct())
        assertEquals(listOf("meio"), names(files.getValue("todos.gpx")))
        assertTrue(files.values.none { "ponta" in it })
    }

    @Test
    fun `an export reads the marks once, for all its files`() {
        marked()
        marked()
        val out = ByteArrayOutputStream()
        // Gone while the export goes on: what it read at its start is what it writes.
        TripExport(store, 0, { n -> "Lugar $n" }).writeZip(rig.trips, out, "todos") { file.delete() }
        assertFalse(file.exists())
        val files = entries(out.toByteArray()).associate { it.first to it.second.decodeToString() }
        assertEquals(3, files.size)
        assertEquals(listOf(1, 1, 2), files.values.map { names(it).size }.sorted())
    }

    @Test
    fun `a failure with one thing that is erased does not skip the others`() {
        marked()
        // A place that cannot be taken away: a folder with something in it.
        val stuck = File(rig.dir, "parked.spot")
        stuck.delete()
        assertTrue(File(stuck, "x").mkdirs())
        assertFalse(store.eraseAll())
        assertFalse("the marks go all the same", file.exists())
    }

    @Test
    fun `nor with the last trip erased`() {
        val id = marked()
        store.marks.add(listOf(mark(1)))
        val stuck = File(rig.dir, "parked.spot")
        stuck.delete()
        assertTrue(File(stuck, "x").mkdirs())
        assertFalse(store.eraseAsked(id))
        assertFalse(file.exists())
    }

    @Test
    fun `a trip with its most marks takes the same copy again with nothing lacking`() {
        val id = marked()
        store.marks.add((1 until MOST_MARKS).map { mark(id + it) })
        val bytes = copy()
        assertFalse(bring(bytes).lacking)
        assertFalse(bring(bytes).lacking)
        assertEquals(MOST_MARKS, other.marks.all().size)
    }

    @Test
    fun `a copy cut short, or with no more room, brings the marks of the trips that came`() {
        marked()
        marked()
        val bytes = copy()
        val all = store.marks.all()
        val names = entries(bytes).map { it.first }.filter { it.endsWith(".trip") }
        // Cut inside the file of the second trip.
        val at = bytes.toString(Charsets.ISO_8859_1).indexOf(names[1]) + names[1].length + 30
        val cut = bring(bytes.copyOf(at))
        assertEquals(1 to TripsLack.BROKEN, cut.added to cut.why)
        assertEquals(1, other.marks.all().size)
        assertTrue(other.marks.all().single() in all)
        assertTrue(other.eraseAll())
        var read = 0
        val beforeSecond = entries(bytes).indexOfFirst { it.first == names[1] }
        val full = TripCopy(other) { if (read++ == beforeSecond) throw java.io.IOException() }.read({ ByteArrayInputStream(bytes) })
        assertEquals(1 to TripsLack.ROOM, full.added to full.why)
        assertEquals(1, other.marks.all().size)
    }

    @Test
    fun `the trip being recorded is not summed up to know its places`() {
        rig.turnOn(TripRig.DASH).ride(60)
        val id = store.ids().single()
        assertFalse(store.isSettled(id))
        // Far past anything that its records reach: only one who sums them would leave it out.
        val far = mark(id + 10 * TripRules.PAUSE_MS)
        assertTrue(store.marks.add(listOf(mark(id - 1), far)))
        assertEquals(listOf(far), store.marksOf(id))
        rig.turnOff()
        assertTrue("once over, its end counts", store.marksOf(id).isEmpty())
    }

    @Test
    fun `with the recording opened again within the pause, what the card counts is what a tap marks in`() {
        rig.turnOn(TripRig.DASH).ride(120)
        val first = rig.recorder.mark().mark!!
        rig.turnOff()
        rig.clock.pass(60_000)
        rig.turnOn(TripRig.DASH).stand(20)
        val id = store.ids().single()
        assertEquals(id, rig.status.value.markable)
        assertNull("nothing of it is being written", rig.status.value.current)
        val marking = rig.recorder.mark()
        assertEquals(TripMarked.MARKED, marking.how)
        assertEquals(listOf(first, marking.mark), store.marksOf(id))
        rig.clock.pass(TripRules.PAUSE_MS)
        rig.stand(20)
        assertNull("its pause is over: neither counted", rig.status.value.markable)
        assertEquals("nor marked in", TripMarked.NO_TRIP, rig.recorder.mark().how)
    }

    @Test
    fun `nothing of a mark is said to the log`() {
        marked()
        val said = rig.log.joinToString()
        assertNotNull(store.marks.all().singleOrNull())
        assertFalse(said, store.marks.all().single().atMs.toString() in said || "mark" in said.lowercase())
    }
}
