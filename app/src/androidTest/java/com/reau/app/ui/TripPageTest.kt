package com.reau.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onChildAt
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.data.LogFiles
import com.reau.app.trips.TripEdit
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripKind
import com.reau.app.trips.TripLog
import com.reau.app.trips.TripNote
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripReading
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripSign
import com.reau.app.trips.TripTotals
import com.reau.app.trips.TripTrouble
import com.reau.app.trips.TripsBeside
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The page of one made-up trip: its hours, its drawing, its numbers, and the question before it is erased. */
@RunWith(AndroidJUnit4::class)
class TripPageTest {
    @get:Rule val compose = createComposeRule()

    private val done = mutableListOf<String>()
    private val ride = TripTotals(meters = 41_720, movingMeters = 41_400, movingMs = 2_760_000, standingMs = 360_000, lostMs = 60_000, topCms = 2_694, climbM = 320)
    private val trip = TripEntry(DAY * DAY_MS + 8 * HOUR_MS + 12 * MINUTE_MS, 0, 0, ride)
    private var ui by mutableStateOf(ui(trip, TripPath(TripShape.of(path()))))
    private val player = TripPlayer()

    /** To the east, a stretch with no GPS, and to the north. */
    private fun path() = listOf(0 to 0, 40 to 0, 41 to 8, 41 to 60).mapIndexed { i, (east, north) ->
        TripPoint(TripKind.MOVE, if (i < 2) i * 9_000 else 60_000 + i * 9_000, 100_000_000 + north * 10_000, 200_000_000 + east * 10_000)
    }

    private fun ui(trip: TripEntry, path: TripPath?, current: Boolean = false, held: Boolean = current) =
        TripUi(trip, path, today = DAY, numbers = TripNumbers(miles = false, Locale.forLanguageTag("pt-BR")), current = current, held = held, logShown = true)

    private fun show(first: TripUi) {
        ui = first
        val actions = TripActions({ done += "back" }, { done += "erase" }, { done += "log ${it.at}" }, { done += "name ${it.name}, note ${it.text}" }, { done += "share" }) {
            done += when (it) {
                is TripEdit.Join -> "join ${trip.id - it.first}, ${trip.id - it.second}"
                is TripEdit.Separate -> "separate ${if (it.fromStart) "first" else "last"}, stays ${it.stays - trip.id}"
            }
        }
        compose.setContent { TripPage(ui, actions, player = player) }
    }

    @Test
    fun thePageHasTheHoursTheDrawingAndTheNumbers() {
        show(ui)
        compose.onNodeWithTag("trip_title").assertTextEquals("Hoje")
        compose.onNodeWithTag("trip_hours").onChildAt(0).assertTextEquals("08:12 – 09:05")
        compose.onNodeWithTag("trip_drawing").assertIsDisplayed().assertContentDescriptionEquals("Desenho do caminho: 41,7 km, 08:12 – 09:05. Início, Fim")
        compose.onNodeWithTag("trip_distance").performScrollTo().assertTextEquals("41,7 km", "Distância")
        compose.onNodeWithTag("trip_total_time").assertTextEquals("53 min", "Tempo total")
        compose.onNodeWithTag("trip_average").performScrollTo().assertTextEquals("48 km/h", "Média geral\nSem contar o tempo sem GPS")
        compose.onNodeWithTag("trip_climb").performScrollTo().assertTextEquals("320 m", "Subida (aproximada)")
        compose.onNodeWithTag("trip_note").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("trip_damaged").assertDoesNotExist()
    }

    /** A minute to the north at 15 m/s. */
    private fun minute() = TripReading(trip.id, 0, keepPoints = true).apply {
        repeat(60) { add(TripPoint(TripKind.MOVE, it * 1_000, 100_000_000 + it * 1_350, 200_000_000, 1_500)) }
    }

    @Test
    fun theReplaySaysHowTheTripWasAtTheMomentOfItsBar() {
        show(ui(trip, TripPath.of(minute())))
        compose.onNodeWithTag("trip_pace").performScrollTo().assertContentDescriptionEquals("Gráfico da velocidade, até 54 km/h")
        compose.onNodeWithTag("trip_play").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("trip_replay_hour").assertTextEquals("08:12:00", "Hora")
        compose.onNodeWithTag("trip_moment").performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        compose.onNodeWithTag("trip_replay_hour").assertTextEquals("08:12:29", "Hora")
        compose.onNodeWithTag("trip_replay_speed").assertTextEquals("54 km/h", "Velocidade")
        compose.onNodeWithTag("trip_replay_distance").assertTextEquals("0,4 km", "Distância")
        compose.onNodeWithTag("trip_times_60").performScrollTo().performClick().assertIsSelected()
        assertEquals(60, player.times)
    }

