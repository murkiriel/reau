package com.reau.app.ui

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.data.LogFiles
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The log viewer opened at a line, from the page of a trip: that line in sight and framed, with what led to it above, and a back that goes straight out. */
@RunWith(AndroidJUnit4::class)
class LogAroundScreenTest {
    @get:Rule val compose = createComposeRule()

    private val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "log-around-test/ride-20261009-080000.log").apply {
        parentFile!!.mkdirs()
        writeText((1..LINES).joinToString("") { line(it) })
    }
    private val done = mutableListOf<String>()

    /** All of the same length, so that the place of each is known. */
    private fun line(number: Int) = "08:00:00.000  [ui] line %05d\n".format(number)

    private fun open(at: Long) = compose.setContent { LogViewerScreen(null, { done += "back" }, LogFiles.Spot(file, at)) { done += "share" } }

    /** The file is read off the main thread, which the test clock does not wait for. */
    private fun waitFor(what: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun itOpensWithTheLineInSightAndWhatLedToItAboveIt() {
        open(at = (WANTED - 1L) * line(1).length)
        waitFor(hasTestTag("log_line"))
        compose.onNodeWithTag("log_line").assertIsDisplayed().assertIsSelected().assertTextEquals(line(WANTED).trim())
        compose.onNodeWithText("line %05d".format(WANTED - 1), substring = true).assertIsDisplayed()
        compose.onNodeWithTag("log_viewer_title").assertTextContains("Trecho do registro")
        compose.onNodeWithText(file.name).assertIsDisplayed()
        compose.onNodeWithTag("log_file_0").assertDoesNotExist()
        compose.onNodeWithTag("share_logs").performClick()
        compose.onNodeWithTag("back").performClick()
        assertEquals(listOf("share", "back"), done)
    }

    @Test
    fun aFileThatDoesNotGoThatFarAnyMoreIsSaidToBeUnreadable() {
        open(at = file.length() + 1)
        waitFor(hasText("Não deu para ler este arquivo."))
        compose.onNodeWithTag("log_text").assertDoesNotExist()
    }

    private companion object {
        /** Some 350 KB: more than is shown. */
        const val LINES = 12_000
        const val WANTED = 9_000
        const val WAIT_MS = 5_000L
    }
}
