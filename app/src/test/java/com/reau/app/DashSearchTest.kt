package com.reau.app

import android.content.BroadcastReceiver
import android.content.Intent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.reau.app.dash.DashFinder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The search for the dash's Wi-Fi name that runs while REau is on screen, driven by its lifecycle with no device (Android's Wi-Fi is
 * [DashSearch.Scans], recorded here): what each [DashFinder.Step] asks for, that the lists of networks are listened to once and only while
 * the name is being searched for, and that a list that arrives after the name became known is not read.
 */
class DashSearchTest {
    /** The scans of Android, kept: which receivers were put on, how many were taken off, how many scans were asked for. */
    private class RecordingScans : DashSearch.Scans {
        val registered = mutableListOf<BroadcastReceiver>()
        var unregistered = 0
        var scans = 0

        override fun listen(receiver: BroadcastReceiver) {
            registered += receiver
        }

        override fun unlisten(receiver: BroadcastReceiver) {
            unregistered++
        }

        override fun scan() {
            scans++
        }
    }

    private val owner = object : LifecycleOwner {
        override val lifecycle: Lifecycle get() = error("DashSearch does not read the owner")
    }

    /** The step is the decision itself here ([DashFinder.step] has its own tests); the read of "known" is the part that moves off the main thread. */
    private class Rig(
        var step: DashFinder.Step,
        scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined),
        io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined,
        known: () -> Boolean = { true },
    ) {
        val scans = RecordingScans()
        var asked = 0
        var learned = 0
        val search = DashSearch(scans, DashSearch.Offload(scope, io), known, decide = { step }, ask = { asked++ }, learn = { learned++ })

        /** A new list of networks arrives, to every receiver that is listening. */
        fun listArrives() = scans.registered.forEach { it.onReceive(android.content.ContextWrapper(null), Intent()) }
    }

    @Test
    fun `with the name known nothing is asked and nothing listened to`() {
        val rig = Rig(DashFinder.Step.KNOWN)
        rig.search.onResume(owner)
        assertEquals(0, rig.asked)
        assertTrue(rig.scans.registered.isEmpty())
        assertEquals(0, rig.scans.scans)
    }

    @Test
    fun `when the name cannot be searched for nothing is asked either`() {
        val rig = Rig(DashFinder.Step.CANNOT)
        rig.search.onResume(owner)
        assertEquals(0, rig.asked)
        assertTrue(rig.scans.registered.isEmpty())
    }

    @Test
    fun `without the Wi-Fi list allowed Android is asked once and no list is listened to`() {
        val rig = Rig(DashFinder.Step.ASK)
        rig.search.onResume(owner)
        assertEquals(1, rig.asked)
        assertTrue(rig.scans.registered.isEmpty())
        assertEquals(0, rig.scans.scans)
    }

    @Test
    fun `searching listens to the lists once, however many times the screen comes back`() {
        val rig = Rig(DashFinder.Step.SEARCH)
        rig.search.onResume(owner)
        rig.search.onResume(owner)
        assertEquals(1, rig.scans.registered.size)
        assertEquals("the search does not ask for the location", 0, rig.asked)
    }

    @Test
    fun `each time the screen comes on while searching a scan is asked for`() {
        val rig = Rig(DashFinder.Step.SEARCH)
        rig.search.onResume(owner)
        rig.search.onResume(owner)
        assertEquals(2, rig.scans.scans)
    }

    @Test
    fun `every list that arrives while searching is read`() {
        val rig = Rig(DashFinder.Step.SEARCH)
        rig.search.onResume(owner)
        rig.listArrives()
        rig.listArrives()
        assertEquals(2, rig.learned)
        assertEquals(0, rig.scans.unregistered)
    }

    @Test
    fun `a list that arrives after the name became known is not read and ends the listening`() {
        val rig = Rig(DashFinder.Step.SEARCH)
        rig.search.onResume(owner)
        rig.step = DashFinder.Step.KNOWN
        rig.listArrives()
        assertEquals(0, rig.learned)
        assertEquals(1, rig.scans.unregistered)
        rig.search.onPause(owner)
        assertEquals("already stopped: not taken off twice", 1, rig.scans.unregistered)
    }

    @Test
    fun `leaving the screen stops the listening, once, and coming back starts it again`() {
        val rig = Rig(DashFinder.Step.SEARCH)
        rig.search.onResume(owner)
        rig.search.onPause(owner)
        rig.search.onPause(owner)
        assertEquals(1, rig.scans.unregistered)
        rig.search.onResume(owner)
        assertEquals(2, rig.scans.registered.size)
    }

    @Test
    fun `leaving the screen with nothing listened to takes nothing off`() {
        val rig = Rig(DashFinder.Step.ASK)
        rig.search.onResume(owner)
        rig.search.onPause(owner)
        assertEquals(0, rig.scans.unregistered)
    }

    @Test
    fun `coming back with the name known after a search ends the listening`() {
        val rig = Rig(DashFinder.Step.SEARCH)
        rig.search.onResume(owner)
        rig.step = DashFinder.Step.KNOWN
        rig.search.onResume(owner)
        assertEquals(1, rig.scans.unregistered)
    }

    @Test
    fun `whether the name is known is read on the dispatcher it is given, never on the asking thread, and the decision is taken back on the scope's thread`() {
        val main = Executors.newSingleThreadExecutor { r -> Thread(r, "search-test-main") }
        val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "search-test-io") }
        try {
            val readOn = ArrayList<Thread>()
            val decidedOn = ArrayList<Thread>()
            val decided = CountDownLatch(1)
            val scans = RecordingScans()
            val scope = CoroutineScope(main.asCoroutineDispatcher() + Job())
            val search = DashSearch(
                scans, DashSearch.Offload(scope, pool.asCoroutineDispatcher()),
                known = { readOn += Thread.currentThread(); false },
                decide = { decidedOn += Thread.currentThread(); decided.countDown(); DashFinder.Step.SEARCH },
                ask = {}, learn = {},
            )
            search.onResume(owner)
            assertTrue("the decision was taken", decided.await(5, TimeUnit.SECONDS))
            main.submit {}.get(5, TimeUnit.SECONDS) // the step that follows the decision runs on the same thread, queued before this
            assertEquals(listOf("search-test-io"), readOn.map { it.name })
            assertNotSame(Thread.currentThread(), readOn.first())
            assertEquals("the decision comes back to the thread of the scope", listOf("search-test-main"), decidedOn.map { it.name })
            assertEquals("and the search it chose went on", 1, scans.registered.size)
        } finally {
            main.shutdownNow()
            pool.shutdownNow()
        }
    }

    @Test
    fun `a read still going when the screen goes off ends in nothing, nothing is listened to, scanned or asked`() {
        val main = Executors.newSingleThreadExecutor { r -> Thread(r, "search-test-main") }
        val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "search-test-io") }
        try {
            val reading = CountDownLatch(1)
            val release = CountDownLatch(1)
            val scope = CoroutineScope(main.asCoroutineDispatcher() + Job())
            val rig = Rig(DashFinder.Step.SEARCH, scope, pool.asCoroutineDispatcher()) { reading.countDown(); release.await(5, TimeUnit.SECONDS); true }
            rig.search.onResume(owner)
            assertTrue("the read started", reading.await(5, TimeUnit.SECONDS))
            assertEquals("the screen was not held for the read", 0, rig.scans.registered.size)
            rig.search.onPause(owner)
            release.countDown()
            pool.submit {}.get(5, TimeUnit.SECONDS)
            main.submit {}.get(5, TimeUnit.SECONDS)
            assertTrue("not listened to after the screen went off", rig.scans.registered.isEmpty())
            assertEquals(0, rig.scans.scans)
            assertEquals(0, rig.asked)
        } finally {
            main.shutdownNow()
            pool.shutdownNow()
        }
    }

    @Test
    fun `the activity reads the pairing for the search and for the start off the main thread`() {
        val main = java.io.File("src/main/java/com/reau/app/MainActivity.kt").readText()
        val search = main.substring(main.indexOf("private val dashSearch = DashSearch("), main.indexOf("learn = { learnDashName() }"))
        assertTrue("the search is given the I/O dispatcher", search.contains("kotlinx.coroutines.Dispatchers.IO"))
        assertTrue("the read of the pairing is the search's `known`", search.contains("known = { DashPairing.open(this).ssid.isNotBlank() }"))
        assertTrue("the decision does not open the pairing", !search.substringAfter("decide =").contains("DashPairing"))
        val start = main.substring(main.indexOf("private fun start(card: Boolean) {"), main.indexOf("private fun start(card: Boolean, nameKnown: Boolean)"))
        assertTrue("the start reads the pairing on the I/O dispatcher", start.contains("withContext(kotlinx.coroutines.Dispatchers.IO) { DashPairing.open(this@MainActivity).ssid.isNotBlank() }"))
        assertTrue("and the rest takes what was read", main.contains("granted(StartAsks.FINE_LOCATION), nameKnown,"))
        assertTrue("no other open of the pairing on the activity's thread but the stores' own", !main.contains("DashPairing.open(this).ssid.isNotBlank(),"))
    }
}
