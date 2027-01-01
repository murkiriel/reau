package com.reau.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.BuildConfig
import com.reau.app.R
import com.reau.app.service.Projection
import com.reau.app.settings.WhatsNew
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The "What's new" of a new version: the card of the home screen with "See" (the sheet with the lines of the app's language, which stays up when the card goes) and "Dismiss", and the
 * Help page's button that opens the same sheet. The rule of when the card shows is [com.reau.app.settings.WhatsNewTest]'s, on the JVM.
 */
@RunWith(AndroidJUnit4::class)
class WhatsNewScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theCardNamesTheVersionAndSeeOpensTheSheetThatStaysAfterTheCardGoes() {
        compose.setContent {
            var card by remember { mutableStateOf(true) }
            var sheet by remember { mutableStateOf(false) }
            MainScreen(
                MainUiState(Projection()), {}, {}, {},
                MainExtras(whatsNewShown = card, whatsNewSheet = sheet, onSeeWhatsNew = { card = false; sheet = true }, onCloseWhatsNew = { sheet = false }),
            )
        }
        compose.onNodeWithTag("whats_new_card").assertIsDisplayed()
        compose.onNodeWithTag("whats_new_see").assertExists()
        compose.onNodeWithTag("whats_new_sheet").assertDoesNotExist()
        compose.onNodeWithTag("whats_new_see").performClick()
        compose.onNodeWithTag("whats_new_card").assertDoesNotExist()
        compose.onNodeWithTag("whats_new_sheet").assertIsDisplayed()
        val version = WhatsNew.baseVersion(BuildConfig.VERSION_NAME)
        compose.onNodeWithTag("whats_new_sheet_title").assertTextEquals(context.getString(R.string.whats_new_title, version))
        val lines = WhatsNew.load(context, context.resources.configuration.locales[0].language).lines
        assertTrue(lines.size in 5..8)
        compose.onNodeWithTag("whats_new_line_1").assertIsDisplayed()
        compose.onNodeWithTag("whats_new_line_${lines.size}").performScrollTo().assertExists()
        compose.onNodeWithTag("whats_new_sheet_ok").performScrollTo().performClick()
        compose.onNodeWithTag("whats_new_sheet").assertDoesNotExist()
    }

    @Test
    fun dismissTellsTheScreen() {
        var dismissed = 0
        compose.setContent { MainScreen(MainUiState(Projection()), {}, {}, {}, MainExtras(whatsNewShown = true, onDismissWhatsNew = { dismissed++ })) }
        compose.onNodeWithTag("whats_new_dismiss").performClick()
        assertEquals(1, dismissed)
    }

    /** One content per test (the rule's activity takes a single `setContent`): the card not shown is a screen of its own. */
    @Test
    fun theCardIsNotThereWhenNotShown() {
        compose.setContent { MainScreen(MainUiState(Projection()), {}, {}, {}, MainExtras()) }
        compose.onNodeWithTag("whats_new_card").assertDoesNotExist()
    }

    @Test
    fun theHelpPageOpensTheSameSheet() {
        compose.setContent { HelpScreen(onBack = {}) }
        compose.onNodeWithTag("help_whats_new").performScrollTo().performClick()
        compose.onNodeWithTag("whats_new_sheet").assertIsDisplayed()
        compose.onNodeWithTag("whats_new_sheet_ok").performScrollTo().performClick()
        compose.onNodeWithTag("whats_new_sheet").assertDoesNotExist()
    }
}
