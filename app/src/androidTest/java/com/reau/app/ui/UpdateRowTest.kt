package com.reau.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.BuildConfig
import com.reau.app.R
import com.reau.app.update.ReleaseCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The "Check for updates" block of the settings: what it says for each answer, the button for the release only when it is newer. */
@RunWith(AndroidJUnit4::class)
class UpdateRowTest {
    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var state by mutableStateOf<UpdateState>(UpdateState.Idle)
    private var checks = 0
    private val opened = mutableListOf<String>()

    private fun show() = compose.setContent { AppTheme { UpdateRow(state, { checks++ }) { opened += it } } }

    private fun status() = compose.onNodeWithTag("update_status")

    @Test
    fun beforeTheTapItSaysTheVersionAndNothingIsAskedByTheRow() {
        show()
        status().assertIsDisplayed().assertTextContains(BuildConfig.VERSION_NAME, substring = true)
        // The block of the signature and the paragraph about api.github.com are gone from the row (P32A).
        compose.onNodeWithTag("update_note").assertDoesNotExist()
        compose.onNodeWithTag("update_signing").assertDoesNotExist()
        compose.onNodeWithTag("update_open").assertDoesNotExist()
        assertEquals("nothing is asked until the tap", 0, checks)
        compose.onNodeWithTag("update_check").performClick()
        assertEquals(1, checks)
    }

    @Test
    fun theCheckButtonIsInTheMiddleOfTheCard_andWithTheOtherOneTheTwoAreCentredTogether() {
        show()
        val card = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val one = compose.onNodeWithTag("update_check").fetchSemanticsNode().boundsInRoot
        val tolerance = 6f * context.resources.displayMetrics.density
        assertTrue("the button's centre ${one.center.x} is the card's ${card.center.x}", kotlin.math.abs(one.center.x - card.center.x) <= tolerance)
        state = UpdateState.Done(ReleaseCheck.Result.Latest("v99.0.0", "https://github.com/Murkiriel/reau/releases/tag/v99.0.0"))
        compose.waitForIdle()
        val left = compose.onNodeWithTag("update_check").fetchSemanticsNode().boundsInRoot
        val right = compose.onNodeWithTag("update_open").fetchSemanticsNode().boundsInRoot
        val middle = (left.left + right.right) / 2f
        assertTrue("the two buttons' middle $middle is the card's ${card.center.x}", kotlin.math.abs(middle - card.center.x) <= tolerance)
    }

    @Test
    fun aNewerReleaseIsToldAndItsPageOpensOnlyOnTheTap() {
        state = UpdateState.Done(ReleaseCheck.Result.Latest("v99.0.0", "https://github.com/Murkiriel/reau/releases/tag/v99.0.0"))
        show()
        status().assertTextContains("v99.0.0", substring = true)
        assertEquals("nothing opens by itself", emptyList<String>(), opened)
        compose.onNodeWithTag("update_open").assertIsDisplayed().performClick()
        assertEquals(listOf("https://github.com/Murkiriel/reau/releases/tag/v99.0.0"), opened)
    }

    @Test
    fun aDebugBuildOfTheLatestVersionSaysItIsADevelopmentBuild() {
        // The tests run the debug build, whose name carries "-dev": against the version it is based on it is not "up to date".
        val base = BuildConfig.VERSION_NAME.substringBefore('-')
        state = UpdateState.Done(ReleaseCheck.Result.Latest("v$base", "https://github.com/Murkiriel/reau/releases/tag/v$base"))
        show()
        status().assertTextContains(context.getString(R.string.update_dev, BuildConfig.VERSION_NAME, "v$base"))
        compose.onNodeWithTag("update_open").assertDoesNotExist()
    }

    private fun failureSays(result: ReleaseCheck.Result, text: Int) {
        state = UpdateState.Done(result)
        show()
        status().assertTextContains(context.getString(text))
        compose.onNodeWithTag("update_open").assertDoesNotExist()
    }

    @Test
    fun offlineSaysGitHubCouldNotBeReached() = failureSays(ReleaseCheck.Result.Failed(ReleaseCheck.Why.OFFLINE), R.string.update_offline)

    @Test
    fun limitedSaysToTryAgainInAWhile() = failureSays(ReleaseCheck.Result.Failed(ReleaseCheck.Why.LIMITED), R.string.update_limited)

    @Test
    fun aServerOrAnswerThatIsNotAReleaseSaysItDidNotAnswerAsExpected() {
        failureSays(ReleaseCheck.Result.Failed(ReleaseCheck.Why.BAD_ANSWER), R.string.update_failed)
    }

    @Test
    fun noReleaseSaysNothingIsPublishedYet() = failureSays(ReleaseCheck.Result.NoRelease, R.string.update_none)

