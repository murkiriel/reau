package com.reau.app.trips

import com.reau.app.fuzz.Seeded
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** All the trips in a file and back, on a phone that has none, has some, or is given a file that is anything but a copy. */
class TripCopyTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var files: TripFiles
    private val store get() = files.store
    private val new by lazy { TripStore(File(folder.root, "another phone/trips")) { 0 } }

    @Before
    fun setUp() {
        files = TripFiles(File(folder.root, "trips"))
        repeat(3) {
            files.turnOn().ride(60)
            files.clock.offset += 60
            files.ride(30 + it).turnOff()
            files.clock.pass(2 * TripRules.PAUSE_MS)
        }
        val (last, _, first) = store.ids()
        store.notes.write(first, TripNote("Volta da serra", "Chuva\nPosto fechado às 22 h 🏍️"))
        store.notes.write(last, TripNote("", "só a observação"))
    }

    private fun copy(): ByteArray = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()

    private fun bring(bytes: ByteArray, to: TripStore = new, most: TripCopy.Most = TripCopy.Most()) =
        TripCopy(to).read({ ByteArrayInputStream(bytes) }, most).run { Triple(added, had, lacking) }

    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> for ((name, bytes) in files) zip.run { putNextEntry(ZipEntry(name)); write(bytes) } }
    }.toByteArray()

    private fun bytesOf(id: Long) = store.fileOf(id).readBytes()

    /** Every file there is under [dir], by its path, with all that it has. */
    private fun all(dir: File = folder.root) = dir.walkTopDown().filter { it.isFile }.associate { it.relativeTo(dir).path to it.readBytes().toList() }

    private val trips get() = all(files.dir)
    private val brought get() = all(File(folder.root, "another phone/trips"))

    @Test
    fun `another phone gets every trip as it is here, with its name and its note`() {
        assertEquals(Triple(3, 0, false), bring(copy()))
        assertEquals("to the last byte", trips, brought)
        assertEquals(store.entries(), new.entries())
        assertEquals(listOf("só a observação", "", "Chuva\nPosto fechado às 22 h 🏍️"), new.entries().map { it.note.text })
        assertTrue(new.ids().all(new::isSettled))
    }

    @Test
    fun `a joined trip goes with what it was made of, and is separated there as it would be here`() {
        val original = trips
        val (_, middle, first) = store.ids()
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, middle)))
        assertEquals(Triple(2, 0, false), bring(copy()))
        assertEquals(trips, brought)
        assertTrue(TripEditor(new, null).edit(TripEdit.Separate(first, fromStart = true)))
        assertEquals("to the last byte, names and notes too", original, brought)
    }

    @Test
    fun `what a copy says a trip was made of is kept only for a trip that it brings, and only when it is that`() {
        val (_, middle, first) = store.ids()
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, middle)))
        val seam = store.seams.fileOf(first).readBytes()
        val joined = bytesOf(first)
        assertEquals("no seam, and it says so", Triple(1, 0, true), bring(zip("$first.seam" to ByteArray(40) { 7 }, "$first.trip" to joined)))
        assertFalse(new.seams.fileOf(first).exists())
        assertEquals("one that was here keeps its own", Triple(0, 1, false), bring(zip("$first.seam" to seam, "$first.trip" to joined)))
        assertFalse(new.seams.fileOf(first).exists())
        assertTrue(new.erase(first))
        assertEquals("and one of another trip is nobody's", Triple(1, 0, false), bring(zip("${first + 1}.seam" to seam, "$first.trip" to joined)))
        assertEquals(listOf("$first.trip"), File(folder.root, "another phone/trips").list()!!.toList())
    }

    @Test
    fun `brought twice, it changes nothing, and what is here stays as it is`() {
        val copy = copy()
        bring(copy)
        val (last, middle, first) = new.ids()
        new.notes.write(first, TripNote("Outro nome"))
        new.notes.write(middle, TripNote("Mudado aqui"))
        new.erase(last)
        val was = brought
        assertEquals("the one that was erased comes back, and no other is touched", Triple(1, 2, false), bring(copy))
        assertEquals(was + brought.filterKeys { "$last" in it }, brought)
        assertEquals(TripNote("", "só a observação"), new.notes.of(last))
        assertEquals(Triple(0, 3, false), bring(copy))
    }

    @Test
    fun `with no trips there is nothing to copy`() {
        val out = ByteArrayOutputStream()
        assertEquals(0, TripCopy(new).write(out))
        assertEquals(Triple(0, 0, false), bring(out.toByteArray(), to = store))
        assertEquals("REau_trips_2026-12-28.zip", TripCopy.fileName("2026-12-28"))
    }

    @Test
    fun `what cannot be read whole is as it was here, and the one being written goes up to now`() {
        val first = store.ids().last()
        store.fileOf(first).writeBytes(bytesOf(first).also { it[64 + 30 * 20 + 5] = 99 })
        files.turnOn().ride(50)
        files.writer.flush()
        assertEquals(Triple(4, 0, false), bring(copy()))
        assertTrue(new.read(first)!!.damaged)
        assertEquals(store.entries(), new.entries())
        files.ride(50).turnOff()
        assertEquals("the ride goes on here", 100, store.read(store.ids().first())!!.points.size)
    }

    @Test
    fun `a file that is no copy brings nothing and leaves nothing`() {
        val before = all()
        for ((what, bytes) in mapOf("empty" to ByteArray(0), "a picture" to ByteArray(5_000) { (it * 7).toByte() }, "a zip of something else" to zip("notes.txt" to ByteArray(9), "a/b.jpg" to ByteArray(90)))) {
            val (added, had) = bring(bytes)
            assertEquals(what, 0 to 0, added to had)
        }
        assertEquals(before, all())
    }

    @Test
    fun `only what is a trip comes in, and only where the trips are`() {
        val good = bytesOf(store.ids().first())
        val newer = good.copyOf().also {
            it[4] = 2
            java.nio.ByteBuffer.wrap(it).putInt(60, java.util.zip.CRC32().apply { update(it, 0, 60) }.value.toInt())
        }
        for ((name, bytes) in listOf(
            "5.trip" to ByteArray(0), "5.trip" to good.copyOf(64), "5.trip" to ByteArray(4_000) { 9 }, "5.trip" to good.copyOf(64 + 6 * 20), "5.trip" to newer,
        )) assertEquals("${bytes.size}", Triple(0, 0, true), bring(zip(name to bytes)))
        for (name in listOf("0.trip", "-5.trip", ".trip", "a.trip", "5.trip.new", "5.txt", "99999999999999999999.trip", "253402300800000.trip", "5.trip/", "5.note")) {
            assertEquals(name, Triple(0, 0, false), bring(zip(name to if (name.endsWith("/")) ByteArray(0) else good)))
        }
        assertEquals(emptyMap<String, Any>(), brought.filterKeys { it != "" })
        val before = all()
        assertEquals("the folders of its name say nothing", Triple(3, 0, false), bring(zip("../../5.trip" to good, "/etc/6.trip" to good, "copy/of/mine/7.trip" to good, "7.trip" to good)))
        assertEquals(setOf("5.trip", "6.trip", "7.trip"), brought.keys)
        assertEquals("and nothing went anywhere else", before.keys + brought.keys.map { "another phone/trips/$it" }, all().keys)
    }

    @Test
    fun `the numbers that a file says of itself are not believed`() {
        val good = bytesOf(store.ids().first())
        val said = TripFormat.header(TripHeader(-180, -180, TripTotals(meters = 999_999, topCms = -5), covered = good.size - 64))
        assertEquals(Triple(1, 0, false), bring(zip("5.trip" to said + good.drop(64))))
        assertEquals(store.entries().first().totals, new.entries().single().totals)
    }

    @Test
    fun `a name and a note longer than can be typed, as those of trips made one, come back whole`() {
        val good = bytesOf(store.ids().first())
        val long = TripNote("n".repeat(500), "t".repeat(5_000))
        assertEquals(Triple(1, 0, false), bring(zip("5.note" to long.content().toByteArray(), "5.trip" to good)))
        assertEquals(long, new.entries().single().note)
    }

    @Test
    fun `one whose top cannot be read is whole again, with the hours that its records have, or else those of this phone`() {
        val here = TripStore(File(folder.root, "here")) { 330 }
        val changed = bytesOf(store.ids().first())
        files.turnOn().ride(60).turnOff()
        val same = bytesOf(store.ids().first())
        fun bare(bytes: ByteArray, size: Int) = bytes.copyOf().also { all -> repeat(size) { all[it] = 7 } }
        assertEquals(Triple(3, 0, false), bring(zip("5.trip" to bare(changed, 64), "6.trip" to bare(same, 64), "7.trip" to bare(same, 64 + 20)), to = here))
        assertEquals(listOf(330 to 330, 0 to 0, -60 to 0), here.entries().map { it.startOffsetMin to it.endOffsetMin })
        assertTrue(here.ids().all(here::isSettled))
    }

    @Test
    fun `two copies read at once do not meet at one file`() {
        val copy = copy()
        repeat(20) {
            val all = List(4) { CompletableFuture.supplyAsync { bring(copy) } }.map { it.get() }
            assertEquals("each trip is brought by one of them, and is there for the others", Triple(3, 9, false), Triple(all.sumOf { it.first }, all.sumOf { it.second }, all.any { it.third }))
            assertEquals(trips, brought)
            new.eraseAll()
        }
    }

    @Test
    fun `all erased while a copy comes back, no trip comes after it`() {
        val copy = copy()
        for (at in 0..4) {
            var entry = 0
            val back = TripCopy(new) { if (entry++ == at) assertTrue(new.eraseAll()) }.read({ ByteArrayInputStream(copy) })
            assertEquals("erased before the entry $at", emptySet<String>(), brought.keys)
            assertTrue("and it is not said that all came back", back.lacking)
        }
        repeat(40) { round ->
            val begun = CountDownLatch(1)
            val back = CompletableFuture.supplyAsync { TripCopy(new) { begun.countDown() }.read({ ByteArrayInputStream(copy) }) }
            begun.await()
            Thread.sleep(0, round * 20_000)
            assertTrue(new.eraseAll())
            back.get()
            assertEquals("whatever the moment", emptySet<String>(), brought.keys)
        }
        assertEquals("and the next copy is another matter", Triple(3, 0, false), bring(copy))
    }

    @Test
    fun `one erased, or joined to another, while a copy comes back stays so`() {
        val copy = copy()
        bring(copy)
        val (last, middle, first) = new.ids()
        fun during(at: Int, what: () -> Unit): TripsBack {
            var entry = 0
            return TripCopy(new) { if (entry++ == at) what() }.read({ ByteArrayInputStream(copy) })
        }
        val joined = during(0) { assertTrue(TripEditor(new, null).edit(TripEdit.Join(first, middle))) }
        assertEquals(listOf(last, first), new.ids())
        assertEquals("they were here when it began", Triple(0, 3, false), Triple(joined.added, joined.had, joined.lacking))
        during(0) { assertTrue(new.erase(last)) }
        assertFalse(last in new.ids())
        new.eraseAll()
        val erased = during(4) { assertTrue(new.erase(last)) }
        assertEquals("one that had just come back too", listOf(middle, first), new.ids())
        assertEquals(3, erased.added)
        assertEquals("asked for again, they come", Triple(1, 2, false), bring(copy))
    }

    @Test
    fun `a copy cut in the middle brings what is whole in it, and that some is lacking is said`() {
        val copy = copy()
        val seen = HashSet<Int>()
        // What comes after the trips, the file of all, is not needed to bring them.
        val own = copy.toString(Charsets.ISO_8859_1).indexOf(TOGETHER) - 30
        for (size in listOf(own / 4, own / 2, own * 3 / 4)) {
            val (added, had, lacking) = bring(copy.copyOf(size))
            assertTrue("$size", lacking && had == 0 && added in 0..2)
            assertTrue(brought.all { (name, bytes) -> trips[name] == bytes })
            seen += added
            new.eraseAll()
        }
        assertTrue("$seen", seen.size > 1)
    }

    @Test
    fun `once two trips are joined or one separated while the copy is made, no copy is made`() {
        val (last, middle, first) = store.ids()
        fun during(at: Int, what: TripEdit) {
            var entry = 0
            var edited = false
            val made = runCatching { TripCopy(store) { if (entry++ == at) edited = TripEditor(store, null).edit(what) }.write(ByteArrayOutputStream()) }
            assertTrue("$what was done", edited)
            assertTrue("$what before the entry $at", made.isFailure)
        }
        // The second is in the copy already, and would be in it again with the first.
        during(2, TripEdit.Join(first, middle))
        during(0, TripEdit.Separate(first, fromStart = true))
        during(1, TripEdit.Join(middle, last))
        during(1, TripEdit.Separate(middle, fromStart = true))
        assertEquals("the next one has them all", Triple(store.ids().size, 0, false), bring(copy()))
        assertEquals(trips, brought)
    }

    @Test
    fun `it stops where there is no more room, with what was brought until then whole`() {
        var left = 4
        val back = TripCopy(new) { if (left-- == 0) throw IOException() }.read({ ByteArrayInputStream(copy()) })
        assertEquals("the last one, its note, and the one before it", Triple(2, 0, true), Triple(back.added, back.had, back.lacking))
        assertEquals(store.entries().take(2), new.entries())
        left = 1
        assertTrue("nor is a copy made that nobody waits for", runCatching { TripCopy(store) { if (left-- == 0) throw IOException() }.write(ByteArrayOutputStream()) }.exceptionOrNull() is IOException)
        // It stops at the next trip, and not only at the file of all of them, when every trip has been written.
        left = 1
        val out = ByteArrayOutputStream()
        runCatching { TripCopy(store) { if (left-- == 0) throw IOException() }.write(out) }
        val names = ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip -> generateSequence { zip.nextEntry }.map { it.name }.toList() }
        assertEquals("$names", 1, names.count { it.endsWith(".trip") })
    }

    /** The ids of the trips that have a name or a note here, and are on the other phone without it. */
    private fun unnamed(): List<Long> {
        val there = TripStore(File(folder.root, "another phone/trips")) { 0 }.entries().associate { it.id to it.note }
        return store.entries().filter { !it.note.isEmpty && there[it.id]?.isEmpty == true }.map { it.id }
    }

    @Test
    fun `ended by the phone at any moment, no trip was brought without its name and its note, which no other copy would give it`() {
        val copy = copy()
        var seen = 0
        TripCopy(new) {
            assertEquals("before the entry ${seen++}", emptyList<Long>(), unnamed())
        }.read({ ByteArrayInputStream(copy) }).run { assertEquals(3 to false, added to lacking) }
        assertEquals("three trips, their GPX files, two notes and the file of all", 9, seen)
        for (size in 0..copy.size step 7) {
            new.eraseAll()
            bring(copy.copyOf(size))
            assertEquals("the file ends after $size bytes", emptyList<Long>(), unnamed())
        }
    }

    @Test
    fun `one whose name cannot be written waits for the next time, and leaves no name behind when it cannot be itself`() {
        val (last, middle, first) = store.ids()
        val copy = copy()
        for (name in listOf("$first.note.new", "$first.trip.new")) {
            val stuck = File(folder.root, "another phone/trips/$name").apply { mkdirs() }
            File(stuck, "inside").writeText("x")
            assertEquals(name, Triple(2, 0, true), bring(copy))
            stuck.deleteRecursively()
            assertEquals(name, setOf("$last.note", "$last.trip", "$middle.trip"), brought.keys)
            assertEquals("and then it comes with it", Triple(1, 2, false), bring(copy))
            assertEquals(trips, brought)
            new.eraseAll()
        }
    }

    @Test
    fun `its name may come before it or after it, and one longer than any trip has is said to be lacking`() {
        val good = bytesOf(store.ids().first())
        val named = "Ida\nsol".toByteArray()
        assertEquals(Triple(2, 0, false), bring(zip("5.trip" to good, "5.note" to named, "6.note" to named, "9.note" to named, "6.trip" to good)))
        assertEquals(listOf(TripNote("Ida", "sol"), TripNote("Ida", "sol")), new.entries().map { it.note })
        assertEquals(setOf("5.trip", "5.note", "6.trip", "6.note"), brought.keys)
        new.eraseAll()
        val long = "n".repeat(1_501).toByteArray()
        assertEquals(Triple(2, 0, true), bring(zip("5.note" to long, "5.trip" to good, "6.trip" to good, "6.note" to long)))
        assertEquals("the trip is worth more than its name", setOf("5.trip", "6.trip"), brought.keys)
    }

    @Test(timeout = 20_000)
    fun `a file made to fill the phone or its memory is left at once`() {
        val good = bytesOf(store.ids().first())
        assertEquals(Triple(1, 0, true), bring(zip("5.trip" to good, "6.trip" to good + ByteArray(40 * 1024 * 1024), "7.trip" to good)))
        assertEquals(setOf("5.trip"), brought.keys)
    }

    @Test(timeout = 20_000)
    fun `no more is read than a copy may have in all, whatever the files are, and what came until then stays`() {
        val copy = copy()
        val sizes = ZipInputStream(ByteArrayInputStream(copy)).use { zip -> generateSequence { zip.nextEntry }.map { it.name to zip.readBytes().size }.toList() }
        val whole = sizes.sumOf { it.second }.toLong()
        assertEquals(Triple(3, 0, false), bring(copy, most = TripCopy.Most(files = 9, bytes = whole)))
        new.eraseAll()
        assertEquals("the last trip is the seventh file", Triple(2, 0, true), bring(copy, most = TripCopy.Most(files = 6)))
        new.eraseAll()
        val before = sizes.take(sizes.indexOfFirst { it.first == "reau/${store.ids().last()}.trip" } + 1).sumOf { it.second }.toLong()
        assertEquals("nor does it come by halves", Triple(2, 0, true), bring(copy, most = TripCopy.Most(bytes = before - 1)))
        assertEquals(store.entries().take(2), new.entries())
        new.eraseAll()
        val good = bytesOf(store.ids().first())
        val passed = zip("5.trip" to good, "film.mp4" to ByteArray(30 * 1024 * 1024), "6.trip" to good)
        assertTrue("${passed.size} bytes with thirty megabytes in them", passed.size < 200_000)
        assertEquals("what is passed over counts too", Triple(1, 0, true), bring(passed, most = TripCopy.Most(bytes = 20L * 1024 * 1024)))
        assertEquals(setOf("5.trip"), brought.keys)
        assertEquals("and with room for it does no harm", Triple(1, 1, false), bring(passed))
    }

    @Test
    fun `the names of trips that do not come fill no memory, and the ones of trips that do are not counted for long`() {
        val good = bytesOf(store.ids().first())
        val note = ("n".repeat(100) + "\n" + "t".repeat(800)).toByteArray()
        val few = TripCopy.Most(waiting = 10_000)
        val alone = (1..50).map { "$it.note" to note }.toTypedArray()
        assertEquals(Triple(1, 0, true), bring(zip("100.trip" to good, *alone, "101.trip" to good), most = few))
        assertEquals(setOf("100.trip"), brought.keys)
        val small = (1..500).map { "$it.note" to "n".toByteArray() }.toTypedArray()
        assertEquals("each takes more than its letters", Triple(0, 0, true), bring(zip(*small, "101.trip" to good), most = few))
        val each = (1..50).flatMap { listOf("$it.note" to note, "$it.trip" to good) }.toTypedArray()
        assertEquals(Triple(50, 0, false), bring(zip(*each), most = few))
        assertEquals("also with the trips here already", Triple(0, 50, false), bring(zip(*each), most = few))
        val again = (1..50).map { "200.note" to note }
        assertEquals("the same trip's name again takes the place of the one before", Triple(1, 0, false), bring(twice(again + ("200.trip" to good)), most = few))
        assertTrue(new.entries().all { it.id == 100L || it.note.text.length == 800 })
    }

    /** A zip with files of the same name, which Java makes none of: they are written with names of the same length, changed afterwards. */
    private fun twice(files: List<Pair<String, ByteArray>>): ByteArray {
        val made = zip(*files.mapIndexed { i, (name, bytes) -> name.replace("200", "${300 + i}") to bytes }.toTypedArray())
        var text = made.toString(Charsets.ISO_8859_1)
        for (i in files.indices) text = text.replace("${300 + i}.", "200.")
        return text.toByteArray(Charsets.ISO_8859_1)
    }

    @Test
    fun `ten years of riding all day long fit in a copy more than twice over`() {
        val most = TripCopy.Most()
        val days = 3_650L
        assertTrue("sixteen trips a day, each with a note", most.files > 2 * days * 16 * 2)
        assertTrue("twelve hours a day with a point each second, its file and twice its text of some 110 bytes", most.bytes > 2 * days * 12 * 3_600 * (TripFormat.RECORD_BYTES + 2 * 110))
        assertTrue("and a zip made again elsewhere may have all the notes first", most.waiting > days * 16 * (100 + 100))
    }

    @Test
    fun `any bytes changed in it stop nothing and touch no trip that is here`() {
        val random = Seeded.random(11)
        val copy = copy()
        val was = trips
        repeat(300) {
            val bytes = copy.copyOf().also { all -> repeat(1 + random.nextInt(6)) { all[random.nextInt(all.size)] = random.nextInt().toByte() } }
            bring(bytes, to = store)
            assertEquals(was, trips.filterKeys { it in was })
            bring(bytes)
            new.entries().forEach { new.read(it.id) }
            new.eraseAll()
        }
    }

    @Test
    fun `a trip brought from the other phone in time goes on with the ride`() {
        files.turnOn().ride(60).turnOff()
        val copy = copy()
        val there = TripFiles(File(folder.root, "another phone/trips"), files.clock)
        bring(copy, to = there.store)
        val was = brought
        files.clock.pass(300_000)
        there.turnOn()
        assertEquals("REau turned on changes none of them", was, brought)
        there.ride(60).turnOff()
        assertEquals(4, there.store.entries().size)
        assertEquals(59_000 + 301_000 + 59_000, there.store.entries().first().totals.totalMs)
    }

    @Test
    fun `the zip has a GPX file of each trip, and REau's own part beside them, each as its own file is`() {
        val files = unzip(copy())
        val (last, middle, first) = store.ids()
        val own = files.keys.filter { it.startsWith("reau/") }
        assertEquals(listOf("reau/$last.note", "reau/$last.trip", "reau/$middle.trip", "reau/$first.note", "reau/$first.trip"), own)
        assertTrue(own.all { files.getValue(it).contentEquals(File(files().dir, it.removePrefix("reau/")).readBytes()) })
        val gpx = files.filterKeys { it !in own && it != TOGETHER }
        assertEquals(3, gpx.size)
        assertTrue(gpx.keys.toString(), gpx.keys.all { '/' !in it && it.endsWith(".gpx") })
        assertEquals(1, gpx.keys.count { it.startsWith("Volta da serra 20") })
        for (file in gpx.values) assertEquals("one trip in each", 1, Regex("<trk>").findAll(file.decodeToString()).count())
        assertFalse("no note goes to another app", gpx.values.any { "Posto fechado" in it.decodeToString() })
    }

    private fun files() = files

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> = ZipInputStream(ByteArrayInputStream(bytes)).use { zip -> generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes() } }

    @Test
    fun `a copy of before, with REau's files alone at its top, is read as it always was`() {
        val old = zip(*unzip(copy()).filterKeys { it.startsWith("reau/") }.map { (name, bytes) -> name.removePrefix("reau/") to bytes }.toTypedArray())
        assertEquals(Triple(3, 0, false), bring(old))
        assertEquals(trips, brought)
    }

    @Test
    fun `a zip with GPX files alone, or one GPX file, brings the trips, and none that is here`() {
        val gpx = unzip(copy()).filterKeys { it.endsWith(".gpx") && it != TOGETHER }
        val alone = zip(*gpx.map { it.key to it.value }.toTypedArray())
        assertEquals(Triple(3, 0, false), bring(alone))
        assertEquals(store.ids(), new.ids())
        assertEquals(store.entries().map { it.note.name }, new.entries().map { it.note.name })
        assertEquals(store.entries().map { it.totals.totalMs }, new.entries().map { it.totals.totalMs })
        assertEquals("twice changes nothing", Triple(0, 3, false), bring(alone))
        assertEquals("nor where they were recorded", Triple(0, 3, false), bring(alone, to = store))
        new.eraseAll()
        val (name, file) = gpx.entries.first().toPair()
        assertEquals(name, Triple(1, 0, false), bring(file))
        assertEquals(Triple(0, 1, false), bring(file))
        assertEquals("the whole one of the copy takes the place of the one from a GPX file", Triple(3, 0, false), bring(copy()))
        assertEquals(trips, brought)
    }

    @Test
    fun `what was shared, with its ends hidden, is not a second trip beside the whole one`() {
        files.turnOn().ride(600).turnOff()
        val whole = store.entries().first()
        val shared = ByteArrayOutputStream().also { TripExport(store, meters = 500).writeZip(listOf(whole), it) }.toByteArray()
        val before = all()
        assertEquals(Triple(0, 1, false), bring(shared, to = store))
        assertEquals(before.keys.filterNot { it.endsWith(".cut") }, all().keys.filterNot { it.endsWith(".cut") })
    }

    @Test
    fun `one GPX file of a zip that cannot be read does not stop the others`() {
        val gpx = unzip(copy()).filterKeys { it.endsWith(".gpx") && it != TOGETHER }.map { it.key to it.value }
        val bad = "bad.gpx" to "<!DOCTYPE gpx [<!ENTITY a \"b\">]><gpx/>".toByteArray()
        assertEquals(Triple(3, 0, true), bring(zip(gpx[0], bad, gpx[1], gpx[2])))
    }

    private fun back(bytes: ByteArray, to: TripStore = new, most: TripCopy.Most = TripCopy.Most()) = TripCopy(to).read({ ByteArrayInputStream(bytes) }, most)

    /** A phone with one ride of 3 km, and what it shares of it with [meters] hidden at each end. */
    private fun longRide(): TripStore = TripFiles(File(folder.root, "long/trips")).also { it.turnOn().ride(200).turnOff() }.store

    private fun shared(from: TripStore, meters: Int) = ByteArrayOutputStream().also { TripExport(from, meters).writeZip(from.entries(), it) }.toByteArray()

    private fun whole(from: TripStore) = ByteArrayOutputStream().also { TripCopy(from).write(it) }.toByteArray()

    private fun thirdPhone() = TripStore(File(folder.root, "third/trips")) { 0 }

    @Test
    fun `the whole trip of a copy takes the place of the shared part of it, and a part never takes the place of the whole`() {
        val from = longRide()
        val id = from.ids().single()
        val part = shared(from, 500)
        val copy = whole(from)
        assertEquals(Triple(1, 0, false), bring(part))
        val first = new.ids().single()
        assertTrue("it is a part", first > id && new.entries().single().totals.meters < from.entries().single().totals.meters)
        assertEquals(Triple(1, 0, false), bring(copy))
        assertEquals(listOf(id), new.ids())
        assertTrue(from.fileOf(id).readBytes().contentEquals(new.fileOf(id).readBytes()))
        assertTrue("what the copy hides is hidden here", new.cuts.of(id).isNotEmpty())
        assertEquals(from.cuts.of(id), new.cuts.of(id))
        assertEquals(null, new.partials.of(id))
        assertEquals(null, new.partials.of(first))
        assertEquals(Triple(0, 1, false), bring(copy))
        assertEquals(Triple(0, 1, false), bring(part))
    }

    @Test
    fun `a whole trip that is from a GPX file takes the place of a part with more than half hidden`() {
        val from = longRide()
        val id = from.ids().single()
        val part = shared(from, 500)
        val gpx = shared(from, 0)
        bring(part)
        assertTrue("less than half is seen", new.entries().single().totals.totalMs < from.entries().single().totals.totalMs / 2)
        assertEquals(Triple(1, 0, false), bring(gpx))
        assertEquals(listOf(id), new.ids())
        // And the same from a copy of a phone that has it from that file.
        val there = thirdPhone()
        bring(gpx, to = there)
        val copy = whole(there)
        new.eraseAll()
        bring(part)
        assertEquals(Triple(1, 0, false), bring(copy))
        assertEquals(listOf(id), new.ids())
    }

    @Test
    fun `what the rider wrote on the part since stays, with what the copy has written`() {
        val from = longRide()
        val id = from.ids().single()
        from.notes.write(id, TripNote("Da cópia", "texto da cópia"))
        val part = shared(from, 500)
        val copy = whole(from)
        bring(part)
        bring(copy)
        assertEquals("with nothing written here, the copy's", TripNote("Da cópia", "texto da cópia"), new.entries().single().note)
        new.eraseAll()
        bring(part)
        new.notes.write(new.ids().single(), TripNote("Meu nome", "minha observação"))
        bring(copy)
        assertEquals(TripNote("Meu nome", "minha observação\ntexto da cópia"), new.entries().single().note)
        assertEquals(listOf(id), new.ids())
    }

    @Test
    fun `after the whole GPX, the copy gives the speeds and what is hidden, and a later share hides no less`() {
        val from = longRide()
        val id = from.ids().single()
        val gpx = shared(from, 0)
        shared(from, 500)
        val copy = whole(from)
        assertEquals(Triple(1, 0, false), bring(gpx))
        assertTrue(new.read(new.ids().single())!!.points.all { it.speedCms == null })
        assertEquals(Triple(1, 0, false), bring(copy))
        assertEquals(listOf(id), new.ids())
        assertTrue(new.read(id)!!.points.all { it.speedCms != null })
        assertEquals(from.cuts.of(id), new.cuts.of(id))
    }

    @Test
    fun `a trip recorded here is never replaced`() {
        val from = longRide()
        val id = from.ids().single()
        val bytes = from.fileOf(id).readBytes()
        val inside = bytes.copyOf(bytes.size - 100 * TripFormat.RECORD_BYTES)
        new.fileOf(id + 10_000).also { it.parentFile!!.mkdirs() }.writeBytes(inside)
        assertEquals(Triple(1, 0, false), bring(zip("$id.trip" to bytes)))
        assertTrue("one of this phone, in the time of the copy's", new.fileOf(id + 10_000).readBytes().contentEquals(inside))
        assertEquals(Triple(0, 1, false), bring(zip("${id + 10_000}.trip" to bytes)))
        assertTrue(new.fileOf(id + 10_000).readBytes().contentEquals(inside))
        // Also one that went the very way of the copy's, at the very times, as a second phone on the same bike.
        new.eraseAll()
        val beside = from.read(id)!!.points.filter { it.tMs >= 10_000 }.map { TripFormat.record(it.copy(tMs = it.tMs - 10_000)) }
        put(new, id + 10_000, beside.fold(bytes.copyOf(TripFormat.HEADER_BYTES)) { all, one -> all + one })
        val same = new.fileOf(id + 10_000).readBytes()
        assertEquals(Triple(1, 0, false), bring(zip("$id.trip" to bytes)))
        assertEquals(listOf(id + 10_000, id), new.ids())
        assertTrue(same.contentEquals(new.fileOf(id + 10_000).readBytes()))
    }

    /** A trip in [to] at [id] with the records that the file [of] a trip has, up to [upTo] bytes of it, [north] ten-millionths of a degree to the north. */
    private fun put(to: TripStore, id: Long, of: ByteArray, upTo: Int = of.size, north: Int = 0) {
        val points = (TripFormat.HEADER_BYTES until upTo step TripFormat.RECORD_BYTES).map { TripFormat.record(of, it)!! }
            .map { if (it is TripPoint) it.copy(latE7 = it.latE7 + north) else it }
        val records = ByteArrayOutputStream().apply { points.forEach { write(TripFormat.record(it)) } }.toByteArray()
        val sum = TripSum().apply { points.filterIsInstance<TripPoint>().forEach(::add) }
        to.fileOf(id).also { it.parentFile!!.mkdirs() }.writeBytes(TripFormat.header(TripHeader(-180, -180, sum.totals, records.size)) + records)
    }

    @Test
    fun `a trip recorded here and joined to one that came as a file is not taken away by the copy of that one`() {
        val from = longRide()
        val id = from.ids().single()
        val copy = whole(from)
        assertEquals(Triple(1, 0, false), bring(shared(from, 0)))
        val recorded = new.entries().single().endMs + 60_000
        put(new, recorded, from.fileOf(id).readBytes(), north = 1_000_000)
        assertTrue(TripEditor(new, null).edit(TripEdit.Join(id, recorded)))
        val joined = new.fileOf(id).readBytes()
        assertEquals("what is made of two is no part of a ride", null, new.partials.of(id))
        assertEquals(Triple(0, 1, false), bring(copy))
        assertTrue(joined.contentEquals(new.fileOf(id).readBytes()))
    }

    @Test
    fun `a trip that came as a file and was joined and separated is no longer a part, and a join that fails leaves it one`() {
        val from = longRide()
        val id = from.ids().single()
        val copy = whole(from)
        bring(shared(from, 0))
        val later = new.entries().single().endMs + 60_000
        put(new, later, from.fileOf(id).readBytes(), north = 1_000_000)
        // The disk takes no file for the one that the two would become.
        val inTheWay = File(new.fileOf(id).path + ".new").apply { mkdirs() }
        File(inTheWay, "inside").writeText("x")
        assertFalse(TripEditor(new, null).edit(TripEdit.Join(id, later)))
        assertTrue("as it was", new.partials.of(id) != null)
        assertTrue(inTheWay.deleteRecursively())
        assertTrue(TripEditor(new, null).edit(TripEdit.Join(id, later)))
        assertTrue(TripEditor(new, null).edit(TripEdit.Separate(id, fromStart = true)))
        assertEquals("it does not come back with its mark", listOf(null, null), new.ids().map { new.partials.of(it) })
        val apart = brought
        assertEquals(Triple(0, 1, false), bring(copy))
        assertEquals(apart, brought)
    }

    @Test
    fun `a part that goes on past the end of the trip of the copy keeps its place, also when both began at one moment`() {
        val from = longRide()
        val id = from.ids().single()
        val bytes = from.fileOf(id).readBytes()
        // It goes on where the other ends, standing: on the way of it all along, and longer in time.
        val last = from.read(id)!!.points.last()
        val stood = (1..30).map { TripFormat.record(last.copy(tMs = last.tMs + it * 1_000)) }.fold(bytes) { all, one -> all + one }
        put(new, id, stood)
        new.partials.mark(id, TripNote())
        val longer = new.fileOf(id).readBytes()
        assertEquals(Triple(0, 1, false), bring(whole(from)))
        assertTrue(longer.contentEquals(new.fileOf(id).readBytes()))
    }

    @Test
    fun `a trip of another way in the time of one of the copy stays beside it`() {
        val from = longRide()
        val id = from.ids().single()
        val bytes = from.fileOf(id).readBytes()
        val other = id + 20_000
        put(new, other, bytes, upTo = TripFormat.HEADER_BYTES + 100 * TripFormat.RECORD_BYTES, north = 10_000)
        new.partials.mark(other, TripNote())
        val was = new.fileOf(other).readBytes()
        assertEquals(Triple(1, 0, false), bring(whole(from)))
        assertEquals(listOf(other, id), new.ids())
        assertTrue(was.contentEquals(new.fileOf(other).readBytes()))
        assertTrue(new.partials.of(other) != null)
    }

    @Test
    fun `a part has its place taken also where the trip of the copy has a point every few seconds only`() {
        val from = longRide()
        val id = from.ids().single()
        val bytes = from.fileOf(id).readBytes()
        // The same points as the trip of the copy has, two seconds after its start: each at the time that it says.
        val part = from.read(id)!!.points.filter { it.tMs in 2_000..90_000 }.map { TripFormat.record(it.copy(tMs = it.tMs - 2_000)) }
        put(new, id + 2_000, part.fold(bytes.copyOf(TripFormat.HEADER_BYTES)) { all, one -> all + one })
        new.partials.mark(id + 2_000, TripNote())
        val every = from.read(id)!!.points.filterIndexed { i, _ -> i % 5 == 0 }.map { TripFormat.record(it) }
        from.fileOf(id).writeBytes(every.fold(bytes.copyOf(TripFormat.HEADER_BYTES)) { all, one -> all + one })
        assertEquals(Triple(1, 0, false), bring(whole(from)))
        assertEquals(listOf(id), new.ids())
    }

    @Test
    fun `a mark left with no trip, by REau ended before the trip was written, goes when the trip comes whole`() {
        val from = longRide()
        val id = from.ids().single()
        new.partials.mark(id, TripNote("", "de antes"))
        assertEquals(Triple(1, 0, false), bring(whole(from)))
        assertEquals(null, new.partials.of(id))
    }

    @Test
    fun `a part that a copy brings as a part stays out of a phone that has the whole trip`() {
        val from = longRide()
        bring(shared(from, 500))
        assertTrue("it is another one by its start", new.ids().single() != from.ids().single())
        val was = from.ids()
        assertEquals(Triple(0, 1, false), bring(whole(new), to = from))
        assertEquals(was, from.ids())
    }

    @Test
    fun `a part goes on to the next phone as a part, and there too the whole one takes its place`() {
        val from = longRide()
        val part = shared(from, 500)
        val copy = whole(from)
        bring(part)
        val there = thirdPhone()
        assertEquals(Triple(1, 0, false), bring(whole(new), to = there))
        assertTrue(there.partials.of(there.ids().single()) != null)
        assertEquals(Triple(1, 0, false), bring(copy, to = there))
        assertEquals(from.ids(), there.ids())
    }

    @Test
    fun `erasing a part, or all, leaves no mark of it, and the mark takes room`() {
        bring(shared(longRide(), 500))
        val id = new.ids().single()
        assertTrue(new.bytes() > new.fileOf(id).length() + new.notes.bytes() + new.cuts.bytes())
        assertTrue(new.erase(id))
        assertEquals(emptyMap<String, Any>(), brought)
        bring(shared(longRide(), 500))
        assertTrue(new.eraseAll())
        assertEquals(emptyMap<String, Any>(), brought)
    }

    @Test
    fun `a copy cut short, even between two entries, is said to be damaged and not to have no trips`() {
        val copy = copy()
        val text = copy.toString(Charsets.ISO_8859_1)
        val second = text.indexOf("PK\u0003\u0004", 4)
        for (size in listOf(10, second)) {
            val back = back(copy.copyOf(size))
            assertEquals("$size", Triple(0, true, TripsLack.BROKEN), Triple(back.added, back.lacking, back.why))
            new.eraseAll()
        }
        assertEquals(TripsLack.BROKEN, back(ByteArray(900) { 3 }).why)
    }

    @Test
    fun `why nothing came is told apart`() {
        val good = bytesOf(store.ids().first())
        val newer = good.copyOf().also {
            it[4] = 2
            java.nio.ByteBuffer.wrap(it).putInt(60, java.util.zip.CRC32().apply { update(it, 0, 60) }.value.toInt())
        }
        assertEquals(TripsLack.NEWER, back(zip("5.trip" to newer)).why)
        assertEquals(TripsLack.SHORT, back(zip("5.trip" to good.copyOf(64 + 6 * 20))).why)
        assertEquals(TripsLack.BROKEN, back(zip("5.trip" to ByteArray(0))).why)
        assertEquals(TripsLack.LIMIT, back(copy(), most = TripCopy.Most(files = 0)).why)
        assertEquals(TripsLack.LIMIT, back(copy(), most = TripCopy.Most(waiting = 1)).why)
        assertEquals(TripsLack.ROOM, TripCopy(new) { throw IOException() }.read({ ByteArrayInputStream(copy()) }).why)
        File(folder.root, "another phone/trips/5.trip.new").apply { mkdirs() }.also { File(it, "inside").writeText("x") }
        assertEquals("the disk took no file", TripsLack.ROOM, back(zip("5.trip" to good)).why)
        assertEquals("the reason to say first", TripsLack.NEWER, back(zip("6.trip" to good.copyOf(64), "7.trip" to newer)).why)
    }

    @Test
    fun `what a Mac puts beside each file of a zip is passed over`() {
        val gpx = ZipInputStream(ByteArrayInputStream(shared(longRide(), 0))).use { it.nextEntry; it.readBytes() }
        val junk = ByteArray(200) { 7 }
        val back = back(zip("__MACOSX/a.gpx" to junk, "__MACOSX/x/b.gpx" to junk, "trips/._a.gpx" to junk, "trips/a.gpx" to gpx))
        assertEquals(Triple(1, 0, false), Triple(back.added, back.had, back.lacking))
    }

    @Test(timeout = 20_000)
    fun `a zip that unpacks to far more than it has is left, and a copy is not`() {
        val good = bytesOf(store.ids().first())
        val tight = TripCopy.Most(free = 64 * 1024)
        val bomb = zip("5.trip" to good, "film.mp4" to ByteArray(30 * 1024 * 1024), "6.trip" to good)
        assertEquals(TripsLack.LIMIT, back(bomb, most = tight).why)
        assertEquals(setOf("5.trip"), brought.keys)
        new.eraseAll()
        assertEquals(Triple(3, 0, false), bring(copy(), most = tight))
    }

    @Test
    fun `the copy counts each trip up to the last`() {
        val counted = ArrayList<Int>()
        TripCopy(store).write(ByteArrayOutputStream()) { counted += it }
        assertEquals("each trip is gone through for its own file and for the one of all", listOf(0, 1, 1, 2, 2, 3), counted)
    }

    private fun tracksOf(gpx: ByteArray): List<String> = Regex("<name>(.*?)</name>").findAll(gpx.decodeToString()).map { it.groupValues[1] }.toList()

    private fun placesOf(gpx: ByteArray): List<String> = Regex("""<trkpt lat="[^"]*" lon="[^"]*">""").findAll(gpx.decodeToString()).map { it.value }.toList()

    @Test
    fun `beside a file of each trip there is one of all, a track each by date, marked, and none with one trip`() {
        val names = store.entries().asReversed().map { it.note.name }
        for ((what, bytes) in listOf("saved" to copy(), "shared" to shared(store, 0))) {
            val files = unzip(bytes)
            val all = files.getValue(TOGETHER)
            assertTrue(what, TripGpx.TOGETHER in all.decodeToString())
            assertEquals(what, 3, Regex("<trk>").findAll(all.decodeToString()).count())
            val apart = files.filterKeys { it.endsWith(".gpx") && it != TOGETHER }.values.flatMap(::tracksOf)
            // In a copy each file is in the order of the list, the newest first; all together go by date.
            assertEquals(what, if (what == "saved") apart.asReversed() else apart, tracksOf(all))
            assertTrue(what, tracksOf(all).first().startsWith(names.first()))
            assertFalse(what, "<desc>" in all.decodeToString() || "Chuva" in all.decodeToString())
        }
        assertEquals("first in what is shared", TOGETHER, unzip(shared(store, 0)).keys.first())
        assertEquals("after what brings the trips back in a copy", TOGETHER, unzip(copy()).keys.last())
        val one = longRide()
        for (bytes in listOf(whole(one), shared(one, 0))) assertEquals(1, unzip(bytes).keys.count { it.endsWith(".gpx") })
    }

    @Test
    fun `it is called in the language of the app, and no trip has its name`() {
        store.notes.write(store.ids().first(), TripNote("Todos os trajetos"))
        val out = ByteArrayOutputStream().also { TripCopy(store).write(it, "Todos os trajetos") }.toByteArray()
        val names = unzip(out).keys.filter { it.endsWith(".gpx") }
        assertEquals(4, names.toSet().size)
        assertTrue("Todos os trajetos.gpx" in names)
    }

    @Test
    fun `the file of all that is shared has no place that the others hide`() {
        val from = TripFiles(File(folder.root, "long/trips"))
        repeat(3) {
            from.turnOn().ride(200).turnOff()
            from.clock.pass(2 * TripRules.PAUSE_MS)
        }
        val files = unzip(shared(from.store, 500))
        val apart = files.filterKeys { it != TOGETHER }.values.flatMap(::placesOf)
        assertTrue(apart.isNotEmpty() && apart.size < unzip(shared(thirdPhone().also { to -> bring(whole(from.store), to = to) }, 0)).getValue(TOGETHER).let(::placesOf).size)
        assertEquals(apart, placesOf(files.getValue(TOGETHER)))
    }

    @Test
    fun `restored, a zip brings no trip twice for the file of all, and that file alone brings them all`() {
        val files = unzip(shared(store, 0))
        val all = files.getValue(TOGETHER)
        fun gpxs(vararg extra: Pair<String, ByteArray>) = zip(*(files.map { it.key to it.value } + extra).toTypedArray())
        var back = back(gpxs())
        assertEquals("passed over: not even counted as here", Triple(3, 0, false), Triple(back.added, back.had, back.lacking))
        new.eraseAll()
        back = back(zip("x.gpx" to all))
        assertEquals("alone in a zip", Triple(3, 0, false), Triple(back.added, back.had, back.lacking))
        assertEquals(store.entries().map { it.note.name }, new.entries().map { it.note.name })
        new.eraseAll()
        assertEquals("alone", Triple(3, 0, false), bring(all))
        new.eraseAll()
        val unmarked = all.decodeToString().replace(TripGpx.TOGETHER, "x").toByteArray()
        back = back(zip(*(listOf(TOGETHER to unmarked) + files.filterKeys { it != TOGETHER }.map { it.key to it.value }).toTypedArray()))
        assertEquals("packed again with no mark, the times tell", Triple(3, 3, false), Triple(back.added, back.had, back.lacking))
        new.eraseAll()
        assertEquals("and a copy saved has its own part", Triple(3, 0, false), bring(copy()))
    }

    private companion object {
        const val TOGETHER = "All trips.gpx"
    }
}
