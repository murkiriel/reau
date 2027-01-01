package com.reau.app.ui

import android.content.SharedPreferences
import com.reau.app.dash.DashPairing
import com.reau.app.data.KeystoreBackedPrefs
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.settings.FirstSteps
import com.reau.app.settings.HomeCardsStore
import com.reau.app.util.plainName
import java.io.File
import java.util.Collections
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B4: the main screen no longer opens the dash pairing (the preferences under a Keystore key) and no longer reads the "First steps" card's state on the main thread: [readHomeLoad] does it
 * on the dispatcher it is given, and the screen draws nothing until it is in. The wiring in the activity is read from the source, as the other tests of the screens do.
 */
class HomeLoadTest {
    private fun activity() = File("src/main/java/com/reau/app/MainActivity.kt").readText()

    /** A preferences store that notes the thread of every read. */
    private class Noting(private val inner: SharedPreferences, val readOn: MutableList<Thread>) : SharedPreferences by inner {
        override fun getString(key: String, defValue: String?): String? = inner.getString(key, defValue).also { readOn += Thread.currentThread() }
    }

    @Test
    fun `the stores are opened and the first steps read on the dispatcher it is given, and what is read is what comes back`() {
        val asking = Thread.currentThread()
        val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "home-load-test") }
        try {
            val readOn = Collections.synchronizedList(ArrayList<Thread>())
            val opened = Collections.synchronizedList(ArrayList<Pair<String, Thread>>())
            val cardsPrefs = KeystoreBackedPrefsTest.FakePrefs()
            val pairingPrefs = KeystoreBackedPrefsTest.FakePrefs()
            val pairing = DashPairing(KeystoreBackedPrefs(pairingPrefs, KeystoreBackedPrefsTest.SoftCipher()))
            val cards = HomeCardsStore(Noting(cardsPrefs, readOn)).also { it.setFirstSteps(FirstSteps.State.DONE) }
            val load = runBlocking {
                readHomeLoad(pool.asCoroutineDispatcher(), { opened += "pairing" to Thread.currentThread(); pairing }, { opened += "cards" to Thread.currentThread(); cards })
            }
            assertEquals(listOf("pairing", "cards"), opened.map { it.first })
            assertTrue("both are opened off the asking thread: ${opened.map { it.second.plainName() }}", opened.all { it.second !== asking && it.second.plainName() == "home-load-test" })
            assertTrue("the first steps' state is read there too: ${readOn.map { it.plainName() }}", readOn.isNotEmpty() && readOn.all { it !== asking && it.plainName() == "home-load-test" })
            assertEquals("and what was kept comes back", FirstSteps.State.DONE, load.firstSteps)
            assertTrue(load.pairingStore === pairing && load.homeCards === cards)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `the pairing is warmed where it is opened, so the screen's own reads on the main thread take what is in memory`() {
        val reads = Collections.synchronizedList(ArrayList<Thread>())
        val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "home-load-test") }
        try {
            val backing = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putString("ssid", "x").commit() }
            val counting = object : SharedPreferences by backing {
                override fun getAll(): MutableMap<String, *> = backing.all.also { reads += Thread.currentThread() }
            }
            val pairing = DashPairing(KeystoreBackedPrefs(counting, KeystoreBackedPrefsTest.SoftCipher()))
            runBlocking { readHomeLoad(pool.asCoroutineDispatcher(), { pairing }, { HomeCardsStore(KeystoreBackedPrefsTest.FakePrefs()) }) }
            assertTrue("warm() ran, on the dispatcher's thread: ${reads.map { it.plainName() }}", reads.isNotEmpty() && reads.all { it.plainName() == "home-load-test" })
            assertNotSame(Thread.currentThread(), reads.first())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `a read that fails does not stop the screen, the warming is lost and the first steps' state is the unknown one`() {
        val failing = object : SharedPreferences by KeystoreBackedPrefsTest.FakePrefs() {
            override fun getString(key: String, defValue: String?): String? = error("the file cannot be read")
            override fun getAll(): MutableMap<String, *> = error("the keystore cannot be read")
        }
        val pairing = DashPairing(KeystoreBackedPrefs(failing, KeystoreBackedPrefsTest.SoftCipher()))
        val cards = HomeCardsStore(failing)
        val load = runBlocking { readHomeLoad(kotlinx.coroutines.Dispatchers.Unconfined, { pairing }, { cards }) }
        assertEquals(FirstSteps.State.UNKNOWN, load.firstSteps)
        assertTrue(load.pairingStore === pairing && load.homeCards === cards)
    }

    @Test
    fun `the activity draws nothing until the load is in, and takes its stores from it`() {
        val main = activity()
        assertTrue(main.contains("val home = com.reau.app.ui.rememberHomeLoad(this) ?: return"))
        assertTrue(main.contains("val pairingStore = home.pairingStore") && main.contains("val homeCards = home.homeCards"))
        assertTrue(main.contains("var firstSteps by remember { mutableStateOf(home.firstSteps) }"))
        val content = main.substring(main.indexOf("setMovingContent {"))
        val until = content.indexOf("FollowFirstSteps(")
        assertTrue("it is before the first use of the stores", content.indexOf("rememberHomeLoad(") in 1 until until)
        assertFalse("no open of the pairing in the composition", content.contains("remember { DashPairing.open(this) }"))
        assertFalse("no open of the home cards in the composition", content.contains("HomeCardsStore.open(this)"))
        assertFalse("no read of the first steps in the composition", content.contains("homeCards.firstSteps()"))
        val load = File("src/main/java/com/reau/app/ui/HomeLoad.kt").readText()
        assertTrue("with nothing ahead, the read is on the I/O dispatcher, after the first composition, as before", load.contains("if (value == null) value = readHomeLoad(Dispatchers.IO,"))
        assertTrue(load.contains("): HomeLoad = withContext(dispatcher) {") && load.contains("Dispatchers.IO") && load.contains("it.warm()") && load.contains("runCatching { cards.firstSteps() }.getOrDefault(FirstSteps.State.UNKNOWN)") && load.contains("runCatching { it.warm() }"))
    }

    @Test
    fun `the What's new card is read after the first steps' state is known, so it cannot be drawn and then taken back`() {
        val main = activity()
        val firstSteps = main.indexOf("val firstStepsShown =")
        val whatsNew = main.indexOf("rememberWhatsNew(")
        assertTrue("the first steps are decided before the card that waits for them", firstSteps in 1 until whatsNew)
        assertTrue("from a state that was read, not guessed", main.indexOf("mutableStateOf(home.firstSteps)") in 1 until firstSteps)
    }

    @Test
    fun `what the application read ahead is taken once, by the first composition, and an empty hand means the screen reads as before`() {
        val load = HomeLoad(DashPairing(KeystoreBackedPrefs(KeystoreBackedPrefsTest.FakePrefs(), KeystoreBackedPrefsTest.SoftCipher())), HomeCardsStore(KeystoreBackedPrefsTest.FakePrefs()), FirstSteps.State.DONE)
        HomePreload.testOnlyReset()
        assertEquals("nothing ahead, nothing to take", null, HomePreload.take())
        HomePreload.testOnlyReset()
        HomePreload.preloadWith { load }
        assertTrue("the first look has it", HomePreload.take() === load)
        assertEquals("and a later activity of the same process reads the state as it is then", null, HomePreload.take())
        HomePreload.testOnlyReset()
    }

    @Test
    fun `a read that ends after the first look asked is dropped, so a later activity does not get the state of the start`() {
        val old = HomeLoad(DashPairing(KeystoreBackedPrefs(KeystoreBackedPrefsTest.FakePrefs(), KeystoreBackedPrefsTest.SoftCipher())), HomeCardsStore(KeystoreBackedPrefsTest.FakePrefs()), FirstSteps.State.UNKNOWN)
        HomePreload.testOnlyReset()
        // The first composition asks before the read is in: it gets nothing and reads for itself.
        assertEquals(null, HomePreload.take())
        HomePreload.preloadWith { old }
        assertEquals("the late read is of no use to the activity made later", null, HomePreload.take())
        // The same, with the ask in the middle of the read.
        HomePreload.testOnlyReset()
        HomePreload.preloadWith { assertEquals(null, HomePreload.take()); old }
        assertEquals(null, HomePreload.take())
        HomePreload.testOnlyReset()
    }

    @Test
    fun `the application reads the load ahead on a thread that is not the main one, and the first composition starts from it`() {
        val app = File("src/main/java/com/reau/app/REauApp.kt").readText()
        val thread = app.substring(app.indexOf("kotlin.concurrent.thread(name = \"dash-pairing\")"))
        assertTrue("on its own thread", thread.substringBefore("\n").contains("com.reau.app.ui.HomePreload.preload(this)"))
        val load = File("src/main/java/com/reau/app/ui/HomeLoad.kt").readText()
        assertTrue("the first composition's value is what was read ahead", load.contains("val first = remember { HomePreload.take() }") && load.contains("produceState<HomeLoad?>(initialValue = first)"))
        assertTrue("the read ahead never waits for anything on the main thread", load.substringAfter("fun take()").substringBefore("}").contains("ahead.also"))
        assertTrue("the read ahead uses the shared pairing and warms it", load.contains("readHomeLoad(Dispatchers.Unconfined, { DashPairing.open(app) }, { HomeCardsStore.open(app) })"))
        // The screen still draws nothing before a load is in: the empty hand is the null of the old rule.
        assertTrue(activity().contains("val home = com.reau.app.ui.rememberHomeLoad(this) ?: return"))
    }
}
