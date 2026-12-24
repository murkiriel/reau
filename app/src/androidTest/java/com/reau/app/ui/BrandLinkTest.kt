package com.reau.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.R
import com.reau.app.ui.components.BrandLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The logo and the "REau" written as the brand open the project's Instagram (19/12/2026), on a tap and nowhere else: the main screen's bar, the credits page's header and the
 * terms once they are accepted; never on the lock mode's screen, never while the lock mode covers the main screen, never on the terms' gate. The address goes to Android's
 * handler like the Help and Ko-fi links; a handler that cannot open it is a notice, not a crash.
 */
@RunWith(AndroidJUnit4::class)
class BrandLinkTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val opened = ArrayList<String>()
    private val handler = object : UriHandler {
        override fun openUri(uri: String) {
            opened += uri
        }
    }
    private val description get() = compose.activity.getString(R.string.brand_instagram)

    /** The touch area (the layout box and the 48 dp that Compose adds to every touch target) is at least 48 x 48 dp, with no change to the layout. */
    private fun assertTouch48(node: SemanticsNodeInteraction) {
        val bounds = node.fetchSemanticsNode().touchBoundsInRoot
        val min = 48 * compose.activity.resources.displayMetrics.density - 1f
        assertTrue("touch ${bounds.width} x ${bounds.height} px", bounds.width >= min && bounds.height >= min)
    }

    private fun withHandler(content: @androidx.compose.runtime.Composable () -> Unit) =
        compose.setContent { CompositionLocalProvider(LocalUriHandler provides handler) { content() } }

    @Test
    fun theNameOnTheMainBarIsAButtonToTheInstagramWith48DpOfTouchAndNothingOpensByItself() {
        withHandler { MainScreen(MainUiState(), {}, {}, {}) }
        assertTrue(opened.isEmpty())
        val title = compose.onNodeWithTag("title").assertIsDisplayed().assertHasClickAction().also { assertTouch48(it) }
        val node = title.fetchSemanticsNode().config
        assertEquals(Role.Button, node.getOrNull(SemanticsProperties.Role))
        assertEquals(listOf(description), node.getOrNull(SemanticsProperties.ContentDescription))
        assertTrue("the description names the account", "@reau.app" in description)
        title.performClick()
        assertEquals(listOf("https://www.instagram.com/reau.app/"), opened)
        assertEquals(BrandLinks.INSTAGRAM_URL, opened.single())
    }

    @Test
    fun withTheLockModeOverTheMainScreenTheNameOpensNothing() {
        withHandler { MainScreen(MainUiState(), {}, {}, {}, extras = MainExtras(screenCovered = true)) }
        compose.onNodeWithTag("title").assertHasNoClickAction().performClick()
        compose.onAllNodesWithContentDescription(description).assertCountEquals(0)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun theTermsGateHasNoLinkAndTheTermsToReadHaveOne() {
        withHandler { TermsScreen(true, {}, {}, {}) }
        compose.onNodeWithTag("brand_link").assertDoesNotExist()
        compose.onAllNodesWithContentDescription(description).assertCountEquals(0)
        compose.onNodeWithTag("title").performClick()
        assertTrue("on the gate nothing opens", opened.isEmpty())
    }

    @Test
    fun theTermsReadAfterTheAcceptanceOpenTheInstagramFromTheLogo() {
        withHandler { TermsScreen(false, {}, {}, {}) }
        compose.onNodeWithTag("brand_link").assertIsDisplayed().assertHasClickAction().also { assertTouch48(it) }.performClick()
        assertEquals(listOf(BrandLinks.INSTAGRAM_URL), opened)
    }

    @Test
    fun theCreditsHeaderIsOneButtonForTheIconAndTheName() {
        withHandler { CreditsScreen(onBack = {}, onCopy = {}) }
        val link = compose.onNodeWithTag("credits_brand_link").assertIsDisplayed().assertHasClickAction().also { assertTouch48(it) }
        assertEquals(Role.Button, link.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role))
        compose.onAllNodesWithContentDescription(description).assertCountEquals(1)
        link.performClick()
        assertEquals(listOf(BrandLinks.INSTAGRAM_URL), opened)
    }

    @Test
    fun aHandlerThatCannotOpenItIsANoticeNotACrash() {
        val failing = object : UriHandler {
            override fun openUri(uri: String) = throw IllegalArgumentException("no app")
        }
        compose.setContent { CompositionLocalProvider(LocalUriHandler provides failing) { MainScreen(MainUiState(), {}, {}, {}) } }
        compose.onNodeWithTag("title").performClick()
        compose.onNodeWithTag("title").assertIsDisplayed()
    }

    @Test
    fun theLockModesScreenHasNoInstagramButton() {
        lateinit var mode: ScreenLockMode
        compose.runOnUiThread { mode = ScreenLockMode(compose.activity, KeepScreenOn(compose.activity)) }
        withHandler { ScreenLockScreen(mode) }
        compose.onAllNodesWithContentDescription(description).assertCountEquals(0)
        assertTrue(opened.isEmpty())
    }
}
