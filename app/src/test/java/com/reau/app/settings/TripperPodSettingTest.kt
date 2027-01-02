package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.advancedRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The stored flag that holds the panel's type (`false` the Tripper Dash, `true` the Tripper Pod; PanelChoice, the owner's request of 11/12/2026: it was the experimental switch "Tripper Pod em vez do painel"
 * until the choice replaced it). The Dash by default; every build has the selector and the Pod once the rider chooses it. A change of it asks for no live step: the projection reads it when it starts.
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
    fun `a debug build and a release both use the rider's choice`() {
        assertTrue(on.tripperPodInUse(debugBuild = true))
        assertFalse(off.tripperPodInUse(debugBuild = true))
        assertTrue(on.tripperPodInUse(debugBuild = false))
        assertFalse(off.tripperPodInUse(debugBuild = false))
        assertTrue(on.sanitized(debugBuild = true).tripperPod)
        assertTrue("a release keeps it", on.sanitized(debugBuild = false).tripperPod)
        assertFalse("and a release that stored nothing (an update from 0.4.1) is the dash", REauSettings().sanitized(debugBuild = false).tripperPod)
        val stored = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(stored).save(on)
        assertTrue("a file a test build wrote says on", SettingsStore(stored).load().tripperPod)
        assertTrue("and a release uses it", SettingsStore(stored).load().tripperPodInUse(debugBuild = false))
        val release = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(release, debugBuild = false).save(on)
        assertEquals("a release stores it as the rider chose", true, release.map["tripper_pod"])
        assertTrue("and reads it back", SettingsStore(release, debugBuild = false).load().tripperPod)
        assertTrue(
            "the only source of the in-use answer is the choice of the panel and the switch",
            File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
                .contains("fun tripperPodInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = PanelChoice.enabled(debugBuild) && tripperPod"),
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
        assertEquals("the configuration Android Auto is told", off.aaConfig, on.aaConfig)
        assertEquals("the video's settings", com.reau.app.stream.VideoLoop.Settings().withRider(off), com.reau.app.stream.VideoLoop.Settings().withRider(on))
        for (name in listOf("service/ProjectionMachine.kt", "service/ProjectionService.kt", "service/LiveSides.kt", "dash/DashSession.kt", "stream/VideoLoop.kt")) {
            assertFalse("$name reads the switch: only the choice of the sides does (SidesChoice)", Regex("""tripperPod""", RegexOption.IGNORE_CASE).containsMatchIn(File("src/main/java/com/reau/app/$name").readText()))
        }
    }

    @Test
    fun `the old row is gone from the group Avançado, the selector of the type is the first group, and the lab's button is by the selector`() {
        assertEquals(4 + Advanced.TRIALS.size, advancedRows(REauSettings(), {}, debugBuild = true).size)
        assertEquals(2, advancedRows(REauSettings(), {}, debugBuild = false).size)
        val section = File("src/main/java/com/reau/app/ui/AdvancedSection.kt").readText()
        assertFalse(section, "{ TripperPod(s, change) }" in section)
        assertFalse("the row's composable is gone", "internal fun TripperPod(" in File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText())
        val screen = File("src/main/java/com/reau/app/ui/SettingsScreen.kt").readText()
        assertTrue("the selector is above the group Avançado", screen.indexOf("PanelTypeGroup(settings, change, projectionOn, moto)") in 0 until screen.indexOf("AdvancedGroup(settings, change, pod = pod)"))
        val group = File("src/main/java/com/reau/app/ui/PanelTypeUi.kt").readText().substringAfter("internal fun PanelTypeGroup(").substringBefore("/** One panel of the selector")
        assertTrue(
            "the lab's button is under the tiles only with the Pod chosen",
            Regex("""if \(PanelChoice\.labShown\(s, debugBuild\)\) \{\s+val lab = stringResource\(R\.string\.tripper_pod_open_lab\)""").containsMatchIn(group),
        )
        assertTrue(group, "PodLabEntry.open(context)" in group)
        assertFalse("it will count from the next Ligar: no chip", "now = true" in group || "NowChip" in group)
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

    private val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")
    private fun xml(folder: String) = File("src/main/res/$folder/strings.xml").readText()

    @Test
    fun `the texts of the old switch are gone from the four languages, the button of the lab stays`() {
        for (folder in folders) {
            for (name in listOf("tripper_pod_title", "tripper_pod_sub", "tripper_pod")) assertFalse("$folder/$name", "<string name=\"$name\">" in xml(folder))
            assertTrue(folder, Regex("""<string name="tripper_pod_open_lab">[^<]+</string>""").containsMatchIn(xml(folder)))
        }
    }

    @Test
    fun `the (i) of the selector says what each panel is, that each keeps its pairing, that it changes only with REau off and counts from the next Ligar`() {
        val said = mapOf(
            "values" to listOf("the Tripper Dash is the round panel", "the Tripper Pod is the small display", "over Bluetooth", "its own pairing", "never forgets the other", "REau off", "next time you turn it on"),
            "values-pt" to listOf("o Tripper Dash é o painel redondo", "o Tripper Pod é o mostrador pequeno", "por Bluetooth", "o seu pareamento", "nunca esquece o outro", "REau desligado", "próxima vez que ligar"),
            "values-es" to listOf("el Tripper Dash es el panel redondo", "el Tripper Pod es la pantalla pequeña", "por Bluetooth", "su propio emparejamiento", "nunca olvida el otro", "REau apagado", "la próxima vez que lo enciendas"),
        )
        for ((folder, phrases) in said) {
            val long = Regex("""<string name="panel_type_info">(.*?)</string>""").find(xml(folder))!!.groupValues[1]
            for (phrase in phrases) assertTrue("$folder: $phrase in $long", phrase in long)
        }
        val hindi = Regex("""<string name="panel_type_info">(.*?)</string>""").find(xml("values-hi"))!!.groupValues[1]
        assertTrue(hindi, "Tripper Dash" in hindi && "Tripper Pod" in hindi && "Bluetooth" in hindi && "PIN" in hindi)
    }

    @Test
    fun `no public text names another app, the firmware, a bench or how the pod was studied`() {
        val forbidden = Regex("""official|oficial|firmware|decompil|reverse|emulator|emulador|bancada|bench|talks to""", RegexOption.IGNORE_CASE)
        val texts = mutableListOf<String>()
        for (folder in folders) {
            for (name in listOf("group_panel_type", "panel_type_title", "panel_type_sub", "panel_type_locked", "panel_type_info", "panel_dash_line", "panel_pod_line", "panel_ask_title", "panel_ask_sub", "tripper_pod_open_lab")) {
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
