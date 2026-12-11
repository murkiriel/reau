package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.experimentalRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Tripper Pod em vez do painel" (the owner's request of 11/12/2026, phase E3 of the pod's branch): an experiment of the test build only, off by default. In this phase it changes nothing of the
 * projection: it only lets the test build open the pod's lab screen. A release never has it on, and never has the row. The projection will read it when the pod is ready (phase E4); until then a
 * change of it asks for no live step.
 */
class TripperPodSettingTest {
    private val on = REauSettings(tripperPod = true)
    private val off = REauSettings(tripperPod = false)

    @Test
    fun `off by default, in the class, in the store and after sanitizing`() {
        assertFalse(REauSettings().tripperPod)
        assertFalse(SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().tripperPod)
        assertFalse(REauSettings().tripperPodInUse(debugBuild = true))
        assertFalse(REauSettings().sanitized(debugBuild = true).tripperPod)
    }

    @Test
    fun `a debug build uses the rider's choice and a release never does`() {
        assertTrue(on.tripperPodInUse(debugBuild = true))
        assertFalse(off.tripperPodInUse(debugBuild = true))
        assertFalse(on.tripperPodInUse(debugBuild = false))
        assertTrue(on.sanitized(debugBuild = true).tripperPod)
        assertFalse("a release reads it off", on.sanitized(debugBuild = false).tripperPod)
        val stored = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(stored).save(on)
        assertTrue("a file a test build wrote says on", SettingsStore(stored).load().tripperPod)
        assertFalse("and a release does not use it", SettingsStore(stored).load().tripperPodInUse(debugBuild = false))
        val release = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(release).save(on.sanitized(debugBuild = false))
        assertEquals("a release stores it off", false, release.map["tripper_pod"])
        assertTrue(
            "the only source of the in-use answer is the build and the switch",
            File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
                .contains("fun tripperPodInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && tripperPod"),
        )
    }

