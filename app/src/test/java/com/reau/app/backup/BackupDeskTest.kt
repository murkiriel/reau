package com.reau.app.backup

import com.reau.app.bikes.connectedDash
import com.reau.app.bikes.connectedPod
import com.reau.app.bikes.rename
import com.reau.app.dash.DashTrials
import com.reau.app.dash.NoTimeTrial
import com.reau.app.pod.testAddress
import com.reau.app.settings.REauSettings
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
        assertEquals(BackupSummary(BackupRig.NOW, "0.6.0", dev = true, trips = 2, bikes = 2, pictures = 1, picturesLeft = 0), said)
        phone.desk().choose()
        assertEquals("the trips are not of that step", 0, phone.store.ids().size)
        assertEquals(BackupResult(added = 2, had = 0, tripsLeft = null, remake = true), phone.desk().finish(places = true))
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
        for (step in listOf<() -> Unit>({ phone.desk().choose() }, { phone.take(bytes) }, { phone.export() })) assertEquals(BackupProblem.PROJECTING, phone.problemOf(step))
        assertEquals(before, phone.facts())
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
        assertFalse(phone.staging.exists())
        assertEquals("nor is there anything to go on with", false, phone.desk().resume())
        assertEquals("the picture that came is gone", 1, File(folder.root, "phone/wallpaper/img").list().orEmpty().size)
    }

    @Test
    fun `REau ended in the middle goes on at its next start, and nothing is there twice`() {
        val bytes = filled().export()
        phone.save { it }
        phone.take(bytes)
        File(phone.staging, "going").writeText("0")
        // It ends with the picture in place and the settings not.
        phone.prefs.left = 0
        assertFalse(phone.desk().resume())
        phone.prefs.restart()
        phone.prefs.left = Int.MAX_VALUE
        assertEquals(180, phone.settings.load().density)
        assertTrue(phone.desk().resume())
        assertEquals(200, phone.settings.load().density)
        assertEquals(1, phone.gallery.state().users.size)
        // And again before the trips.
        assertTrue(phone.desk().resume())
        assertEquals(2, phone.desk().finish(places = true).added)
        assertFalse(phone.desk().resume())
        assertFalse(phone.staging.exists())
    }

    @Test
    fun `one that ends REau at each start is given up, and one only looked at goes`() {
        val bytes = filled().export()
        phone.take(bytes)
        phone.desk().choose()
        assertEquals(listOf(true, true, true, false), List(4) { phone.desk().resume() })
        assertFalse(phone.staging.exists())
        phone.take(bytes)
        assertFalse(phone.desk().resume())
        assertFalse(phone.staging.exists())
    }

    @Test
    fun `another file does not take the place of one that is being put in place`() {
        val bytes = filled().export()
        phone.take(bytes)
        phone.desk().choose()
        assertEquals(BackupProblem.NOT_APPLIED, phone.refusal(bytes))
        assertEquals(2, phone.desk().finish(places = true).added)
    }

    @Test
    fun `with the room gone meanwhile, the settings are in place and the trips come later from the same file`() {
        val bytes = filled().export()
        phone.take(bytes)
        phone.desk().choose()
        phone.free = 0
        val back = phone.desk().finish(places = true)
        assertEquals(0 to BackupProblem.NO_ROOM, back.added to back.tripsLeft)
        assertEquals(200, phone.settings.load().density)
        phone.free = Long.MAX_VALUE / 2
        assertEquals(2, phone.bring(bytes).added)
    }

    @Test
    fun `no secret of a motorcycle is in the file, nor is there a place for one`() {
        val parts = unzipped(filled().export())
        val all = (parts + unzipped(parts.getValue("trips.zip"))).values.map { it.decodeToString() }
        for (secret in listOf(name, serial, testAddress(), "000111")) assertFalse(all.any { secret in it })
        assertEquals(null, BackupSecrets.entry())
        assertEquals("the copy of the trips has no GPX file", emptyList<String>(), unzipped(parts.getValue("trips.zip")).keys.filterNot { it.startsWith("reau/") })
    }

    @Test
    fun `how many trips have gone is told, and whoever gives up ends it`() {
        val told = ArrayList<Int>()
        filled().desk().write(ByteArrayOutputStream()) { told += it }
        assertEquals(listOf(1, 2), told)
        var times = 0
        val ended = runCatching { from.desk().write(ByteArrayOutputStream(), { if (++times == 3) throw java.util.concurrent.CancellationException() }) }
        assertTrue(ended.exceptionOrNull() is java.util.concurrent.CancellationException)
    }

    @Test
    fun `nothing of it goes to the log`() {
        filled().export()
        from.said.clear()
        phone.bring(from.export())
        for (line in from.said + phone.said) for (told in listOf("Serra", "Volta", "picture one", "u1", folder.root.path)) assertFalse(line, told in line)
    }
}
