package com.reau.app.trips

import com.reau.app.bikes.Bike
import com.reau.app.bikes.BikeBook
import com.reau.app.bikes.BikePrint
import com.reau.app.bikes.connectedDash
import com.reau.app.bikes.forget
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.settings.PanelType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Of which motorcycle each trip and each place is. */
class TripBikesTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var rig: TripRig
    private val store get() = rig.store
    private val book = BikeBook(FakePrefs())

    @Before
    fun setUp() {
        rig = TripRig(File(folder.root, "trips"))
        store.book = book
        book.connectedDash("RE_ZZ99_000111", 1)
        book.connectedDash("RE_ZZ99_000222", 2)
    }

    private val bikes get() = rig.trips.map { it.bike }

    private fun later() = rig.apply { clock.pass(2 * TripRules.PAUSE_MS) }

    private fun ride(bike: Int?) {
        rig.phone.bike = bike
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        later()
    }

    @Test
    fun `each trip is of the motorcycle connected, and its file does not change for it`() {
        ride(1)
        ride(2)
        assertEquals(listOf(2, 1), bikes)
        val id = store.ids().first()
        assertEquals("2", File(rig.dir, "$id.bike").readText())
        assertNotNull(store.read(id))
    }

    @Test
    fun `a trip begun before the motorcycle is known is given it once it is`() {
        rig.phone.bike = null
        rig.turnOn(TripRig.DASH).ride(30)
        assertEquals(listOf(null), bikes)
        rig.phone.bike = 1
        rig.ride(30).turnOff()
        assertEquals(listOf(1), bikes)
    }

    @Test
    fun `another motorcycle in the same recording begins another trip`() {
        rig.phone.bike = 1
        rig.turnOn(TripRig.DASH).ride(60)
        rig.phone.bike = 2
        rig.ride(60).turnOff()
        assertEquals(listOf(2, 1), bikes)
    }

    @Test
    fun `another motorcycle within the pause of the last trip does not go on in it`() {
        rig.phone.bike = 1
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        rig.clock.pass(60_000)
        rig.phone.bike = 2
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        assertEquals(listOf(2, 1), bikes)
    }

    @Test
    fun `a new connection that is not yet known is not taken for the motorcycle before`() {
        rig.phone.bike = 1
        rig.turnOn(TripRig.DASH).ride(60).now(TripRig.DASH_LOST).ride(2 * 360)
        rig.phone.bike = null
        later()
        rig.now(TripRig.DASH).ride(60)
        assertEquals(listOf(null, 1), bikes)
    }

    @Test
    fun `after a short gap, nothing goes to the place of the motorcycle before until it is known which is connected`() {
        rig.phone.bike = 1
        rig.turnOn(TripRig.DASH).ride(60).now(TripRig.DASH_LOST).ride(2)
        val before = store.bikeSpots.of(1).read()!!.line()
        rig.phone.bike = null
        rig.now(TripRig.DASH).ride(300).turnOff()
        assertEquals(before, store.bikeSpots.of(1).read()!!.line())
    }

    @Test
    fun `a motorcycle with no place of its own shows the one of none, when it is the only one paired here`() {
        val spot = TripParked(5, -180, 10_000_000, 20_000_000)
        store.parked.keep(spot)
        assertEquals(null, store.parkedOf(false).read())
        book.forget(2)
        book.add(Bike(0, PanelType.DASH, print = BikePrint("0".repeat(32), "0".repeat(32))))
        book.current = null
        assertEquals("the forgotten and the imported are not counted, nor shown by themselves", spot.line(), store.parkedOf(false).read()!!.line())
        store.bikeSpots.of(1).keep(TripParked(9, -180, 10_000_000, 20_000_000))
        assertEquals(9L, store.parkedOf(false).read()!!.atMs)
    }

    @Test
    fun `each motorcycle has its place, and one connecting does not touch the other's`() {
        ride(1)
        val first = store.bikeSpots.of(1).read()!!
        ride(2)
        assertEquals(first.line(), store.bikeSpots.of(1).read()!!.line())
        assertNotNull(store.bikeSpots.of(2).read())
        assertNull(store.parked.read())
        assertTrue(store.anyParked())
        book.current = 1
        assertEquals(first.line(), store.parkedOf(false).read()!!.line())
        assertTrue(store.forgetParked())
        assertFalse(store.anyParked())
    }

    @Test
    fun `a motorcycle known a moment after the link does not cost the other one its place`() {
        ride(1)
        val first = store.bikeSpots.of(1).read()!!.line()
        rig.phone.bike = null
        rig.turnOn(TripRig.DASH).ride(2)
        rig.phone.bike = 2
        rig.ride(60).turnOff()
        assertEquals(first, store.bikeSpots.of(1).read()!!.line())
        assertNotNull(store.bikeSpots.of(2).read())
        assertNull("what was written before it was known is gone", store.parked.read())
    }

    @Test
    fun `erasing a trip takes its motorcycle with it, and the place of that trip alone`() {
        ride(1)
        ride(2)
        val (second, first) = store.ids()
        assertTrue(store.eraseAsked(second))
        assertFalse(File(rig.dir, "$second.bike").exists())
        assertNull(store.bikeSpots.of(2).read())
        assertNotNull(store.bikeSpots.of(1).read())
        assertTrue(store.eraseAsked(null))
        assertFalse(File(rig.dir, "$first.bike").exists())
        assertFalse(store.anyParked())
    }

    @Test
    fun `only trips of one motorcycle, or one of none with one, are made one, and separated they are as before`() {
        ride(1)
        ride(2)
        ride(null)
        val (none, two, one) = store.entries().map { it.id }
        val editor = TripEditor(store, null)
        assertFalse(editor.edit(TripEdit.Join(one, two)))
        assertFalse(TripEditor.canJoin(store.entry(one), store.entry(two)))
        assertTrue(editor.edit(TripEdit.Join(two, none)))
        assertEquals(2, store.entry(two)!!.bike)
        assertTrue(editor.edit(TripEdit.Separate(two, fromStart = true)))
        assertEquals(2, store.entry(two)!!.bike)
        assertNull(store.entry(none)!!.bike)
    }

    @Test
    fun `the lists are of one motorcycle, with the trips of none apart, and the rider says of which they are`() {
        ride(1)
        ride(2)
        ride(null)
        book.current = 1
        val lists = store.entriesByBike()
        assertEquals(listOf(1), lists.mine.map { it.bike })
        assertEquals(1, lists.loose.size)
        assertTrue(store.assign(lists.loose.map { it.id }, 1))
        assertEquals(2, store.entriesByBike().mine.size)
        assertTrue(store.entriesByBike().loose.isEmpty())
    }

    @Test
    fun `two motorcycles that are one hand over their trips, the pieces of the joined ones and the newest place`() {
        ride(1)
        ride(2)
        ride(2)
        val (newer, older, first) = store.ids()
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(older, newer)))
        val left = store.bikeSpots.of(2).read()!!.line()
        assertTrue(store.joinBikes(2, 1))
        assertEquals(listOf(1, 1), bikes)
        assertEquals(left, store.bikeSpots.of(1).read()!!.line())
        assertNull(store.bikeSpots.of(2).read())
        assertTrue(store.joinBikes(2, 1))
        assertEquals(left, store.bikeSpots.of(1).read()!!.line())
        assertEquals(setOf(1), store.bikes.label(older).pieces.values.toSet())
        assertNotNull(store.entry(first))
    }

    @Test
    fun `a copy brings each trip back to its motorcycle, with no name of the dash in it`() {
        ride(1)
        ride(2)
        ride(null)
        val bytes = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            generateSequence { zip.nextEntry }.forEach {
                val content = zip.readBytes().decodeToString()
                assertFalse(it.name, "RE_ZZ99" in content || "RE_ZZ99" in it.name)
            }
        }
        val other = BikeBook(FakePrefs()).apply { connectedDash("RE_ZZ99_000222", 1) }
        val phone = TripStore(File(folder.root, "other")) { 0 }.apply { book = other }
        assertEquals(3, TripCopy(phone).read({ ByteArrayInputStream(bytes) }).added)
        // The one it had already is its number 1; the other comes as number 2.
        assertEquals(listOf(null, 1, 2), phone.entries().map { it.bike })
        assertEquals(2, other.all().size)
    }

    @Test
    fun `the motorcycles of the trips that wait count to the most that may wait`() {
        ride(1)
        val bytes = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        val phone = TripStore(File(folder.root, "other")) { 0 }.apply { this.book = BikeBook(FakePrefs()) }
        val back = TripCopy(phone).read({ ByteArrayInputStream(bytes) }, TripCopy.Most(waiting = 10))
        assertEquals(TripsLack.LIMIT, back.why)
    }

    /** The copy of a phone where the second motorcycle, with two trips, was deleted, and the first one has one. */
    private fun ofOneDeleted(marked: Boolean = true): () -> ByteArrayInputStream {
        ride(1)
        ride(2)
        ride(2)
        store.ownIds().filter { store.bikes.of(it) == 2 }.forEach { store.bikes.set(it, null) }
        book.remove(2)
        book.apart = marked
        val bytes = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        return { ByteArrayInputStream(bytes) }
    }

    /** Another phone, with the motorcycles [names] and a trip, days later, for each of [trips]: of which one it says it is. */
    private fun another(vararg names: String, trips: List<Int?> = emptyList()): TripStore {
        val other = TripRig(File(folder.root, "other"), lat = 40.0)
        other.store.book = BikeBook(FakePrefs()).also { names.forEachIndexed { at, name -> it.connectedDash(name, at + 1L) } }
        other.clock.pass(100L * 24 * 3_600_000)
        for (trip in trips) {
            other.phone.bike = trip
            other.turnOn(TripRig.DASH).ride(60).turnOff()
            other.clock.pass(2 * TripRules.PAUSE_MS)
        }
        return other.store
    }

    private fun TripStore.shares() = entriesByBike().let { it.mine.size to it.loose.size }

    @Test
    fun `restored on another phone, the trips of a motorcycle that was deleted are not of the one left alone`() {
        val copy = ofOneDeleted()
        assertEquals(1 to 2, store.shares())
        val phone = another()
        assertEquals(3, TripCopy(phone).read(copy).added)
        assertEquals(1 to 2, phone.shares())
        val before = phone.ids().map { phone.bikes.label(it) }
        assertEquals(0, TripCopy(phone).read(copy).added)
        assertEquals("twice, it is the same", 1 to 2, phone.shares())
        assertEquals(before, phone.ids().map { phone.bikes.label(it) })
        assertEquals("and its own copy says it again", true, phone.book?.apart)
    }

    @Test
    fun `a copy of before, without the mark, is read as it was`() {
        val copy = ofOneDeleted(marked = false)
        val phone = another()
        assertEquals(3, TripCopy(phone).read(copy).added)
        assertEquals(3 to 0, phone.shares())
        assertEquals(false, phone.book?.apart)
    }

    @Test
    fun `restored where there is a motorcycle already, it loses none of the trips that it had, and gets none`() {
        val copy = ofOneDeleted()
        val same = another("RE_ZZ99_000111", trips = listOf(1, null, null))
        assertEquals(3 to 0, same.shares())
        val here = same.ids().toSet()
        TripCopy(same).read(copy)
        assertEquals("its three, and the one of the copy", 4 to 2, same.shares())
        assertEquals(setOf<Int?>(1), here.map { same.bikes.of(it) }.toSet())
        TripCopy(same).read(copy)
        assertEquals(4 to 2, same.shares())
        // One that the rider gives to none afterwards stays so, whatever is restored.
        same.bikes.set(here.first(), null)
        TripCopy(same).read(copy)
        assertEquals(3 to 3, same.shares())
    }

    @Test
    fun `restored where there is another motorcycle, the trips of before stay its, and with two nothing is given to any`() {
        val copy = ofOneDeleted()
        val one = another("RE_ZZ99_000999", trips = listOf(null))
        TripCopy(one).read(copy)
        assertEquals(listOf(1), one.entriesByBike().every.filter { it.id !in store.ids() }.map { it.bike })
        assertEquals(2, one.entriesByBike().loose.size)
        File(folder.root, "other").deleteRecursively()
        val two = another("RE_ZZ99_000888", "RE_ZZ99_000999", trips = listOf(null))
        TripCopy(two).read(copy)
        assertEquals(3, two.entriesByBike().loose.size)
    }

    @Test
    fun `a received trip sets nothing apart, and when that cannot be written none of them comes`() {
        val copy = ofOneDeleted()
        store.ownIds().filter { store.bikes.of(it) == null }.forEach { store.origins.mark(it, TripOrigins.RECEIVED) }
        val bytes = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        val phone = another("RE_ZZ99_000111")
        assertEquals(3, TripCopy(phone).read({ ByteArrayInputStream(bytes) }).added)
        assertEquals(false, phone.book?.apart)
        File(folder.root, "other").deleteRecursively()
        val full = another("RE_ZZ99_000111", trips = listOf(null))
        val id = full.ids().single()
        val way = File(folder.root, "other/$id.bike.new").also { it.mkdirs() }
        File(way, "in the way").writeText("x")
        val back = TripCopy(full).read(copy)
        assertEquals(1 to TripsLack.ROOM, back.added to back.why)
        assertEquals(false, full.book?.apart)
        way.deleteRecursively()
        assertEquals("the next time it does", 2, TripCopy(full).read(copy).added)
        assertEquals(2 to 2, full.shares())
    }

    /** What of each trip [other] says: of the motorcycle of the copy, of another or of none. */
    private fun TripStore.said(): List<String> = ids().map { id ->
        val bike = bikes.of(id)?.let { book?.of(it) }
        when {
            bike == null -> "none"
            bike.key.name == "RE_ZZ99_000999" -> "W"
            else -> "X"
        }
    }

    /** [marked] as a copy of before this version had it: it does not say which trips it has. */
    private fun unlisted(marked: () -> ByteArrayInputStream): () -> ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        ZipInputStream(marked()).use { from ->
            java.util.zip.ZipOutputStream(out).use { to ->
                generateSequence { from.nextEntry }.forEach { entry ->
                    to.putNextEntry(java.util.zip.ZipEntry(entry.name))
                    val bytes = from.readBytes()
                    to.write(if (entry.name == "reau/bikes") bytes.decodeToString().lines().filterNot { it.startsWith("trips ") }.joinToString("\n").toByteArray() else bytes)
                }
            }
        }
        return { ByteArrayInputStream(out.toByteArray()) }
    }

    /** The trips of [copy] that are in [keep], by their place in the copy of the newest first, with no word of any motorcycle; [gpx]: as loose GPX files. */
    private fun ofBefore(copy: () -> ByteArrayInputStream, keep: Set<Long>, gpx: Boolean): () -> ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        val kept = ids(copy).filter { it in keep }
        ZipInputStream(copy()).use { from ->
            java.util.zip.ZipOutputStream(out).use { to ->
                var of = 0L
                generateSequence { from.nextEntry }.forEach { entry ->
                    val name = entry.name.removePrefix("reau/")
                    name.substringBefore('.').toLongOrNull()?.takeIf { entry.name.startsWith("reau/") }?.let { of = it }
                    val wanted = if (gpx) entry.name.endsWith(".gpx") && of in kept else name == "$of.trip" && of in kept
                    if (wanted) {
                        to.putNextEntry(java.util.zip.ZipEntry(entry.name))
                        from.copyTo(to)
                    }
                }
            }
        }
        return { ByteArrayInputStream(out.toByteArray()) }
    }

    private fun ids(copy: () -> ByteArrayInputStream): List<Long> = ZipInputStream(copy()).use { from ->
        generateSequence { from.nextEntry }.mapNotNull { Regex("""reau/(\d+)\.trip""").matchEntire(it.name)?.groupValues?.get(1)?.toLong() }.toList()
    }

    /**
     * A phone with [name] alone and a trip of its own of none, which had of the copy all its trips but one of none, from a copy of before; then the marked copy is read, twice. What each trip is said to be of afterwards,
     * the phone's own first.
     */
    private fun afterOneOfBefore(name: String?, gpx: Boolean, listed: Boolean, missing: Int): List<String> {
        File(folder.root, "other").deleteRecursively()
        val marked = copyOfThree
        val phone = another(*listOfNotNull(name).toTypedArray(), trips = listOf(null))
        val keep = store.ids().filterIndexed { at, _ -> at != missing }.toSet()
        assertEquals(2, TripCopy(phone).read(ofBefore(marked, keep, gpx)).added)
        assertEquals("until then all are of the one alone", 3 to 0, phone.shares())
        val copy = if (listed) marked else unlisted(marked)
        TripCopy(phone).read(copy)
        val after = phone.said()
        TripCopy(phone).read(copy)
        assertEquals("read again it changes nothing", after, phone.said())
        return after
    }

    private val copyOfThree by lazy { ofOneDeleted() }

    @Test
    fun `where a copy of before was restored, a marked one leaves each trip as where it was made`() {
        for (listed in listOf(true, false)) for (gpx in listOf(false, true)) for (missing in 0..1) {
            val says = "listed $listed, gpx $gpx, missing $missing"
            assertEquals("the same one alone: $says", listOf("X", "none", "none", "X"), afterOneOfBefore("RE_ZZ99_000111", gpx, listed, missing))
            assertEquals("another one alone: $says", listOf("W", "none", "none", "X"), afterOneOfBefore("RE_ZZ99_000999", gpx, listed, missing))
        }
        assertEquals("none there: its own stays of none", listOf("none", "none", "none", "X"), afterOneOfBefore(null, gpx = false, listed = true, missing = 0))
    }

    @Test
    fun `a marked copy cut after the first trip that came gives none of its trips to the one alone`() {
        val marked = copyOfThree
        val phone = another("RE_ZZ99_000999", trips = listOf(null))
        val keep = store.ids().drop(1).toSet()
        TripCopy(phone).read(ofBefore(marked, keep, gpx = false))
        // No more of the copy is read once the first of none came.
        TripCopy(phone, goOn = { check(phone.book?.apart != true) { "cut" } }).read(marked)
        assertEquals(true, phone.book?.apart)
        assertEquals(listOf("W", "none", "none", "none"), phone.said())
    }

    @Test
    fun `a marked copy cut and read again still says of which each trip that was here is`() {
        val marked = copyOfThree
        val phone = another("RE_ZZ99_000999", trips = listOf(null))
        val keep = store.ids().drop(1).toSet()
        TripCopy(phone).read(ofBefore(marked, keep, gpx = false))
        TripCopy(phone, goOn = { check(phone.book?.apart != true) { "cut" } }).read(marked)
        TripCopy(phone).read(marked)
        assertEquals(listOf("W", "none", "none", "X"), phone.said())
        assertEquals("", phone.book?.owed?.joinToString())
    }

    @Test
    fun `what the rider says between a marked copy that was cut and the next reading stays`() {
        val marked = copyOfThree
        val phone = another("RE_ZZ99_000999", trips = listOf(null))
        val keep = store.ids().drop(1).toSet()
        TripCopy(phone).read(ofBefore(marked, keep, gpx = false))
        TripCopy(phone, goOn = { check(phone.book?.apart != true) { "cut" } }).read(marked)
        val last = store.ids().last()
        phone.assign(listOf(last), 1)
        TripCopy(phone).read(marked)
        assertEquals(1, phone.bikes.of(last))
    }

    @Test
    fun `a trip joined where the copy was made, after an older copy, is not given to the one alone here`() {
        ride(1)
        ride(1)
        ride(2)
        val (deleted, later, first) = store.ids()
        val older: () -> ByteArrayInputStream = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray().let { { ByteArrayInputStream(it) } }
        val phone = another("RE_ZZ99_000999")
        TripCopy(phone).read(ofBefore(older, setOf(first, later), gpx = false))
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, later)))
        store.bikes.set(deleted, null)
        book.remove(2)
        book.apart = true
        val marked = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        TripCopy(phone).read({ ByteArrayInputStream(marked) })
        assertEquals("X", phone.book!!.of(phone.bikes.of(later)!!)!!.let { if (it.key.name == "RE_ZZ99_000999") "W" else "X" })
        assertEquals(phone.bikes.of(first), phone.bikes.of(later))
    }

    private fun copyNow(): () -> ByteArrayInputStream {
        val bytes = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        return { ByteArrayInputStream(bytes) }
    }

    /**
     * Two rides of the motorcycle [bike], which [phone] has from a copy of before; then they are joined where they were recorded, a newer ride of none is there too, and the second motorcycle is deleted. The marked copy
     * of that, and the ids of the two rides, the older first.
     */
    private fun joinedSince(bike: Int, phone: () -> TripStore): Triple<TripStore, () -> ByteArrayInputStream, List<Long>> {
        ride(bike)
        ride(bike)
        ride(2)
        val (deleted, later, first) = store.ids()
        val older = copyNow()
        val here = phone()
        TripCopy(here).read(ofBefore(older, setOf(first, later), gpx = false))
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, later)))
        store.bikes.renumber(2, null)
        assertNull(store.bikes.of(deleted))
        book.remove(2)
        book.apart = true
        return Triple(here, copyNow(), listOf(first, later))
    }

    private fun bikesIn(copy: () -> ByteArrayInputStream): ByteArray = ZipInputStream(copy()).use { from ->
        generateSequence { from.nextEntry }.first { it.name == "reau/bikes" }.let { from.readBytes() }
    }

    @Test
    fun `pieces that the copy has joined and of none are not given to the one alone here`() {
        val (phone, marked, pieces) = joinedSince(2) { another("RE_ZZ99_000999") }
        assertEquals(1, TripCopy(phone).read(marked).added)
        assertEquals(listOf(null, null), pieces.map { phone.bikes.of(it) })
    }

    @Test
    fun `a marked copy that does not list the pieces still leaves the ones of none with no motorcycle`() {
        val (phone, marked, pieces) = joinedSince(2) { another("RE_ZZ99_000999") }
        val out = ByteArrayOutputStream()
        ZipInputStream(marked()).use { from ->
            java.util.zip.ZipOutputStream(out).use { to ->
                generateSequence { from.nextEntry }.forEach { entry ->
                    to.putNextEntry(java.util.zip.ZipEntry(entry.name))
                    val bytes = from.readBytes()
                    // As a version before wrote that line: the trips alone, and not the piece that is only inside one of them.
                    val old = { bytes.decodeToString().replace(" ${pieces.last()}", "").toByteArray() }
                    to.write(if (entry.name == "reau/bikes") old() else bytes)
                }
            }
        }
        TripCopy(phone).read({ ByteArrayInputStream(out.toByteArray()) })
        assertEquals(listOf(null, null), pieces.map { phone.bikes.of(it) })
    }

    @Test
    fun `REau ended once the trips of none are apart, the next reading still says of which the pieces of a joined one are`() {
        val (phone, marked, pieces) = joinedSince(1) { another("RE_ZZ99_000999") }
        val ended = TripCopyBikes(phone) {}
        ended.book(bikesIn(marked))
        assertTrue(ended.setApart(null))
        TripCopy(phone).read(marked)
        assertEquals(listOf("X", "X"), pieces.map { if (phone.book!!.of(phone.bikes.of(it)!!)!!.key.name == "RE_ZZ99_000999") "W" else "X" })
        assertEquals(emptySet<Long>(), phone.book?.owed)
    }

    @Test
    fun `the line of the trips of a marked copy has the pieces too, as numbers alone`() {
        val (_, marked, pieces) = joinedSince(1) { another() }
        val line = bikesIn(marked).decodeToString().lines().single { it.startsWith("trips ") }
        assertTrue(line, Regex("""trips( \d+)+""").matches(line))
        assertTrue(com.reau.app.bikes.BikeCopy.trips(bikesIn(marked)).containsAll(pieces))
    }

    /** A phone with another motorcycle alone, which had the copy of three cut as soon as the trips of none were set apart. */
    private fun cut(): TripStore {
        val marked = copyOfThree
        val phone = another("RE_ZZ99_000999", trips = listOf(null))
        TripCopy(phone).read(ofBefore(marked, store.ids().drop(1).toSet(), gpx = false))
        TripCopy(phone, goOn = { check(phone.book?.apart != true) { "cut" } }).read(marked)
        assertFalse(phone.book!!.owed.isEmpty())
        return phone
    }

    @Test
    fun `what the rider said is not waited for any more once the copy is read`() {
        val phone = cut()
        phone.assign(phone.book!!.owed, 1)
        TripCopy(phone).read(copyOfThree)
        assertEquals(emptySet<Long>(), phone.book?.owed)
    }

    @Test
    fun `a trip erased is not waited for, nor any once all are erased`() {
        val phone = cut()
        val waited = phone.book!!.owed
        assertTrue(phone.erase(waited.first()))
        assertEquals(waited - waited.first(), phone.book?.owed)
        phone.book!!.owed = waited
        assertTrue(phone.eraseAll())
        assertEquals(emptySet<Long>(), phone.book?.owed)
    }

    @Test
    fun `erasing a joined trip forgets what was waited for of its pieces`() {
        ride(1)
        ride(1)
        val (later, first) = store.ids()
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, later)))
        book.owed = setOf(later, 5L)
        assertTrue(store.erase(first))
        assertEquals(setOf(5L), book.owed)
    }

    @Test
    fun `a copy with no mark, read between the cut one and the next reading, takes nothing from it`() {
        val phone = cut()
        val out = ByteArrayOutputStream()
        ZipInputStream(copyOfThree()).use { from ->
            java.util.zip.ZipOutputStream(out).use { to ->
                generateSequence { from.nextEntry }.filterNot { it.name.endsWith(".bike") }.forEach { entry ->
                    to.putNextEntry(java.util.zip.ZipEntry(entry.name))
                    val bytes = from.readBytes()
                    val plain = { bytes.decodeToString().lines().filterNot { it.startsWith("trips ") || it == "apart" }.joinToString("\n").toByteArray() }
                    to.write(if (entry.name == "reau/bikes") plain() else bytes)
                }
            }
        }
        TripCopy(phone).read({ ByteArrayInputStream(out.toByteArray()) })
        TripCopy(phone).read(copyOfThree)
        assertEquals(listOf("W", "none", "none", "X"), phone.said())
    }

    @Test
    fun `what fails once the copy is read leaves no reading under way`() {
        var broken = false
        val kept = FakePrefs()
        val prefs = object : android.content.SharedPreferences by kept {
            override fun getString(key: String?, defValue: String?): String? = if (broken && key == "owed") error("broken") else kept.getString(key!!, defValue)
        }
        val (phone, marked, _) = joinedSince(1) { another("RE_ZZ99_000999") }
        phone.book = BikeBook(prefs).also { it.connectedDash("RE_ZZ99_000999", 1) }
        val back = TripCopy(phone).read(marked, done = { if (it == 2) broken = true })
        assertEquals(0, phone.restoring.get())
        assertTrue(back.lacking)
    }

    @Test
    fun `what the rider said of a trip while the copy is read stays`() {
        val marked = copyOfThree
        val phone = another("RE_ZZ99_000999", trips = listOf(null))
        val keep = store.ids().drop(1).toSet()
        TripCopy(phone).read(ofBefore(marked, keep, gpx = false))
        val last = store.ids().last()
        var other = 0
        TripCopy(phone, goOn = {
            if (phone.book?.apart == true && other == 0) {
                other = phone.book!!.connectedDash("RE_ZZ99_000777", 9)!!.number
                phone.assign(listOf(last), other)
            }
        }).read(marked)
        assertEquals(other, phone.bikes.of(last))
    }

    @Test
    fun `a trip recorded here that the copy has as received stays of the motorcycle alone here`() {
        ofOneDeleted()
        val (none, got) = store.ownIds().filter { store.bikes.of(it) == null }
        store.origins.mark(got, TripOrigins.RECEIVED)
        // Opened again: a received trip is one from before it is looked at.
        val origin = TripStore(rig.dir) { rig.clock.offset }.also { it.book = book }
        val marked = ByteArrayOutputStream().also { TripCopy(origin).write(it) }.toByteArray()
        val phone = another("RE_ZZ99_000999")
        // The same ride, as the phone that recorded it has it.
        store.fileOf(got).copyTo(phone.fileOf(got).also { it.parentFile!!.mkdirs() })
        assertEquals(1 to 0, phone.shares())
        TripCopy(phone).read({ ByteArrayInputStream(marked) })
        assertEquals(1, phone.bikes.of(got))
        assertNull(phone.bikes.of(none))
        assertEquals(1 to 1, phone.shares())
    }

    @Test
    fun `what a copy says of trips that are not here takes no memory`() {
        book.remove(2)
        ride(null)
        book.apart = true
        val marked = com.reau.app.bikes.BikeCopy.write(book)
        book.apart = false
        val read = TripCopyBikes(store) {}
        read.book(marked)
        for (id in 1L..1_000L) assertTrue(read.stays(id, null))
        assertEquals(0, read.remembered)
        assertTrue(read.stays(store.ids().single(), null))
        assertEquals(1, read.remembered)
    }
}