    /** The bar by itself goes by a twentieth of the trip there. */
    @Test
    fun aScreenReaderTakesTheReplayTenSecondsAheadOrBack() {
        show(ui(trip, TripPath.of(minute())))
        val steps = compose.onNodeWithTag("trip_moment").performScrollTo().fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Avançar 10 segundos", "Voltar 10 segundos"), steps.map { it.label })
        for ((step, hour) in listOf(0 to "08:12:10", 0 to "08:12:20", 1 to "08:12:10")) {
            compose.runOnIdle { steps[step].action() }
            compose.onNodeWithTag("trip_replay_hour").assertTextEquals(hour, "Hora")
        }
    }

    /** The one being recorded is read again every ten seconds, whatever the rider is doing with its page. */
    @Test
    fun aFingerOnTheChartKeepsTheReplayWhenTheTripIsReadAgain() {
        show(ui(trip, TripPath.of(minute())))
        compose.onNodeWithTag("trip_pace").performScrollTo().performTouchInput {
            down(center)
            moveBy(Offset(-width / 8f, 0f))
        }
        assertTrue(compose.runOnIdle { player.atMs } > 0)
        ui = ui.copy(path = TripPath.of(minute()))
        compose.onNodeWithTag("trip_pace").performTouchInput { moveTo(centerRight) }
        assertEquals("to its end", 59_000, compose.runOnIdle { player.atMs })
        compose.onNodeWithTag("trip_pace").performTouchInput { up() }
    }

    @Test
    fun aTripWithNothingToSeeAgainHasNoReplay() {
        show(ui)
        compose.onNodeWithTag("trip_drawing").assertIsDisplayed()
        compose.onNodeWithTag("trip_replay").assertDoesNotExist()
    }

    @Test
    fun beforeTheFileIsReadThereIsNothingUnderTheDay() {
        show(ui(trip, path = null))
        compose.onNodeWithTag("trip_title").assertIsDisplayed()
        compose.onNodeWithTag("trip_numbers").assertDoesNotExist()
        compose.onNodeWithTag("trip_erase").assertDoesNotExist()
        ui = ui(trip, TripPath(TripShape.of(path())), current = true)
        compose.onNodeWithTag("trip_hours").onChildAt(0).assertTextEquals("08:12 – AGORA")
        compose.onNodeWithTag("trip_drawing").assertIsDisplayed()
    }

    @Test
    fun whatCannotBeDrawnOrReadIsSaid() {
        show(ui(trip, TripPath(null, damaged = true)))
        compose.onNodeWithTag("trip_drawing").assertDoesNotExist()
        compose.onNodeWithTag("trip_few_points").assertIsDisplayed()
        compose.onNodeWithTag("trip_damaged").assertIsDisplayed()
        compose.onNodeWithTag("trip_distance").performScrollTo().assertIsDisplayed()
        ui = ui(trip.copy(totals = TripTotals(), readable = false), TripPath(null))
        compose.onNodeWithTag("trip_newer").assertIsDisplayed()
        compose.onNodeWithTag("trip_few_points").assertDoesNotExist()
        compose.onNodeWithTag("trip_numbers").assertDoesNotExist()
        compose.onNodeWithTag("trip_erase").assertIsDisplayed()
    }

