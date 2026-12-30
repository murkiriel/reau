package com.reau.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripHindrance
import com.reau.app.trips.TripMoment
import com.reau.app.trips.TripNote
import com.reau.app.trips.TripParked
import com.reau.app.trips.TripPicked
import com.reau.app.trips.TripSpan
import com.reau.app.trips.TripStatus
import com.reau.app.trips.TripTotals
import com.reau.app.trips.TripWish
import java.time.DayOfWeek
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The page of the trips, drawn from made-up ones: the switch, what is in the way and the days. */
@RunWith(AndroidJUnit4::class)
class TripsScreenTest {
    @get:Rule val compose = createComposeRule()

    private val done = mutableListOf<String>()
    private var ui by mutableStateOf(ui())

    private fun ui(on: Boolean = true, status: TripStatus = TripStatus(), trips: List<TripEntry>? = emptyList(), saver: Boolean = false) =
        TripsUi(on, status, trips, 1_363_149, TODAY, TripNumbers(miles = false, Locale.forLanguageTag("pt-BR")), saverStopsGps = saver)

    private fun show(first: TripsUi) {
        ui = first
        compose.setContent {
            TripsPage(
                ui,
                TripsActions(
                    onSwitch = { done += "switch $it" }, onAskPrecise = { done += "precise" }, onUseLocation = { done += "location" },
                    TripsKeptActions({ done += "open $it" }, { wish(it) }, { done += "share" }, { done += "erase" }, { done += "copy" }, { done += "bring" }), onBack = { done += "back" }, onParked = { done += "parked" },
                ),
            )
        }
    }

    /** The page is given again what was asked of it, as its screen does. */
    private fun wish(wish: TripWish) {
        ui = ui.copy(wish = wish, picked = TripPicked.of(ui.trips.orEmpty(), wish, DayOfWeek.MONDAY))
    }

    private fun scrollTo(tag: String) = compose.onNodeWithTag("trips_list").performScrollToNode(hasTestTag(tag))

    @Test
    fun offWithNoTripsThePageHasTheSwitchAndNothingElseToRead() {
        show(ui(on = false))
        compose.onNodeWithTag("trip_history").assertIsOff().performClick()
        assertEquals(listOf("switch true"), done)
        compose.onNodeWithTag("trips_state").assertDoesNotExist()
        compose.onNodeWithTag("trips_none").assertIsDisplayed()
        compose.onNodeWithTag("trips_total").assertDoesNotExist()
    }

    @Test
    fun beforeTheFolderIsReadNothingIsSaidOfTheTrips() {
        show(ui(trips = null))
        compose.onNodeWithTag("trip_history").assertIsOn()
        compose.onNodeWithTag("trips_none").assertDoesNotExist()
        compose.onNodeWithTag("trips_total").assertDoesNotExist()
    }

    @Test
    fun whatIsInTheWayHasItsButton() {
        show(ui(status = TripStatus(TripMoment.WAITING, TripHindrance.ONLY_APPROXIMATE)))
        compose.onNodeWithTag("trips_ask_precise").performClick()
        ui = ui(status = TripStatus(TripMoment.WAITING, TripHindrance.LOCATION_NOT_USED))
        compose.onNodeWithTag("trips_use_location").performClick()
        compose.onNodeWithTag("trips_ask_precise").assertDoesNotExist()
        ui = ui(status = TripStatus(TripMoment.WAITING, TripHindrance.NO_ROOM), saver = true)
        compose.onNodeWithTag("trips_use_location").assertDoesNotExist()
        compose.onNodeWithTag("trips_saver").assertIsDisplayed()
        assertEquals(listOf("precise", "location"), done)
    }

    @Test
    fun theDaysHaveTheirTripsAndTheOneUnderWayGoesToNow() {
        val now = trip(TODAY, hour = 14, minutes = 5, meters = 12_300)
        show(ui(status = TripStatus(TripMoment.MOVING, current = now.id), trips = listOf(now, trip(TODAY, 8, 53, 41_720), trip(TODAY - 1, 8, 60, 100_400), TripEntry(START, 0, 0, TripTotals(), readable = false))))
        scrollTo("trips_total")
        compose.onNodeWithTag("trips_total").assertTextEquals("4 trajetos · 154 km · 1 h 58 min", "Espaço ocupado: 1,3 MB")
        scrollTo("trip")
        compose.onAllNodesWithTag("trip")[0].assertTextEquals("14:00 – agora", "12,3 km · 5 min")
        compose.onAllNodesWithTag("trip")[1].assertTextEquals("08:00 – 08:53", "41,7 km · 53 min")
        compose.onAllNodesWithTag("trips_day")[0].assertTextEquals("HOJE", "54,0 km")
    }

    @Test
    fun aTripWithANameIsCalledByItWithItsHoursUnderIt() {
        show(ui(trips = listOf(trip(TODAY, 8, 53, 41_720).copy(note = TripNote("Volta da serra", "Chuva")))))
        scrollTo("trip")
        compose.onNodeWithTag("trip").assertTextEquals("Volta da serra", "08:00 – 08:53 · 41,7 km · 53 min")
    }

