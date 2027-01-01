package com.reau.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.R
import com.reau.app.service.Projection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The help: the lightbulb in the main screen's bar opens the Help page, which lists every question of [Help.ALL] by screen (a tap opens the answer), reopens the first steps
 * and has the link to the FAQ; the "?" of the main screen opens the sheet with its four questions; the "?" is in the bar of the other screens too. Back leaves the page.
 */
@RunWith(AndroidJUnit4::class)
class HelpScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun host(onHelpOpened: () -> Unit = {}) {
        compose.setContent {
            var inHelp by remember { mutableStateOf(false) }
            if (inHelp) {
                HelpScreen(onBack = { inHelp = false })
            } else {
                MainScreen(MainUiState(Projection()), {}, {}, {}, MainExtras(onOpenHelp = { inHelp = true; onHelpOpened() }))
            }
        }
    }

    @Test
    fun theLightbulbOpensThePageAndEveryQuestionIsListedByScreen() {
        var opened = 0
        host { opened++ }
        compose.onNodeWithTag("open_help").assertIsDisplayed().performClick()
        assertEquals(1, opened)
        compose.onNodeWithTag("help_title").assertIsDisplayed().assertTextEquals(context.getString(R.string.help_title))
        compose.onNodeWithTag("help_intro").assertIsDisplayed()
        for (screen in HelpScreenId.entries) {
            compose.onNodeWithTag("help_group_${screen.tag}").performScrollTo().assertExists()
            for (question in Help.of(screen)) {
                compose.onNodeWithTag("help_item_${question.tag}_title", useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextEquals(context.getString(question.title))
            }
        }
    }

    @Test
    fun aTapOnAQuestionOpensItsAnswerAndAnotherTapClosesIt() {
        compose.setContent { HelpScreen(onBack = {}) }
        val question = Help.of(HelpScreenId.JOYSTICK).first { it.tag == "waze_zoom" }
        compose.onNodeWithTag("help_item_waze_zoom_answer").assertDoesNotExist()
        compose.onNodeWithTag("help_item_waze_zoom_row").performScrollTo().performClick()
        compose.onNodeWithTag("help_q_waze_zoom_text").performScrollTo().assertIsDisplayed().assertTextEquals(context.getString(question.text))
        compose.onNodeWithTag("help_q_waze_zoom_more").assertExists()
        compose.onNodeWithTag("help_item_waze_zoom_row").performClick()
        compose.onNodeWithTag("help_item_waze_zoom_answer").assertDoesNotExist()
    }

    @Test
    fun theFirstStepsButtonOpensTheSheetWithTheFourSteps() {
        compose.setContent { HelpScreen(onBack = {}) }
        compose.onNodeWithTag("help_first_steps").performScrollTo().performClick()
        compose.onNodeWithTag("first_steps_sheet").assertIsDisplayed()
        for (i in 1..4) compose.onNodeWithTag("first_steps_sheet_$i").assertExists()
        compose.onNodeWithTag("first_steps_sheet_video").assertExists()
        compose.onNodeWithTag("first_steps_sheet_ok").performClick()
        compose.onNodeWithTag("first_steps_sheet").assertDoesNotExist()
    }

    @Test
    fun theFaqLinkIsOnThePage() {
        compose.setContent { HelpScreen(onBack = {}) }
        compose.onNodeWithTag("help_faq").performScrollTo().assertIsDisplayed()
            .assertTextEquals(context.getString(R.string.help_faq_link))
    }

    @Test
    fun theQuestionMarkOfTheMainScreenOpensItsFourQuestions() {
        host()
        compose.onNodeWithTag("help_home").assertIsDisplayed().performClick()
        compose.onNodeWithTag("help_sheet").assertIsDisplayed()
        assertEquals(4, Help.of(HelpScreenId.HOME).size)
        for (question in Help.of(HelpScreenId.HOME)) {
            compose.onNodeWithTag("help_q_${question.tag}_title").assertTextEquals(context.getString(question.title))
            compose.onNodeWithTag("help_q_${question.tag}_text").assertTextEquals(context.getString(question.text))
        }
        compose.onNodeWithTag("help_sheet_ok").performScrollTo().performClick()
        compose.onNodeWithTag("help_sheet").assertDoesNotExist()
    }

    @Test
    fun theFirstStepsCardShowsWithItsFourStepsAndDismisses() {
        var dismissed = 0
        compose.setContent {
            MainScreen(MainUiState(Projection()), {}, {}, {}, MainExtras(firstStepsShown = true, onDismissFirstSteps = { dismissed++ }))
        }
        compose.onNodeWithTag("first_steps_card").assertIsDisplayed()
        compose.onNodeWithTag("first_steps_video").assertExists()
        compose.onNodeWithTag("first_steps_dismiss").performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun theFirstStepsCardOfThePodModeHasItsOwnStepsAndNoVideo() {
        var dismissed = 0
        compose.setContent {
            MainScreen(MainUiState(Projection(), podInUse = true), {}, {}, {}, MainExtras(firstStepsShown = true, onDismissFirstSteps = { dismissed++ }))
        }
        compose.onNodeWithTag("first_steps_card").assertIsDisplayed()
        compose.onNodeWithTag("first_steps_card_text", useUnmergedTree = true).assertTextContains("Bluetooth", substring = true)
        compose.onNodeWithTag("first_steps_video").assertDoesNotExist()
        compose.onNodeWithTag("first_steps_dismiss").performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun theFirstStepsSheetOfThePodModeHasItsOwnStepsAndNoVideo() {
        compose.setContent { HelpScreen(onBack = {}, pod = true) }
        compose.onNodeWithTag("help_first_steps").performScrollTo().performClick()
        compose.onNodeWithTag("first_steps_sheet").assertIsDisplayed()
        compose.onNodeWithTag("first_steps_sheet_1").assertTextContains("Bluetooth", substring = true)
        compose.onNodeWithTag("first_steps_sheet_video").assertDoesNotExist()
    }

    @Test
    fun theFirstStepsSheetOfTheDashKeepsItsVideo() {
        compose.setContent { HelpScreen(onBack = {}) }
        compose.onNodeWithTag("help_first_steps").performScrollTo().performClick()
        compose.onNodeWithTag("first_steps_sheet_video").assertExists()
    }

    @Test
    fun backLeavesThePage() {
        host()
        compose.onNodeWithTag("open_help").performClick()
        compose.onNodeWithTag("back").performClick()
        compose.onNodeWithTag("open_help").assertIsDisplayed()
        assertTrue(Help.ALL.isNotEmpty())
    }

    private fun opensItsSheet(screen: HelpScreenId) {
        compose.onNodeWithTag("help_${screen.tag}").assertIsDisplayed().performClick()
        compose.onNodeWithTag("help_sheet").assertIsDisplayed()
        compose.onNodeWithTag("help_sheet_screen").assertTextEquals(context.getString(screen.title))
        for (question in Help.of(screen)) compose.onNodeWithTag("help_q_${question.tag}_title").assertExists()
    }

    @Test
    fun theAndroidAutoScreenHasItsQuestionMark() {
        compose.setContent { AndroidAutoScreen(onBack = {}) }
        opensItsSheet(HelpScreenId.AA_SCREEN)
    }

    @Test
    fun theJoystickScreenHasItsQuestionMark() {
        compose.setContent { JoystickScreen(com.reau.app.settings.REauSettings(), {}, {}) }
        opensItsSheet(HelpScreenId.JOYSTICK)
    }

    @Test
    fun theSettingsScreenHasItsQuestionMark() {
        compose.setContent { SettingsScreen(com.reau.app.settings.REauSettings(), SettingsActions({}, {}, {}, {})) }
        opensItsSheet(HelpScreenId.SETTINGS)
    }

    @Test
    fun thePermissionsScreenHasItsQuestionMark() {
        compose.setContent { PermissionsScreen(emptyList(), PermissionsActions(onBack = {}, onOpenAppSettings = {}, onAsk = {}, onAskAll = {}), sdk = 34) }
        opensItsSheet(HelpScreenId.PERMISSIONS)
    }

    @Test
    fun theLockScreenHasItsQuestionMarkAndTheSheetStaysWhileTheTextsGo() {
        lateinit var mode: ScreenLockMode
        compose.runOnUiThread { mode = ScreenLockMode(compose.activity, KeepScreenOn(compose.activity)) }
        compose.setContent { ScreenLockScreen(mode) }
        opensItsSheet(HelpScreenId.LOCK)
        compose.onNodeWithTag("help_sheet_ok").performScrollTo().performClick()
        compose.onNodeWithTag("help_sheet").assertDoesNotExist()
    }
}
