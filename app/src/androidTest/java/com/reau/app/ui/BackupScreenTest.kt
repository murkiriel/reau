package com.reau.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.R
import com.reau.app.backup.BackupCounts
import com.reau.app.backup.BackupProblem
import com.reau.app.backup.BackupResult
import com.reau.app.backup.BackupState
import com.reau.app.backup.BackupSummary
import com.reau.app.ui.components.breaksAWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The page "Backup" drawn from a state made here: no backup is made or taken in. */
@RunWith(AndroidJUnit4::class)
class BackupScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
    private val summary = BackupSummary(1_767_350_000_000, "0.6.0", dev = true, trips = 48, bikes = 2, pictures = BackupSummary.Pictures(4, 1), turnsTripsOn = true)
    private var ui by mutableStateOf(BackupUi(here = BackupCounts(7, 1, 3)))
    private val done = mutableListOf<String>()
    private val actions = BackupActions(
        { done += "back" }, { done += "save" }, { done += "bring" }, { done += "yes" }, { done += "cancel" }, { done += "close" }, { done += "allow" },
    )

    private fun tap(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()

    @Test
    fun eachStateHasItsButtons() {
        compose.setContent { BackupScreen(ui, actions) }
        compose.onNodeWithContentDescription(resources.getQuantityString(R.plurals.backup_trips, 7, 7)).assertExists()
        listOf("backup_save", "backup_bring").forEach(::tap)
        ui = BackupUi(BackupState.Ready(summary))
        compose.onNodeWithTag("backup_trips_on").assertExists()
        listOf("backup_yes", "backup_no").forEach(::tap)
        ui = BackupUi(BackupState.Writing(1), BackupCounts(7, 1, 3))
        tap("backup_cancel")
        ui = BackupUi(BackupState.Applying(1, 48))
        compose.onNodeWithTag("back").assertDoesNotExist()
        ui = BackupUi(BackupState.Applied(BackupResult(40, 8, null, remake = false)), asks = true)
        listOf("backup_allow", "backup_ok").forEach(::tap)
        assertEquals(listOf("save", "bring", "yes", "close", "cancel", "allow", "close"), done)
    }

    @Test
    fun withTheProjectionOnNothingCanBeAskedFor() {
        ui = ui.copy(on = true)
        compose.setContent { BackupScreen(ui, actions) }
        compose.onNodeWithTag("backup_off_first").assertExists()
        for (tag in listOf("backup_save", "backup_bring")) compose.onNodeWithTag(tag).assertIsNotEnabled()
        ui = ui.copy(on = false)
        for (tag in listOf("backup_save", "backup_bring")) compose.onNodeWithTag(tag).assertIsEnabled()
        ui = BackupUi(BackupState.Ready(summary), on = true)
        compose.onNodeWithTag("backup_yes").assertIsNotEnabled()
        ui = ui.copy(on = false)
        compose.onNodeWithTag("backup_yes").assertIsEnabled()
    }

    @Test
    fun backDoesNotLeaveREauWhileAFileIsPutInPlace() {
        var state by mutableStateOf<BackupState>(BackupState.Applying(1, 48))
        compose.setContent { BackupAloneBack(state) { done += "close" } }
        fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        back()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), done)
        assertFalse(compose.activity.isFinishing)
        state = BackupState.Applied(BackupResult(1, 0, null, remake = false))
        compose.waitForIdle()
        back()
        assertEquals(listOf("close"), done)
    }

    @Test
    fun theScreenStaysOnWhileItIsToBeLeftOpen() {
        compose.setContent { BackupScreen(ui, actions) }
        compose.onNodeWithTag("backup_stay").assertDoesNotExist()
        for (state in listOf(BackupState.Writing(1), BackupState.Reading, BackupState.Applying(1, 48))) {
            ui = BackupUi(state)
            compose.onNodeWithTag("backup_stay").assertExists()
        }
        ui = BackupUi(BackupState.Applying(1, 48, waits = true))
        compose.onNodeWithTag("backup_stay").assertDoesNotExist()
    }

    @Test
    fun whatDidNotGoIsSaidOverAnotherScreen() {
        compose.setContent { BackupMissedDialog(BackupProblem.NOT_ENDED) { done += "close" } }
        compose.onNodeWithTag("backup_missed_text").assertExists()
        compose.onNodeWithTag("backup_missed_ok").performClick()
        assertEquals(listOf("close"), done)
    }

    @Test
    fun noWordIsCutOnANarrowPhoneWithBigLetters() {
        var scale by mutableStateOf(1f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                Box(Modifier.requiredWidth(360.dp)) { BackupScreen(ui, actions) }
            }
        }
        val states = listOf(
            BackupState.Idle, BackupState.Writing(3), BackupState.Ready(summary, BackupProblem.PROJECTING), BackupState.Applying(3, 48),
            BackupState.Applied(BackupResult(3, 1, BackupProblem.NO_ROOM, remake = false)), BackupState.Failed(BackupProblem.NEWER),
        )
        for (size in listOf(1f, 1.3f, 2f)) for (state in states) {
            scale = size
            ui = BackupUi(state, BackupCounts(7, 1, 3), asks = true)
            compose.waitForIdle()
            val texts = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode().all().mapNotNull { it.layout() }
            assertTrue(texts.isNotEmpty())
            for (text in texts) {
                val said = text.layoutInput.text.text
                assertFalse("$said is cut at $size: ${text.measures()}", text.isCut())
                assertFalse("a word of $said is broken at $size", breaksAWord(said, (1 until text.lineCount).map(text::getLineStart)))
            }
        }
    }

    private fun TextLayoutResult.measures() = "box $size, ${layoutInput.constraints}, lines " +
        (0 until lineCount).map { "${getLineLeft(it)}..${getLineRight(it)} down to ${getLineBottom(it)}" }

    /**
     * Whether a line is wider than the text's box, falls below it or ends in dots. Not [TextLayoutResult.hasVisualOverflow]: a centred text is measured
     * again in all the room it had, so its lines begin away from the left of its box, and a title that fits was called cut.
     */
    private fun TextLayoutResult.isCut() = (0 until lineCount).any {
        isLineEllipsized(it) || getLineRight(it) - getLineLeft(it) > size.width + 1 || getLineBottom(it) > size.height + 1
    }

    private fun SemanticsNode.all(): List<SemanticsNode> = listOf(this) + children.flatMap { it.all() }

    private fun SemanticsNode.layout(): TextLayoutResult? {
        val out = mutableListOf<TextLayoutResult>()
        config.getOrElseNullable(SemanticsActions.GetTextLayoutResult) { null }?.action?.invoke(out)
        return out.singleOrNull()
    }
}
