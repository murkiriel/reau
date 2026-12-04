package com.reau.app.debug

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * What the instrumented tests' runner keeps beside the app's preferences and how it goes back, also when the run died (04/12/2026: the rider's app opened with
 * the settings of a cut test run). The ordering of the providers that makes it happen before anything reads a setting is held here too.
 */
class TestStateKeeperTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val data get() = tmp.root
    private fun prefs(name: String) = File(data, "shared_prefs/$name")

    private fun write(name: String, text: String) {
        File(data, "shared_prefs").mkdirs()
        prefs(name).writeText(text)
    }

    @Test
    fun `the copy keeps the preferences of the rider and puts them back after the run changed them`() {
        write("settings.xml", "rider")
        write("reau_debug_brand.xml", "xiaomi")
        TestStateKeeper.keepPrefs(data)
        assertTrue(TestStateKeeper.hasLeftover(data))
        write("settings.xml", "test plan")
        write("added_by_test.xml", "x")
        assertTrue(TestStateKeeper.putBackPrefs(data))
        assertEquals("rider", prefs("settings.xml").readText())
        assertEquals("xiaomi", prefs("reau_debug_brand.xml").readText())
        assertFalse("what the test added goes", prefs("added_by_test.xml").exists())
        assertFalse(TestStateKeeper.hasLeftover(data))
    }

    @Test
    fun `a run that died is put back by the next start, before anything reads a setting`() {
        write("settings.xml", "rider")
        TestStateKeeper.keepPrefs(data)
        write("settings.xml", "videoPace=ORIGINAL fpsCeiling=4") // the run changed it and died: nothing put it back
        // The next process (a run's or the rider's opening) starts: the starter puts it back first.
        assertTrue(TestStateKeeper.putBackPrefs(data))
        assertEquals("rider", prefs("settings.xml").readText())
        assertFalse("nothing is left to put back twice", TestStateKeeper.putBackPrefs(data))
    }

    @Test
    fun `with no copy nothing is touched`() {
        write("settings.xml", "rider")
        assertFalse(TestStateKeeper.putBackPrefs(data))
        assertEquals("rider", prefs("settings.xml").readText())
    }

    @Test
    fun `a copy already there is the older one and is not made over`() {
        write("settings.xml", "rider")
        TestStateKeeper.keepPrefs(data)
        write("settings.xml", "test plan")
        TestStateKeeper.keepPrefs(data)
        TestStateKeeper.putBackPrefs(data)
        assertEquals("rider", prefs("settings.xml").readText())
    }

    @Test
    fun `a copy cut in the middle is not taken for a copy`() {
        write("settings.xml", "rider")
        File(data, "shared_prefs.kept-by-tests.partial").mkdirs()
        File(data, "shared_prefs.kept-by-tests.partial/settings.xml").writeText("half")
        assertFalse(TestStateKeeper.hasLeftover(data))
        assertFalse(TestStateKeeper.putBackPrefs(data))
        assertEquals("rider", prefs("settings.xml").readText())
        // The next copy starts over, and leaves no partial one behind.
        TestStateKeeper.keepPrefs(data)
        assertFalse(File(data, "shared_prefs.kept-by-tests.partial").exists())
        assertEquals("rider", File(data, "shared_prefs.kept-by-tests/settings.xml").readText())
    }

    @Test
    fun `a cleared app with no preferences folder yet has an empty copy and goes back to none`() {
        TestStateKeeper.keepPrefs(data)
        assertTrue(TestStateKeeper.hasLeftover(data))
        write("settings.xml", "test")
        TestStateKeeper.putBackPrefs(data)
        assertFalse(prefs("settings.xml").exists())
    }

    @Test
    fun `the faked brand is off for the run and comes back with the copy`() {
        write("settings.xml", "rider")
        write("reau_debug_brand.xml", "xiaomi")
        TestStateKeeper.keepPrefs(data)
        assertTrue(TestStateKeeper.neutralizeBrandFake(data))
        assertFalse("the run is under the phone's own brand", prefs("reau_debug_brand.xml").exists())
        assertEquals("the rest of the preferences stay", "rider", prefs("settings.xml").readText())
        TestStateKeeper.putBackPrefs(data)
        assertEquals("xiaomi", prefs("reau_debug_brand.xml").readText())
        assertFalse("nothing to take off when no brand is faked", File(data, "none").let { TestStateKeeper.neutralizeBrandFake(it) })
    }

    @Test
    fun `the language is written down once and goes back once`() {
        TestStateKeeper.keepLocale(data, "es")
        TestStateKeeper.keepLocale(data, "pt-BR") // a second run over a dead one: the first note is the language to go back to
        var applied: String? = null
        assertTrue(TestStateKeeper.putBackLocale(data) { applied = it })
        assertEquals("es", applied)
        var again: String? = null
        assertFalse(TestStateKeeper.putBackLocale(data) { again = it })
        assertNull(again)
    }

    @Test
    fun `an empty note is the system's language`() {
        TestStateKeeper.keepLocale(data, "")
        var applied: String? = null
        assertTrue(TestStateKeeper.putBackLocale(data) { applied = it })
        assertEquals("", applied)
    }

    @Test
    fun `the runner puts back before it copies, copies before the application starts, and the starter puts back too`() {
        val runner = File("src/androidTest/java/com/reau/app/KeepAppStateRunner.kt").readText()
        val onCreate = runner.substringAfter("override fun onCreate(arguments: Bundle?) {").substringBefore("override fun onStart()")
        val order = listOf("TestStateKeeper.putBackPrefs(dataDir)", "TestStateKeeper.keepPrefs(dataDir)", "TestStateKeeper.neutralizeBrandFake(dataDir)", "super.onCreate(arguments)")
            .map { onCreate.indexOf(it) }
        assertTrue("all four in onCreate: $order", order.all { it >= 0 })
        assertEquals("in this order", order.sorted(), order)
        val onStart = runner.substringAfter("override fun onStart()").substringBefore("override fun finish")
        assertFalse("onStart is too late to put back (the app has read the settings by then)", "putBackPrefs" in onStart)
        assertTrue("an undo of the system's changes comes first in onStart", onStart.indexOf("SystemChanges.undoAll()") in 0..onStart.indexOf("super.onStart()"))
        val starter = File("src/debug/java/com/reau/app/debug/TestStateStarter.kt").readText()
        assertTrue("the starter puts the preferences back", "TestStateKeeper.putBackPrefs(dataDir)" in starter)
        assertTrue("and the language", "TestStateKeeper.putBackLocale(dataDir)" in starter)
    }

    @Test
    fun `the starter of the state is created before the starter of the brand and the application, and only in the debug build`() {
        val manifest = File("src/debug/AndroidManifest.xml").readText()
        fun orderOf(name: String): Int? {
            val element = Regex("""<provider[^>]*android:name="\.debug\.$name"[^>]*/>""").find(manifest)?.value ?: return null
            return Regex("""android:initOrder="(-?\d+)"""").find(element)?.groupValues?.get(1)?.toInt()
        }
        val state = orderOf("TestStateStarter")
        val brand = orderOf("BrandFakeStarter") ?: 0
        assertTrue("TestStateStarter has an initOrder: $state", state != null)
        assertTrue("it comes first (a higher number is created first): $state > $brand", state!! > brand)
        for (f in File("src/main").walkTopDown().filter { it.isFile }) {
            val text = f.readText()
            assertFalse("${f.name}: the release must not know the starter", "TestStateStarter" in text || "kept-by-tests" in text)
        }
        assertFalse(File("src/release").walkTopDown().any { it.isFile && ("kept-by-tests" in it.readText() || "TestStateStarter" in it.readText()) })
    }
}
