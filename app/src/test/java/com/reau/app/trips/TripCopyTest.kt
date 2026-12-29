package com.reau.app.trips

import com.reau.app.fuzz.Seeded
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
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

    private fun bring(bytes: ByteArray, to: TripStore = new) = TripCopy(to).read(ByteArrayInputStream(bytes)).run { Triple(added, had, lacking) }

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
    fun `brought twice, it changes nothing, and what is here stays as it is`() {
        val copy = copy()
        bring(copy)
        val (last, middle, first) = new.ids()
        new.notes.write(first, TripNote("Outro nome"))
        TripEditor(new, null).edit(TripEdit.Cut(middle, 40_000))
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
            assertEquals(what, Triple(0, 0, false), bring(bytes))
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
    fun `a name and a note longer than can be typed, as those of trips made one, come back whole, and none longer than any trip has`() {
        val good = bytesOf(store.ids().first())
        val long = TripNote("n".repeat(500), "t".repeat(5_000))
        assertEquals(Triple(1, 0, false), bring(zip("5.note" to long.content().toByteArray(), "5.trip" to good)))
        assertEquals(long, new.entries().single().note)
        new.eraseAll()
        bring(zip("5.note" to ("n".repeat(1_501)).toByteArray(), "5.trip" to good))
        assertEquals(TripNote(), new.entries().single().note)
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
    fun `a copy cut in the middle brings what is whole in it, and that some is lacking is said`() {
        val copy = copy()
        val seen = HashSet<Int>()
        for (size in listOf(copy.size / 4, copy.size / 2, copy.size * 3 / 4)) {
            val (added, had, lacking) = bring(copy.copyOf(size))
            assertTrue("$size", lacking && had == 0 && added in 0..2)
            assertTrue(brought.all { (name, bytes) -> trips[name] == bytes })
            seen += added
            new.eraseAll()
        }
        assertTrue("$seen", seen.size > 1)
    }

    @Test
    fun `it stops where there is no more room, with what was brought until then whole`() {
        var left = 3
        val back = TripCopy(new) { if (left-- == 0) throw IOException() }.read(ByteArrayInputStream(copy()))
        assertEquals("the last one, its note, and the one before it", Triple(2, 0, true), Triple(back.added, back.had, back.lacking))
        assertEquals(store.entries().take(2), new.entries())
        left = 1
        assertTrue("nor is a copy made that nobody waits for", runCatching { TripCopy(store) { if (left-- == 0) throw IOException() }.write(ByteArrayOutputStream()) }.exceptionOrNull() is IOException)
    }

    @Test(timeout = 20_000)
    fun `a file made to fill the phone or its memory is left at once`() {
        val good = bytesOf(store.ids().first())
        assertEquals(Triple(1, 0, true), bring(zip("5.trip" to good, "6.trip" to good + ByteArray(40 * 1024 * 1024), "7.trip" to good)))
        assertEquals(setOf("5.trip"), brought.keys)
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
    fun `the zip has the trips and nothing else, each as its own file is`() {
        val names = ZipInputStream(ByteArrayInputStream(copy())).use { zip -> generateSequence { zip.nextEntry }.map { it.name }.toList() }
        val (last, middle, first) = store.ids()
        assertEquals(listOf("$last.trip", "$last.note", "$middle.trip", "$first.trip", "$first.note"), names)
    }
}
