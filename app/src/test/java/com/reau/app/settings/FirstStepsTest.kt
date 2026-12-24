package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.settings.FirstSteps.State
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The "First steps" card of the home screen (06/12/2026): when it is there, when it goes by itself (the first time Android Auto is active and the dash ready), when it never shows
 * (a rider who has connected before), the "Dismiss", and what is kept. The decisions are pure ([FirstSteps]); the card and the wiring are read from the source.
 */
class FirstStepsTest {
    private fun next(state: State, joined: Boolean = false, aa: Boolean = false, dash: Boolean = false, dismissed: Boolean = false) =
        FirstSteps.next(state, joined, aa, dash, dismissed)

    @Test
    fun `in the pod mode the card is done when Android Auto is active and the pod ready, and never for less`() {
        for (state in listOf(State.UNKNOWN, State.PENDING)) {
            assertEquals(State.DONE, FirstSteps.next(state, joinedBefore = false, androidAutoActive = true, dashReady = false, dismissed = false, podReady = true))
            assertEquals("the pod ready with Android Auto not active yet", State.PENDING,
                FirstSteps.next(state, joinedBefore = false, androidAutoActive = false, dashReady = false, dismissed = false, podReady = true))
            assertEquals("Android Auto active, the pod not ready", State.PENDING,
                FirstSteps.next(state, joinedBefore = false, androidAutoActive = true, dashReady = false, dismissed = false, podReady = false))
        }
        assertEquals(State.DONE, FirstSteps.next(State.DONE, false, true, false, false, podReady = false))
    }

    @Test
    fun `the dash follows exactly as before, with or without a pod that is not there`() {
        for (state in State.entries) for (joined in listOf(false, true)) for (aa in listOf(false, true)) for (dash in listOf(false, true)) for (dismissed in listOf(false, true)) {
            assertEquals(
                "$state $joined $aa $dash $dismissed",
                FirstSteps.next(state, joined, aa, dash, dismissed),
                FirstSteps.next(state, joined, aa, dash, dismissed, podReady = false),
            )
            val old = when {
                state == State.DONE -> State.DONE
                dismissed || aa && dash -> State.DONE
                state == State.PENDING -> State.PENDING
                joined -> State.DONE
                else -> State.PENDING
            }
            assertEquals("$state $joined $aa $dash $dismissed", old, FirstSteps.next(state, joined, aa, dash, dismissed))
        }
    }

    @Test
    fun `a new install, which never joined the dash, gets the card and keeps it while the first ride is not ready`() {
        assertEquals(State.PENDING, next(State.UNKNOWN))
        assertTrue(FirstSteps.shown(State.UNKNOWN, joinedBefore = false))
        assertEquals(State.PENDING, next(State.PENDING))
        assertTrue(FirstSteps.shown(State.PENDING, joinedBefore = false))
        // half way: the Wi-Fi is joined, Android Auto is not yet active, or the dash not yet ready: the card stays
        assertEquals(State.PENDING, next(State.PENDING, joined = true))
        assertEquals(State.PENDING, next(State.PENDING, joined = true, aa = true))
        assertEquals(State.PENDING, next(State.PENDING, joined = true, dash = true))
        assertTrue("a rider half way still sees it", FirstSteps.shown(State.PENDING, joinedBefore = true))
    }

    @Test
    fun `it goes by itself the first time Android Auto is active and the dash ready, and never comes back`() {
        assertEquals(State.DONE, next(State.PENDING, joined = true, aa = true, dash = true))
        assertEquals(State.DONE, next(State.UNKNOWN, aa = true, dash = true))
        assertFalse(FirstSteps.shown(State.DONE, joinedBefore = false))
        for (joined in listOf(true, false)) for (aa in listOf(true, false)) for (dash in listOf(true, false)) for (dismissed in listOf(true, false)) {
            assertEquals("done stays done", State.DONE, next(State.DONE, joined, aa, dash, dismissed))
        }
    }

    @Test
    fun `a rider who connected before never sees it`() {
        assertEquals("the first look finds the Wi-Fi joined: done", State.DONE, next(State.UNKNOWN, joined = true))
        assertFalse(FirstSteps.shown(State.UNKNOWN, joinedBefore = true))
    }

    @Test
    fun `dismissing makes it done from any state`() {
        for (state in State.entries) assertEquals("$state", State.DONE, next(state, dismissed = true))
    }

    @Test
    fun `the state over every combination is one of three, and only a pending or a new look shows`() {
        for (state in State.entries) for (joined in listOf(true, false)) for (aa in listOf(true, false)) for (dash in listOf(true, false)) for (dismissed in listOf(true, false)) {
            val after = next(state, joined, aa, dash, dismissed)
            if (state == State.DONE) assertEquals(State.DONE, after)
            if (after == State.PENDING) assertTrue(FirstSteps.shown(after, joined))
            if (FirstSteps.shown(state, joined)) assertTrue("shown only when not done", state != State.DONE)
        }
    }

    @Test
    fun `the state is kept as its name, an unknown or absent one reads as unknown`() {
        assertEquals(State.UNKNOWN, FirstSteps.fromStored(null))
        assertEquals(State.UNKNOWN, FirstSteps.fromStored("nonsense"))
        for (state in State.entries) assertEquals(state, FirstSteps.fromStored(state.name))
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        assertEquals(State.UNKNOWN, HomeCardsStore(prefs).firstSteps())
        HomeCardsStore(prefs).setFirstSteps(State.PENDING)
        assertEquals(State.PENDING, HomeCardsStore(prefs).firstSteps())
        HomeCardsStore(prefs).setFirstSteps(State.DONE)
        assertEquals(State.DONE, HomeCardsStore(prefs).firstSteps())
    }

