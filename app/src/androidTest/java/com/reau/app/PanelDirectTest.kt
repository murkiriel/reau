package com.reau.app

import android.Manifest
import android.content.pm.ActivityInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.view.WindowCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.dash.DashPairing
import com.reau.app.settings.MapTheme
import com.reau.app.settings.PanelChoice
import com.reau.app.settings.PanelQuestionStore
import com.reau.app.settings.PlanSettings
import com.reau.app.settings.SettingsStore
import com.reau.app.settings.TermsStore
import com.reau.app.ui.PanelAsk
import com.reau.app.ui.PanelDirect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * From the terms straight to the question of the panel (the owner's report of 17/12/2026, a clean install of the Dev build: the main screen blinked between them). The terms are accepted on the real
 * activity with its frames moved by hand, one at a time: in the first frame after the accept the question is on the screen, and the main screen is never composed, not for one frame, between the terms and it.
 */
@RunWith(AndroidJUnit4::class)
class PanelDirectTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        val automation = instrumentation.uiAutomation
        listOf(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .forEach { automation.grantRuntimePermission(context.packageName, it) }
        SettingsStore.open(context).save(PlanSettings.PLAN)
        DashPairing.open(context).forget()
        context.getSharedPreferences("reau_terms", 0).edit().clear().commit()
        keep(PanelChoice.Question.OPENING)
    }

    @After
    fun tearDown() {
        compose.mainClock.autoAdvance = true
        runCatching { scenario?.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } }
        scenario?.close()
        TermsStore.open(context).accept()
        SettingsStore.open(context).save(PlanSettings.PLAN)
        context.getSharedPreferences(PanelQuestionStore.FILE, 0).edit().clear().commit()
    }

    private fun keep(question: PanelChoice.Question) {
        context.getSharedPreferences(PanelQuestionStore.FILE, 0).edit().putString("question", question.name).commit()
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun shown(tag: String) = runCatching { compose.onNodeWithTag(tag).assertIsDisplayed() }.isSuccess
    private fun composed(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    /** The terms are read to the end and the read of what the accept needs has come in: the next touch is the accept. */
    private fun readTermsToTheEnd() {
        compose.waitUntil(30_000) { shown("terms_scroll_end") }
        compose.onNodeWithTag("terms_scroll_end").performClick()
        compose.waitUntil(30_000) { shown("terms_accept") }
        compose.waitUntil(30_000) { PanelDirect.openingDue != null }
    }

    private fun acceptAndAskedFor() {
        launch()
        readTermsToTheEnd()
        compose.onNodeWithTag("terms_accept").performClick()
        compose.waitUntil(30_000) { shown("panel_choice") }
    }

    @Test
    fun afterTheAcceptTheFirstFrameIsTheQuestionAndTheMainScreenIsNeverComposedInBetween() {
        launch()
        readTermsToTheEnd()
        assertEquals("the question was found due while the terms were on the screen", true, PanelDirect.openingDue)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("terms_accept").performClick()
        val seen = mutableListOf<String>()
        repeat(10) {
            compose.mainClock.advanceTimeByFrame()
            val frame = buildList { if (composed("terms_accept")) add("terms"); if (composed("toggle")) add("main"); if (composed("panel_choice")) add("question") }
            seen += frame.joinToString("+")
        }
        val firstWithoutTerms = seen.indexOfFirst { "terms" !in it.split("+") }
        assertTrue("the terms went: $seen", firstWithoutTerms >= 0)
        assertEquals("the very frame in which the terms go has the question, nothing else: $seen", "question", seen[firstWithoutTerms])
        assertFalse("the main screen was never composed: $seen", seen.any { "main" in it.split("+") })
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertFalse("nor after, while the question is up", composed("toggle"))
        compose.onNodeWithTag("panel_choice").assertIsDisplayed()
        assertTrue("the Wi-Fi search (and Android's location window) waits for the question that is the screen", PanelAsk.searchWaits(context))
    }

    @Test
    fun aLigarThatAsksWhileTheQuestionIsTheScreenWaitsForItAndBackLeavesBothWithNothingStarted() {
        acceptAndAskedFor()
        assertTrue("the Wi-Fi search waits for the question", PanelAsk.searchWaits(context))
        // The Ligar's own first step (what the button runs), with the real files: it finds the question due and waits on the one that is already up. Its answer would start the projection, which is not the test's to do.
        var went = false
        PanelAsk.start(context, CoroutineScope(Dispatchers.Main), card = false, ran = {}, go = { went = true })
        compose.waitUntil(30_000) { PanelAsk.ligarWaits }
        assertFalse("the Ligar did not go on: the question comes first", went)
        compose.onNodeWithTag("panel_choice").assertIsDisplayed()
        assertFalse("still the screen's content", composed("toggle"))
        androidx.test.espresso.Espresso.pressBack()
        compose.waitUntil(30_000) { shown("toggle") }
        assertFalse("back gives the waiting Ligar up", PanelAsk.ligarWaits)
        assertFalse(went)
        assertFalse("closed in this run: the search no longer waits", PanelAsk.searchWaits(context))
    }

    @Test
    fun theStatusBarIconsOfTheQuestionAsTheScreenFollowTheThemeBecauseItsOwnPageIsUnderThem() {
        for ((theme, darkIcons) in listOf(MapTheme.DAY to true, MapTheme.NIGHT to false)) {
            SettingsStore.open(context).save(PlanSettings.PLAN.copy(mapTheme = theme))
            context.getSharedPreferences("reau_terms", 0).edit().clear().commit()
            keep(PanelChoice.Question.OPENING)
            acceptAndAskedFor()
            var lightAppearance: Boolean? = null
            scenario!!.onActivity { a -> lightAppearance = WindowCompat.getInsetsController(a.window, a.window.decorView).isAppearanceLightStatusBars }
            assertEquals("$theme: dark icons on the light page, light ones on the dark page", darkIcons, lightAppearance)
            scenario!!.close()
            scenario = null
            compose.waitUntil(30_000) { !PanelAsk.asking.value && !PanelDirect.atAccept.value }
        }
    }

    @Test
    fun backLeavesTheQuestionUnansweredAndShowsTheMainScreen() {
        acceptAndAskedFor()
        androidx.test.espresso.Espresso.pressBack()
        compose.waitUntil(30_000) { shown("toggle") }
        compose.onNodeWithTag("panel_choice").assertDoesNotExist()
        assertEquals("closed with no answer: it comes back at the next opening", PanelChoice.Question.OPENING, PanelQuestionStore.open(context).question())
        assertEquals("the Wi-Fi search no longer waits for it in this run", false, PanelAsk.searchWaits(context))
    }

    @Test
    fun choosingKeepsTheAnswerAndShowsTheMainScreen() {
        acceptAndAskedFor()
        compose.onNodeWithTag("panel_type_pod").performClick()
        compose.onNodeWithTag("panel_choice_continue").performClick()
        compose.waitUntil(30_000) { shown("toggle") }
        compose.onNodeWithTag("panel_choice").assertDoesNotExist()
        assertEquals(PanelChoice.Question.DONE, PanelQuestionStore.open(context).question())
        assertEquals(true, SettingsStore.open(context).load().tripperPod)
    }

    @Test
    fun aReopeningThatFindsTheQuestionPendingAsksAgainOverTheScreen() {
        TermsStore.open(context).accept()
        launch()
        compose.waitUntil(30_000) { shown("panel_choice") }
        compose.onNodeWithTag("panel_type_dash").assertIsSelected()
        assertTrue("the opening of a later run is a window over the main screen it found, as before", composed("toggle"))
    }

    @Test
    fun turningThePhoneWithTheQuestionOpenKeepsItAndTheChosenPanel() {
        acceptAndAskedFor()
        compose.onNodeWithTag("panel_type_pod").performClick()
        scenario!!.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        compose.waitForIdle()
        compose.waitUntil(30_000) { shown("panel_choice") }
        compose.onNodeWithTag("panel_type_pod").assertIsSelected()
        assertFalse("the main screen did not come back with the turn", composed("toggle"))
        scenario!!.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
        compose.waitForIdle()
        compose.waitUntil(30_000) { shown("panel_choice") }
        compose.onNodeWithTag("panel_type_pod").assertIsSelected()
        assertFalse(composed("toggle"))
    }

    @Test
    fun theActivityDestroyedWithTheQuestionOpenGivesItUpAndTheNextOneAsksAsAReopening() {
        acceptAndAskedFor()
        scenario!!.close()
        scenario = null
        // The disposal of the screen's composition runs on the main thread as the activity goes: waited for, not read at once.
        compose.waitUntil(30_000) { !PanelAsk.asking.value && !PanelDirect.atAccept.value }
        assertEquals("the question goes with the screen", false, PanelAsk.asking.value)
        assertEquals(false, PanelDirect.atAccept.value)
        assertEquals(PanelChoice.Question.OPENING, PanelQuestionStore.open(context).question())
        launch()
        compose.waitUntil(30_000) { shown("panel_choice") }
        assertTrue("the next activity finds it still pending and asks as a window over the screen", composed("toggle"))
    }
}
