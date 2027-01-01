package com.reau.app.trips

import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.settings.REauSettings
import com.reau.app.util.MonotonicClock
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the page asks of the trips, with a recording under way and with none. */
class TripWatchTest {
    /** A recording that says what it was asked. [erased]: what it answers to an erasing. */
    private class Run(var erased: Boolean? = true) : TripRun {
        override fun mark() = TripMarking(TripMarked.NO_TRIP)
        val asked = ArrayList<String>()
        val threads = ArrayList<Thread>()

        /** The files that it erases, as the real one does. */
        var erasing: TripStore? = null
        override var movedMs: Long? = null

        override fun look() {
            asked += "look"
            threads += Thread.currentThread()
        }

        override fun erase(ids: List<Long>, after: (TripStore) -> Boolean): Boolean? = erased

        override fun erase(id: Long?): Boolean? {
            asked += "erase $id"
            threads += Thread.currentThread()
            return erasing?.run { if (id == null) eraseAll() else erase(id) } ?: erased
        }

        override fun end() = Unit
    }

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var android: TestAndroid
    private val files by lazy { listOf(1L, 2L, 3L).map(TripWatch.store(android.context)::fileOf) }

    @Before
    fun setUp() {
        android = TestAndroid(tmp.root)
        android.ofWatch("settings", REauSettings(tripHistory = true, tripHistoryAnswered = true, useLocation = true))
        for (file in files) file.apply { parentFile!!.mkdirs() }.writeBytes(ByteArray(9))
    }

    @After
    fun tearDown() = android.forget()

    private fun record(): Run {
        val run = Run()
        val runs = TripRuns(MutableStateFlow(Projection(Phase.RUNNING)), MutableStateFlow(1L), CoroutineScope(Dispatchers.Unconfined)) { run }
        runs.follow(REauSettings(tripHistory = true, tripHistoryAnswered = true))
        android.ofWatch("runs", runs)
        return run
    }

    @Test
    fun `with no recording the page looks at the phone by itself`() = runBlocking {
        TripWatch.look(android.context)
        // The room is asked of Android too, and the test's has none.
        assertEquals(TripHindrance.NO_ROOM, TripWatch.status.value.hindrance)
        android.granted.clear()
        TripWatch.look(android.context)
        assertEquals(TripHindrance.NO_PERMISSION, TripWatch.status.value.hindrance)
        assertNull("nobody records, so nobody knows of the bike", TripWatch.movedMs())
    }

    @Test
    fun `with no recording the page erases the files by itself, and the list is told`() = runBlocking {
        assertEquals("a folder that Android copies nowhere", File(tmp.root, "trips"), files[0].parentFile)
        assertSame("one store for the app, or each screen would open every file again", TripWatch.store(android.context), TripWatch.store(android.context))
        assertTrue(TripWatch.erase(android.context, 2))
        assertEquals(listOf(true, false, true), files.map { it.exists() })
        assertEquals(1, TripWatch.status.value.changes)
        assertTrue(TripWatch.erase(android.context, null))
        assertEquals(listOf(false, false, false), files.map { it.exists() })
        assertEquals(2, TripWatch.status.value.changes)
    }

    @Test
    fun `the recording under way looks and erases itself, and nobody else touches its files`() = runBlocking {
        val run = record()
        android.granted.clear()
        TripWatch.look(android.context)
        assertNull("it is the recording that says what is in the way", TripWatch.status.value.hindrance)
        assertTrue(TripWatch.erase(android.context, 2))
        run.erased = false
        assertFalse("a file that would not go", TripWatch.erase(android.context, null))
        assertEquals(listOf("look", "erase 2", "erase null"), run.asked)
        assertEquals(listOf(true, true, true), files.map { it.exists() })
        for (thread in run.threads) assertNotSame("it waits for a disk", Thread.currentThread(), thread)
    }

    @Test
    fun `a recording that was over already leaves the erasing to the page`() = runBlocking {
        record().erased = null
        assertTrue(TripWatch.erase(android.context, 2))
        assertEquals(listOf(true, false, true), files.map { it.exists() })
    }

    @Test
    fun `an erasing takes what was handed to another app too, with a recording under way or with none`() = runBlocking {
        val post = TripPost.of(android.context)
        val sent = checkNotNull(post.put { it.write(1); "REau_2026-03-21.gpx" })
        assertTrue(TripWatch.erase(android.context, 2))
        assertFalse(sent.exists())
        val run = record()
        val again = checkNotNull(post.put { it.write(1); "REau_2026-03-21.png" })
        run.erased = false
        assertFalse("the trip is still there", TripWatch.erase(android.context, 3))
        assertFalse("and its copy is not", again.exists())
    }

    @Test
    fun `what another REau left to other apps an hour ago is taken away when the trips are first asked for`() = runBlocking {
        val post = TripPost.of(android.context)
        val (old, young) = (1..2).map { checkNotNull(post.put { it.write(1); "REau_2026-03-21.gpx" }) }
        old.parentFile!!.setLastModified(System.currentTimeMillis() - TripPost.KEEP_MS - 60_000)
        android.ofWatch("kept", null)
        TripWatch.store(android.context)
        waitFor { !old.exists() }
        assertEquals("the other may still be read", listOf(false, true), listOf(old.exists(), young.exists()))
    }

