package com.reau.app.ui

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripKind
import com.reau.app.trips.TripPin
import com.reau.app.trips.TripPlaceMark
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripReading
import com.reau.app.trips.TripStops
import com.reau.app.trips.TripTotals
import com.reau.app.trips.tripStops
import com.reau.app.ui.theme.LocalREauNight
import java.io.File
import java.util.Locale
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The card of the way of one made-up trip: its rows, the dialog of a place, and many waypoints. It saves pictures of the page in the app's files, "linha/<name>.png", on a 360 dp phone, in both themes and with
 * large letters.
 */
@RunWith(AndroidJUnit4::class)
class TripWayCardTest {
    @get:Rule val compose = createComposeRule()

    private val out = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "linha").apply { mkdirs() }
    private val start = DAY * DAY_MS + 9 * HOUR_MS + 20 * MINUTE_MS
    private val way = (0..4_800).map { i ->
        TripPoint(TripKind.MOVE, i * 1_000, 100_000_000 + i * 300, 200_000_000 + (sin(i / 600.0) * 300_000).toInt() + i * 150, 1_500, 200 + i / 20, 5, 5)
    }
    private val reading = TripReading(start, 0, keepPoints = true).apply { way.forEach(::add) }
    private val trip = TripEntry(start, 0, 0, reading.sum.totals)
    private val done = mutableListOf<String>()
    private var ui by mutableStateOf(ui(stops()))
    private var night by mutableStateOf(false)
    private var scale by mutableStateOf(1f)

    private fun mark(i: Int, name: String) = TripPlaceMark(start + way[i].tMs, 0, way[i].latE7, way[i].lonE7, name)

    private fun stops(trip: TripEntry = this.trip, marks: List<TripPlaceMark> = listOf(mark(66 * EACH, "Mirante da serra"), mark(135 * EACH, ""), mark(213 * EACH, "Café da ponte")), pins: List<TripPin> = emptyList()) =
        tripStops(trip, way, marks, pins)

    private fun ui(stops: TripStops, trip: TripEntry = this.trip, current: Boolean = false) = TripUi(
        trip.copy(note = com.reau.app.trips.TripNote("Volta da serra")), TripPath.of(reading), today = DAY,
        numbers = TripNumbers(miles = false, Locale.forLanguageTag("pt-BR")), current = current, logShown = false, stops = stops,
    )

    private var wide by mutableStateOf(false)

    private fun show(first: TripUi = ui(stops())) {
        ui = first
        compose.setContent {
            val density = LocalDensity.current
            // Half the density when wide: 640 dp, and two columns, on the same screen.
            val zoomed = Density(density.density * if (wide) 0.5f else 1f, density.fontScale)
            CompositionLocalProvider(LocalREauNight provides night, LocalDensity provides zoomed) {
                PhoneFrame(widthDp = if (wide) 640 else 360, heightDp = 780, fontScale = scale) {
                    TripPage(ui, onPlace = { stop, name -> done += "${stop.name}:${name ?: "-"}" })
                }
            }
        }
    }

    private fun texts(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
        .map { node -> node.config[SemanticsProperties.Text].joinToString { it.text } }

    private fun shot(name: String) {
        compose.waitForIdle()
        val picture = if (compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithTag(PHONE_TAG).captureToImage()
        } else {
            compose.onNode(isDialog()).captureToImage()
        }.asAndroidBitmap()
        File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun theWayGoesFromTheStartThroughEachPlaceToTheArrival() {
        show()
        compose.onNodeWithTag("trip_way").performScrollTo()
        assertEquals(listOf("Saída", "Mirante da serra", "Lugar marcado 2", "Café da ponte", "Chegada"), texts("trip_way_name"))
        assertEquals("0 km", texts("trip_way_far").first())
        assertEquals(5, texts("trip_way_far").size)
        compose.onAllNodesWithTag("trip_way_edit").assertCountEquals(3)
        compose.onAllNodesWithTag("trip_way_all").assertCountEquals(0)
    }

    @Test
    fun aTripWithNoPlaceHasNoCard() {
        show(ui(TripStops()))
        compose.onNodeWithTag("trip_way").assertDoesNotExist()
    }

    @Test
    fun thePencilAsksTheNameAndDeleteTakesThePlaceAway() {
        show()
        compose.onAllNodesWithTag("trip_way_edit")[1].performScrollTo().assertContentDescriptionEquals("Editar Lugar marcado 2").performClick()
        compose.onNodeWithTag("trip_place_name").performTextReplacement("Fonte")
        compose.onNodeWithTag("trip_place_save").performClick()
        compose.onAllNodesWithTag("trip_way_edit")[0].performScrollTo().performClick()
        compose.onNodeWithTag("trip_place_name").assertTextContains("Mirante da serra")
        compose.onNodeWithTag("trip_place_delete").performClick()
        compose.onAllNodesWithTag("trip_way_edit")[2].performScrollTo().performClick()
        compose.onNodeWithTag("trip_place_cancel").performClick()
        assertEquals(listOf(":Fonte", "Mirante da serra:-"), done)
    }

    @Test
    fun theOneMarkOfAShortTripCannotBeTakenAway() {
        val short = trip.copy(totals = TripTotals(meters = 60))
        show(ui(stops(short, listOf(mark(3, ""))), short))
        compose.onNodeWithTag("trip_way_edit").performScrollTo().performClick()
        compose.onNodeWithTag("trip_place_only").assertExists()
        compose.onNodeWithTag("trip_place_delete").assertDoesNotExist()
    }

    @Test
    fun tenPlacesAreShownUntilAllAreAskedFor() {
        val pins = (0 until 200).map { TripPin(way[it * EACH].latE7, way[it * EACH].lonE7, null, "Ponto ${it + 1}") }
        show(ui(stops(marks = emptyList(), pins = pins + TripPin(0, 0, null, "Longe"))))
        compose.onAllNodesWithTag("trip_way_edit").assertCountEquals(FIRST_PLACES)
        compose.onNodeWithTag("trip_way_off").assertDoesNotExist()
        val from = System.nanoTime()
        compose.onNodeWithTag("trip_way_all").performScrollTo().assertTextEquals("Mostrar todos").performClick()
        compose.waitForIdle()
        File(out, "todos_ms.txt").writeText("${(System.nanoTime() - from) / 1_000_000}")
        compose.onAllNodesWithTag("trip_way_edit").assertCountEquals(201)
        compose.onNodeWithTag("trip_way_off").assertExists()
        compose.onNodeWithTag("trip_way_all").assertDoesNotExist()
    }

    @Test
    fun withNoTimesThereAreNoHoursAndTheEndOfTheOneBeingRecordedIsNow() {
        val untimed = trip.copy(untimed = true, received = true)
        show(ui(stops(untimed, emptyList(), listOf(TripPin(way[60 * EACH].latE7, way[60 * EACH].lonE7, start, "Ponte"))), untimed))
        compose.onNodeWithTag("trip_way").performScrollTo()
        assertTrue(compose.onAllNodesWithTag("trip_way_row").fetchSemanticsNodes().isNotEmpty())
        assertTrue(texts("trip_way_far").none { "09:" in it })
        shot("sem_horarios_claro")
        ui = ui(stops(), current = true)
        compose.onNodeWithTag("trip_way").performScrollTo()
        assertEquals("Agora", texts("trip_way_name").last())
    }

    @Test
    fun aTurnOfThePhoneKeepsTheDialogWithWhatWasTypedAndAllThePlaces() {
        val pins = (0 until 40).map { TripPin(way[it * EACH].latE7, way[it * EACH].lonE7, null, "Ponto ${it + 1}") }
        show(ui(stops(marks = emptyList(), pins = pins)))
        compose.onNodeWithTag("trip_way_all").performScrollTo().performClick()
        compose.onAllNodesWithTag("trip_way_edit")[1].performScrollTo().performClick()
        compose.onNodeWithTag("trip_place_name").performTextReplacement("Meio escrito")
        wide = true
        compose.waitForIdle()
        compose.onNodeWithTag("trip_place_name").assertTextContains("Meio escrito")
        compose.onNodeWithTag("trip_place_cancel").performClick()
        compose.onAllNodesWithTag("trip_way_edit").assertCountEquals(40)
    }

    @Test
    fun theDialogStaysWithItsPlaceWhenAnotherComesBeforeIt() {
        show()
        compose.onAllNodesWithTag("trip_way_edit")[1].performScrollTo().performClick()
        ui = ui(stops(marks = listOf(mark(20 * EACH, "Novo"), mark(66 * EACH, "Mirante da serra"), mark(135 * EACH, ""), mark(213 * EACH, "Café da ponte"))))
        compose.waitForIdle()
        compose.onNodeWithTag("trip_place_name").performTextReplacement("Fonte")
        compose.onNodeWithTag("trip_place_save").performClick()
        assertEquals(listOf(":Fonte"), done)
    }

    @Test
    fun eachRowIsReadAtOnceWithThePencilApartAndTheTitleIsAHeading() {
        show()
        compose.onNodeWithText("O caminho").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        val row = compose.onNode(hasText("Mirante da serra"))
        row.assert(hasText("1")).assert(hasText("09:42")).assert(hasText(" km", substring = true))
        row.assert(hasContentDescription("Editar Mirante da serra").not())
    }

    @Test
    fun picturesAndNothingOutOfTheScreenWithLargeLetters() {
        show()
        for (fontScale in listOf(1f, 1.3f, 2f)) {
            for (dark in listOf(false, true)) {
                scale = fontScale
                night = dark
                compose.waitForIdle()
                compose.onNodeWithTag("trip_way").performScrollTo()
                compose.waitForIdle()
                val frame = compose.onNodeWithTag(PHONE_TAG).getUnclippedBoundsInRoot()
                for (button in 0..2) {
                    val bounds = compose.onAllNodesWithTag("trip_way_edit")[button].getUnclippedBoundsInRoot()
                    assertTrue("the pencil is whole at $fontScale", bounds.right <= frame.right && bounds.right - bounds.left >= 47.dp)
                }
                shot("pagina_${if (dark) "escuro" else "claro"}_f$fontScale")
            }
        }
        for (dark in listOf(false, true)) {
            scale = 1f
            night = dark
            val theme = if (dark) "escuro" else "claro"
            compose.onNodeWithTag("trip_view_flat").performScrollTo().performClick()
            compose.onNodeWithTag("trip_drawing").performScrollTo()
            shot("mapa_2d_$theme")
            compose.onNodeWithTag("trip_view_solid").performScrollTo().performClick()
            compose.onNodeWithTag("trip_solid").performScrollTo()
            shot("mapa_3d_$theme")
        }
        compose.onNodeWithTag("trip_view_flat").performScrollTo().performClick()
        scale = 2f
        night = false
        compose.onAllNodesWithTag("trip_way_row")[4].performScrollTo()
        shot("pagina_fim_claro_f2.0")
        scale = 1f
        compose.onAllNodesWithTag("trip_way_edit")[0].performScrollTo().performClick()
        shot("caixa_claro")
        compose.onNodeWithTag("trip_place_cancel").performClick()
        night = true
        compose.onAllNodesWithTag("trip_way_edit")[0].performScrollTo().performClick()
        shot("caixa_escuro")
    }

    private companion object {
        const val DAY = 20_533L
        const val EACH = 20
        const val MINUTE_MS = 60_000L
        const val HOUR_MS = 3_600_000L
        const val DAY_MS = 86_400_000L
    }
}
