package com.reau.app.backup

import com.reau.app.settings.REauSettings
import com.reau.app.trips.TestAndroid
import com.reau.app.trips.TripParked
import com.reau.app.trips.TripPost
import com.reau.app.trips.TripTarget
import com.reau.app.trips.TripWatch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The steps of a backup as the screen asks for them, with what the app does around them. */
class BackupRunnerTest {
    @get:Rule val folder = TemporaryFolder()
    private val from by lazy { BackupRig(File(folder.root, "from")) }
    private val phone by lazy { BackupRig(File(folder.root, "phone")) }
    private val android by lazy { TestAndroid(File(folder.root, "phone")) }
    private val cache by lazy { File(folder.root, "phone/cache/backup") }

    /** What the rider's page made where he picked. */
    private val there = ByteArrayOutputStream()
    private var deleted = false
    private val target = TripTarget({ there }, { there.toByteArray().inputStream() }) { deleted = true }

    private inner class World : BackupWorld {
        override val post = TripPost.ofBackup(android.context)
        override val saving = BackupMark.of(android.context)
        var tell = {}
        val said = ArrayList<String>()
        val followed = ArrayList<Pair<REauSettings?, REauSettings>>()
        var book = CompletableDeferred(Unit)
        var idle = CompletableDeferred<Unit>()

        override fun desk() = phone.desk()

        override fun settings() = phone.settings.load()

        // The app's own: it is what has the trips follow the settings.
        override suspend fun follow(before: REauSettings?, now: REauSettings) {
            followed += before to now
            if (before != null) followTrips(android.context, before, now)
        }

        override suspend fun tellTrips() = tell()
        override suspend fun awaitBook() = book.await()

        override suspend fun awaitIdle() = idle.await()

        override fun log(text: String) {
            said += text
        }
    }

    private val world by lazy { World() }
    private val puts = BackupPuts()
    private val turn = BackupTurn(CoroutineScope(Dispatchers.Unconfined))
    private val runner = BackupRunner(turn, puts)

    /** As at the end of REau: nothing of the trips goes on in the tests that come after. */
    @After
    fun endTrips() {
        TripWatch.runs?.follow(REauSettings(tripHistory = false))
        android.forget()
    }

    private fun filled() = from.apply {
        save { it.copy(density = 200) }
        picture("picture one")
        repeat(2) { ride(90) }
    }

    private fun ready(bytes: ByteArray = filled().export()): BackupSummary {
        assertTrue(runner.read(world) { bytes.inputStream() })
        return (turn.state.value as BackupState.Ready).summary
    }

    private fun assertNothingInTheCache() = assertEquals(emptyList<File>(), cache.walkTopDown().filter { it.isFile }.toList())

    @Test
    fun `one is made, read and put in place`() {
        phone.files.clock.pass(100_000_000)
        phone.ride(90)
        assertTrue(runner.export(world, target))
        assertEquals(BackupState.Saved, turn.state.value)
        assertEquals(1, ready(there.toByteArray()).trips)
        assertNothingInTheCache()
        assertEquals(2, ready().trips)
        assertTrue(runner.apply(world))
        assertEquals(BackupState.Applied(BackupResult(2, 0, null, remake = false)), turn.state.value)
        assertEquals(1, puts.changes.value)
        assertEquals(listOf(180 to 200), world.followed.map { it.first?.density to it.second.density })
        assertEquals(listOf("Saved", "Ready", "Ready", "Applied").map { "ended: $it" }, world.said)
        runner.close(world)
        assertEquals(BackupState.Idle, turn.state.value)
    }

    private fun spot() = TripParked(5_000, -180, 100_000_000, 200_000_000)

