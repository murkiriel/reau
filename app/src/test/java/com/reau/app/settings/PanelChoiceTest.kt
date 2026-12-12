package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.settings.PanelChoice.Install
import com.reau.app.settings.PanelChoice.Question
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The choice of the panel's type (the owner's decision of 11/12/2026), every decision of it: whether the build has the choice (Dev only), which type is in force, whether the first Ligar asks (a clean
 * install, never an update, never the published app), where the answer is kept, how the old experimental switch migrates, and whether the selector may be touched.
 */
class PanelChoiceTest {
    private val clean = Install(settingsKept = false, termsAccepted = false, homeCardsKept = false)
    private val pod = REauSettings(tripperPod = true)
    private val dash = REauSettings(tripperPod = false)

    // ── Which build has the choice ───────────────────────────────────────────────────────────────────────

    @Test
    fun `only the debug build, the Dev, has the choice, and the published app never does`() {
        assertTrue(PanelChoice.enabled(debugBuild = true))
        assertFalse(PanelChoice.enabled(debugBuild = false))
        assertTrue("the Dev is the debug build: its package is com.reau.app.dev", File("build.gradle.kts").readText().contains("applicationIdSuffix = \".dev\""))
    }

    @Test
    fun `the default is the Tripper Dash, in the class and in a file that stored nothing`() {
        assertEquals(PanelType.DASH, PanelChoice.typeOf(REauSettings()))
        assertEquals(PanelType.DASH, PanelChoice.typeOf(SettingsStore(FakePrefs()).load()))
        assertEquals(PanelType.DASH, PanelChoice.inUse(REauSettings(), debugBuild = true))
    }

    @Test
    fun `the type in force is the rider's in the Dev build and the Tripper Dash in the published app, whatever is stored`() {
        assertEquals(PanelType.POD, PanelChoice.inUse(pod, debugBuild = true))
        assertEquals(PanelType.DASH, PanelChoice.inUse(dash, debugBuild = true))
        assertEquals("a release never uses the Pod, even a file a Dev build wrote", PanelType.DASH, PanelChoice.inUse(pod, debugBuild = false))
        assertEquals(PanelType.DASH, PanelChoice.inUse(dash, debugBuild = false))
        assertFalse(pod.tripperPodInUse(debugBuild = false))
        assertTrue("the projection's switch is the same answer", pod.tripperPodInUse(debugBuild = true))
        assertEquals(PanelChoice.inUse(pod, true) == PanelType.POD, pod.tripperPodInUse(true))
    }

    @Test
    fun `the type is set on a copy and nothing else of the settings changes`() {
        val busy = REauSettings(density = 190, spokenAlerts = false, answerCalls = true, tripperPod = false)
        val podded = PanelChoice.withType(busy, PanelType.POD)
        assertEquals(PanelType.POD, PanelChoice.typeOf(podded))
        assertEquals(busy, podded.copy(tripperPod = false))
        assertEquals(busy, PanelChoice.withType(podded, PanelType.DASH))
        assertEquals(listOf("tripperPod: false -> true"), busy.changesTo(podded))
    }

    // ── The question of the first Ligar ──────────────────────────────────────────────────────────────────

    @Test
    fun `a clean install of the Dev build asks and an install already in use never does, by any of the three signs`() {
        assertEquals(Question.PENDING, PanelChoice.firstLook(clean, debugBuild = true))
        for (used in listOf(clean.copy(settingsKept = true), clean.copy(termsAccepted = true), clean.copy(homeCardsKept = true), Install(true, true, true))) {
            assertTrue(used.toString(), used.used)
            assertEquals(used.toString(), Question.DONE, PanelChoice.firstLook(used, debugBuild = true))
        }
        assertFalse(clean.used)
    }

    @Test
    fun `the published app never asks, its first look decides nothing`() {
        assertEquals(Question.UNSEEN, PanelChoice.firstLook(clean, debugBuild = false))
        assertEquals(Question.UNSEEN, PanelChoice.firstLook(Install(true, true, true), debugBuild = false))
    }

    @Test
    fun `a Ligar asks only for a pending question, in the Dev build, outside the card mode`() {
        assertTrue(PanelChoice.mustAsk(Question.PENDING, card = false, debugBuild = true))
        assertFalse("the card mode is the dash's whatever the type", PanelChoice.mustAsk(Question.PENDING, card = true, debugBuild = true))
        assertFalse("never in the published app, even with a pending mark a Dev left", PanelChoice.mustAsk(Question.PENDING, card = false, debugBuild = false))
        assertFalse(PanelChoice.mustAsk(Question.DONE, card = false, debugBuild = true))
        assertFalse("not looked at yet: it does not ask", PanelChoice.mustAsk(Question.UNSEEN, card = false, debugBuild = true))
    }

    @Test
    fun `the first look is kept once, a clean install stays pending after it was used, and an update stays done`() {
        val prefs = FakePrefs()
        val store = PanelQuestionStore(prefs)
        assertEquals(Question.UNSEEN, store.question())
        assertEquals(Question.PENDING, store.look(clean, debugBuild = true))
        assertEquals("the settings were saved meanwhile: the answer of the first look holds", Question.PENDING, store.look(clean.copy(settingsKept = true, termsAccepted = true), debugBuild = true))
        assertEquals(Question.PENDING, PanelQuestionStore(prefs).question())
        val updated = PanelQuestionStore(FakePrefs())
        assertEquals(Question.DONE, updated.look(clean.copy(settingsKept = true), debugBuild = true))
        assertEquals(Question.DONE, updated.look(clean, debugBuild = true))
    }

