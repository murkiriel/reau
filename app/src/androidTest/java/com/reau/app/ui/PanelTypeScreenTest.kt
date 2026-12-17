package com.reau.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.settings.PanelType
import com.reau.app.settings.REauSettings
import com.reau.app.ui.theme.REauTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The selector of the panel's type in the settings and the question of the first Ligar (the owner's decision of 11/12/2026), as the rider touches them. */
@RunWith(AndroidJUnit4::class)
class PanelTypeScreenTest {
    @get:Rule val compose = createComposeRule()

    private var settings by mutableStateOf(REauSettings())
    private val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext

    @org.junit.Before
    fun clean() {
        context.getSharedPreferences(com.reau.app.settings.PanelQuestionStore.FILE, 0).edit().clear().commit()
    }

    private fun answered() = com.reau.app.settings.PanelQuestionStore.open(context).question() == com.reau.app.settings.PanelChoice.Question.DONE

    private fun show(projectionOn: Boolean = false) {
        compose.setContent {
            SettingsScreen(settings, SettingsActions({ settings = it }, {}, {}, {}), projectionOn = projectionOn)
        }
    }

    @Test
    fun theSelectorIsTheFirstGroupWithTheTwoPanelsAndTheDashChosenByDefault() {
        show()
        compose.onNodeWithTag("group_panel_type").assertIsDisplayed()
        compose.onNodeWithTag("panel_type_dash").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithTag("panel_type_pod").assertIsDisplayed()
        compose.onNodeWithTag("tripper_pod_lab").assertDoesNotExist()
        compose.onNodeWithTag("tripper_pod").assertDoesNotExist()
    }

    @Test
    fun touchingThePodChoosesItAndShowsTheLabButton() {
        show()
        compose.onNodeWithTag("panel_type_pod").performClick()
        assertEquals(true, settings.tripperPod)
        assertEquals(true, answered())
        compose.onNodeWithTag("panel_type_pod").assertIsSelected()
        compose.onNodeWithTag("tripper_pod_lab").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("panel_type_dash").performClick()
        assertEquals(false, settings.tripperPod)
        compose.onNodeWithTag("tripper_pod_lab").assertDoesNotExist()
    }

    @Test
    fun touchingTheChosenOneAnswersToo() {
        show()
        compose.onNodeWithTag("panel_type_dash").performClick()
        assertEquals(true, answered())
        assertEquals(false, settings.tripperPod)
    }

    @Test
    fun withTheProjectionOnTheTilesCannotBeTouchedAndALineSaysWhy() {
        show(projectionOn = true)
        compose.onNodeWithTag("panel_type_dash").assertIsNotEnabled()
        compose.onNodeWithTag("panel_type_pod").assertIsNotEnabled()
        compose.onNodeWithTag("panel_type_locked").assertIsDisplayed()
        compose.onNodeWithTag("panel_type_pod").performClick()
        assertEquals(false, settings.tripperPod)
        assertEquals(false, answered())
    }

    @Test
    fun withTheProjectionOffTheTilesAreEnabledAndThereIsNoLockedLine() {
        show()
        compose.onNodeWithTag("panel_type_dash").assertIsEnabled()
        compose.onNodeWithTag("panel_type_locked").assertDoesNotExist()
    }

    @Test
    fun theQuestionStartsOnTheDashAndContinuesWithTheChosenOne() {
        var chosen: PanelType? = null
        var left = false
        compose.setContent { REauTheme(dark = true) { PanelChoiceDialog(onChoose = { chosen = it }, onDismiss = { left = true }) } }
        compose.onNodeWithTag("panel_choice_title").assertIsDisplayed()
        compose.onNodeWithTag("panel_type_dash").assertIsSelected()
        compose.onNodeWithTag("panel_choice_continue").performClick()
        assertEquals(PanelType.DASH, chosen)
        compose.onNodeWithTag("panel_type_pod").performClick()
        compose.onNodeWithTag("panel_type_pod").assertIsSelected()
        compose.onNodeWithTag("panel_choice_continue").performClick()
        assertEquals(PanelType.POD, chosen)
        assertEquals(false, left)
    }

    @Test
    fun theQuestionDrawsInBothThemes() {
        var dark by mutableStateOf(true)
        compose.setContent { REauTheme(dark = dark) { PanelChoiceDialog(onChoose = {}, onDismiss = {}) } }
        for (theme in listOf(true, false)) {
            dark = theme
            compose.waitForIdle()
            compose.onNodeWithTag("panel_type_dash").assertIsDisplayed()
            compose.onNodeWithTag("panel_type_pod").assertIsDisplayed()
        }
    }

    @Test
    fun theQuestionGoesWithTheScreenWhenItIsDestroyed() {
        var shown by mutableStateOf(true)
        compose.setContent { if (shown) com.reau.app.ui.theme.REauTheme(dark = true) { PanelAskHost(true) {} } }
        PanelAsk.asking.value = true
        compose.waitForIdle()
        compose.onNodeWithTag("panel_choice").assertIsDisplayed()
        shown = false
        compose.waitForIdle()
        assertEquals("a Continuar after that could only start the projection of a screen that is gone", false, PanelAsk.asking.value)
    }

    @org.junit.After
    fun closeQuestion() {
        PanelAsk.asking.value = false
        PanelAsk.ligarWaits = false
        PanelAsk.closedUnanswered = false
    }

    @Test
    fun theQuestionOfTheOpeningIsAnsweredWithNoLigarWaitingAndNeverBeforeTheTerms() {
        var told: Boolean? = null
        var termsAccepted by mutableStateOf(false)
        compose.setContent { REauTheme(dark = true) { PanelAskHost(termsAccepted) { told = it } } }
        PanelAsk.asking.value = true
        compose.waitForIdle()
        compose.onNodeWithTag("panel_choice").assertDoesNotExist()
        termsAccepted = true
        compose.waitForIdle()
        compose.onNodeWithTag("panel_type_pod").performClick()
        compose.onNodeWithTag("panel_choice_continue").performClick()
        compose.waitForIdle()
        assertEquals("no Ligar was waiting: the answer only closes the question", false, told)
        assertEquals(false, PanelAsk.asking.value)
        assertEquals(true, answered())
        assertEquals(true, com.reau.app.settings.SettingsStore.open(context).load().tripperPod)
    }

    @Test
    fun theQuestionOfTheLigarIsAnsweredWithTheLigarWaitingAndBackKeepsNothing() {
        var told: Boolean? = null
        var closed = 0
        compose.setContent { REauTheme(dark = true) { PanelAskHost(true) { if (it) told = true else closed++ } } }
        PanelAsk.ligarWaits = true
        PanelAsk.asking.value = true
        compose.waitForIdle()
        androidx.test.espresso.Espresso.pressBack()
        compose.waitForIdle()
        assertEquals(false, PanelAsk.asking.value)
        assertEquals("back: nothing kept, the Ligar does not start", null, told)
        assertEquals(false, PanelAsk.ligarWaits)
        assertEquals(1, closed)
        assertEquals(false, answered())
        PanelAsk.ligarWaits = true
        PanelAsk.asking.value = true
        compose.waitForIdle()
        compose.onNodeWithTag("panel_choice_continue").performClick()
        compose.waitForIdle()
        assertEquals(true, told)
        assertEquals(true, answered())
    }
}
