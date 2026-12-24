package com.reau.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.ui.components.FineStepper
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.RowButton
import com.reau.app.ui.theme.REauTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The system font at 1.5 on a 360 dp wide phone (22/12/2026): the counters' unit, a long button's label and the title's words were cut. */
@RunWith(AndroidJUnit4::class)
class BigFontNothingCutTest {
    @get:Rule val compose = createComposeRule()

    private fun SemanticsNode.layout(): TextLayoutResult {
        val out = mutableListOf<TextLayoutResult>()
        config[SemanticsActions.GetTextLayoutResult].action!!(out)
        return out.single()
    }

    @Test
    fun aCounterAButtonAndATitleAreWholeAtTheBigFont() {
        val label = "Restablecer al valor por defecto"
        val title = "Schermo di Android Auto"
        compose.setContent {
            val now = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(now.density, 1.5f)) {
                REauTheme {
                    Column(Modifier.width(360.dp)) {
                        REauTopBar(title, {}, titleTag = "title") { Spacer(Modifier.width(170.dp)) } // the mask's chip and the "?"
                        Column(Modifier.width(260.dp)) { RowButton(RowAction(label, "button") {}) }
                        Column(Modifier.width(300.dp)) { FineStepper("X", "0–526", 154, 0..526, {}, "x", format = { "$it px" }) }
                    }
                }
            }
        }
        val value = compose.onNodeWithTag("x_value").fetchSemanticsNode().layout()
        assertFalse("the counter's value is cut", value.hasVisualOverflow)
        val button = compose.onNodeWithText(label).fetchSemanticsNode()
        val words = compose.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().layout()
        assertFalse("the button's label is cut", words.hasVisualOverflow)
        assertTrue("the label goes on to another line", words.lineCount > 1)
        assertTrue("the button grows with it", button.size.height >= words.size.height)
        val heading = compose.onNodeWithTag("title").fetchSemanticsNode().layout()
        for (line in 1 until heading.lineCount) {
            assertEquals("a word is broken before line $line", ' ', title[heading.getLineStart(line) - 1])
        }
    }

    /** The normal font, German: a title whose line ends at a hyphen breaks no word, and keeps its size. */
    @Test
    fun aHyphenatedTitleKeepsItsSizeAtTheNormalFont() {
        val title = "Android-Auto-Bildschirm"
        var own = 0f
        compose.setContent {
            val now = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(now.density, 1f)) {
                REauTheme {
                    own = MaterialTheme.typography.titleLarge.fontSize.value
                    Column(Modifier.width(360.dp)) {
                        REauTopBar(title, {}, titleTag = "title", titleStyle = MaterialTheme.typography.titleLarge) { Spacer(Modifier.width(122.dp)) }
                    }
                }
            }
        }
        val heading = compose.onNodeWithTag("title").fetchSemanticsNode().layout()
        assertTrue("the title takes more than one line", heading.lineCount > 1)
        assertEquals(own, heading.layoutInput.style.fontSize.value, 0f)
    }
}