    /** [TODAY] is 21 March 2026, a Saturday. */
    @Test
    fun aPeriodOfTheCalendarHasItsTripsAndTheirSum() {
        show(ui(trips = listOf(trip(TODAY, 8, 53, 41_720), trip(TODAY - 1, 8, 60, 100_400), trip(TODAY - 30, 9, 30, 20_000))))
        compose.onNodeWithTag("trips_period").assertDoesNotExist()
        compose.onNodeWithTag("trips_span_${TripSpan.MONTH.ordinal}").performClick()
        compose.onNodeWithTag("trips_period").assertTextEquals("Março de 2026")
        compose.onNodeWithTag("trips_total").assertTextEquals("2 trajetos · 142 km · 1 h 53 min")
        compose.onNodeWithTag("trips_erase").assertDoesNotExist()
        compose.onNodeWithTag("trips_after").assertIsNotEnabled()
        compose.onNodeWithTag("trips_before").performClick()
        compose.onNodeWithTag("trips_period").assertTextEquals("Fevereiro de 2026")
        compose.onNodeWithTag("trips_total").assertTextEquals("1 trajeto · 20,0 km · 30 min")
        compose.onNodeWithTag("trips_before").assertIsNotEnabled()
        compose.onNodeWithTag("trips_share").performClick()
        assertEquals(listOf("share"), done)
    }

    @Test
    fun theWordsFindTheTripsThatHaveThem() {
        show(ui(trips = listOf(trip(TODAY, 8, 53, 41_720).copy(note = TripNote("Volta da serra")), trip(TODAY - 1, 8, 60, 100_400))))
        compose.onNodeWithTag("trips_search").performTextInput("SERRA")
        compose.onNodeWithTag("trips_total").assertTextEquals("1 trajeto · 41,7 km · 53 min")
        compose.onNodeWithTag("trips_search").performTextInput("s do mar")
        compose.onNodeWithTag("trips_search_none").assertIsDisplayed()
        compose.onNodeWithTag("trips_share").assertDoesNotExist()
    }

    @Test
    fun withNoNameThereIsNothingToLookForAndTheOneUnderWayIsNotShared() {
        val now = trip(TODAY, hour = 14, minutes = 5, meters = 12_300)
        show(ui(status = TripStatus(TripMoment.MOVING, current = now.id), trips = listOf(now)))
        compose.onNodeWithTag("trips_search").assertDoesNotExist()
        compose.onNodeWithTag("trips_share").assertDoesNotExist()
        ui = ui(status = TripStatus(TripMoment.WAITING, held = now.id), trips = listOf(now))
        compose.onNodeWithTag("trips_share").assertDoesNotExist()
    }

    @Test
    fun aTripOpensAtATapAndAllAreErasedOnlyAfterTheQuestion() {
        val one = trip(TODAY, 8, 53, 41_720)
        show(ui(trips = listOf(one)))
        scrollTo("trip")
        compose.onNodeWithTag("trip").performClick()
        scrollTo("trips_erase")
        compose.onNodeWithTag("trips_erase").performClick()
        compose.onNodeWithTag("erase_cancel").performClick()
        assertEquals(listOf("open ${one.id}"), done)
        compose.onNodeWithTag("trips_erase").performClick()
        compose.onNodeWithTag("erase_confirm").performClick()
        assertEquals(listOf("open ${one.id}", "erase"), done)
    }

    @Test
    fun allOfThemGoInACopyAndWithNoneThereIsOnlyTheWayBackFromOne() {
        show(ui())
        scrollTo("trips_copy")
        compose.onNodeWithTag("trips_copy").performClick()
        compose.onNodeWithTag("trips_copy_save").assertDoesNotExist()
        compose.onNodeWithTag("trips_back").performClick()
        compose.onNodeWithTag("trip_ask_text").assertDoesNotExist()
        ui = ui(trips = listOf(trip(TODAY, 8, 53, 41_720)))
        scrollTo("trips_copy")
        compose.onNodeWithTag("trips_copy").performClick()
        compose.onNodeWithTag("trip_ask_text").assertTextContains("por inteiro", substring = true)
        compose.onNodeWithTag("trip_ask_cancel").performClick()
        assertEquals(listOf("bring"), done)
        compose.onNodeWithTag("trips_copy").performClick()
        compose.onNodeWithTag("trips_copy_save").performClick()
        assertEquals(listOf("bring", "copy"), done)
        ui = ui.copy(copying = true)
        compose.onNodeWithTag("trips_copy").performClick()
        compose.onNodeWithTag("trip_ask_text").assertDoesNotExist()
        scrollTo("trips_erase")
        compose.onNodeWithTag("trips_erase").assertIsNotEnabled()
    }

    @Test
    fun whereTheBikeWasLeftSaysWhenAndOpensAtATap() {
        val parked = TripParked(TODAY * DAY_MS + 14 * HOUR_MS, 0, 100_000_000, 200_000_000)
        show(ui(trips = listOf(trip(TODAY, 8, 53, 41_720))))
        compose.onNodeWithTag("trips_parked").assertDoesNotExist()
        ui = ui.copy(parked = parked)
        compose.onNodeWithTag("trips_parked").assertTextContains("Hoje, 14:00", substring = true)
            .performTouchInput { click(topLeft + Offset(width / 10f, height / 2f)) } // its middle may be the info, on a narrow phone
        compose.onNodeWithTag("trips_parked_info").performClick()
        assertEquals(listOf("parked"), done)
    }

    private fun trip(day: Long, hour: Int, minutes: Int, meters: Int) =
        TripEntry(day * DAY_MS + hour * HOUR_MS, 0, 0, TripTotals(meters = meters, movingMeters = meters, movingMs = minutes * 60_000))

    private companion object {
        const val TODAY = 20_533L
        const val HOUR_MS = 3_600_000L
        const val DAY_MS = 24 * HOUR_MS
        const val START = 1_000_000_000_000L
    }
}