    @Test
    fun `no file forgets where a motorcycle was left here, then or at the next start`() = runBlocking {
        val recording = { it: REauSettings -> it.copy(tripHistory = true, tripHistoryAnswered = true, parkedPlace = true) }
        val turnings = listOf<(REauSettings) -> REauSettings>(
            { recording(it).copy(tripHistory = false) }, { recording(it).copy(parkedPlace = false) }, { recording(it).copy(tripHistoryAnswered = false) },
        )
        phone.save(recording)
        TripWatch.follow(android.context, phone.settings.load())
        val spots = listOf(phone.store.parked, phone.store.bikeSpots.of(3))
        for (spot in spots) spot.keep(spot())
        for ((at, turning) in turnings.withIndex()) {
            from.save(turning)
            ready(from.export())
            assertTrue(runner.apply(world))
            assertTrue("$at ${turn.state.value}", turn.state.value is BackupState.Applied)
            // What is forgotten is forgotten by another thread: until it has nothing more to do.
            android.settle()
            assertEquals("$at", listOf(5_000L, 5_000L), spots.map { it.read()?.atMs })
            endTrips()
            val now = phone.settings.load()
            if (now.recordsTrips) TripWatch.follow(android.context, now)
            android.settle()
            assertEquals("the next start, $at", listOf(5_000L, 5_000L), spots.map { it.read()?.atMs })
        }
    }

    @Test
    fun `a place left here with the trips off is not forgotten by a file with them off too`() = runBlocking {
        phone.save { it.copy(tripHistory = false, tripHistoryAnswered = true) }
        from.save { it.copy(tripHistory = false, tripHistoryAnswered = true) }
        phone.store.parked.keep(spot())
        ready(from.export())
        assertTrue(runner.apply(world))
        android.settle()
        assertEquals(5_000L, phone.store.parked.read()?.atMs)
    }

    @Test
    fun `the days that the logs stay are not shortened by a file`() {
        phone.save { it.copy(logKeepDays = 14) }
        from.save { it.copy(logKeepDays = 7) }
        ready(from.export())
        runner.apply(world)
        assertEquals(14, phone.settings.load().logKeepDays)
        assertEquals(listOf(14), world.followed.map { it.second.logKeepDays })
    }

    @Test
    fun `the projection that comes on holds the trips back, and they go on when it is off`() {
        ready()
        var off = false
        phone.idle = { off || phone.store.ids().isEmpty() }
        val busy = ArrayList<Boolean>()
        phone.meanwhile = { busy += turn.busy.value }
        from.kept["one"] = "theirs"
        runner.read(world) { from.export().inputStream() }
        runner.apply(world)
        assertEquals("no Ligar while the settings go", listOf(true), busy)
        assertEquals(BackupState.Applying(trips = 1, of = 2, waits = true), turn.state.value)
        assertFalse("and one may be asked for with only trips to come", turn.busy.value)
        assertFalse("nothing else begins", runner.read(world) { null })
        off = true
        world.idle.complete(Unit)
        assertEquals(BackupState.Applied(BackupResult(2, 0, null, remake = false)), turn.state.value)
        assertFalse(turn.busy.value)
        assertFalse(phone.staging.exists())
    }

    @Test
    fun `a yes that the projection refuses can be said again, and a no leaves nothing`() {
        val summary = ready()
        phone.projecting = true
        runner.apply(world)
        assertEquals(BackupState.Ready(summary, BackupProblem.PROJECTING), turn.state.value)
        assertEquals("nothing was put", 0, puts.changes.value)
        phone.projecting = false
        runner.apply(world)
        assertTrue(turn.state.value is BackupState.Applied)
        ready(from.export())
        phone.projecting = true
        runner.read(world) { null }
        assertEquals(BackupState.Failed(BackupProblem.PROJECTING), turn.state.value)
        assertTrue(phone.staging.exists())
        runner.close(world)
        assertFalse(phone.staging.exists())
    }

