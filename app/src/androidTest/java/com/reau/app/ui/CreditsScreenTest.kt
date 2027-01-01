package com.reau.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.R
import com.reau.app.settings.Credits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The credits page: each project on its line, name, "© ·
 * licence" and role, in the three groups; a tap shows the address and
 * copies it (REau opens no browser itself).
 */
@RunWith(AndroidJUnit4::class)
class CreditsScreenTest {
    @get:Rule val compose = createComposeRule()

    private var back = 0
    private val copied = mutableListOf<String>()

    @Before
    fun setUp() {
        compose.setContent { CreditsScreen(onBack = { back++ }, onCopy = { copied += it }) }
    }

    private fun line(name: String) = compose.onNodeWithTag("credit_$name").performScrollTo()

    @Test
    fun everyProjectHasItsLineWithHolderLicenceAndRole() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (e in Credits.groups.flatMap { it.entries }) {
            val shownName = if (e.nameText != 0) context.getString(e.nameText) else e.name
            // The public domain is told in the phone's language (the other licences are names that do not change).
            val shownLicence = if (e.licence == Credits.PUBLIC_DOMAIN) context.getString(R.string.credit_licence_public_domain) else e.licence
            line(e.name).assertIsDisplayed().assertTextContains(shownName, substring = true)
                .assertTextContains(shownLicence, substring = true).assertTextContains(context.getString(e.role), substring = true)
        }
        line("NorthStar").assertTextContains("© 2026 Aditya Dasika", substring = true)
    }

    @Test
    fun theGroupsAndTheIndependenceLineAreShown() {
        for (side in Credits.Side.entries) compose.onNodeWithTag("credits_group_$side").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("credits_independent").performScrollTo().assertTextContains("Royal Enfield", substring = true)
    }

    @Test
    fun aTapShowsTheAddressAndCopiesIt() {
        line("recon-dash").performClick()
        line("recon-dash").assertTextContains("https://github.com/dubey44/recon-dash", substring = true)
        assertEquals(listOf("https://github.com/dubey44/recon-dash"), copied)
        // The redesign: a Snackbar says so.
        compose.onNodeWithText("Endereço copiado").assertIsDisplayed()
        compose.onNodeWithTag("back").performClick()
        assertEquals(1, back)
    }

    @Test
    fun theSourceCodeLineSitsOnTopAndACopyGivesTheAddress() {
        compose.onNodeWithTag("credits_group_source").performScrollTo().assertIsDisplayed()
        line("source").performClick()
        line("source").assertTextContains(Credits.SOURCE_URL, substring = true).assertTextContains("AGPL-3.0", substring = true)
        assertEquals(listOf(Credits.SOURCE_URL), copied)
    }

    @Test
    fun theFontsAndTheIconsAreCreditedAndTheNameIsOnTop() {
        // The icon and the name are one button (the Instagram link): their own tags are in the unmerged tree.
        compose.onNodeWithTag("credits_brand", useUnmergedTree = true).assertIsDisplayed()
        // The app's icon sits beside the name.
        compose.onNodeWithTag("credits_brand_icon", useUnmergedTree = true).assertIsDisplayed()
        for (name in listOf("Fraunces", "Hanken Grotesk", "JetBrains Mono")) line(name).assertTextContains("OFL-1.1", substring = true)
        line("Material Symbols").assertTextContains("Apache-2.0", substring = true)
    }

    @Test
    fun theThanksSectionSitsBetweenTheSourceAndTheFirstGroupWithTheSevenNamesInBoldAndNoCopyButton() {
        val title = compose.onNodeWithTag("credits_group_thanks").performScrollTo().assertIsDisplayed()
        // Between the source code line and the Android Auto group, in the page's order.
        val source = compose.onNodeWithTag("credit_source").getUnclippedBoundsInRoot()
        val thanksTop = title.getUnclippedBoundsInRoot()
        val first = compose.onNodeWithTag("credits_group_${Credits.Side.ANDROID_AUTO}").getUnclippedBoundsInRoot()
        assertTrue("the title is below the source code line", thanksTop.top > source.bottom)
        val road = compose.onNodeWithTag("credits_thanks_road").performScrollTo().assertIsDisplayed()
        val help = compose.onNodeWithTag("credits_thanks_help").performScrollTo().assertIsDisplayed()
        assertTrue("the paragraphs end above the first group", help.getUnclippedBoundsInRoot().bottom <= first.top)
        // The seven names are bold spans of their paragraphs, and nothing else is.
        val bold = mutableListOf<String>()
        for (node in listOf(road, help)) {
            val text = node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)!!.single()
            for (span in text.spanStyles.filter { it.item.fontWeight == FontWeight.SemiBold }) bold += text.text.substring(span.start, span.end)
        }
        assertEquals(Credits.THANKED, bold)
        // The text is the string with its marks gone.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        road.assertTextContains(context.getText(R.string.credits_thanks_road).toString())
        // No copy button: the card is not a row to tap, and a tap on it copies nothing.
        road.assertHasNoClickAction()
        road.performClick()
        assertEquals(emptyList<String>(), copied)
        compose.onNodeWithTag("snackbar").assertDoesNotExist()
    }
}
