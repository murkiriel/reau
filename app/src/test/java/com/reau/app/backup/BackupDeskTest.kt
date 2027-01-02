package com.reau.app.backup

import com.reau.app.bikes.Bike
import com.reau.app.bikes.BikeKey
import com.reau.app.bikes.BikePrint
import com.reau.app.bikes.connectedDash
import com.reau.app.bikes.connectedPod
import com.reau.app.bikes.rename
import com.reau.app.dash.DashTrials
import com.reau.app.dash.NoTimeTrial
import com.reau.app.pod.testAddress
import com.reau.app.settings.PanelType
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripFormat
import com.reau.app.trips.TripNote
import com.reau.app.trips.TripParked
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A backup made on one phone and taken in on another, whole, twice, in the middle of an end of the app and on a phone that does not write. */
class BackupDeskTest {
    @get:Rule val folder = TemporaryFolder()
    private val from by lazy { BackupRig(File(folder.root, "from")) }
    private val phone by lazy { BackupRig(File(folder.root, "phone"), dev = false) }
    private val name = "RE_ZZ99_000111"
    private val serial = "ZQ7K4XW9P"

    @After
    fun noTrials() = DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)

    private fun spot(atMs: Long) = TripParked(atMs, -180, 100_000_000, 200_000_000)

    private fun filled() = from.apply {
        save { it.copy(density = 200, dashMusic = !REauSettings().dashMusic, cardImage = REauSettings.OWN_CARD) }
        kept += mapOf("one" to "theirs", "trial" to 3, "language" to "de")
        picture("picture one")
        repeat(2) { ride(90) }
        store.notes.write(store.ids().first(), TripNote("Volta da serra", ""))
        val bike = checkNotNull(book.connectedDash(name, 1)).number
        book.rename(bike, "Serra acima")
        book.connectedPod(serial, testAddress(), 2)
        store.parked.keep(spot(5_000))
        store.bikeSpots.of(bike).keep(spot(6_000))
    }

    /** The phone as it is for the rider, which the count of the names given to pictures is not. */
    private fun BackupRig.facts() = listOf(prefs.map.toMap(), kept.toMap(), gallery.state().copy(nextUser = 0), store.entries(), book.all())

    @Test
    fun `all of it goes to another phone, from the Dev to the release`() {
        val bytes = filled().export()
        val said = phone.take(bytes)
        assertEquals(BackupSummary(BackupRig.NOW, "0.6.0", dev = true, trips = 2, bikes = 2, BackupSummary.Pictures(1, 0), turnsTripsOn = false), said)
        phone.desk().choose()
        assertEquals("the trips are not of that step", 0, phone.store.ids().size)
        assertEquals(BackupResult(added = 2, had = 0, tripsLeft = null, remake = true), phone.desk().finish(places = true).result)
        val now = phone.settings.load()
        assertEquals(listOf(200, !REauSettings().dashMusic, REauSettings.OWN_CARD), listOf(now.density, now.dashMusic, now.cardImage))
        assertEquals("a choice of the Dev's alone stays out", mapOf<String, Any>("one" to "theirs", "language" to "de"), phone.kept)
        assertEquals(from.store.ids(), phone.store.ids())
        assertEquals("Volta da serra", phone.store.entries().first().note.name)
        assertEquals(setOf("Serra acima", ""), phone.book.all().map { it.nickname }.toSet())
        assertEquals(5_000L, phone.store.parked.read()?.atMs)
        val bike = phone.book.all().single { it.nickname.isNotEmpty() }
        assertEquals(6_000L, phone.store.bikeSpots.of(bike.number).read()?.atMs)
        assertFalse("nothing of the file stays", phone.staging.exists())
    }

    @Test
    fun `the second time it changes nothing, nor where it is from`() {
        val bytes = filled().export()
        phone.bring(bytes)
        val before = phone.facts() to phone.all()
        assertEquals(BackupResult(added = 0, had = 2, tripsLeft = null, remake = true), phone.bring(bytes))
        assertEquals(before, phone.facts() to phone.all())
        val origin = from.facts()
        from.bring(bytes)
        assertEquals(origin, from.facts())
    }

    @Test
    fun `what is here and not in the file stays`() {
        phone.files.clock.pass(100_000_000)
        phone.ride(90)
        phone.book.connectedDash("RE_ZZ99_000222", 1)
        phone.store.parked.keep(spot(9_000))
        val own = phone.store.ids().single()
        phone.bring(filled().export())
        assertEquals((from.store.ids() + own).sorted(), phone.store.ids().sorted())
        assertEquals(3, phone.book.all().size)
        assertEquals("the newer place", 9_000L, phone.store.parked.read()?.atMs)
    }

    @Test
    fun `a place from years ahead is not taken, nor any where they are not kept`() {
        filled().store.parked.keep(spot(BackupRig.NOW * 2))
        val bytes = from.export()
        phone.bring(bytes, places = false)
        assertEquals(emptyList<Any>(), phone.store.bikeSpots.all().mapNotNull { it.read() })
        phone.bring(bytes)
        assertEquals(null, phone.store.parked.read())
        assertEquals(1, phone.store.bikeSpots.all().mapNotNull { it.read() }.size)
    }

    @Test
    fun `nothing is done with the projection on`() {
        val bytes = filled().export()
        phone.take(bytes)
        phone.projecting = true
        val before = phone.facts()
        for (step in listOf<() -> Unit>({ phone.desk().choose() }, { phone.take(bytes) }, { phone.export() })) {
            assertEquals(BackupProblem.PROJECTING, phone.problemOf(step))
        }
        assertEquals(before, phone.facts())
        phone.projecting = false
        phone.desk().choose()
        assertEquals("what was looked at is still there to be put in place", 200, phone.settings.load().density)
    }

    @Test
    fun `settings that do not go to the disk leave all as it was`() {
        val bytes = filled().export()
        phone.save { it.copy(density = 220) }
        phone.kept += mapOf("one" to "mine", "language" to "pt")
        phone.picture("picture mine")
        val before = phone.facts()
        phone.take(bytes)
        phone.prefs.left = 0
        assertEquals(BackupProblem.NOT_APPLIED, phone.problemOf { phone.desk().choose() })
        assertEquals(before, phone.facts())
        // That it went back did not go to the disk either: it is seen to again at the next start.
        phone.prefs.left = Int.MAX_VALUE
        assertEquals(BackupStart.UNDONE, phone.desk().resume())
        assertEquals(before, phone.facts())
        phone.desk().drop()
        assertFalse(phone.staging.exists())
        assertEquals("nor is there anything to go on with", BackupStart.NOTHING, phone.desk().resume())
        assertEquals("the picture that came is gone", 1, File(folder.root, "phone/wallpaper/img").list().orEmpty().size)
    }

    private fun mine() = phone.apply {
        save { it.copy(density = 220) }
        kept += mapOf("one" to "mine", "language" to "pt")
        ways.fullHd = true
        picture("picture mine")
    }

    @Test
    fun `REau ended in the middle goes on at its next start, and nothing is there twice`() {
        mine().take(filled().export())
        phone.endInTheMiddle()
        val pictures = File(folder.root, "phone/wallpaper/img").list().orEmpty().size
        assertEquals("the settings are not there yet, and the picture is", 220 to 2, phone.settings.load().density to pictures)
        assertEquals(BackupStart.GOES_ON, phone.desk().resume())
        assertEquals(200, phone.settings.load().density)
        assertEquals(2, phone.gallery.state().users.size)
        // And again before the trips.
        assertEquals(BackupStart.GOES_ON, phone.desk().resume())
        assertEquals(2, phone.desk().finish(places = true).result.added)
        assertEquals(BackupStart.NOTHING, phone.desk().resume())
        assertFalse(phone.staging.exists())
    }

    @Test
    fun `one that ends REau at each start before its settings are in place is given up, and all is as it was before it`() {
        val before = mine().facts() to phone.ways.fullHd
        phone.take(filled().apply { ways.light = true }.export())
        phone.endInTheMiddle()
        phone.ways.fullHd = false
        // Each start writes down that it began, and none of these got any further.
        File(phone.staging, "going").writeText("${BackupDesk.MOST_STARTS} 0")
        assertEquals(BackupStart.UNDONE, phone.desk().resume())
        assertEquals(before, phone.facts() to phone.ways.fullHd)
        assertFalse(phone.ways.light)
        assertEquals("the picture that came is gone", 1, File(folder.root, "phone/wallpaper/img").list().orEmpty().size)
        assertEquals("and it is not begun again", BackupStart.NOTHING, phone.desk().resume())
        phone.desk().drop()
        assertFalse(phone.staging.exists())
    }

    @Test
    fun `REau ended at any step of the undoing goes on with that alone`() {
        val bytes = filled().apply { ways.light = true }.export()
        var at = 1
        while (true) {
            val rig = BackupRig(File(folder.root, "phone$at"), dev = false).apply {
                save { it.copy(density = 220) }
                kept += mapOf("one" to "mine", "language" to "pt")
                picture("picture mine")
            }
            val before = rig.facts() to rig.ways.light
            rig.take(bytes)
            if (!rig.endUndoing(at)) break
            assertTrue("$at", File(rig.staging, "undoing").exists())
            assertEquals("$at", BackupStart.UNDONE, rig.desk().resume())
            assertEquals("$at", before, rig.facts() to rig.ways.light)
            assertEquals("$at", 1, File(folder.root, "phone$at/wallpaper/img").list().orEmpty().size)
            assertEquals("$at", BackupStart.NOTHING, rig.desk().resume())
            at++
        }
        assertTrue("before the settings, among the choices and among the pictures: $at", at > 3)
    }

    @Test
    fun `what does not go back is tried again so many times, and not for ever`() {
        val before = mine().facts()
        phone.take(filled().export())
        phone.prefs.left = 0
        assertEquals(BackupProblem.NOT_APPLIED, phone.problemOf { phone.desk().choose() })
        val times = BackupDesk.MOST_STARTS
        assertEquals(List(times) { BackupStart.UNDONE } + BackupStart.NOTHING, List(times + 1) { phone.desk().resume() })
        assertEquals(before, phone.facts())
    }

    @Test
    fun `one that does not go at the next start is undone there and then`() {
        val before = mine().facts()
        phone.take(filled().export())
        phone.endInTheMiddle()
        phone.refuseOne()
        assertEquals(BackupStart.UNDONE, phone.desk().resume())
        assertEquals(before, phone.facts())
    }

    @Test
    fun `one that ends REau at each start with its settings in place is given up in part, unless more of it came each time`() {
        val bytes = filled().export()
        phone.take(bytes)
        phone.desk().choose()
        val on = BackupStart.GOES_ON
        assertEquals(listOf(on, on, on), List(3) { phone.desk().resume() })
        // A trip more, and it has all its starts again.
        phone.ride(90)
        assertEquals(listOf(on, on, on, BackupStart.PARTLY, BackupStart.NOTHING), List(5) { phone.desk().resume() })
        assertEquals("the settings stay", 200, phone.settings.load().density)
        phone.desk().drop()
        assertFalse(phone.staging.exists())
    }

    @Test
    fun `one only looked at is not gone on with, and one being put in place is not dropped`() {
        val bytes = filled().export()
        phone.take(bytes)
        assertEquals(BackupStart.NOTHING, phone.desk().resume())
        phone.desk().drop()
        assertFalse(phone.staging.exists())
        phone.take(bytes)
        phone.desk().choose()
        phone.desk().drop()
        assertEquals(2, phone.desk().finish(places = true).result.added)
    }

    @Test
    fun `the projection that comes on in the middle stops it, and nothing is lost`() {
        phone.take(filled().export())
        phone.desk().choose()
        phone.idle = { phone.store.ids().isEmpty() }
        val first = phone.desk().finish(places = true)
        assertEquals(true to 1, first.waits to first.result.added)
        assertEquals("no place nor motorcycle of none comes meanwhile", null, phone.store.parked.read())
        phone.idle = { true }
        val then = phone.desk().finish(places = true)
        assertEquals(false to BackupResult(added = 1, had = 1, tripsLeft = null, remake = true), then.waits to then.result)
        assertEquals(5_000L, phone.store.parked.read()?.atMs)
        assertEquals("Volta da serra", phone.store.entries().first().note.name)
    }

    @Test
    fun `the place of no motorcycle goes as the one of the only one that it is shown as`() {
        from.ride(90)
        val bike = checkNotNull(from.book.connectedDash(name, 1)).number
        from.store.parked.keep(spot(5_000))
        phone.bring(from.export())
        assertEquals(null, phone.store.parked.read())
        assertEquals(5_000L, phone.store.bikeSpots.of(phone.book.all().single().number).read()?.atMs)
        assertEquals("where it is from nothing moves", null, from.store.bikeSpots.of(bike).read())
        val here = phone.store.bikeSpots.of(phone.book.all().single().number)
        here.keep(spot(9_000))
        phone.bring(from.export())
        assertEquals("the newer place stays", 9_000L, here.read()?.atMs)
    }

    @Test
    fun `the place of no motorcycle is not taken where it would be shown as the one of a motorcycle of here`() {
        phone.book.connectedDash("RE_ZZ99_000222", 1)
        from.store.parked.keep(spot(5_000))
        from.store.parkedPod.keep(spot(7_000))
        phone.bring(from.export())
        val (dash, pod) = listOf(phone.store.parked, phone.store.parkedPod).map { it.read()?.atMs }
        assertEquals("one with the Dash is paired here, and none with the Pod", null to 7_000L, dash to pod)
    }

    @Test
    fun `it is said before the yes that the trips would be recorded here`() {
        fun trips(rig: BackupRig, on: Boolean) = rig.save { it.copy(tripHistory = on, tripHistoryAnswered = true) }
        for ((there, here, told) in listOf(Triple(true, false, true), Triple(true, true, false), Triple(false, false, false), Triple(false, true, false))) {
            trips(from, there)
            trips(phone, here)
            assertEquals("$there $here", told, phone.take(from.export()).turnsTripsOn)
            assertEquals("and nothing changed", here, phone.settings.load().recordsTrips)
        }
    }

    @Test
    fun `one large picture is not let fill the phone`() {
        from.picture("picture" + "x".repeat(3_500_000))
        val out = ByteArrayOutputStream()
        from.room = { if (out.size() > 1_500_000) 0 else Long.MAX_VALUE / 2 }
        assertEquals(BackupProblem.NO_ROOM, from.problemOf { from.desk().write(out) })
        assertTrue("${out.size()}", out.size() < 3_000_000)
    }

    @Test
    fun `another file does not take the place of one that is being put in place`() {
        val bytes = filled().export()
        phone.take(bytes)
        phone.desk().choose()
        assertEquals(BackupProblem.NOT_APPLIED, phone.refusal(bytes))
        assertEquals(2, phone.desk().finish(places = true).result.added)
    }

    @Test
    fun `with the room gone meanwhile, the settings are in place and the trips come later from the same file`() {
        val bytes = filled().export()
        phone.take(bytes)
        phone.desk().choose()
        phone.free = 0
        val back = phone.desk().finish(places = true).result
        assertEquals(0 to BackupProblem.NO_ROOM, back.added to back.tripsLeft)
        assertEquals(200, phone.settings.load().density)
        phone.free = Long.MAX_VALUE / 2
        assertEquals(2, phone.bring(bytes).added)
    }

    @Test
    fun `no secret of a motorcycle is in the file, nor is there a place for one`() {
        val parts = unzipped(filled().export())
        val trips = unzipped(parts.getValue("trips.zip"))
        val all = (parts + trips).values.map { it.decodeToString() }
        for (secret in listOf(name, serial, testAddress(), "000111")) assertFalse(all.any { secret in it })
        assertEquals(null, BackupSecrets.entry)
        assertEquals("the copy of the trips has no GPX file", emptyList<String>(), trips.keys.filterNot { it.startsWith("reau/") })
    }

    @Test
    fun `how many trips have gone is told, and whoever gives up ends it`() {
        val told = ArrayList<Int>()
        filled().desk().write(ByteArrayOutputStream()) { told += it }
        assertEquals(listOf(1, 2), told)
        var times = 0
        val giveUp = { if (++times == 3) throw java.util.concurrent.CancellationException() }
        val ended = runCatching { from.desk().write(ByteArrayOutputStream(), giveUp) }
        assertTrue(ended.exceptionOrNull() is java.util.concurrent.CancellationException)
    }

    @Test
    fun `nothing of it goes to the log`() {
        filled().export()
        from.said.clear()
        phone.bring(from.export())
        val secrets = listOf("Serra", "Volta", "picture one", "u1", folder.root.path)
        for (line in from.said + phone.said) for (told in secrets) assertFalse(line, told in line)
    }

    @Test
    fun `the numbers of this phone are the ones that its file has`() {
        from.picture("picture one")
        repeat(2) { from.ride(90) }
        // REau ended in the middle of it: nobody took the short one away.
        from.files.turnOn().ride(5)
        from.book.add(Bike(0, PanelType.DASH, BikeKey("one")))
        from.book.add(Bike(0, PanelType.POD, print = BikePrint("00".repeat(16), "11".repeat(16))))
        from.book.add(Bike(0, PanelType.POD))
        assertEquals("one too short is there, and one that nothing tells", 3 to 3, from.store.ids().size to from.book.all().size)
        val bytes = from.export()
        val counts = BackupCounts.of(from.store, unzipped(bytes).keys.map { BackupEntry(it, "") })
        assertEquals(BackupCounts(2, 2, 1), counts)
        assertEquals(BackupCounts(phone.take(bytes)), counts)
        var gone = 0
        from.desk().write(ByteArrayOutputStream()) { gone = it }
        assertEquals("and how far it goes ends there", counts.trips, gone)
    }

    @Test
    fun `a trip damaged here is lacking each time that its file is brought`() {
        repeat(2) { from.ride(90) }
        from.store.fileOf(from.store.ids().last()).run { writeBytes(readBytes().also { it.fill(7, TripFormat.HEADER_BYTES) }) }
        val bytes = from.export()
        assertEquals("its list has it", 2, from.store.entries().size)
        assertEquals(List(2) { BackupProblem.BROKEN }, List(2) { phone.bring(bytes).tripsLeft })
        assertEquals(1, phone.store.ids().size)
    }

    @Test
    fun `which motorcycles of the file are here is worked out before the first trip, and is not kept after`() {
        from.ride(90)
        from.book.add(Bike(0, PanelType.DASH, BikeKey("one")))
        phone.book.add(Bike(0, PanelType.DASH, BikeKey("one")))
        phone.take(from.export())
        phone.desk().choose()
        val worked = ArrayList<Int>()
        assertEquals(1, phone.desk().finish(places = true) { worked += phone.book.prints.count }.result.added)
        assertEquals(1, worked.first())
        assertEquals(0, phone.book.prints.count)
        assertEquals("and it is the same one", 1, phone.book.all().size)
    }
}
