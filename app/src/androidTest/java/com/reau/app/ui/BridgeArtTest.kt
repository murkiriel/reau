package com.reau.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.service.Projection
import com.reau.app.ui.theme.REauTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The bridge card's panel side draws the approved drawing of the panel in use (the Pod's or the Dash's) in either theme, with no disc, and Android Auto's side keeps the phone. */
@RunWith(AndroidJUnit4::class)
class BridgeArtTest {
    @get:Rule val compose = createComposeRule()

    private fun show(pod: Boolean, dark: Boolean) = compose.setContent {
        REauTheme(dark = dark) { MainScreen(MainUiState(Projection(), podInUse = pod), {}, {}, {}, MainExtras()) }
    }

    private fun check(pod: Boolean, dark: Boolean) {
        show(pod, dark)
        compose.onNodeWithTag(if (pod) "side_art_pod" else "side_art_dash", useUnmergedTree = true).assertIsDisplayed()
        assertEquals("only the panel's side has a drawing", 0, compose.onAllNodesWithTag(if (pod) "side_art_dash" else "side_art_pod", useUnmergedTree = true).fetchSemanticsNodes().size)
        compose.onNodeWithTag(if (pod) "side_pod" else "side_dash").assertIsDisplayed()
    }

    @Test fun theDashModeInTheDarkThemeShowsTheDashDrawing() = check(pod = false, dark = true)

    @Test fun theDashModeInTheLightThemeShowsTheDashDrawing() = check(pod = false, dark = false)

    @Test fun thePodModeInTheDarkThemeShowsThePodDrawing() = check(pod = true, dark = true)

    @Test fun thePodModeInTheLightThemeShowsThePodDrawing() = check(pod = true, dark = false)
}
