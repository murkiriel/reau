package com.reau.app

import android.content.BroadcastReceiver
import android.content.Intent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.reau.app.dash.DashFinder
import com.reau.app.util.plainName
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

        @Volatile var scans = 0

        override fun listen(receiver: BroadcastReceiver) {
            registered += receiver
        }

        override fun unlisten(receiver: BroadcastReceiver) {
            unregistered++
        }

        /** The ones asked for only if none was a moment ago. */
        @Volatile var repeats = 0

        override fun scan(onlyIfDue: Boolean) {
            scans++
            if (onlyIfDue) repeats++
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
        everyMs: Long = DashSearch.SCAN_EVERY_MS,
        known: () -> Boolean = { true },
    ) {
        val scans = RecordingScans()
        var asked = 0
        var learned = 0

        /** The Tripper Pod mode's answer: no search at all. */
        var off = false
        val search = DashSearch(scans, DashSearch.Offload(scope, io, everyMs), known, decide = { step }, ask = { asked++ }, learn = { learned++ }).also { it.searchOff = { off } }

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
    fun `with the search off (the pod mode) nothing is searched for, listened to or asked, whatever the decision would be`() {
        for (step in DashFinder.Step.entries) {
            val rig = Rig(step)
            rig.off = true
            rig.search.onResume(owner)
            rig.listArrives()
            assertEquals("$step: not asked", 0, rig.asked)
            assertEquals("$step: not listened to", 0, rig.scans.registered.size)
            assertEquals("$step: not scanned", 0, rig.scans.scans)
            assertEquals("$step: not read", 0, rig.learned)
        }
    }

    @Test
    fun `a list that arrives after the search went off is not read and ends the listening`() {
        val rig = Rig(DashFinder.Step.SEARCH)
        rig.search.onResume(owner)
        rig.off = true
        rig.listArrives()
        assertEquals(0, rig.learned)
        assertEquals(1, rig.scans.unregistered)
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

    /** Waits until [what] is so, a few seconds at most. */
    private fun soon(what: () -> Boolean): Boolean {
        repeat(500) { if (what()) return true else Thread.sleep(10) }
        return what()
    }

    @Test
    fun `while searching a scan is asked for again and again, for a motorcycle switched on after the screen came on`() {
        val rig = Rig(DashFinder.Step.SEARCH, everyMs = 10)
        rig.search.onResume(owner)
        assertTrue("asked for ${rig.scans.scans} times", soon { rig.scans.scans >= 4 })
        rig.search.onPause(owner)
        assertEquals("the first as the screen comes on, the others at the pace shared with the projection", 1, rig.scans.scans - rig.scans.repeats)
    }

    @Test
    fun `no scan is asked for after the screen went off or the name became known`() {
        val gone = Rig(DashFinder.Step.SEARCH, everyMs = 300)
        gone.search.onResume(owner)
        gone.search.onPause(owner)
        val known = Rig(DashFinder.Step.SEARCH, everyMs = 300)
        known.search.onResume(owner)
        known.step = DashFinder.Step.KNOWN
        known.listArrives()
        Thread.sleep(900)
        assertEquals("the screen off", 1, gone.scans.scans)
        assertEquals("the name known", 1, known.scans.scans)
    }

    @Test
    fun `the screen coming back does not add to the scans asked for by time`() {
        val rig = Rig(DashFinder.Step.SEARCH, everyMs = 1_500)
        repeat(5) { rig.search.onResume(owner) }
        assertEquals("one for each return", 5, rig.scans.scans)
        Thread.sleep(2_200)
        assertEquals("and one by time", 1, rig.scans.repeats)
        rig.search.onPause(owner)
    }

    @Test
    fun `a name that became known with no new list to say so ends the scans`() {
        val rig = Rig(DashFinder.Step.SEARCH, everyMs = 200)
        rig.search.onResume(owner)
        rig.step = DashFinder.Step.KNOWN
        Thread.sleep(900)
        assertEquals(1, rig.scans.scans)
    }

    @Test
    fun `the search called off while it runs, as with the Pod chosen, ends the scans`() {
        val rig = Rig(DashFinder.Step.SEARCH, everyMs = 200)
        rig.search.onResume(owner)
        rig.off = true
        rig.listArrives()
        Thread.sleep(900)
        assertEquals(1, rig.scans.scans)
    }

    @Test
    fun `a name typed and then undone has the search start again, once, and no other letter does`() {
        val rig = Rig(DashFinder.Step.KNOWN)
        rig.search.onResume(owner)
        rig.step = DashFinder.Step.SEARCH
        rig.search.afterName("RE_AB12_345679")
        assertEquals("still a dash's name", 0, rig.scans.scans)
        rig.search.afterName("")
        assertEquals("known as the screen came on, and now gone", 1, rig.scans.scans)

        val saved = Rig(DashFinder.Step.KNOWN)
        saved.search.onResume(owner)
        saved.step = DashFinder.Step.SEARCH
        saved.search.afterName("RE_")
        assertEquals("the first letter taken off a name that was saved", 1, saved.scans.scans)

        val typing = Rig(DashFinder.Step.SEARCH, known = { false })
        typing.search.onResume(owner)
        listOf("R", "RE", "RE_").forEach(typing.search::afterName)
        assertEquals("it was never one", 1, typing.scans.scans)
        typing.search.afterName("RE_AB12_345678")
        typing.search.afterName("X")
        typing.search.afterName("XY")
        assertEquals(2, typing.scans.scans)
    }

    @Test
    fun `a name the search found while another was being typed counts as known, and undone it is searched for again`() {
        val known = java.util.concurrent.atomic.AtomicBoolean(false)
        val rig = Rig(DashFinder.Step.SEARCH, everyMs = 200, known = known::get)
        rig.search.onResume(owner)
        rig.search.afterName("R")
        val before = rig.scans.scans
        known.set(true)
        rig.step = DashFinder.Step.KNOWN
        Thread.sleep(600)
        rig.step = DashFinder.Step.SEARCH
        rig.search.afterName("")
        assertEquals(before + 1, rig.scans.scans)
    }

    @Test
    fun `each turn finds its scan due, and seldom enough to be of use`() {
        assertTrue(DashSearch.SCAN_EVERY_MS > com.reau.app.dash.ScanPace.EVERY_MS)
        assertTrue(DashSearch.SCAN_EVERY_MS <= 40_000)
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
    fun `the dash forgotten on the screen starts the search again at once, with no coming back to the app`() {
        val rig = Rig(DashFinder.Step.KNOWN)
        rig.search.onResume(owner)
        assertTrue(rig.scans.registered.isEmpty())

        rig.step = DashFinder.Step.SEARCH
        rig.search.again()

        assertEquals(1, rig.scans.registered.size)
        assertEquals(1, rig.scans.scans)
        rig.listArrives()
        assertEquals("and the lists are read", 1, rig.learned)
    }

    @Test
    fun `looking anew with the screen off does nothing, the next onResume looks`() {
        val rig = Rig(DashFinder.Step.SEARCH)
        rig.search.again()
        rig.search.onResume(owner)
        rig.search.onPause(owner)
        rig.search.again()

        assertEquals(1, rig.scans.registered.size)
        assertEquals(1, rig.scans.scans)
        assertEquals(1, rig.scans.unregistered)
    }

    @Test
    fun `the activity has the search look anew after the dash is forgotten, with the projection off and on, and after the Pod is changed for the dash`() {
        val main = java.io.File("src/main/java/com/reau/app/MainActivity.kt").readText()
        val forget = main.substring(main.indexOf("onForgetDash = {"), main.indexOf("onForgetPod = {"))
        // The Keystore is read and written off the main thread, in the order of before: the others held, the projection stopped and waited for, the dash forgotten, the screen told.
        val steps = listOf(
            "holdForForget()", "if (on) ProjectionService.stop(this)", "forgetScope.launch {", "projection.first { it.phase == Phase.STOPPED }",
            "val cleared = forgetDash(app, pairingStore).toUi()", "runOnUiThread { if (!isDestroyed) forgotten(setPairing, cleared) }",
        ).map { forget.indexOf(it) }
        assertTrue("$steps", steps.all { it >= 0 } && steps == steps.sorted())
        assertEquals("by no other way", 1, Regex("""forgetDash\(""").findAll(forget).count())
        assertTrue(main.contains("setPairing(cleared).also { dashSearch.again() }"))
        assertTrue("a name undone, letter by letter", main.contains("savePairing(pairingStore, typed).also { dashSearch.afterName(it.ssid) }"))
        val saved = main.substring(main.indexOf("private fun saved("), main.indexOf("private fun toggle("))
        assertTrue("the panel's type changed", saved.contains("dashSearch.afterSettings(before, it)"))
    }

    @Test
    fun `the Pod changed for the dash looks anew, any other change of the settings does not`() {
        val rig = Rig(DashFinder.Step.SEARCH)
        rig.search.onResume(owner)
        val dash = com.reau.app.settings.REauSettings()
        rig.search.afterSettings(dash, dash.copy(dashWeather = !dash.dashWeather))
        assertEquals(1, rig.scans.scans)
        rig.search.afterSettings(dash.copy(tripperPod = true), dash)
        assertEquals(2, rig.scans.scans)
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
            assertEquals(listOf("search-test-io"), readOn.map { it.plainName() })
            assertNotSame(Thread.currentThread(), readOn.first())
            assertEquals("the decision comes back to the thread of the scope", listOf("search-test-main"), decidedOn.map { it.plainName() })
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
    fun `an old read that ends after a newer one does not act, a learning is not started after the listening stopped`() {
        val main = Executors.newSingleThreadExecutor { r -> Thread(r, "search-test-main") }
        val pool = Executors.newFixedThreadPool(3) { r -> Thread(r, "search-test-io") }
        try {
            val reads = java.util.concurrent.atomic.AtomicInteger()
            val slowReading = CountDownLatch(1)
            val release = CountDownLatch(1)
            val slowEnded = CountDownLatch(1)
            val scans = RecordingScans()
            val learned = java.util.concurrent.atomic.AtomicInteger()
            val scope = CoroutineScope(main.asCoroutineDispatcher() + Job())
            val search = DashSearch(
                scans, DashSearch.Offload(scope, pool.asCoroutineDispatcher()),
                // The 1st read (the screen comes on) says "not known"; the 2nd (a list of networks) is slow and says "not known" late; the 3rd (the next list) says "known".
                known = {
                    when (reads.incrementAndGet()) {
                        1 -> false
                        2 -> { slowReading.countDown(); release.await(5, TimeUnit.SECONDS); slowEnded.countDown(); false }
                        else -> true
                    }
                },
                decide = { known -> if (known) DashFinder.Step.KNOWN else DashFinder.Step.SEARCH },
                ask = {}, learn = { learned.incrementAndGet() },
            )
            search.onResume(owner)
            awaitUntil { scans.registered.size == 1 }
            val list = { scans.registered.single().onReceive(android.content.ContextWrapper(null), Intent()) }
            list()
            assertTrue("the slow read started", slowReading.await(5, TimeUnit.SECONDS))
            list()
            awaitUntil { scans.unregistered == 1 }
            release.countDown()
            assertTrue("the slow read ended", slowEnded.await(5, TimeUnit.SECONDS))
            Thread.sleep(100) // what the old read would do runs on the main thread a moment after it ends
            main.submit {}.get(5, TimeUnit.SECONDS)
            assertEquals("the old read ended after the newer one and learned nothing", 0, learned.get())
            assertEquals("and the listening did not start again", 1, scans.registered.size)
            assertEquals(1, scans.unregistered)
        } finally {
            main.shutdownNow()
            pool.shutdownNow()
        }
    }

    private fun awaitUntil(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition()) {
            assertTrue("waited too long", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    @Test
    fun `the activity reads the pairing for the search and for the start off the main thread`() {
        val main = java.io.File("src/main/java/com/reau/app/MainActivity.kt").readText()
        val search = main.substring(main.indexOf("private val dashSearch = DashSearch("), main.indexOf("learn = { learnDashName() }"))
        assertTrue("the search is given the I/O dispatcher", search.contains("kotlinx.coroutines.Dispatchers.IO"))
        assertTrue("the read of the pairing is the search's `known`", search.contains("known = { DashName.isDashName(DashPairing.open(this).ssid) }"))
        assertTrue("the decision does not open the pairing", !search.substringAfter("decide =").contains("DashPairing"))
        val start = main.substring(main.indexOf("private fun start(card: Boolean, ran: () -> Unit = {}) ="), main.indexOf("private fun start(card: Boolean, nameKnown: Boolean)"))
        assertTrue("the start hands the read to PanelAsk, with the activity's scope", start.contains("com.reau.app.ui.PanelAsk.start(this, lifecycleScope, card, ran)"))
        val ask = java.io.File("src/main/java/com/reau/app/ui/PanelAsk.kt").readText()
        assertTrue("which reads the pairing on the I/O dispatcher", ask.contains("withContext(Dispatchers.IO) { beforeStart(context, card) }"))
        assertTrue("which reads it", java.io.File("src/main/java/com/reau/app/ui/PanelAsk.kt").readText().contains("DashPairing.open(context).ssid.isNotBlank()"))
        assertTrue("and the rest takes what was read", main.contains("granted(StartAsks.FINE_LOCATION), nameKnown,"))
        assertTrue("no other open of the pairing on the activity's thread but the stores' own", !main.contains("DashPairing.open(this).ssid.isNotBlank(),"))
    }
}
