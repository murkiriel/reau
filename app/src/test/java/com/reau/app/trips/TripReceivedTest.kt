package com.reau.app.trips

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The trips taken in from a file of someone else: what is kept of them, and that they count for nothing of the rider's. */
class TripReceivedTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var files: TripFiles
    private val store get() = files.store

    @Before
    fun setUp() {
        files = TripFiles(File(folder.root, "trips"))
    }

    private fun gpx(fromS: Int, timed: Boolean, name: String, count: Int = 60) = (
        "<gpx><trk><name>$name</name><trkseg>" + (0 until count).joinToString("") { i ->
            val time = if (timed) "<time>${Instant.ofEpochMilli(FakeClock.NOON + (fromS + i) * 1_000L)}</time>" else ""
            """<trkpt lat="${10 + (fromS + i) * 0.000135}" lon="20"><ele>100</ele>$time</trkpt>"""
        } + "</trkseg></trk></gpx>"
        ).toByteArray()

    private fun offers(fromS: Int = 0, timed: Boolean = true, name: String = "Alheio") =
        openGpx({ ByteArrayInputStream(gpx(fromS, timed, name)) }, { -180 }, FakeClock.NOON + 86_400_000L).offers

    private fun take(fromS: Int = 0, timed: Boolean = true, name: String = "Alheio") = store.takeIn(offers(fromS, timed, name))

    private fun mine() = files.turnOn().ride(60).turnOff().let { store.ownIds().first() }

    private fun all(dir: File = files.dir) = dir.walkTopDown().filter { it.isFile }.map { it.name }.sorted().toList()

    @Test
    fun `looking at a file keeps nothing`() {
        assertEquals(1, offers().size)
        assertFalse(files.dir.exists() && files.dir.listFiles().orEmpty().isNotEmpty())
    }

    @Test
    fun `a taken one is here, marked as received, with its name, and named a millisecond after it began`() {
        val taken = take()
        assertEquals(Triple(1, 0, 0), Triple(taken.added, taken.had, taken.failed))
        val trip = store.entries().single()
        assertEquals(FakeClock.NOON + 1, trip.id)
        assertEquals("Alheio", trip.note.name)
        assertEquals(true to false, trip.received to trip.untimed)
        assertTrue(store.isSettled(trip.id))
        assertEquals(listOf("${trip.id}.note", "${trip.id}.received", "${trip.id}.trip"), all())
    }

    @Test
    fun `one with no times has both marks`() {
        take(timed = false)
        val trip = store.entries().single()
        assertEquals(true to true, trip.received to trip.untimed)
        assertEquals(listOf("${trip.id}.note", "${trip.id}.received", "${trip.id}.trip", "${trip.id}.untimed"), all())
    }

    @Test
    fun `the same file taken in again is here already, timed or not`() {
        take()
        take(timed = false)
        assertEquals(1, take().had)
        assertEquals(1, take(timed = false).had)
        assertEquals(2, store.entries().size)
    }

    @Test
    fun `one taken in before the speeds of a file were read is the same one`() {
        take()
        val file = gpx(0, timed = true, "Alheio").decodeToString().replace("</trkpt>", "<speed>15</speed></trkpt>")
        fun offers(text: String) = openGpx({ ByteArrayInputStream(text.toByteArray()) }, { -180 }, FakeClock.NOON + 86_400_000L).offers
        assertEquals(1_500, offers(file).single().entry.totals.topCms)
        assertEquals(1, store.takeIn(offers(file)).had)
        assertEquals("another place is another trip", 1, store.takeIn(offers(file.replaceFirst("lon=\"20\"", "lon=\"20.0001\""))).added)
    }

    @Test
    fun `one of far points with speeds is the same as what the version before kept of it, with none`() {
        fun file(speed: String) = ("<gpx><trk><trkseg>" + (0..40).joinToString("") { i ->
            """<trkpt lat="${10 + i * 25 * 0.000135}" lon="20"><ele>100</ele><time>${Instant.ofEpochMilli(FakeClock.NOON + i * 25_000L)}</time>$speed</trkpt>"""
        } + "</trkseg></trk></gpx>").toByteArray()
        fun offer(speed: String) = openGpx({ ByteArrayInputStream(file(speed)) }, { -180 }, FakeClock.NOON + 86_400_000L).offers.single()
        val new = offer("<speed>15</speed>")
        assertTrue(new.reading().points.all { it.speedCms == 1_500 })
        // What c59c283d wrote of this file: the same records, in which no speed was ever said.
        val old = TripOffer(new.records.copyOf(), new.entry, new.shape)
        for (at in TripFormat.RECORD_BYTES until old.records.size step TripFormat.RECORD_BYTES) {
            TripFormat.record((TripFormat.record(old.records, at) as TripPoint).copy(speedCms = null)).copyInto(old.records, at)
        }
        assertTrue(old.records.contentEquals(offer("").records))
        assertEquals(1, store.takeIn(listOf(old)).added)
        assertEquals(1 to 0, store.takeIn(listOf(new)).let { it.had to it.added })
        assertEquals(1, store.entries().size)
    }

    @Test
    fun `what was received adds nothing to the rider's numbers`() {
        val own = mine()
        val before = TripDays.sumOf(store.entries())
        take(fromS = 100_000)
        take(fromS = 200_000, timed = false)
        assertEquals(3, store.entries().size)
        assertEquals(before, TripDays.sumOf(store.entries()))
        assertEquals(1, before.count)
        assertEquals(listOf(own), store.ownIds())
    }

    @Test
    fun `the recorder never goes on in a received one, and the place of the bike is never of one`() {
        take(fromS = -60)
        take(timed = false)
        val received = store.ids()
        files.turnOn().ride(60).turnOff()
        assertEquals("the ride has a file of its own", received.size + 1, store.ids().size)
        for (id in received) assertTrue(store.isSettled(id))
        val own = store.ownIds().single()
        store.parked.keep(TripParked(FakeClock.NOON + 1_000_000L, 0, 1, 1))
        // A received one that began closer to it is not the one it is of.
        take(fromS = 900)
        assertTrue(store.eraseAsked(own))
        assertEquals(null, store.parked.read())
    }

    @Test
    fun `a received one is joined with none, and stands in nobody's way`() {
        val first = mine()
        files.clock.pass(2 * TripRules.PAUSE_MS)
        val second = mine()
        take(fromS = 200)
        val trips = store.entries()
        val received = trips.single { it.received }
        val own = trips.filterNot { it.received }
        assertFalse(TripEditor.canJoin(own.last(), received))
        assertFalse(TripEditor.canJoin(received, own.first()))
        assertEquals(second, TripEditor.beside(own.last(), trips, null).after?.id)
        assertEquals(null, TripEditor.beside(received, trips, null).before)
        assertFalse(TripEditor(store, null).edit(TripEdit.Join(first, received.id)))
        assertFalse(TripEditor(store, null).edit(TripEdit.Separate(received.id, fromStart = true)))
        assertEquals(3, store.ids().size)
    }

    @Test
    fun `not even one that was made of others is separated once it is marked as received`() {
        val first = mine()
        files.clock.pass(2 * TripRules.PAUSE_MS)
        val second = mine()
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(store.ids().last(), second)))
        val joined = store.ids().single()
        assertTrue(store.origins.mark(joined, TripOrigins.RECEIVED))
        assertFalse(TripEditor(store, null).edit(TripEdit.Separate(joined, fromStart = true)))
        assertEquals(listOf(joined), store.ids())
    }

    @Test
    fun `a mark left to be done in the journal is done when it is read back`() {
        files.dir.mkdirs()
        // REau ended between writing the change down and doing it.
        val dies = TripJournal(files.dir, put = { _, _ -> error("ended") }) {}
        assertTrue(runCatching { dies.apply(mapOf("7.untimed" to ByteArray(0), "7.received" to ByteArray(0))) }.isFailure)
        assertTrue(TripJournal(files.dir) {}.finish())
        assertEquals(listOf("7.received", "7.untimed"), all())
    }

    @Test
    fun `erasing takes the marks, and so does erasing all`() {
        take()
        take(timed = false)
        val (timed, bare) = store.entries().let { all -> all.first { !it.untimed } to all.first { it.untimed } }
        assertTrue(store.erase(bare.id))
        assertEquals(listOf("${timed.id}.note", "${timed.id}.received", "${timed.id}.trip"), all())
        val bytes = store.bytes()
        assertTrue(bytes > 0)
        take(timed = false)
        assertTrue(store.eraseAll())
        assertEquals(emptyList<String>(), all().filter { it != "edit.journal" })
    }

    @Test
    fun `a mark is a file that the journal of changes may name, and that the notes do not take away`() {
        take()
        val id = store.ids().single()
        assertTrue(store.journal.apply(mapOf("$id.received" to null, "$id.untimed" to ByteArray(0))))
        assertTrue(File(files.dir, "$id.untimed").isFile)
        assertFalse(File(files.dir, "$id.received").exists())
        val half = File(files.dir, "$id.untimed.new").apply { writeText("") }
        store.notes.forget()
        store.notes.of(id)
        assertTrue("another's file half written", half.exists())
    }

    private fun exported(id: Long) = ByteArrayOutputStream().also { TripExport(store, 0).write(store.entry(id)!!, it) }.toString()

    @Test
    fun `one with no times goes out with none, not even in its name`() {
        take(timed = false, name = "")
        val trip = store.entries().single()
        val text = exported(trip.id)
        assertTrue("<trkpt" in text)
        assertFalse("<time" in text)
        assertFalse("<src>" in text)
        assertFalse(Regex("""\d\d[:h]\d\d""").containsMatchIn(text))
        assertTrue(Regex("<name>\\d{4}-\\d\\d-\\d\\d</name>").containsMatchIn(text))
        // And read again it is the same: no times, and no name made of the day.
        val again = openGpx({ text.byteInputStream() }, { 0 }, FakeClock.NOON).offers.single().entry
        assertEquals(true to "", again.untimed to again.note.name)
        val zip = ByteArrayOutputStream().also { TripExport(store, 0).writeZip(store.entries(), it) }.toByteArray()
        for ((name, bytes) in entries(zip)) {
            assertFalse(name, Regex("""\d\dh\d\d""").containsMatchIn(name))
            assertFalse("<time" in bytes.decodeToString())
        }
    }

    private fun entries(zip: ByteArray): List<Pair<String, ByteArray>> = ZipInputStream(ByteArrayInputStream(zip)).use { from ->
        generateSequence { from.nextEntry }.map { it.name to from.readBytes() }.toList()
    }

    private fun copy() = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()

    private fun bring(bytes: ByteArray, to: TripStore) = TripCopy(to).read({ ByteArrayInputStream(bytes) })

    @Test
    fun `a copy takes the marks, and brings the trips back as they were`() {
        mine()
        take(fromS = 100_000)
        take(fromS = 200_000, timed = false)
        val new = TripStore(File(folder.root, "another")) { -180 }
        val back = bring(copy(), new)
        assertEquals(3 to false, back.added to back.lacking)
        assertEquals(store.entries(), new.entries())
        assertEquals(all(), all(File(folder.root, "another")))
    }

    @Test
    fun `in a copy, one with no times goes under a name that an REau of before does not take for a trip`() {
        take(timed = false)
        val id = store.ids().single()
        val names = entries(copy()).map { it.first }
        assertTrue(names.toString(), "reau/$id.notimes" in names)
        assertFalse(names.toString(), "reau/$id.trip" in names)
        // What that REau reads instead is the GPX file, which has no times to show.
        assertFalse(entries(copy()).filter { it.first.endsWith(".gpx") }.any { "<time" in it.second.decodeToString() })
    }

    @Test
    fun `a received one does not keep the rider's own ride from coming back`() {
        take()
        val other = TripFiles(File(folder.root, "mine"))
        other.turnOn().ride(60).turnOff()
        val own = other.store.ids().single()
        assertEquals("the same moment", FakeClock.NOON + 1, store.ids().single())
        val copy = ByteArrayOutputStream().also { TripCopy(other.store).write(it) }.toByteArray()
        assertEquals(1, bring(copy, store).added)
        assertEquals(setOf(own, FakeClock.NOON + 1), store.ids().toSet())
    }

    @Test
    fun `a GPX of the rider's own ride is not left out for one received at the same hours`() {
        take()
        val back = bring(gpx(0, timed = true, name = "x"), store)
        assertEquals(1, back.added)
    }

    @Test
    fun `a received one of a copy does not take the place of a part of the rider's ride`() {
        assertEquals(1, bring(gpx(0, timed = true, name = "x"), store).added)
        val part = store.ids().single()
        val bytes = store.fileOf(part).readBytes()
        val other = TripStore(File(folder.root, "another")) { -180 }
        // The whole of the ride that the part is of: from the rider's own copy it would take its place.
        other.takeIn(openGpx({ ByteArrayInputStream(gpx(0, true, "y", count = 180)) }, { -180 }, FakeClock.NOON + 86_400_000L).offers)
        val zip = ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("reau/$part.received"))
                zip.putNextEntry(java.util.zip.ZipEntry("reau/$part.trip"))
                zip.write(other.fileOf(other.ids().single()).readBytes())
            }
        }.toByteArray()
        bring(zip, store)
        assertTrue(bytes.contentEquals(store.fileOf(part).readBytes()))
        assertFalse(store.entries().single().received)
    }

    @Test
    fun `a mark of a trip that is here is not given by a copy`() {
        val own = mine()
        val zip = ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("reau/$own.received"))
                zip.putNextEntry(java.util.zip.ZipEntry("reau/$own.trip"))
                zip.write(store.fileOf(own).readBytes())
            }
        }.toByteArray()
        bring(zip, store)
        assertFalse(store.entries().single().received)
    }

    @Test
    fun `restoring a GPX of someone else by the page of the copy leaves untimed tracks out as before`() {
        val back = bring(gpx(0, timed = false, name = "x"), store)
        assertEquals(0 to true, back.added to back.untimed)
        assertEquals(emptyList<Long>(), store.ids())
    }
}
