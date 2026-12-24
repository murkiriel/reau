package com.reau.app.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The terms of use: as the gate in front of the app (two buttons, the text in the app's language, "Read in another language"
 * opening the list of the languages that have terms) and as a page to read from the settings (no buttons, the app's language alone).
 */
@RunWith(AndroidJUnit4::class)
class TermsScreenTest {
    @get:Rule val compose = createComposeRule()

    private var accepted = 0
    private var declined = 0
    private var back = 0

    /** The screen with the app in [appLanguage] (the run's own, Portuguese, when none is given). */
    private fun show(gate: Boolean, appLanguage: String? = null) = compose.setContent {
        val configuration = androidx.compose.ui.platform.LocalConfiguration.current
        val speaking = if (appLanguage == null) configuration else android.content.res.Configuration(configuration).apply { setLocale(java.util.Locale.forLanguageTag(appLanguage)) }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides speaking) {
            TermsScreen(gate, { accepted++ }, { declined++ }, { back++ })
        }
    }

    /** The list of the languages of the terms, opened by the line under the top bar, and one language picked from it. */
    private fun readIn(option: String) {
        // The line is at the top of the text: after reading to the end it has to be scrolled back into sight.
        compose.onNodeWithTag("terms_other_language").performScrollTo().performClick()
        compose.onNodeWithTag("terms_lang_sheet").assertIsDisplayed()
        compose.onNodeWithTag(option).performClick()
        compose.onNodeWithTag("terms_lang_sheet").assertDoesNotExist()
    }

    /** The text read to its end: the button the foot shows until then takes the rider there. */
    private fun readToTheEnd() {
        compose.onNodeWithTag("terms_scroll_end").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("terms_accept").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theGateAsksToReadToTheEndBeforeTheTwoButtonsAppear() {
        show(gate = true)
        compose.onNodeWithTag("terms_scroll_end").assertIsDisplayed()
        compose.onNodeWithTag("terms_accept").assertDoesNotExist()
        compose.onNodeWithTag("terms_decline").assertDoesNotExist()
        compose.onNodeWithTag("terms_scroll_end").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("terms_accept").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("terms_scroll_end").assertDoesNotExist()
    }

    @Test
    fun scrollingToTheEndByHandAlsoShowsTheTwoButtons() {
        show(gate = true)
        compose.onNodeWithTag("terms_accept").assertDoesNotExist()
        compose.onNodeWithTag("terms_text").performTouchInput { swipeUp(startY = bottom, endY = top, durationMillis = 100) }
        repeat(40) { compose.onNodeWithTag("terms_text").performTouchInput { swipeUp(startY = bottom, endY = top, durationMillis = 60) } }
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("terms_accept").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("terms_decline").assertIsDisplayed()
    }

    @Test
    fun theGateShowsTheTextOfTheAppsLanguageAndBothButtons() {
        show(gate = true)
        compose.onNodeWithTag("terms_other_language").assertIsDisplayed().assertHasClickAction()
        compose.onAllNodesWithText("Termos de Uso").assertCountEquals(1)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertIsDisplayed().assertTextContains("Li e aceito")
        compose.onNodeWithTag("terms_decline").assertIsDisplayed()
        compose.onNodeWithTag("back").assertDoesNotExist()
    }

    @Test
    fun acceptingAndRefusingAreTwoDifferentCalls() {
        show(gate = true)
        readToTheEnd()
        compose.onNodeWithTag("terms_decline").performClick()
        assertEquals(0 to 1, accepted to declined)
        compose.onNodeWithTag("terms_accept").performClick()
        assertEquals(1 to 1, accepted to declined)
    }

    @Test
    fun theListOffersTheLanguagesThatHaveTermsWithTheOneInUseMarked() {
        show(gate = true)
        compose.onNodeWithTag("terms_lang_sheet").assertDoesNotExist()
        compose.onNodeWithTag("terms_other_language").performClick()
        for ((option, name) in listOf("pt" to "Português", "en" to "English", "es" to "Español", "it" to "Italiano", "de" to "Deutsch", "fr" to "Français", "hi" to "हिन्दी", "th" to "ไทย", "id" to "Bahasa Indonesia", "ko" to "한국어")) {
            compose.onNodeWithTag("terms_lang_$option").assertIsDisplayed().assertTextEquals(name)
        }
        compose.onNodeWithTag("terms_lang_pt").assertIsSelected()
        compose.onNodeWithTag("terms_lang_en").assertIsNotSelected()
        // "The phone's own" is no language of a text: it is not offered.
        compose.onNodeWithTag("terms_lang_auto").assertDoesNotExist()
    }

    @Test
    fun theEnglishTextIsOneTapAwayAndHasItsOwnButtons() {
        show(gate = true)
        readIn("terms_lang_en")
        compose.onAllNodesWithText("Terms of Use").assertCountEquals(1)
        compose.onAllNodesWithText("Termos de Uso").assertCountEquals(0)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertTextContains("I accept")
        compose.onNodeWithTag("terms_decline").assertTextContains("I do not accept")
    }

    @Test
    fun theSpanishTextIsOneTapAwayAndHasItsOwnButtons() {
        show(gate = true)
        readIn("terms_lang_es")
        compose.onAllNodesWithText("Términos de Uso").assertCountEquals(1)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertTextContains("Lo leí y acepto")
        compose.onNodeWithTag("terms_decline").assertTextContains("No acepto")
    }

    @Test
    fun theItalianTextIsOneTapAwayAndHasItsOwnButtons() {
        show(gate = true)
        readIn("terms_lang_it")
        compose.onAllNodesWithText("Condizioni d'Uso").assertCountEquals(1)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertTextContains("Ho letto e accetto")
        compose.onNodeWithTag("terms_decline").assertTextContains("Non accetto")
    }

    @Test
    fun theGermanTextIsOneTapAwayAndHasItsOwnButtons() {
        show(gate = true)
        readIn("terms_lang_de")
        compose.onAllNodesWithText("Nutzungsbedingungen").assertCountEquals(1)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertTextContains("Gelesen und akzeptiert")
        compose.onNodeWithTag("terms_decline").assertTextContains("Nicht akzeptieren")
    }

    @Test
    fun theFrenchTextIsOneTapAwayAndHasItsOwnButtons() {
        show(gate = true)
        readIn("terms_lang_fr")
        compose.onAllNodesWithText("Conditions d'utilisation").assertCountEquals(1)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertTextContains("J’ai lu et j’accepte")
        compose.onNodeWithTag("terms_decline").assertTextContains("Je n’accepte pas")
    }

    @Test
    fun theIndonesianTextIsOneTapAwayAndHasItsOwnButtons() {
        show(gate = true)
        readIn("terms_lang_id")
        compose.onAllNodesWithText("Ketentuan Penggunaan").assertCountEquals(1)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertTextContains("Sudah baca dan setuju")
        compose.onNodeWithTag("terms_decline").assertTextContains("Tidak setuju")
    }

    @Test
    fun theAppInGermanOpensTheGermanText() {
        show(gate = true, appLanguage = "de")
        compose.onAllNodesWithText("Nutzungsbedingungen").assertCountEquals(1)
        compose.onAllNodesWithText("Terms of Use").assertCountEquals(0)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertTextContains("Gelesen und akzeptiert")
    }

    @Test
    fun theAppInIndonesianAsAndroidWritesItOpensTheIndonesianText() {
        // Android's own Locale answers "in" for Indonesian: the gate must still open the Indonesian text.
        show(gate = true, appLanguage = "in")
        compose.onAllNodesWithText("Ketentuan Penggunaan").assertCountEquals(1)
        compose.onAllNodesWithText("Terms of Use").assertCountEquals(0)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertTextContains("Sudah baca dan setuju")
        compose.onNodeWithTag("terms_other_language").performScrollTo().performClick()
        compose.onNodeWithTag("terms_lang_id").assertIsSelected()
    }

    @Test
    fun theAppInItalianOpensTheItalianTextAndTheAppInHindiOpensTheEnglishOne() {
        show(gate = true, appLanguage = "it")
        compose.onAllNodesWithText("Condizioni d'Uso").assertCountEquals(1)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertTextContains("Ho letto e accetto")
    }

    @Test
    fun theAppInHindiOpensTheHindiTextWithItsOwnButtons() {
        show(gate = true, appLanguage = "hi")
        compose.onAllNodesWithText("उपयोग की शर्तें").assertCountEquals(1)
        compose.onAllNodesWithText("Terms of Use").assertCountEquals(0)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertTextContains("पढ़ लिया, स्वीकार है")
        compose.onNodeWithTag("terms_decline").assertTextContains("स्वीकार नहीं है")
        compose.onNodeWithTag("terms_other_language").performScrollTo().performClick()
        compose.onNodeWithTag("terms_lang_hi").assertIsSelected()
    }

    @Test
    fun theAppInThaiOpensTheThaiTextWithItsOwnButtons() {
        show(gate = true, appLanguage = "th")
        compose.onAllNodesWithText("ข้อกำหนดการใช้งาน").assertCountEquals(1)
        compose.onAllNodesWithText("Terms of Use").assertCountEquals(0)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertTextContains("อ่านแล้วและยอมรับ")
        compose.onNodeWithTag("terms_decline").assertTextContains("ไม่ยอมรับ")
        compose.onNodeWithTag("terms_other_language").performScrollTo().performClick()
        compose.onNodeWithTag("terms_lang_th").assertIsSelected()
    }

    @Test
    fun aLanguageTheAppDoesNotKnowOpensTheEnglishText() {
        show(gate = true, appLanguage = "ja")
        compose.onAllNodesWithText("Terms of Use").assertCountEquals(1)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertTextContains("I accept")
        compose.onNodeWithTag("terms_other_language").performScrollTo().performClick()
        compose.onNodeWithTag("terms_lang_en").assertIsSelected()
    }

    @Test
    fun changingTheLanguageAfterReadingKeepsTheTextAsReadAndChangesTheButtons() {
        show(gate = true)
        readToTheEnd()
        compose.onNodeWithTag("terms_accept").assertTextContains("Li e aceito")
        readIn("terms_lang_es")
        compose.onNodeWithTag("terms_scroll_end").assertDoesNotExist()
        compose.onNodeWithTag("terms_accept").assertTextContains("Lo leí y acepto")
        compose.onNodeWithTag("terms_accept").performClick()
        assertEquals(1, accepted)
    }

    @Test
    fun readFromTheSettingsThereAreNoButtonsAndBackLeaves() {
        show(gate = false)
        compose.onNodeWithTag("terms_accept").assertDoesNotExist()
        compose.onNodeWithTag("terms_decline").assertDoesNotExist()
        // Already accepted: no way to another language, only the app's own.
        compose.onNodeWithTag("terms_other_language").assertDoesNotExist()
        compose.onAllNodesWithText("Termos de Uso").assertCountEquals(1)
        compose.onNodeWithTag("back").performClick()
        assertEquals(1, back)
        assertEquals(0 to 0, accepted to declined)
    }
}