    @Test
    fun `the published app writes nothing at its first look`() {
        val prefs = FakePrefs()
        assertEquals(Question.UNSEEN, PanelQuestionStore(prefs).look(clean, debugBuild = false))
        assertTrue(prefs.map.isEmpty())
    }

    @Test
    fun `an answer ends the question for good, from the question or from the selector, and nothing brings it back`() {
        val prefs = FakePrefs()
        val store = PanelQuestionStore(prefs)
        store.look(clean, debugBuild = true)
        assertTrue(PanelChoice.mustAsk(store.question(), card = false, debugBuild = true))
        store.answered()
        assertEquals(Question.DONE, store.question())
        assertFalse(PanelChoice.mustAsk(store.question(), card = false, debugBuild = true))
        store.look(clean, debugBuild = true)
        assertEquals("a later look does not ask again", Question.DONE, PanelQuestionStore(prefs).question())
        store.answered()
        assertEquals(Question.DONE, store.question())
    }

    @Test
    fun `an unknown stored word reads as not looked at, and the file holds only the question`() {
        val prefs = FakePrefs()
        prefs.map["question"] = "SOMETHING"
        assertEquals(Question.UNSEEN, PanelQuestionStore(prefs).question())
        val own = FakePrefs()
        PanelQuestionStore(own).look(clean, debugBuild = true)
        assertEquals(mapOf<String, Any?>("question" to "PENDING"), own.map)
    }

    // ── Migration of the old experimental switch ────────────────────────────────────────────────────────

    @Test
    fun `a Dev that had the old switch on is a Pod one with no question, and one that had it off stays on the Dash with no question`() {
        for ((had, expected) in listOf(true to PanelType.POD, false to PanelType.DASH)) {
            val settingsFile = FakePrefs()
            SettingsStore(settingsFile).save(REauSettings(tripperPod = had))
            val install = Install(settingsKept = settingsFile.map.isNotEmpty(), termsAccepted = false, homeCardsKept = false)
            val question = PanelQuestionStore(FakePrefs())
            assertEquals(Question.DONE, question.look(install, debugBuild = true))
            val loaded = SettingsStore(settingsFile).load()
            assertEquals(had.toString(), expected, PanelChoice.typeOf(loaded))
            assertEquals(had.toString(), expected, PanelChoice.inUse(loaded, debugBuild = true))
            assertEquals(had, loaded.tripperPodInUse(debugBuild = true))
        }
    }

    @Test
    fun `the stored key of the type is the one the old switch used, so nothing is rewritten to migrate`() {
        val prefs = FakePrefs()
        SettingsStore(prefs).save(PanelChoice.withType(REauSettings(), PanelType.POD))
        assertEquals(true, prefs.map["tripper_pod"])
        SettingsStore(prefs).save(PanelChoice.withType(SettingsStore(prefs).load(), PanelType.DASH))
        assertEquals(false, prefs.map["tripper_pod"])
    }

    // ── The selector ────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the selector may be touched only with the projection off`() {
        assertTrue(PanelChoice.selectorEnabled(projectionOn = false))
        assertFalse(PanelChoice.selectorEnabled(projectionOn = true))
    }

    @Test
    fun `the button of the lab shows with the Pod chosen, in the Dev build only`() {
        assertTrue(PanelChoice.labShown(pod, debugBuild = true))
        assertFalse(PanelChoice.labShown(dash, debugBuild = true))
        assertFalse(PanelChoice.labShown(pod, debugBuild = false))
    }

    // ── Where it is wired (read from the source) ────────────────────────────────────────────────────────

    private fun main(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the app takes the first look before anything of its own writes a file`() {
        val app = main("REauApp.kt")
        val at = app.indexOf("PanelQuestionStore.lookAtStart(this)")
        assertTrue(app, at in 0 until app.indexOf("RideDiagnostics.init(this)"))
        assertTrue("before the settings are read", at in 0 until app.indexOf("SettingsStore.open(this).load()"))
        val store = main("settings/PanelChoice.kt")
        assertTrue(store, "kept(SettingsStore.FILE), kept(TermsStore.NAME), kept(HomeCardsStore.FILE)" in store)
        assertTrue("a build without the choice does not even read the files", "!PanelChoice.enabled()" in store.substringAfter("fun lookAtStart"))
    }

    @Test
    fun `the decision is made in PanelChoice alone, nothing else of the code tests the build for the panel`() {
        assertTrue("fun enabled(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild" in main("settings/PanelChoice.kt"))
        assertTrue("PanelChoice.enabled(debugBuild) && tripperPod" in main("settings/REauSettings.kt"))
        assertTrue("PanelChoice.enabled(debugBuild)" in main("service/SidesChoice.kt"))
        assertNull("the experimental section has no row of the panel", Regex("""TripperPod\(""").find(main("ui/ExperimentalSection.kt")))
    }
}