    private suspend fun waitFor(what: () -> Boolean) {
        val until = System.nanoTime() + 10_000_000_000
        while (!what() && System.nanoTime() < until) delay(5)
    }

    @Test
    fun `and what it left a moment ago goes when its hour is over, with nobody asking again`() = runBlocking {
        val sent = checkNotNull(TripPost.of(android.context).put { it.write(1); "REau_2026-03-21.gpx" })
        val left = 700
        sent.parentFile!!.setLastModified(System.currentTimeMillis() - TripPost.KEEP_MS + left)
        android.ofWatch("kept", null)
        TripWatch.store(android.context)
        delay(left / 3L)
        assertTrue("not before", sent.exists())
        waitFor { !sent.exists() }
        assertFalse(sent.exists())
    }

    @Test
    fun `what the rider asks of the files is done off the screen's thread, and the list is told, also when it failed`() = runBlocking {
        var on: Thread? = null
        assertTrue(TripWatch.change(android.context) { store -> store.notes.write(2, TripNote("a name")).also { on = Thread.currentThread() } })
        assertNotSame("it waits for a disk", Thread.currentThread(), on)
        assertEquals("a name", TripWatch.store(android.context).notes.of(2)!!.name)
        assertEquals(1, TripWatch.status.value.changes)
        assertFalse("nothing of it comes out", TripWatch.change(android.context) { throw java.io.IOException(files[0].path) })
        assertFalse(TripWatch.change(android.context) { false })
        assertEquals("some of it may have been done", 3, TripWatch.status.value.changes)
    }

    @Test
    fun `what the rider asked for is done, with the page left at once too`() = runBlocking {
        var done = false
        launch {
            coroutineContext.job.cancel()
            TripWatch.change(android.context) { true.also { done = true } }
        }.join()
        assertTrue(done)
        launch {
            coroutineContext.job.cancel()
            TripWatch.erase(android.context, 2)
        }.join()
        assertEquals("an erasing too, which was said to be done", listOf(true, false, true), files.map { it.exists() })
    }

    /** The page may have been left and opened again: the new one does not know that a copy is still coming back. */
    @Test(timeout = 30_000)
    fun `all erased from another page while a copy comes back, they are gone, with a recording under way or with none`() = runBlocking {
        val other = TripFiles(File(tmp.root, "another phone"))
        repeat(4) {
            other.turnOn().ride(60).turnOff()
            other.clock.pass(2 * TripRules.PAUSE_MS)
        }
        val copy = ByteArrayOutputStream().also { TripCopy(other.store).write(it) }.toByteArray()
        for (recording in listOf(false, true)) {
            if (recording) record().erasing = TripWatch.store(android.context)
            var entry = 0
            var back: TripsBack? = null
            val coming = launch(Dispatchers.IO) {
                TripWatch.change(android.context) { store ->
                    back = TripCopy(store) { if (entry++ == 4) runBlocking { assertTrue(TripWatch.erase(android.context, null)) } }.read({ copy.inputStream() })
                    true
                }
            }
            coming.join()
            assertEquals(2 to true, back!!.added to back!!.lacking)
            assertEquals(emptyList<Long>(), TripWatch.store(android.context).ids())
        }
    }

    @Test
    fun `the log of a trip is looked for where REau writes it, off the screen's thread, and neither of the two files is touched`() = runBlocking {
        TripRig(files[0].parentFile!!).turnOn(TripRig.DASH).ride(120).turnOff()
        val trip = TripWatch.store(android.context).entries().single()
        val ride = MadeUpPhone(File(tmp.root, "diag"), nowMs = trip.id - 5_000).process().turnOn().pass(65_000).say("[aa] [AA] W: Decoder stall detected").pass(60_000).say("[ui] x").file
        val before = listOf(ride, TripWatch.store(android.context).fileOf(trip.id)).map { it.readBytes() to it.lastModified() }
        val log = checkNotNull(TripWatch.logOf(android.context, trip))
        assertEquals(listOf(TripTrouble.PICTURE_STILL to trip.id + 60_000), log.signs.map { it.trouble to it.atMs })
        assertEquals(listOf(ride), log.spots.map { it.file })
        assertNotSame("it waits for a disk", Thread.currentThread(), android.filesAskedOn)
        for ((file, was) in listOf(ride, TripWatch.store(android.context).fileOf(trip.id)).zip(before)) {
            assertArrayEquals(was.first, file.readBytes())
            assertEquals(was.second, file.lastModified())
        }
    }

    @Test
    fun `whatever goes wrong with the log is a log not found, and a trip that is gone has none`() = runBlocking {
        TripRig(files[0].parentFile!!).turnOn(TripRig.DASH).ride(120).turnOff()
        val trip = TripWatch.store(android.context).entries().single()
        android.broken = true
        val none = checkNotNull(TripWatch.logOf(android.context, trip))
        assertEquals(listOf(0, 0, false), listOf(none.spots.size, none.signs.size, none.whole))
        TripWatch.erase(android.context, trip.id)
        assertNull(TripWatch.logOf(android.context, trip))
    }

    @Test
    fun `when the bike last moved is told on the clock of who asks`() {
        val run = record()
        assertNull(TripWatch.movedMs())
        // The test's Android stands at 0: moved 5 s before it.
        run.movedMs = -5_000
        val now = MonotonicClock.nowMs()
        assertTrue(checkNotNull(TripWatch.movedMs()) in now - 5_000..now + 55_000)
    }
}