    @Test
    fun `the card's memory is a file of its own, so a key written by a card never turns the settings file into one that is not new`() {
        // Everything the cards can write: the state of the first steps, the answer of the check for updates and the version dismissed.
        val cards = KeystoreBackedPrefsTest.FakePrefs()
        HomeCardsStore(cards).setFirstSteps(State.DONE)
        HomeCardsStore(cards).saveUpdateAnswer(com.reau.app.update.UpdateAnswer("v0.5.0", "https://github.com/Murkiriel/reau/releases", "684a19c1", 1L))
        HomeCardsStore(cards).dismissUpdate("v0.5.0")
        assertTrue("the cards wrote something", cards.all.size >= 6)
        // Everything the settings write, from a save of the factory settings.
        val settings = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(settings).save(REauSettings())
        assertTrue(settings.all.isNotEmpty())
        assertEquals("no key is shared by the two", emptySet<String>(), cards.all.keys.intersect(settings.all.keys))
        // A settings file that nothing but the cards touched is still empty for the store: the card's file is never that one.
        val untouched = KeystoreBackedPrefsTest.FakePrefs()
        assertTrue(untouched.all.isEmpty())
        // The two are different files on the phone.
        val settingsFile = Regex("""const val FILE = "([^"]+)"""").find(File("src/main/java/com/reau/app/settings/SettingsStore.kt").readText())?.groupValues?.get(1)
        assertTrue(settingsFile != null && settingsFile != HomeCardsStore.FILE)
        assertEquals("reau_home_cards", HomeCardsStore.FILE)
        // And the cards' own opening is the one that uses it.
        assertTrue(File("src/main/java/com/reau/app/settings/HomeCardsStore.kt").readText().contains("getSharedPreferences(FILE, Context.MODE_PRIVATE)"))
    }

    // ── the wiring, read from the source ──

    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the main screen draws the card above the bridge, and its buttons are the video and the dismissing`() {
        val main = source("ui/MainScreen.kt")
        assertTrue(main.contains("if (extras.firstStepsShown) FirstStepsCard(extras.onDismissFirstSteps, PodLook.podSide(p, state.podInUse))"))
        assertTrue(main.indexOf("FirstStepsCard(") in 0 until main.indexOf("BridgeCard("))
        val card = source("ui/FirstStepsCard.kt")
        for (tag in listOf("\"first_steps_card\"", "\"first_steps_video\"", "\"first_steps_dismiss\"", "first_steps_card_")) assertTrue(tag, card.contains(tag))
        assertTrue("the video is the install page of the site, in the app's language", card.contains("HelpLinks.installUrl(language)"))
        assertTrue(card.contains("FIRST_STEPS_TEXTS = listOf(R.string.first_steps_1, R.string.first_steps_2, R.string.first_steps_3, R.string.first_steps_4)"))
        val sheet = source("ui/HelpSheet.kt")
        assertTrue("the Help page's sheet reads the four steps of its side", sheet.contains("firstStepsTexts(pod).forEachIndexed") && sheet.contains("HelpLinks.installUrl(language)"))
    }

    @Test
    fun `the activity keeps the state, follows the projection and dismisses for good`() {
        val activity = source("MainActivity.kt") + source("ui/HomeCardsFollow.kt")
        assertTrue("the store is opened off the main thread (B4, HomeLoad) and the activity takes it from there", source("ui/HomeLoad.kt").contains("HomeCardsStore.open(context)") && activity.contains("val homeCards = home.homeCards"))
        assertTrue(activity.contains("val aaActive = projection.androidAuto == com.reau.app.aa.AaLinkState.ACTIVE"))
        assertTrue(activity.contains("val dashReady = projection.phase == Phase.RUNNING && projection.dash == com.reau.app.service.DashLink.READY"))
        assertTrue(activity.contains("FollowFirstSteps(projection, home.pairingStore, homeCards, firstSteps) { firstSteps = it }"))
        assertTrue(
            "the pod mode's ready is the pod ready while running in the pod mode",
            activity.contains("val podReady = projection.phase == Phase.RUNNING && projection.podMode && projection.pod == com.reau.app.service.PodLink.READY") &&
                activity.contains("aaActive, dashReady, dismissed = false, podReady = podReady)"),
        )
        assertTrue(activity.contains("pairingStore.joinedSsid.isNotEmpty()"))
        assertTrue(activity.contains("homeCards.setFirstSteps(next)") && activity.contains("onChange(next)"))
        assertTrue(activity.contains("homeCards.setFirstSteps(com.reau.app.settings.FirstSteps.State.DONE)"))
        assertTrue(activity.contains("com.reau.app.settings.FirstSteps.shown(firstSteps, home.pairingStore.joinedSsid.isNotEmpty())"))
    }

    @Test
    fun `the four steps and the buttons are in the four languages, and the video button says what it opens`() {
        val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")
        for (folder in folders) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("first_steps_title", "first_steps_1", "first_steps_2", "first_steps_3", "first_steps_4", "first_steps_video", "first_steps_dismiss")) {
                assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
            }
        }
        val pt = File("src/main/res/values-pt/strings.xml").readText()
        assertTrue(pt.contains("<string name=\"first_steps_title\">Primeiros passos</string>"))
        assertTrue(pt.contains("<string name=\"first_steps_video\">Ver o vídeo</string>"))
        assertTrue(pt.contains("<string name=\"first_steps_2\">No Android Auto que abrir, toque 10 vezes em “Versão” (só na primeira vez) e, no menu ⋮, em “Iniciar servidor da unidade principal” (vale até reiniciar o celular).</string>"))
    }
}
