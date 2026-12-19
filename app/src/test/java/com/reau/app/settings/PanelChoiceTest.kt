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
    fun `every build has the choice, the published app as the Dev does (the owner's decision of 18-12-2026)`() {
        assertTrue(PanelChoice.enabled(debugBuild = true))
        assertTrue("the published app has the choice too", PanelChoice.enabled(debugBuild = false))
        assertTrue("the Dev is the debug build: its package is com.reau.app.dev", File("build.gradle.kts").readText().contains("applicationIdSuffix = \".dev\""))
    }

    @Test
    fun `the default is the Tripper Dash, in the class and in a file that stored nothing`() {
        assertEquals(PanelType.DASH, PanelChoice.typeOf(REauSettings()))
        assertEquals(PanelType.DASH, PanelChoice.typeOf(SettingsStore(FakePrefs()).load()))
        assertEquals(PanelType.DASH, PanelChoice.inUse(REauSettings(), debugBuild = true))
    }

    @Test
    fun `the type in force is the rider's in the Dev build and in the published app alike`() {
        assertEquals(PanelType.POD, PanelChoice.inUse(pod, debugBuild = true))
        assertEquals(PanelType.DASH, PanelChoice.inUse(dash, debugBuild = true))
        assertEquals("a release uses the Pod when the rider chose it", PanelType.POD, PanelChoice.inUse(pod, debugBuild = false))
        assertEquals("and the Dash for whoever did not (an update from 0.4.1 stores nothing)", PanelType.DASH, PanelChoice.inUse(dash, debugBuild = false))
        assertEquals(PanelType.DASH, PanelChoice.inUse(REauSettings(), debugBuild = false))
        assertTrue(pod.tripperPodInUse(debugBuild = false))
        assertFalse(dash.tripperPodInUse(debugBuild = false))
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
        assertEquals(Question.OPENING, PanelChoice.firstLook(clean, debugBuild = true))
        for (used in listOf(clean.copy(settingsKept = true), clean.copy(termsAccepted = true), clean.copy(homeCardsKept = true), Install(true, true, true))) {
            assertTrue(used.toString(), used.used)
            assertEquals(used.toString(), Question.DONE, PanelChoice.firstLook(used, debugBuild = true))
        }
        assertFalse(clean.used)
    }

    @Test
    fun `the published app asks a clean install and never an update from a version before the question, by any of the three signs`() {
        assertEquals(Question.OPENING, PanelChoice.firstLook(clean, debugBuild = false))
        // What an update from 0.4.1 holds: its settings, its accepted terms and its home cards, each file with something in it.
        for (used in listOf(clean.copy(settingsKept = true), clean.copy(termsAccepted = true), clean.copy(homeCardsKept = true), Install(true, true, true))) {
            assertEquals(used.toString(), Question.DONE, PanelChoice.firstLook(used, debugBuild = false))
        }
    }

    @Test
    fun `a Ligar asks only for an unanswered question, outside the card mode, in every build`() {
        assertTrue(PanelChoice.mustAsk(Question.PENDING, card = false, debugBuild = true))
        assertTrue("a clean install closed without an answer is asked at the Ligar too", PanelChoice.mustAsk(Question.OPENING, card = false, debugBuild = true))
        assertFalse(PanelChoice.mustAsk(Question.OPENING, card = true, debugBuild = true))
        assertTrue(PanelChoice.mustAsk(Question.OPENING, card = false, debugBuild = false))
        assertFalse("the card mode is the dash's whatever the type", PanelChoice.mustAsk(Question.PENDING, card = true, debugBuild = true))
        assertTrue("the published app asks for a pending mark too", PanelChoice.mustAsk(Question.PENDING, card = false, debugBuild = false))
        assertFalse("but not in the card mode", PanelChoice.mustAsk(Question.PENDING, card = true, debugBuild = false))
        assertFalse(PanelChoice.mustAsk(Question.DONE, card = false, debugBuild = true))
        assertFalse("not looked at yet: it does not ask", PanelChoice.mustAsk(Question.UNSEEN, card = false, debugBuild = true))
    }

    @Test
    fun `the first look is kept once, a clean install stays pending after it was used, and an update stays done`() {
        val prefs = FakePrefs()
        val store = PanelQuestionStore(prefs)
        assertEquals(Question.UNSEEN, store.question())
        assertEquals(Question.OPENING, store.look(clean, debugBuild = true))
        assertEquals("the settings were saved meanwhile: the answer of the first look holds", Question.OPENING, store.look(clean.copy(settingsKept = true, termsAccepted = true), debugBuild = true))
        assertEquals(Question.OPENING, PanelQuestionStore(prefs).question())
        val updated = PanelQuestionStore(FakePrefs())
        assertEquals(Question.DONE, updated.look(clean.copy(settingsKept = true), debugBuild = true))
        assertEquals(Question.DONE, updated.look(clean, debugBuild = true))
    }

    @Test
    fun `the published app keeps its first look like the Dev build does`() {
        val prefs = FakePrefs()
        assertEquals(Question.OPENING, PanelQuestionStore(prefs).look(clean, debugBuild = false))
        assertEquals(mapOf<String, Any?>("question" to "OPENING"), prefs.map)
        val updated = FakePrefs()
        assertEquals("an update from 0.4.1 is never asked", Question.DONE, PanelQuestionStore(updated).look(Install(true, true, true), debugBuild = false))
        assertEquals(mapOf<String, Any?>("question" to "DONE"), updated.map)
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
        assertEquals(mapOf<String, Any?>("question" to "OPENING"), own.map)
    }

    // ── The question right after the terms (the owner's decision of 17/12/2026) ──────────────────────────

    @Test
    fun `the opening asks a clean install right after the terms, never before them`() {
        assertTrue(PanelOpening.mustAsk(Question.OPENING, termsAccepted = true, debugBuild = true))
        assertFalse("the terms come first", PanelOpening.mustAsk(Question.OPENING, termsAccepted = false, debugBuild = true))
    }

    @Test
    fun `the accepting of the terms raises the question in the same frame only when the read made meanwhile found it due`() {
        assertTrue(PanelOpening.raisedAtAccept(true))
        assertFalse("not due: nothing goes up", PanelOpening.raisedAtAccept(false))
        assertFalse("the read has not come in, or failed: the look after the accept decides, as at any opening", PanelOpening.raisedAtAccept(null))
    }

    @Test
    fun `the question that came with the accepting of the terms is the screen's content, and no other is`() {
        assertTrue(PanelOpening.coversScreen(asking = true, atAccept = true, termsAccepted = true))
        assertFalse("not asked", PanelOpening.coversScreen(asking = false, atAccept = true, termsAccepted = true))
        assertFalse("a later opening's or a Ligar's question stays a window over the screen it found", PanelOpening.coversScreen(asking = true, atAccept = false, termsAccepted = true))
        assertFalse("never before the terms", PanelOpening.coversScreen(asking = true, atAccept = true, termsAccepted = false))
    }

    @Test
    fun `the opening asks in the published app as in the Dev build, and only after the terms`() {
        assertTrue(PanelOpening.mustAsk(Question.OPENING, termsAccepted = true, debugBuild = false))
        assertFalse(PanelOpening.mustAsk(Question.OPENING, termsAccepted = false, debugBuild = false))
        assertFalse(PanelOpening.mustAsk(Question.PENDING, termsAccepted = true, debugBuild = false))
        assertFalse(PanelOpening.mustAsk(Question.DONE, termsAccepted = true, debugBuild = false))
    }

    @Test
    fun `answered once the opening never asks again, not at the next opening, not at a Ligar, not after an update`() {
        val prefs = FakePrefs()
        val store = PanelQuestionStore(prefs)
        assertEquals(Question.OPENING, store.look(clean, debugBuild = true))
        assertTrue(PanelOpening.mustAsk(store.question(), termsAccepted = true, debugBuild = true))
        store.answered()
        for (opening in 1..2) {
            val reopened = PanelQuestionStore(prefs)
            assertFalse("opening $opening", PanelOpening.mustAsk(reopened.question(), termsAccepted = true, debugBuild = true))
            assertFalse("a Ligar after opening $opening", PanelChoice.mustAsk(reopened.question(), card = false, debugBuild = true))
        }
        // An update looks again at its start: the answer holds, whatever the install holds by then.
        val afterUpdate = PanelQuestionStore(prefs)
        assertEquals(Question.DONE, afterUpdate.look(Install(true, true, true), debugBuild = true))
        assertEquals(Question.DONE, afterUpdate.look(clean, debugBuild = true))
        assertFalse(PanelOpening.mustAsk(afterUpdate.question(), termsAccepted = true, debugBuild = true))
    }

    @Test
    fun `closed without an answer the question comes back at the next opening and at the Ligar`() {
        val prefs = FakePrefs()
        PanelQuestionStore(prefs).look(clean, debugBuild = true)
        // The app is closed with the question on the screen: nothing was written but the first look.
        assertEquals(mapOf<String, Any?>("question" to "OPENING"), prefs.map)
        val reopened = PanelQuestionStore(prefs)
        assertTrue(PanelOpening.mustAsk(reopened.question(), termsAccepted = true, debugBuild = true))
        assertTrue(PanelChoice.mustAsk(reopened.question(), card = false, debugBuild = true))
    }

    @Test
    fun `an install that already used the app is never asked by the opening, and one that only saw the question at the Ligar keeps being asked there`() {
        val used = PanelQuestionStore(FakePrefs())
        assertEquals(Question.DONE, used.look(clean.copy(settingsKept = true, termsAccepted = true, homeCardsKept = true), debugBuild = true))
        assertFalse(PanelOpening.mustAsk(used.question(), termsAccepted = true, debugBuild = true))
        assertFalse(PanelChoice.mustAsk(used.question(), card = false, debugBuild = true))
        // The mark a Dev build left before the question came after the terms (PENDING, the terms accepted, never a Ligar): read as it is, nothing migrated, asked at the Ligar only.
        val prefs = FakePrefs()
        prefs.map["question"] = "PENDING"
        val old = PanelQuestionStore(prefs)
        assertEquals(Question.PENDING, old.question())
        assertEquals(Question.PENDING, old.look(Install(true, true, true), debugBuild = true))
        assertFalse(PanelOpening.mustAsk(old.question(), termsAccepted = true, debugBuild = true))
        assertTrue(PanelChoice.mustAsk(old.question(), card = false, debugBuild = true))
        assertEquals(mapOf<String, Any?>("question" to "PENDING"), prefs.map)
    }

    @Test
    fun `the Wi-Fi search waits for the question of the opening, until it is answered or closed in this run`() {
        assertTrue(PanelOpening.searchWaits(Question.OPENING, termsAccepted = true, dismissedNow = false, debugBuild = true))
        assertFalse("closed without an answer: the search goes on", PanelOpening.searchWaits(Question.OPENING, termsAccepted = true, dismissedNow = true, debugBuild = true))
        assertFalse("answered", PanelOpening.searchWaits(Question.DONE, termsAccepted = true, dismissedNow = false, debugBuild = true))
        assertFalse("the Ligar-only question never holds the search", PanelOpening.searchWaits(Question.PENDING, termsAccepted = true, dismissedNow = false, debugBuild = true))
        assertTrue("the published app waits too", PanelOpening.searchWaits(Question.OPENING, termsAccepted = true, dismissedNow = false, debugBuild = false))
        assertFalse("before the terms there is no search at all, the terms hold it", PanelOpening.searchWaits(Question.OPENING, termsAccepted = false, dismissedNow = false, debugBuild = true))
    }

    @Test
    fun `the activity's decision of the Wi-Fi search reads the real stores, for each combination, the published app as the Dev build`() {
        fun decide(question: String?, terms: Int, dismissed: Boolean, debug: Boolean = true): Boolean {
            val q = FakePrefs().also { if (question != null) it.map["question"] = question }
            val t = FakePrefs().also { if (terms > 0) it.map["accepted_version"] = terms }
            return PanelOpening.searchWaitsRead(
                { PanelQuestionStore(q).question() }, { !Terms.needsAcceptance(TermsStore(t).accepted()) }, dismissed, debug,
            )
        }
        val v = Terms.VERSION
        assertTrue("the question of the opening, the terms accepted: the search waits", decide("OPENING", v, dismissed = false))
        assertFalse("no terms: the terms hold everything", decide("OPENING", 0, dismissed = false))
        assertFalse("an old version of the terms is not accepted terms", decide("OPENING", v - 1, dismissed = false))
        assertFalse("answered", decide("DONE", v, dismissed = false))
        assertFalse("the Ligar-only question never holds the search", decide("PENDING", v, dismissed = false))
        assertFalse("not looked at yet", decide(null, v, dismissed = false))
        assertFalse("closed without an answer in this run: the search goes on", decide("OPENING", v, dismissed = true))
        assertTrue("the published app", decide("OPENING", v, dismissed = false, debug = false))
        var reads = 0
        assertTrue(PanelOpening.searchWaitsRead({ reads++; Question.OPENING }, { reads++; true }, dismissedNow = false, debugBuild = false))
        assertEquals("the question's file and the terms' are read", 2, reads)
        assertFalse(PanelOpening.searchWaitsRead({ reads++; Question.OPENING }, { reads++; true }, dismissedNow = true, debugBuild = true))
        assertEquals("a closed question opens no file", 2, reads)
        assertFalse(
            "a read that fails does not hold the search back",
            PanelOpening.searchWaitsRead({ error("broken file") }, { true }, dismissedNow = false, debugBuild = true),
        )
        assertFalse(PanelOpening.searchWaitsRead({ Question.OPENING }, { error("broken file") }, dismissedNow = false, debugBuild = true))
    }

    @Test
    fun `what the terms' read finds is due only for the question of the opening, in every build`() {
        assertEquals("a clean install of the Dev build", true, PanelOpening.dueAtAccept({ Question.OPENING }, debugBuild = true))
        for (q in listOf(Question.DONE, Question.PENDING, Question.UNSEEN)) {
            assertEquals("$q is not the opening's question", false, PanelOpening.dueAtAccept({ q }, debugBuild = true))
        }
        var reads = 0
        assertEquals("the published app raises it at the accept too", true, PanelOpening.dueAtAccept({ reads++; Question.OPENING }, debugBuild = false))
        assertEquals("with one read of the question's file", 1, reads)
        assertNull("a read that fails leaves it unknown", PanelOpening.dueAtAccept({ error("broken file") }, debugBuild = true))
        assertFalse("unknown is not raised at the accept", PanelOpening.raisedAtAccept(PanelOpening.dueAtAccept({ error("broken file") }, debugBuild = true)))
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

    @Test
    fun `the Pod rows show with the Pod chosen in every build, and the lab button only in the Dev build`() {
        assertTrue(PanelChoice.podRowsShown(pod))
        assertFalse(PanelChoice.podRowsShown(dash))
        assertFalse("the dash's rider sees none of the Pod's rows", PanelChoice.podRowsShown(REauSettings()))
        assertTrue("the rows are not behind the debug build", !File("src/main/java/com/reau/app/ui/PanelTypeUi.kt").readText().contains("podRowsShown(s, debugBuild"))
    }

    // ── What a Ligar reads first, and the first look, with the reads as lambdas ─────────────────────────

    private fun <T> never(): () -> T = { error("read, and nothing needed it") }

    @Test
    fun `the published app reads what a Ligar needs as the Dev build does, and an update from the version before the choice goes on as before`() {
        var pairingAsked = 0
        // An update from 0.4.1: the question is DONE (never asked), the settings hold the Dash, the dash's name is known: nothing new is asked.
        val r = PanelChoice.beforeStart(card = false, pairingKnown = { pairingAsked++; true }, settings = { dash }, question = { Question.DONE }, debugBuild = false)
        assertEquals(true to false, r)
        assertEquals(1, pairingAsked)
        assertEquals(false to false, PanelChoice.beforeStart(card = false, pairingKnown = { false }, settings = { dash }, question = { Question.DONE }, debugBuild = false))
        assertEquals("a clean install of the published app asks", false to true, PanelChoice.beforeStart(card = false, pairingKnown = { false }, settings = { dash }, question = { Question.OPENING }, debugBuild = false))
        assertEquals("and the Pod chosen in it is the Pod mode", true to false, PanelChoice.beforeStart(card = false, pairingKnown = never(), settings = { pod }, question = { Question.DONE }, debugBuild = false))
    }

    @Test
    fun `in the Pod mode the dash's name counts as known, so no location is asked, the dash mode and the card mode keep asking when the name is not known`() {
        val noPairing = { false }
        assertEquals("Pod", true to false, PanelChoice.beforeStart(false, noPairing, { pod }, { Question.DONE }, debugBuild = true))
        assertEquals("Dash", false to false, PanelChoice.beforeStart(false, noPairing, { dash }, { Question.DONE }, debugBuild = true))
        assertEquals("the card mode is the dash's even with the Pod chosen", false to false, PanelChoice.beforeStart(true, noPairing, { pod }, { Question.DONE }, debugBuild = true))
        assertEquals("a known dash is known in any mode", true to false, PanelChoice.beforeStart(true, { true }, { pod }, { Question.DONE }, debugBuild = true))
    }

    @Test
    fun `the pairing is not even read in the Pod mode, and the question is asked only for a pending one outside the card mode`() {
        assertEquals(true to false, PanelChoice.beforeStart(false, never(), { pod }, { Question.DONE }, debugBuild = true))
        assertEquals(false to true, PanelChoice.beforeStart(false, { false }, { dash }, { Question.PENDING }, debugBuild = true))
        assertEquals("the card mode never asks", false to false, PanelChoice.beforeStart(true, { false }, { dash }, { Question.PENDING }, debugBuild = true))
        assertEquals("a clean install not asked after the terms is asked at the Ligar", false to true, PanelChoice.beforeStart(false, { false }, { dash }, { Question.OPENING }, debugBuild = true))
        assertEquals("answered at the opening, the Ligar does not ask", false to false, PanelChoice.beforeStart(false, { false }, { dash }, { Question.DONE }, debugBuild = true))
    }

    @Test
    fun `the first look of every build is taken once, and a look already taken is not taken again`() {
        val publishedPrefs = FakePrefs()
        PanelQuestionStore.lookAt(debugBuild = false, open = { PanelQuestionStore(publishedPrefs) }, install = { clean })
        assertEquals(Question.OPENING, PanelQuestionStore(publishedPrefs).question())
        val prefs = FakePrefs()
        var installReads = 0
        val read = { installReads++; clean }
        PanelQuestionStore.lookAt(debugBuild = true, open = { PanelQuestionStore(prefs) }, install = read)
        assertEquals(Question.OPENING, PanelQuestionStore(prefs).question())
        PanelQuestionStore.lookAt(debugBuild = true, open = { PanelQuestionStore(prefs) }, install = read)
        assertEquals("the second look does not read the install", 1, installReads)
        val updated = FakePrefs()
        PanelQuestionStore.lookAt(debugBuild = true, open = { PanelQuestionStore(updated) }, install = { clean.copy(settingsKept = true) })
        assertEquals(Question.DONE, PanelQuestionStore(updated).question())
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
        assertTrue("it goes through lookAt, which returns before opening any file in a build without the choice", "fun lookAtStart(context: Context) = lookAt(open = { open(context) }, install = { installOf(context) })" in store && store.substringAfter("internal fun lookAt(").substringBefore("val store = open()").contains("if (!PanelChoice.enabled(debugBuild)) return"))
    }

    @Test
    fun `the decision is made in PanelChoice alone, nothing else of the code tests the build for the panel`() {
        assertTrue("fun enabled(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = true" in main("settings/PanelChoice.kt"))
        assertTrue("PanelChoice.enabled(debugBuild) && tripperPod" in main("settings/REauSettings.kt"))
        assertTrue("PanelChoice.enabled(debugBuild)" in main("service/SidesChoice.kt"))
        assertNull("the group Avançado has no row of the panel", Regex("""TripperPod\(""").find(main("ui/AdvancedSection.kt")))
    }
}
