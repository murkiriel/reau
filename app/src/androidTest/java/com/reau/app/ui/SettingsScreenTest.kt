package com.reau.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.settings.AppLanguage
import com.reau.app.settings.AppLanguages
import com.reau.app.settings.Fit
import com.reau.app.settings.PlanSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The settings screen: every control, what it shows and what it changes. */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {
    @get:Rule val compose = createComposeRule()

    private var settings by mutableStateOf(PlanSettings.PLAN)
    private var back = 0
    private var joystick = 0
    private var language: AppLanguage? = null

    @Before
    fun setUp() {
        compose.setContent {
            SettingsScreen(
                settings,
                // Kept as handed over: the screen itself must hand every change over sanitized.
                SettingsActions({ settings = it }, {}, {}, { back++ }, onLanguage = { language = it }),
                onOpenJoystick = { joystick++ },
            )
        }
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun text(tag: String, expected: String) {
        compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().assertTextEquals(expected)
    }

    // ── the language ───────────────────────────────────────────────────────────────────────────────────────

    /**
     * The run speaks Portuguese (KeepAppStateRunner), so the line shows the language the app has now, written in its own; a tap on it
     * opens the list (the phone's own on top, then each language written in its own, the one in use marked); a tap on one hands it over,
     * closes the list and the line shows it.
     */
    @Test
    fun theLanguageRowShowsTheLanguageInUseAndItsListHandsTheChoiceOver() {
        compose.onNodeWithTag("group_language").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("language").performScrollTo().assertIsDisplayed().assertHasClickAction()
        val now = AppLanguages.current(InstrumentationRegistry.getInstrumentation().targetContext)
        val nowName = mapOf(AppLanguage.AUTO to "Automático", AppLanguage.PT to "Português", AppLanguage.EN to "English").getValue(now)
        compose.onNodeWithTag("language_value", useUnmergedTree = true).assertTextEquals(nowName)
        compose.onNodeWithTag("language_sheet").assertDoesNotExist()
        tap("language")
        compose.onNodeWithTag("language_sheet").assertIsDisplayed()
        val names = listOf("AUTO" to "Automático", "PT" to "Português", "EN" to "English", "ES" to "Español", "IT" to "Italiano", "DE" to "Deutsch", "FR" to "Français", "HI" to "हिन्दी", "TH" to "ไทย", "ID" to "Bahasa Indonesia", "KO" to "한국어")
        // Ten options do not all fit on a short screen: the sheet scrolls, so each is brought into sight first.
        for ((option, name) in names) compose.onNodeWithTag("language_$option").performScrollTo().assertIsDisplayed().assertTextEquals(name)
        compose.onNodeWithTag("language_${now.name}").assertIsSelected()
        compose.onNodeWithTag("language_EN").assertIsNotSelected().assertIsDisplayed().assertHasClickAction()
        assertEquals(null, language)
        compose.onNodeWithTag("language_EN").performClick()
        assertEquals(AppLanguage.EN, language)
        compose.onNodeWithTag("language_sheet").assertDoesNotExist()
        compose.onNodeWithTag("language_value", useUnmergedTree = true).assertTextEquals("English")
        tap("language")
        compose.onNodeWithTag("language_EN").assertIsSelected()
        compose.onNodeWithTag("language_AUTO").performClick()
        assertEquals(AppLanguage.AUTO, language)
        compose.onNodeWithTag("language_value", useUnmergedTree = true).assertTextEquals("Automático")
    }

    /** The line does not count the languages ("one of the five"): a new one needs no new words. */
    @Test
    fun theLanguageLineCountsNoLanguages() {
        compose.onNodeWithTag("language").performScrollTo().assertTextContains("ou escolha outro da lista", substring = true)
    }

    // ── the map and the location ───────────────────────────────────────────────────────────────────────────

    /** No Wi-Fi shortcut, no bubble choice; the location sits right under the theme. */
    @Test
    fun theLocationSitsUnderTheThemeAndTheWifiAndBubbleAreGone() {
        compose.onNodeWithTag("open_wifi").assertDoesNotExist()
        compose.onNodeWithTag("group_dash").assertDoesNotExist()
        compose.onNodeWithTag("idle_card").assertDoesNotExist()
        compose.onNodeWithTag("use_location").performScrollTo().assertIsDisplayed()
        val theme = compose.onNodeWithTag("map_theme").fetchSemanticsNode().boundsInRoot
        val location = compose.onNodeWithTag("use_location").fetchSemanticsNode().boundsInRoot
        assertTrue(location.top >= theme.bottom)
    }

    /**
     * The density moved to the Android Auto screen with the fit, and
     * the margins too (their tests went with them); the margins were then taken out of the app altogether.
     */
    @Test
    fun theDensityAndTheMarginsLiveOnTheAndroidAutoScreenNow() {
        compose.onNodeWithTag("density_value").assertDoesNotExist()
        compose.onNodeWithTag("margin_w_value").assertDoesNotExist()
        compose.onNodeWithTag("margin_h_value").assertDoesNotExist()
        // The stream's mode and keyframe are in sight, with no "Detalhes" row to open (02/12/2026), and the video line is not shown.
        compose.onNodeWithTag("bitrate_mode_locked").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("profile_details").assertDoesNotExist()
        compose.onNodeWithTag("video_fixed").assertDoesNotExist()
    }

    // ── the fit ────────────────────────────────────────────────────────────────────────────────────────────

    // ── pace ───────────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun theFixedPaceIsShownAndCannotBeChanged() {
        compose.onNodeWithTag("keyframe_locked").performScrollTo().assertIsDisplayed() // in sight, with no "Detalhes" row to open (02/12/2026)
        compose.onNodeWithTag("video_fixed").assertDoesNotExist()
        compose.onNodeWithTag("fps_plus").assertDoesNotExist()
        compose.onNodeWithTag("fps_minus").assertDoesNotExist()
    }

    // ── debug ──────────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun theDebugRowsComeInTheOwnersOrderTheDetailedLogRightUnderTheRideLog() {
        compose.openDebug()
        val order = listOf("ride_log", "detailed_log", "record_video", "record_sessions", "view_logs")
        compose.onNodeWithTag(order.last()).performScrollTo()
        val tops = order.map { compose.onNodeWithTag(it).fetchSemanticsNode().positionInRoot.y }
        assertEquals("top to bottom: $order", tops.sorted(), tops)
        for (gone in listOf("faster_menu", "aa_single_version_request", "diag_link_only", "diag_no_dscp")) compose.onNodeWithTag(gone).assertDoesNotExist()
    }

    @Test
    fun theTwoRecordingsAreSwitchedOnAndOff() {
        compose.openDebug()
        compose.onNodeWithTag("record_video").performScrollTo().assertIsOff()
        compose.onNodeWithTag("record_sessions").performScrollTo().assertIsOff()
        compose.onNodeWithTag("record_video").performScrollTo().tapSwitch()
        compose.onNodeWithTag("record_sessions").performScrollTo().tapSwitch()
        assertTrue(settings.recordVideo && settings.recordSessions)
        compose.onNodeWithTag("record_video").performScrollTo().assertIsOn()
        compose.onNodeWithTag("record_sessions").performScrollTo().tapSwitch()
        assertEquals(false, settings.recordSessions)
    }

    // ── the screen ─────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun itSaysTheSettingsCountFromTheNextStartAndGoesBack() {
        compose.onNodeWithTag("applies_next_time").performScrollTo().assertIsDisplayed()
        compose.infoSays("applies_next_time", "O DPI também vale")
        compose.onNodeWithTag("back").performClick() // the fixed top bar
        assertEquals(1, back)
    }

    private fun rect(r: com.reau.app.video.RectPx) = "${r.x},${r.y} ${r.w}×${r.h}"

    /** The joystick page opens from the settings. */
    @Test
    fun theJoystickPageOpensFromTheSettings() {
        tap("open_joystick")
        assertEquals(1, joystick)
    }

}
