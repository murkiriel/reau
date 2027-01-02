package com.reau.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.bikes.BikeShown
import com.reau.app.bikes.BikesShown
import com.reau.app.settings.PanelType
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripTotals
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The screens of the motorcycles, drawn from made-up ones. */
@RunWith(AndroidJUnit4::class)
class BikesScreenTest {
    @get:Rule val compose = createComposeRule()

    private val done = mutableListOf<String>()
    private val one = BikeShown(1, PanelType.DASH, "Red", "RE_ZZ99_000130")
    private val two = BikeShown(2, PanelType.POD, "", "ZQ7K4XW9P")

    @Test
    fun theCardHasTheNameThePencilAndTheChangeOnlyWithTwo() {
        var several by mutableStateOf(false)
        compose.setContent { AppTheme { BikeCard(one, several, null, { done += "rename" }, { done += "change" }) } }
        compose.onNodeWithTag("moto_name", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("moto_change").assertDoesNotExist()
        compose.onNodeWithTag("moto_rename").performClick()
        several = true
        compose.onNodeWithTag("moto_change").performClick()
        assertEquals(listOf("rename", "change"), done)
    }

    @Test
    fun theListMarksTheCurrentOneAndShowsTheTripsOfNoneOnlyWhenThereAreSome() {
        var loose by mutableStateOf(0)
        compose.setContent {
            BikesPage(
                BikesShown(listOf(one, two), current = 2), loose,
                BikesActions(onChoose = { done += "choose $it" }, onRename = { done += "rename ${it.number}" }, onLoose = { done += "loose" }),
            )
        }
        compose.onNodeWithTag("moto_row_2").assertIsSelected()
        compose.onNodeWithTag("moto_loose").assertDoesNotExist()
        compose.onNodeWithTag("moto_row_1").performClick()
        compose.onNodeWithTag("moto_rename_2").performClick()
        loose = 3
        compose.onNodeWithTag("moto_loose").performScrollTo().performClick()
        assertEquals(listOf("choose 1", "rename 2", "loose"), done)
    }

    @Test
    fun withOneMotorcycleTheCardAddsAnotherOnlyWhenItCan() {
        var add by mutableStateOf<BikeAdd?>(null)
        compose.setContent { AppTheme { BikeCard(one, several = false, null, {}, {}, add) } }
        compose.onNodeWithTag("moto_card_add").assertDoesNotExist()
        add = BikeAdd(enabled = false) {}
        compose.onNodeWithTag("moto_card_add").assertDoesNotExist()
        add = BikeAdd(enabled = true) { done += "add" }
        compose.onNodeWithTag("moto_card_add").performClick()
        assertEquals(listOf("add"), done)
    }

    @Test
    fun theListAddsAMotorcycleWithTheProjectionOffAndThenSaysNothingOfHowANewOneShowsUp() {
        var add by mutableStateOf<BikeAdd?>(null)
        compose.setContent { BikesPage(BikesShown(listOf(one, two), current = 2), 0, BikesActions(add = add)) }
        compose.onNodeWithTag("moto_add").assertDoesNotExist()
        compose.onNodeWithTag("moto_new_hint").assertIsDisplayed()
        add = BikeAdd(enabled = false) { done += "add" }
        compose.onNodeWithTag("moto_add").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("moto_new_hint").assertDoesNotExist()
        add = BikeAdd(enabled = true) { done += "add" }
        compose.onNodeWithTag("moto_add").performClick()
        assertEquals(listOf("add"), done)
    }

    @Test
    fun whatIsAddedIsAskedItsPanelAndOnlyWhereEachHasItsPairing() {
        var bikes by mutableStateOf(BikesShown(listOf(one), current = 1))
        compose.setContent {
            val add = bikeAdd(bikes, stopped = true) { done += "add $it" }
            BikesPage(bikes, 0, BikesActions(add = add))
        }
        compose.onNodeWithTag("moto_add").assertDoesNotExist()
        bikes = bikes.copy(linked = true)
        compose.onNodeWithTag("moto_add").performScrollTo().performClick()
        compose.onNodeWithTag("panel_choice_continue").performClick()
        compose.onNodeWithTag("panel_choice").assertDoesNotExist()
        assertEquals(listOf("add DASH"), done)
    }

    @Test
    fun thePageOfTheOneBeingAddedHasItsStepsItsWayOutAndLigar() {
        var ui by mutableStateOf(BikeAddUi(PanelType.DASH, 28, found = false, on = false))
        compose.setContent { BikeAddScreen(ui, BikeAddActions({ done += "stop" }, { done += "toggle" }, { done += "back" })) }
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        fun step(number: Int, said: Int) = compose.onNodeWithTag("moto_step_$number").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, context.getString(said)),
        )
        step(1, com.reau.app.R.string.moto_step_now)
        step(2, com.reau.app.R.string.moto_step_todo)
        ui = ui.copy(found = true)
        step(1, com.reau.app.R.string.moto_step_done)
        step(2, com.reau.app.R.string.moto_step_now)
        compose.onNodeWithTag("moto_add_stop").performClick()
        compose.onNodeWithTag("toggle").assertIsDisplayed().performClick()
        ui = ui.copy(on = true)
        step(3, com.reau.app.R.string.moto_step_now)
        compose.onNodeWithTag("toggle").assertIsDisplayed()
        assertEquals(listOf("stop", "toggle"), done)
    }

    @Test
    fun theDashNameIsTypedFromThePageOfTheOneBeingAddedAndOnlySavingWritesIt() {
        var ui by mutableStateOf(BikeAddUi(PanelType.DASH, 28, found = false, on = false))
        compose.setContent { BikeAddScreen(ui, BikeAddActions(onName = { done += it })) }
        compose.onNodeWithTag("moto_add_name").performScrollTo().performClick()
        compose.onNodeWithTag("dash_name_save").assertIsNotEnabled()
        compose.onNodeWithTag("ssid_full").performTextInput("RE_ZZ99_000111")
        compose.onNodeWithTag("dash_name_cancel").performClick()
        compose.onNodeWithTag("ssid_full").assertDoesNotExist()
        assertEquals(emptyList<String>(), done)
        compose.onNodeWithTag("moto_add_name").performClick()
        compose.onNodeWithTag("ssid_full").performTextInput("RE_ZZ99_000222")
        compose.onNodeWithTag("dash_name_save").performClick()
        compose.onNodeWithTag("ssid_full").assertDoesNotExist()
        assertEquals(listOf("RE_ZZ99_000222"), done)
        ui = BikeAddUi(PanelType.POD, 28, found = false, on = false)
        compose.onNodeWithTag("moto_add_name").assertDoesNotExist()
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val noPin = context.getString(com.reau.app.R.string.moto_add_pin_sub)
        compose.onNodeWithText(noPin).performScrollTo().assertIsDisplayed()
        ui = ui.copy(on = true, pin = AddPin(3, null))
        compose.onNodeWithText(noPin).assertDoesNotExist()
    }

    @Test
    fun theSettingsSayTheCurrentMotorcycleInThePlaceOfTheChoiceOfThePanel() {
        var moto by mutableStateOf<PanelBike?>(PanelBike(one) { done += "list" })
        compose.setContent { AppTheme { Column { PanelTypeGroup(REauSettings(), {}, projectionOn = true, moto = moto) } } }
        compose.onNodeWithText("Red").assertIsDisplayed()
        compose.onNodeWithTag("panel_type_dash").assertDoesNotExist()
        compose.onNodeWithTag("panel_type_pod").assertDoesNotExist()
        compose.onNodeWithTag("panel_bike").performClick()
        assertEquals(listOf("list"), done)
        moto = null
        compose.onNodeWithTag("panel_bike").assertDoesNotExist()
        compose.onNodeWithTag("panel_type_dash").assertIsDisplayed()
    }

    @Test
    fun withOneMotorcycleAloneTheCardLeadsToTheListAndWithTwoItChanges() {
        var several by mutableStateOf(false)
        var toList by mutableStateOf(false)
        compose.setContent { AppTheme { BikeCard(one, several, null, {}, { done += "list" }, toList = toList) } }
        compose.onNodeWithTag("moto_change").assertDoesNotExist()
        toList = true
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithText(context.getString(com.reau.app.R.string.moto_list)).performClick()
        several = true
        compose.onNodeWithText(context.getString(com.reau.app.R.string.moto_change)).performClick()
        assertEquals(listOf("list", "list"), done)
    }

    @Test
    fun theListConnectsTheFirstMotorcycleOfTheOtherPanelOnlyWithTheProjectionOff() {
        var stopped by mutableStateOf(false)
        compose.setContent {
            val bikes = BikesShown(listOf(one), current = 1)
            BikesPage(bikes, 0, BikesActions(connect = bikeConnect(bikes, stopped) { done += "connect $it" }))
        }
        compose.onNodeWithTag("moto_connect").performScrollTo().assertIsNotEnabled()
        stopped = true
        compose.onNodeWithTag("moto_connect").performClick()
        assertEquals(listOf("connect POD"), done)
    }

    @Test
    fun theNicknameIsAskedAndSaved() {
        compose.setContent { AppTheme { BikeRenameDialog(one, canDelete = true, { done += "delete" }, {}) { done += it } } }
        compose.onNodeWithTag("moto_nickname").performTextReplacement("City")
        compose.onNodeWithTag("moto_nickname_save").performClick()
        compose.onNodeWithTag("moto_delete_running").assertDoesNotExist()
        compose.onNodeWithTag("moto_delete").performClick()
        assertEquals(listOf("City", "delete"), done)
    }

    @Test
    fun withTheProjectionOnTheBoxSaysToTurnItOffAndDeletesNothing() {
        compose.setContent { AppTheme { BikeDialogs(one, stopped = false) { done += "closed" } } }
        compose.onNodeWithTag("moto_delete").assertIsNotEnabled()
        compose.onNodeWithTag("moto_delete_running").assertIsDisplayed()
    }

    @Test
    fun toDeleteAsksFirstAndToGiveUpGoesBackToTheNickname() {
        compose.setContent { AppTheme { BikeDialogs(one, stopped = true) { done += "closed" } } }
        compose.onNodeWithTag("moto_delete").performClick()
        compose.onNodeWithTag("moto_nickname").assertDoesNotExist()
        compose.onNodeWithTag("erase_confirm").assertIsDisplayed()
        compose.onNodeWithTag("erase_cancel").performClick()
        compose.onNodeWithTag("moto_nickname").assertIsDisplayed()
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun withNoMotorcycleOfThePanelInUseTheWayToTheOthersIsThere() {
        compose.setContent { AppTheme { Column { BikesDoor("note") { done += "list" } } } }
        compose.onNodeWithTag("moto_note").assertIsDisplayed()
        compose.onNodeWithTag("moto_door").performClick()
        assertEquals(listOf("list"), done)
    }

    @Test
    fun theTripsOfNoneArePickedAndSaidToBeOfOne() {
        var picked by mutableStateOf(emptySet<Long>())
        val trip = TripEntry(1_000, 0, 0, TripTotals())
        compose.setContent {
            BikesLoosePage(
                BikesLooseUi(listOf(trip), picked, listOf(one, two), today = 0, TripNumbers(miles = false, Locale.ROOT)),
                BikesLooseActions(onOpen = { done += "open $it" }, onPick = { picked = it }, onAssign = { done += "assign $it" }),
            )
        }
        compose.onNodeWithTag("moto_loose_assign").assertIsNotEnabled()
        compose.onNodeWithTag("moto_loose_trip").performClick()
        compose.onNodeWithTag("moto_pick_1000").performClick()
        compose.onNodeWithTag("moto_loose_assign").performClick()
        compose.onNodeWithTag("moto_which_2").performClick()
        assertEquals(listOf("open 1000", "assign 2"), done)
    }

    @Test
    fun thePageOfTheTripsSaysOfWhichMotorcycleTheyAre() {
        var moto by mutableStateOf<String?>(null)
        compose.setContent {
            TripsPage(TripsUi(false, com.reau.app.trips.TripStatus(), emptyList(), 0, TripNumbers(miles = false, Locale.ROOT), moto = moto), TripsActions())
        }
        compose.onNodeWithTag("trips_moto").assertDoesNotExist()
        moto = "Road"
        compose.onNodeWithTag("trips_moto").assertIsDisplayed()
    }

    @Test
    fun theCopyHasTwoErasingsThatSayWhatGoes() {
        val moto = TripsCopyMoto("Road", mine = 2, all = 5, hasSpot = false)
        compose.setContent {
            TripsCopyPage(
                TripsCopyUi(2, 2, hasSpot = true, "500 m", null, null, moto),
                TripsCopyActions(onEraseAll = { done += "all" }, onEraseMoto = { done += "moto" }),
            )
        }
        compose.onNodeWithTag("trips_erase_moto").performScrollTo().performClick()
        compose.onNodeWithTag("erase_confirm").performClick()
        compose.onNodeWithTag("trips_erase").performScrollTo().performClick()
        compose.onNodeWithTag("erase_confirm").performClick()
        assertEquals(listOf("moto", "all"), done)
    }
}
