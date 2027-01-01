package com.reau.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.R
import com.reau.app.trips.TripParked
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The card "Onde estacionei" and the question before the point is replaced, drawn from made-up ones. */
@RunWith(AndroidJUnit4::class)
class TripParkedCardTest {
    @get:Rule val compose = createComposeRule()

    private val done = mutableListOf<String>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val numbers = TripNumbers(miles = false, Locale.forLanguageTag("pt-BR"))
    private val bike = TripParked(TODAY * DAY_MS, 0, 100_000_000, 200_000_000)

    private fun show(card: ParkedCard, heading: Float? = 0f) = compose.setContent {
        AppTheme { ParkedCardView(card, numbers, TODAY, onUpdate = { done += "update" }, onMap = { done += "map" }, heading = { heading }) }
    }

    @Test
    fun withAPointAndAWayItHasTheArrowAndTheTwoButtons() {
        show(ParkedCard(ParkedSays.POINT, bike, 320, 90f))
        compose.onNodeWithTag("parked_arrow", useUnmergedTree = true).assertContentDescriptionEquals(context.getString(R.string.parked_compass_right))
        compose.onNodeWithContentDescription(context.getString(R.string.parked_update)).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.parked_map)).assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("update", "map"), done)
    }

    @Test
    fun withNoWayToPointAtTheDialStandsStillAndSaysNothing() {
        show(ParkedCard(ParkedSays.POINT, bike))
        compose.onNodeWithTag("parked_dial", useUnmergedTree = true).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        compose.onNodeWithTag("parked_arrow", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun withTheCompassOffItShowsAQuestionMarkAndSaysHowToSetIt() {
        show(ParkedCard(ParkedSays.POINT, bike, 320, 90f, CompassSays.WRONG), heading = null)
        compose.onNodeWithTag("parked_unsure", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("?").assertDoesNotExist()
        compose.onNodeWithTag("parked_compass_poor", useUnmergedTree = true).assertTextEquals(warning())
        compose.onNodeWithTag("parked_arrow", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun withTheCompassDoubtedItHasTheArrowAndSaysHowToSetIt() {
        show(ParkedCard(ParkedSays.POINT, bike, 320, 90f, CompassSays.DOUBTED))
        compose.onNodeWithTag("parked_arrow", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("parked_compass_poor", useUnmergedTree = true).assertTextEquals(warning())
    }

    private fun warning() = "${TripParkedLook.distance(numbers, 320)} · ${context.getString(R.string.parked_compass_poor)}"

    @Test
    fun whileThePlaceIsLookedForTheDialHasALightAndNoArrow() {
        compose.mainClock.autoAdvance = false
        show(ParkedCard(ParkedSays.FINDING, bike))
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("parked_seeking", useUnmergedTree = true).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        compose.onNodeWithTag("parked_arrow", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun closeByItDrawsTheBikeAndSaysSoInPlaceOfTheMetres() {
        show(ParkedCard(ParkedSays.POINT, bike, 9, near = true))
        compose.onNodeWithTag("parked_near", useUnmergedTree = true).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        compose.onNodeWithTag("parked_dial", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("parked_line", useUnmergedTree = true).assertTextContains(context.getString(R.string.parked_nearby), substring = true)
    }

    @Test
    fun withNoPointThereIsOnlyTheUpdateAndTheDial() {
        show(ParkedCard(ParkedSays.NOTHING))
        compose.onNodeWithTag("parked_line", useUnmergedTree = true).assertTextEquals(context.getString(R.string.parked_none))
        compose.onNodeWithTag("parked_dial", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("parked_map").assertDoesNotExist()
        compose.onNodeWithTag("parked_update").performClick()
        assertEquals(listOf("update"), done)
    }

    @Test
    fun connectedItSaysItUpdatesByItselfAndKeepsTheUpdate() {
        show(ParkedCard(ParkedSays.AUTO, bike))
        compose.onNodeWithTag("parked_line", useUnmergedTree = true).assertTextEquals(context.getString(R.string.parked_auto))
        compose.onNodeWithTag("parked_map").assertDoesNotExist()
        compose.onNodeWithTag("parked_update").assertExists()
    }

    @Test
    fun theLineChangingDoesNotChangeTheHeightOfTheCard() {
        var card by mutableStateOf(ParkedCard(ParkedSays.POINT, bike))
        compose.setContent { AppTheme { ParkedCardView(card, numbers, TODAY, {}, {}) } }
        fun height() = compose.onNodeWithTag("parked_card").getUnclippedBoundsInRoot().let { it.bottom - it.top }
        val first = height()
        for (next in listOf(
            ParkedCard(ParkedSays.POINT, bike, 320, 90f), ParkedCard(ParkedSays.POINT, bike, 320, 90f, CompassSays.WRONG),
            ParkedCard(ParkedSays.POINT, bike, 320, 90f, CompassSays.DOUBTED), ParkedCard(ParkedSays.POINT, bike, 9, near = true), ParkedCard(ParkedSays.LOOKING, bike), ParkedCard(ParkedSays.SEARCHING, bike),
            ParkedCard(ParkedSays.AUTO, bike), ParkedCard(ParkedSays.NOTHING),
        )) {
            card = next
            assertEquals("${next.says}", first, height())
        }
    }

    @Test
    fun whileThePlaceIsAskedASecondTapDoesNothing() {
        show(ParkedCard(ParkedSays.LOOKING, bike))
        compose.onNodeWithTag("parked_update").assertIsNotEnabled()
    }

    @Test
    fun theQuestionTellsWhatGoesAndWhatComesAndCancelChangesNothing() {
        compose.setContent {
            AppTheme { ParkedAskDialog(ParkedCard(ParkedSays.POINT, bike, 320), numbers, TODAY, { done += "cancel" }) { done += "update" } }
        }
        compose.onNodeWithTag("parked_ask_old", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("parked_ask_new", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("parked_ask_cancel").performClick()
        compose.onNodeWithTag("parked_ask_confirm").performClick()
        assertEquals(listOf("cancel", "update"), done)
    }

    @Test
    fun withNoOldPointTheQuestionHasOnlyWhatComes() {
        compose.setContent { AppTheme { ParkedAskDialog(ParkedCard(ParkedSays.NOTHING), numbers, TODAY, {}) {} } }
        compose.onNodeWithTag("parked_ask_old", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("parked_ask_new", useUnmergedTree = true).assertExists()
    }

    private companion object {
        const val TODAY = 20_800L
        const val DAY_MS = 86_400_000L
    }
}