    @Test
    fun itsLogSaysWhatMayCallAttentionAndOpensThere() {
        show(ui)
        compose.onNodeWithTag("trip_log_state").performScrollTo().assertTextEquals("Lendo o registro…")
        compose.onNodeWithTag("trip_log_open").assertDoesNotExist()
        val file = File("ride-20260321-081000.log")
        fun sign(trouble: TripTrouble, minute: Int) = TripSign(trouble, trip.id + minute * MINUTE_MS, 0, LogFiles.Spot(file, minute * 100L), path()[1])
        val signs = listOf(sign(TripTrouble.DASH_GONE, 5), sign(TripTrouble.PHONE_HOT, 9), sign(TripTrouble.DASH_GONE, 12))
        ui = ui.copy(log = TripLog(listOf(LogFiles.Spot(file, 7)), whole = true, signs))
        compose.onNodeWithTag("trip_log_state").assertDoesNotExist()
        compose.onAllNodesWithTag("trip_sign")[0].performScrollTo().assertTextEquals("O painel ficou sem conexão com a moto ligada", "2 vezes")
        compose.onAllNodesWithTag("trip_sign")[1].performScrollTo().assertTextEquals("O celular ficou quente demais", "1 vez")
        compose.onNodeWithText("08:24").performScrollTo().performClick()
        compose.onNodeWithText("08:21").performScrollTo().performClick()
        compose.onNodeWithTag("trip_log_open").performScrollTo().assertTextEquals("Ver o registro", file.name).performClick()
        assertEquals(listOf("log 1200", "log 900", "log 7"), done)
        ui = ui.copy(log = TripLog(listOf(LogFiles.Spot(file, 7)), whole = false))
        compose.onAllNodesWithTag("trip_log_state")[0].performScrollTo().assertTextEquals("Nada chamou atenção no registro deste trajeto")
        compose.onAllNodesWithTag("trip_log_state")[1].performScrollTo().assertTextEquals("O registro só cobre parte deste trajeto")
        ui = ui.copy(log = TripLog())
        compose.onNodeWithTag("trip_log_state").performScrollTo().assertTextEquals("Não há registro deste trajeto: ele estava desligado ou foi apagado")
        compose.onNodeWithTag("trip_log_open").assertDoesNotExist()
    }