    @Test
    fun `one given up before it begins ends, and another can begin`() {
        val waiting = ArrayDeque<Runnable>()
        val later = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                waiting += block
            }
        }
        val slow = BackupTurn(CoroutineScope(later))
        val runner = BackupRunner(slow, puts)
        fun run() {
            while (waiting.isNotEmpty()) waiting.removeFirst().run()
        }
        val bytes = filled().export()
        for (step in listOf({ runner.export(world, target) }, { runner.read(world) { bytes.inputStream() } })) {
            assertTrue(step())
            slow.cancel()
            run()
            assertEquals(BackupState.Idle, slow.state.value)
            assertFalse(phone.staging.exists())
            assertNothingInTheCache()
        }
        assertTrue(runner.read(world) { bytes.inputStream() })
        run()
        assertTrue(slow.state.value is BackupState.Ready)
    }

    @Test
    fun `one being made is marked until its end, however it ends`() {
        phone.ride(90)
        val marked = ArrayList<Boolean>()
        fun to(write: () -> OutputStream?) = TripTarget({ marked += world.saving.isThere; write() }, target.read, target.delete)
        for ((write, end) in listOf<Pair<() -> OutputStream?, BackupState>>(
            { there } to BackupState.Saved, { null } to BackupState.Failed(BackupProblem.NOT_SAVED), { turn.cancel(); there } to BackupState.Idle,
        )) {
            runner.export(world, to(write))
            assertEquals(end, turn.state.value)
            assertFalse("$end", world.saving.isThere)
        }
        assertEquals(List(3) { true }, marked)
    }

    @Test
    fun `one that REau ended in the middle of making is said at each start, until the rider has seen it`() {
        world.saving.put()
        repeat(2) {
            runner.start(world, BackupStart.NOTHING)
            assertEquals(BackupState.Failed(BackupProblem.NOT_ENDED), turn.state.value)
            assertFalse("it holds no Ligar", turn.busy.value)
        }
        runner.close(world)
        assertEquals(BackupState.Idle, turn.state.value)
        runner.start(world, BackupStart.NOTHING)
        assertEquals(BackupState.Idle, turn.state.value)
    }

    @Test
    fun `with the settings in place nothing that fails is said as a file that did nothing`() {
        ready()
        world.tell = { error("the list does not open") }
        runner.apply(world)
        assertEquals("the trips are here", BackupState.Applied(BackupResult(2, 0, null, remake = false)), turn.state.value)
        world.book = CompletableDeferred<Unit>().apply { completeExceptionally(IllegalStateException()) }
        ready(from.export())
        runner.apply(world)
        assertEquals(BackupState.Applied(BackupResult(0, 0, BackupProblem.BROKEN, remake = false)), turn.state.value)
        assertFalse(turn.busy.value)
        assertFalse("and the same file can be picked again", phone.staging.exists())
    }

    @Test
    fun `one given up between its making and its place leaves nothing in either`() {
        phone.ride(90)
        var made = false
        val late = TripTarget({ made = cache.walkTopDown().any { it.name == "backup.zip" }; turn.cancel(); there }, target.read, target.delete)
        runner.export(world, late)
        assertTrue("it was made", made)
        assertEquals(BackupState.Idle, turn.state.value)
        assertTrue(deleted)
        assertNothingInTheCache()
    }

    @Test
    fun `what does not go to where the rider picked is said, and nothing of it stays`() {
        phone.ride(90)
        runner.export(world, TripTarget({ null }, target.read, target.delete))
        assertEquals(BackupState.Failed(BackupProblem.NOT_SAVED), turn.state.value)
        assertNothingInTheCache()
        // The phone fills up as it is copied there.
        phone.picture("picture" + "x".repeat(3_500_000))
        phone.room = { if (there.size() > 1_500_000) 0 else Long.MAX_VALUE / 2 }
        runner.export(world, target)
        assertEquals(BackupState.Failed(BackupProblem.NO_ROOM), turn.state.value)
        assertNothingInTheCache()
        // And as it is made, when the page's empty file goes too.
        there.reset()
        deleted = false
        phone.room = { 0 }
        runner.export(world, target)
        assertEquals(BackupState.Failed(BackupProblem.NO_ROOM), turn.state.value)
        assertTrue(deleted)
    }

    @Test
    fun `a phone that stops writing with no room left says that, and with room that it was not saved`() {
        for ((free, why) in listOf(0L to BackupProblem.NO_ROOM, Long.MAX_VALUE / 2 to BackupProblem.NOT_SAVED)) {
            phone.free = Long.MAX_VALUE / 2
            val full = object : OutputStream() {
                override fun write(one: Int) {
                    phone.free = free
                    throw java.io.IOException()
                }
            }
            runner.export(world, TripTarget({ full }, target.read, target.delete))
            assertEquals(BackupState.Failed(why), turn.state.value)
        }
    }

    @Test
    fun `erasing a trip takes a backup left in the cache with it`() = runBlocking {
        val left = File(cache, "x/backup.zip").apply { parentFile!!.mkdirs() }
        left.writeText("trips")
        TripWatch.erase(android.context, 5)
        assertFalse(left.exists())
        assertFalse("nor is there a folder to be seen to at each start", world.post.isThere)
    }

    @Test
    fun `erasing a trip takes one that waits for the yes with it, and not one that is being put in place`() = runBlocking {
        val bytes = filled().export()
        ready(bytes)
        TripWatch.erase(android.context, 5)
        assertFalse(phone.staging.exists())
        runner.apply(world)
        assertEquals("the file is to be picked again", BackupState.Failed(BackupProblem.NOT_OPENED), turn.state.value)
        phone.take(bytes)
        phone.desk().choose()
        TripWatch.erase(android.context, 5)
        assertEquals(2, phone.desk().finish(places = true).result.added)
    }

    @Test
    fun `an export leaves nothing for the next start to do`() {
        phone.ride(90)
        // Nor what another one, ended in the middle a moment ago, left there.
        File(cache, "x/backup.zip").apply { parentFile!!.mkdirs() }.writeText("trips")
        runner.export(world, target)
        assertFalse(world.post.isThere)
    }

    @Test
    fun `at the start what a backup left in the cache and what was only looked at go`() {
        val left = File(cache, "x/whole").apply { parentFile!!.mkdirs() }
        left.writeText("trips")
        ready()
        BackupTurn(CoroutineScope(Dispatchers.Unconfined)).let { new ->
            BackupRunner(new, puts).start(world, phone.desk().resume())
            assertEquals(BackupState.Idle, new.state.value)
        }
        assertFalse(left.exists())
        assertFalse(phone.staging.exists())
    }

    @Test
    fun `at the start the trips wait for the motorcycles to be read`() {
        phone.take(filled().export())
        phone.desk().choose()
        world.book = CompletableDeferred()
        runner.start(world, phone.desk().resume())
        assertEquals(0, phone.store.ids().size)
        assertEquals(listOf<REauSettings?>(null), world.followed.map { it.first })
        world.book.complete(Unit)
        assertEquals(BackupState.Applied(BackupResult(2, 0, null, remake = false)), turn.state.value)
    }

    @Test
    fun `one that was given up at the start is said to have been`() {
        runner.start(world, BackupStart.UNDONE)
        assertEquals(BackupState.Failed(BackupProblem.NOT_APPLIED), turn.state.value)
        runner.start(world, BackupStart.PARTLY)
        assertEquals(BackupProblem.BROKEN, (turn.state.value as BackupState.Applied).result.tripsLeft)
    }

    @Test
    fun `a screen with the settings of before does not save them over the ones of a file`() {
        ready()
        val seen = puts.changes.value
        assertEquals("with none put it saves", "saved", puts.unlessPut(seen, { "read" }) { "saved" })
        phone.prefs.left = 0
        runner.apply(world)
        assertEquals(BackupState.Failed(BackupProblem.NOT_APPLIED), turn.state.value)
        assertEquals("nor with one that went back", "saved", puts.unlessPut(seen, { "read" }) { "saved" })
        phone.prefs.left = Int.MAX_VALUE
        ready(from.export())
        runner.apply(world)
        assertEquals(listOf(200, 1), listOf(phone.settings.load().density, phone.gallery.state().users.size))
        assertEquals("read", puts.unlessPut(seen, { "read" }) { "saved" })
        assertEquals("saved", puts.unlessPut(seen + 1, { "read" }) { "saved" })
    }
}