    @Test
    fun whileAskingItSaysSo() {
        state = UpdateState.Checking
        show()
        status().assertTextContains(context.getString(R.string.update_checking))
    }

    private fun showKept(kept: com.reau.app.update.UpdateAnswer?) =
        compose.setContent { AppTheme { UpdateRow(state, { checks++ }, kept) { opened += it } } }

    @Test
    fun beforeTheNextCheckTheLineShowsTheKeptAnswerWithItsTimeAndTheButtonOpensItsPage() {
        showKept(com.reau.app.update.UpdateAnswer("v99.0.0", "https://github.com/Murkiriel/reau/releases/tag/v99.0.0", null, System.currentTimeMillis()))
        status().assertIsDisplayed().assertTextContains("v99.0.0", substring = true)
        compose.onNodeWithTag("update_open").assertIsDisplayed().performClick()
        assertEquals(listOf("https://github.com/Murkiriel/reau/releases/tag/v99.0.0"), opened)
    }

    @Test
    fun aKeptAnswerWithAnApkHasDownloadAndNotesAndTheDownloadOpensTheApk() {
        val apk = "https://github.com/Murkiriel/reau/releases/download/v99.0.0/REau.apk"
        val downloaded = mutableListOf<String>()
        compose.setContent {
            AppTheme {
                UpdateRow(
                    state, { checks++ },
                    com.reau.app.update.UpdateAnswer("v99.0.0", "https://github.com/Murkiriel/reau/releases/tag/v99.0.0", null, System.currentTimeMillis(), apk),
                    { _, url -> downloaded += url },
                ) { opened += it }
            }
        }
        compose.onNodeWithTag("update_download").assertIsDisplayed().performClick()
        assertEquals(listOf(apk), downloaded)
        compose.onNodeWithTag("update_open").assertIsDisplayed().performClick()
        assertEquals(listOf("https://github.com/Murkiriel/reau/releases/tag/v99.0.0"), opened)
    }

    @Test
    fun aKeptAnswerWithAnApkOfAnotherTagHasNoDownload() {
        showKept(
            com.reau.app.update.UpdateAnswer(
                "v99.0.0", "https://github.com/Murkiriel/reau/releases/tag/v99.0.0", null, System.currentTimeMillis(),
                "https://github.com/Murkiriel/reau/releases/download/v98.0.0/REau.apk",
            ),
        )
        compose.onNodeWithTag("update_download").assertDoesNotExist()
        compose.onNodeWithTag("update_open").assertIsDisplayed()
    }

    @Test
    fun aKeptAnswerOfTheVersionInstalledSaysUpToDateAndHasNoButton() {
        // The version installed, as each build compares it: the published app by number (an old release is "up to date"), the test build by commit (only the pre-release of its own
        // commit is "the latest REau Dev"; a release's answer is not compared with it, and the line then says nothing of the kept answer).
        val answer = if (BuildConfig.DEBUG) {
            val commit = BuildConfig.GIT_COMMIT.take(8)
            com.reau.app.update.UpdateAnswer("dev-build", "https://github.com/Murkiriel/reau/releases/tag/dev-build", commit, System.currentTimeMillis(), publishedAtMs = com.reau.app.update.UpdateAnswer.NOT_GIVEN)
        } else {
            com.reau.app.update.UpdateAnswer("v0.0.1", "https://github.com/Murkiriel/reau/releases/tag/v0.0.1", null, System.currentTimeMillis())
        }
        val says = if (BuildConfig.DEBUG) R.string.update_stored_dev_up_to_date else R.string.update_stored_up_to_date
        showKept(answer)
        status().assertIsDisplayed().assertTextContains(context.getString(says), substring = true)
        compose.onNodeWithTag("update_open").assertDoesNotExist()
    }

    @Test
    fun theNewVersionCardOfTheHomeScreenOffersTheDownloadAndDismisses() {
        var dismissed = 0
        compose.setContent {
            MainScreen(
                MainUiState(com.reau.app.service.Projection()), {}, {}, {},
                MainExtras(
                    updateCard = com.reau.app.update.UpdateCardInfo("v99.0.0", "https://github.com/Murkiriel/reau/releases/tag/v99.0.0", dev = false, apkUrl = "https://github.com/Murkiriel/reau/releases/download/v99.0.0/REau.apk"),
                    onDismissUpdate = { dismissed++ },
                ),
            )
        }
        compose.onNodeWithTag("update_card").assertIsDisplayed()
        compose.onNodeWithTag("update_card_download").assertExists()
        compose.onNodeWithTag("update_card_see").assertDoesNotExist()
        compose.onNodeWithTag("update_card_dismiss").performClick()
        assertEquals(1, dismissed)
    }
}