    @Test
    fun theNameAndTheNoteAreKeptAtSalvarAlone() {
        show(ui)
        compose.onNodeWithTag("trip_page_name", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("trip_naming").performScrollTo().performClick()
        compose.onNodeWithTag("trip_name_field").performTextInput("Volta")
        compose.onNodeWithTag("trip_naming_cancel").performClick()
        assertEquals(emptyList<String>(), done)
        compose.onNodeWithTag("trip_naming").performClick()
        compose.onNodeWithTag("trip_name_field").performTextInput("  Volta da serra ")
        compose.onNodeWithTag("trip_text_field").performTextInput("Chuva na descida")
        compose.onNodeWithTag("trip_naming_save").performClick()
        compose.onNodeWithTag("trip_name_field").assertDoesNotExist()
        assertEquals(listOf("name Volta da serra, note Chuva na descida"), done)
        ui = ui.copy(trip = trip.copy(note = TripNote("Volta da serra", "Chuva na descida")))
        compose.onNodeWithTag("trip_naming").performScrollTo().assertTextEquals("Volta da serra", "Chuva na descida")
        compose.onNodeWithTag("trip_hours").onChildAt(0).assertTextEquals("08:12 – 09:05")
        ui = ui.copy(trip = trip.copy(note = TripNote("Volta da serra")))
        compose.onNodeWithTag("trip_naming").assertTextEquals("Volta da serra")
    }

    /** What a trip made of two is called and has written of it may be longer than can be typed. */
    @Test
    fun nothingOfALongNameOrNoteGoesWhenMoreIsWritten() {
        val long = TripNote("Ida pela serra ".repeat(8).trim(), "Chuva. ".repeat(300).trim())
        show(ui.copy(trip = trip.copy(note = long)))
        compose.onNodeWithTag("trip_page_name", useUnmergedTree = true).assertTextEquals(long.name)
        compose.onNodeWithTag("trip_naming").performScrollTo().performClick()
        compose.onNodeWithTag("trip_text_field").performTextInput("Sol. ")
        compose.onNodeWithTag("trip_naming_save").performClick()
        assertEquals("there was no room for more", listOf("name ${long.name}, note ${long.text}"), done)
    }

    @Test
    fun theButtonAtTheTopSharesATripThatIsOverAndSaysWhyNotBefore() {
        show(ui)
        compose.onNodeWithTag("trip_share_top").assertContentDescriptionEquals("Compartilhar ou salvar").performClick()
        compose.onNodeWithTag("trip_share").assertDoesNotExist()
        assertEquals(listOf("share"), done)
        for (current in listOf(true, false)) {
            ui = ui(trip, TripPath(TripShape.of(path())), current, held = true)
            compose.onNodeWithTag("trip_share_top").performClick()
            compose.onNodeWithText("Disponível quando este trajeto terminar ou com o REau desligado").assertIsDisplayed()
        }
        assertEquals("nothing more was shared", listOf("share"), done)
        ui = ui(trip, TripPath(null))
        compose.onNodeWithTag("trip_share_top").assertDoesNotExist()
    }

    @Test
    fun itIsJoinedWithTheOnesBesideIt() {
        val before = trip.copy(id = trip.id - 2 * HOUR_MS, note = TripNote("Ida"))
        val after = trip.copy(id = trip.id + DAY_MS / 2)
        show(ui.copy(beside = TripsBeside(before, after)))
        compose.onNodeWithTag("trip_split_all").assertDoesNotExist()
        compose.onNodeWithTag("trip_join_before").performScrollTo().assertTextEquals("Juntar com o anterior", "Ida · 06:12 – 07:05 · 41,7 km").performClick()
        compose.onNodeWithTag("trip_ask_text").assertTextContains("(1 h 7 min)", substring = true)
        compose.onNodeWithTag("trip_ask_cancel").performClick()
        assertEquals(emptyList<String>(), done)
        compose.onNodeWithTag("trip_join_before").performClick()
        compose.onNodeWithTag("trip_edit_confirm").performClick()
        compose.onNodeWithTag("trip_edit_confirm").assertDoesNotExist()
        compose.onNodeWithTag("trip_join_after").performScrollTo().assertTextEquals("Juntar com o seguinte", "20:12 – 21:05 · 41,7 km").performClick()
        compose.onNodeWithTag("trip_edit_confirm").performClick()
        assertEquals(listOf("join ${2 * HOUR_MS}, 0", "join 0, ${-DAY_MS / 2}"), done)
        compose.onNodeWithTag("trip_edit_later").assertDoesNotExist()
        ui = ui.copy(beside = TripsBeside(before, waits = true))
        compose.onNodeWithTag("trip_edit_later").performScrollTo().assertTextEquals("Para juntar ou separar o último trajeto, espere ele terminar ou desligue o REau")
    }

    @Test
    fun aTripMadeOfOthersIsSeparatedOnlyAfterTheQuestion() {
        val parts = List(3) { trip.copy(id = trip.id + it * 2 * HOUR_MS) }
        show(ui.copy(parts = parts.take(2)))
        compose.onNodeWithTag("trip_split_all").performScrollTo().assertTextEquals("Separar os trajetos", "Hoje · 08:12 – 09:05 · 41,7 km\nHoje · 10:12 – 11:05 · 41,7 km").performClick()
        compose.onNodeWithTag("trip_ask_cancel").performClick()
        assertEquals(emptyList<String>(), done)
        compose.onNodeWithTag("trip_split_all").performClick()
        compose.onNodeWithTag("trip_edit_confirm").performClick()
        ui = ui.copy(parts = parts)
        compose.onNodeWithTag("trip_split_all").assertDoesNotExist()
        compose.onNodeWithTag("trip_split_first").performScrollTo().assertTextEquals("Separar o primeiro", "Hoje · 08:12 – 09:05 · 41,7 km").performClick()
        compose.onNodeWithTag("trip_edit_confirm").performClick()
        compose.onNodeWithTag("trip_split_last").performScrollTo().assertTextEquals("Separar o último", "Hoje · 12:12 – 13:05 · 41,7 km").performClick()
        compose.onNodeWithTag("trip_edit_confirm").performClick()
        assertEquals(listOf("separate first, stays 0", "separate first, stays ${2 * HOUR_MS}", "separate last, stays 0"), done)
        ui = ui.copy(held = true)
        compose.onNodeWithTag("trip_split_first").assertDoesNotExist()
        compose.onNodeWithTag("trip_edit_later").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun thePublicAppSaysNothingOfTheLog() {
        val file = File("ride-20260321-081000.log")
        show(ui.copy(logShown = false, log = TripLog(listOf(LogFiles.Spot(file, 7)), whole = true)))
        compose.onNodeWithTag("trip_log").assertDoesNotExist()
        compose.onNodeWithTag("trip_log_open").assertDoesNotExist()
        ui = ui.copy(logShown = true)
        compose.onNodeWithTag("trip_log_open").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun itIsErasedOnlyAfterTheQuestion() {
        show(ui)
        compose.onNodeWithTag("trip_erase").performScrollTo().performClick()
        compose.onNodeWithTag("erase_cancel").performClick()
        assertEquals(emptyList<String>(), done)
        compose.onNodeWithTag("erase_confirm").assertDoesNotExist()
        compose.onNodeWithTag("trip_erase").performClick()
        compose.onNodeWithTag("erase_confirm").performClick()
        compose.onNodeWithTag("erase_confirm").assertDoesNotExist()
        compose.onNodeWithTag("back").performClick()
        assertEquals(listOf("erase", "back"), done)
    }

    private companion object {
        const val DAY = 20_533L
        const val MINUTE_MS = 60_000L
        const val HOUR_MS = 60 * MINUTE_MS
        const val DAY_MS = 24 * HOUR_MS
    }
}