    @Test
    fun `the choice is stored under its own key, read back, and kept by a later save`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(on)
        assertEquals(true, prefs.map["tripper_pod"])
        assertTrue(SettingsStore(prefs).load().tripperPod)
        SettingsStore(prefs).save(SettingsStore(prefs).load().copy(density = 200))
        assertTrue("a later save keeps the on", SettingsStore(prefs).load().tripperPod)
        SettingsStore(prefs).save(off)
        assertEquals(false, prefs.map["tripper_pod"])
        assertFalse(SettingsStore(prefs).load().tripperPod)
        val older = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(older).save(REauSettings())
        older.map.remove("tripper_pod")
        assertFalse("a file with no key reads the default, off", SettingsStore(older).load().tripperPod)
    }

    @Test
    fun `the ride log says it, in the settings line and in a change`() {
        assertTrue("tripperPod=false" in SettingsInUse.line(off))
        assertTrue("tripperPod=true" in SettingsInUse.line(on))
        assertEquals(listOf("tripperPod: false -> true"), off.changesTo(on))
        assertTrue("tripperPod" in SettingsInUse.LOGGED)
    }

    @Test
    fun `a change of the switch asks for no live step, and nothing the dash's code reads knows it`() {
        assertTrue(com.reau.app.service.LiveTuning.steps(off, on).isEmpty())
        assertEquals("the configuration Android Auto is told", off.aaConfigOf(debugBuild = true), on.aaConfigOf(debugBuild = true))
        assertEquals("the video's settings", com.reau.app.stream.VideoLoop.Settings().withRider(off), com.reau.app.stream.VideoLoop.Settings().withRider(on))
        for (name in listOf("service/ProjectionMachine.kt", "service/ProjectionService.kt", "service/LiveSides.kt", "dash/DashSession.kt", "stream/VideoLoop.kt")) {
            assertFalse("$name reads the switch: only the choice of the sides does (SidesChoice)", Regex("""tripperPod""", RegexOption.IGNORE_CASE).containsMatchIn(File("src/main/java/com/reau/app/$name").readText()))
        }
    }

    @Test
    fun `the row is in the section of the test build and not in a release's, with no chip, and opens the lab only with the switch on`() {
        assertTrue(experimentalRows(REauSettings(), {}, debugBuild = true).size >= 7)
        assertEquals(0, experimentalRows(REauSettings(), {}, debugBuild = false).size)
        val sources = File("src/main/java/com/reau/app/ui/ExperimentalSection.kt").readText()
        assertTrue(sources, "{ TripperPod(s, change) }" in sources)
        val row = File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText().substringAfter("internal fun TripperPod(").substringBefore("\n}\n")
        assertTrue(row, "stringResource(R.string.tripper_pod_title), s.tripperPod, { change(s.copy(tripperPod = it)) }, \"tripper_pod\"," in row)
        assertTrue(row, "sub = stringResource(R.string.tripper_pod_sub)" in row)
        assertTrue(row, "Info(stringResource(R.string.tripper_pod_title), stringResource(R.string.tripper_pod))" in row)
        assertFalse("it will count from the next connection: no chip", "now = true" in row)
        assertTrue("the lab's button is under the switch only when it is on", "below = if (s.tripperPod) {" in row)
        assertTrue(row, "PodLabEntry.open(context)" in row)
    }

    @Test
    fun `the lab is reached by the name of a class only the debug build has`() {
        val entry = File("src/main/java/com/reau/app/ui/PodLabEntry.kt").readText()
        assertTrue(entry, "const val ACTIVITY = \"com.reau.app.debug.PodLabActivity\"" in entry)
        assertTrue(entry, "Intent().setClassName(context.packageName, ACTIVITY)" in entry)
        assertTrue("a release has no such class: nothing to open", "catch (_: ActivityNotFoundException)" in entry)
        assertTrue(File("src/debug/java/com/reau/app/debug/PodLabActivity.kt").isFile)
        assertTrue("the activity asks for the permissions only with the switch on", "tripperPodInUse()" in File("src/debug/java/com/reau/app/debug/PodLabActivity.kt").readText())
        assertTrue(
            "and only when it is open",
            File("src/debug/java/com/reau/app/debug/PodLabActivity.kt").readText().contains("if (on && missing.value.isNotEmpty() && savedInstanceState == null) asker.launch("),
        )
    }

    private val folders = listOf("values", "values-pt", "values-es", "values-hi")
    private fun xml(folder: String) = File("src/main/res/$folder/strings.xml").readText()

    @Test
    fun `the four texts exist in four languages, the title is red and says experimental`() {
        val titles = mapOf(
            "values" to "Tripper Pod instead of the dash (experimental)", "values-pt" to "Tripper Pod em vez do painel (experimental)",
            "values-es" to "Tripper Pod en lugar del panel (experimental)", "values-hi" to "डैश की जगह Tripper Pod (प्रायोगिक)",
        )
        for (folder in folders) {
            for (name in listOf("tripper_pod_title", "tripper_pod_sub", "tripper_pod", "tripper_pod_open_lab")) {
                assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml(folder)))
            }
            assertTrue(folder, "<string name=\"tripper_pod_title\">${titles.getValue(folder)}</string>" in xml(folder))
        }
    }

    @Test
    fun `the (i) says the switch changes the mode, that nothing of the dash works in it, that it counts from the next connection and that it may be removed`() {
        val said = mapOf(
            "values" to listOf("instead of the dash", "nothing of the dash works", "REau asks for it", "next connection", "is a test that may be removed in a later version"),
            "values-pt" to listOf("em vez do painel", "nada do painel funciona", "o REau pede que você o digite", "próxima conexão", "é um teste que pode sair numa próxima versão"),
            "values-es" to listOf("en lugar del panel", "nada del panel funciona", "REau te pide que lo escribas", "próxima conexión", "es una prueba que puede salir en una próxima versión"),
        )
        for ((folder, phrases) in said) {
            val long = Regex("""<string name="tripper_pod">(.*?)</string>""").find(xml(folder))!!.groupValues[1]
            for (phrase in phrases) assertTrue("$folder: $phrase in $long", phrase in long)
            assertTrue(folder, "Tripper Pod" in long && "Bluetooth" in long && "PIN" in long)
            assertFalse("it no longer says the switch changes nothing", "does not yet change" in long || "ainda não muda" in long || "todavía no cambia" in long)
        }
        val hindi = Regex("""<string name="tripper_pod">(.*?)</string>""").find(xml("values-hi"))!!.groupValues[1]
        assertTrue(hindi, "डैश का कुछ भी काम नहीं करता" in hindi && "अगले संस्करण में हट सकता है" in hindi && "Tripper Pod" in hindi && "PIN" in hindi)
    }

    @Test
    fun `no public text speaks of an official app, the firmware, a bench or how the pod was studied`() {
        val forbidden = Regex("""official|oficial|firmware|decompil|reverse|emulator|emulador|bancada|bench|talks to""", RegexOption.IGNORE_CASE)
        val texts = mutableListOf<String>()
        for (folder in folders) {
            for (name in listOf("tripper_pod_title", "tripper_pod_sub", "tripper_pod", "tripper_pod_open_lab")) {
                texts += Regex("""<string name="$name">(.*?)</string>""").find(xml(folder))!!.groupValues[1]
            }
            texts += File("src/debug/res/$folder/pod_lab.xml").readText()
        }
        texts += File("src/debug/AndroidManifest.xml").readText().substringAfter("<manifest").substringBefore("<application>")
        for (text in texts) assertFalse("a public text says: $text", forbidden.containsMatchIn(text))
        for (changelog in listOf("../CHANGELOG.md", "../CHANGELOG.pt-br.md", "../CHANGELOG.es.md")) {
            val line = File(changelog).readLines().firstOrNull { "Tripper Pod" in it } ?: continue
            assertFalse("$changelog: $line", Regex("""official|oficial|firmware|decompil|reverse|talks to""", RegexOption.IGNORE_CASE).containsMatchIn(line))
        }
    }
}
