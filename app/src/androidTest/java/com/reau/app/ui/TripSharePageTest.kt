package com.reau.app.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.trips.TripFormat
import com.reau.app.trips.TripHeader
import com.reau.app.trips.TripKind
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripPost
import com.reau.app.trips.TripStore
import com.reau.app.trips.TripsSum
import java.io.File
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** "Compartilhar ou salvar": what is hidden when it opens, the picture of a made-up trip, and what another app can be handed. No tap here opens another app. */
@RunWith(AndroidJUnit4::class)
class TripSharePageTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val done = mutableListOf<String>()
    private val numbers = TripNumbers(miles = false, Locale.forLanguageTag("pt-BR"))
    private var ui by mutableStateOf(TripShareUi(numbers, hiding = 2))

    /** Made up, and far from the ones of who runs this. */
    private val folder get() = File(context.cacheDir, "made-up-trips")

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun show() = compose.setContent {
        TripSharePage(
            ui,
            TripShareActions(
                { done += "back" }, { done += "hide $it" }, { done += "send $it" }, { done += "save $it" }, onMoving = { done += "moving $it" },
                onFullHd = { done += "full $it" }, onKind = { done += "kind $it" }, onSolid = { done += "solid $it" }, onLight = { done += "light $it" },
                onNumbers = { done += "numbers ${it.joinToString { kpi -> kpi.tag }}" },
            ),
        )
    }

    private val card = TripFileCard("Serra", "REau_2026-12-28.gpx", "10,0 km", "11 min")

    private fun picture() = TripPicture(Bitmap.createBitmap(108, 135, Bitmap.Config.ARGB_8888), "Serra", "REau_2026-12-28.png")

    @Test
    fun itSaysWhatThePathGivesAwayAndHidesTheEnds() {
        show()
        compose.onNodeWithTag("trip_share_title").assertTextEquals("Compartilhar ou salvar")
        compose.onNodeWithTag("trip_share_warning", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("trip_hide_value", useUnmergedTree = true).assertTextEquals("500 m")
        compose.onNodeWithTag("trip_hide").performScrollTo().performClick()
        compose.onNodeWithTag("trip_hide_0").assertTextEquals("Não esconder")
        compose.onNodeWithTag("trip_hide_4").assertTextEquals("2 km").performClick()
        compose.onNodeWithTag("trip_hide_4").assertDoesNotExist()
        assertEquals(listOf("hide 4"), done)
    }

    @Test
    fun eachFileGoesAtTheButtonsAtTheBottomOnceItIsThere() {
        show()
        for (tag in listOf("trip_picture_send", "trip_picture_save")) compose.onNodeWithTag(tag).assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("trip_share_busy").assertIsDisplayed()
        ui = ui.copy(picture = picture(), file = card)
        for (tag in listOf("trip_picture_send", "trip_picture_save")) compose.onNodeWithTag(tag).performClick()
        ui = ui.copy(kind = TripFile.GPX)
        compose.onNodeWithTag("trip_gpx_name", useUnmergedTree = true).assertTextEquals("REau_2026-12-28.gpx")
        for (tag in listOf("trip_gpx_send", "trip_gpx_save")) compose.onNodeWithTag(tag).performClick()
        assertEquals(listOf("send PICTURE", "save PICTURE", "send GPX", "save GPX"), done)
        ui = ui.copy(busy = true)
        compose.onNodeWithTag("trip_gpx_save").assertIsNotEnabled()
        ui = ui.copy(busy = false, nothing = true, picture = null, file = null, kind = TripFile.PICTURE)
        compose.onNodeWithTag("trip_hide_nothing").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("trip_picture_send").assertIsNotEnabled()
    }

    @Test
    fun theKindIsPickedAtTheTopAndTheDrawingAndTheColoursUnderTheDrawing() {
        ui = ui.copy(picture = picture(), file = card, look = TripShareLook(rises = false))
        show()
        compose.onNodeWithTag("trip_share_solid").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("trip_view_no_height", useUnmergedTree = true).assertExists()
        ui = ui.copy(look = TripShareLook(rises = true))
        compose.onNodeWithTag("trip_share_solid").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithTag("trip_colors_light").performScrollTo().performClick()
        compose.onNodeWithTag("trip_kind_trip_video").performScrollTo().performClick()
        compose.onNodeWithTag("trip_kind_trip_gpx").performClick()
        assertEquals(listOf("solid true", "light true", "kind VIDEO", "kind GPX"), done)
    }

    @Test
    fun theNumbersArePickedAndOrderedInASheet() {
        ui = ui.copy(picture = picture(), file = card)
        show()
        compose.onNodeWithTag("trip_numbers").performScrollTo().performClick()
        compose.onNodeWithTag("trip_distance_up").assertIsNotEnabled()
        compose.onNodeWithTag("trip_climb_down").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("trip_standing_add").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("trip_clock_add").assertDoesNotExist()
        compose.onNodeWithTag("trip_total_time_up").performScrollTo().performClick()
        compose.onNodeWithTag("trip_top_remove").performScrollTo().performClick()
        compose.onNodeWithTag("trip_numbers_default").performScrollTo().performClick()
        assertEquals(
            listOf(
                "numbers trip_total_time, trip_distance, trip_moving, trip_average_moving, trip_top, trip_climb",
                "numbers trip_distance, trip_total_time, trip_moving, trip_average_moving, trip_climb",
                "numbers trip_distance, trip_total_time, trip_moving, trip_average_moving, trip_top, trip_climb",
            ),
            done,
        )
    }

    @Test
    fun theSheetStaysOpenWhenThePhoneTurns() {
        var wide by mutableStateOf(400.dp)
        ui = ui.copy(picture = picture(), file = card)
        compose.setContent { Box(Modifier.requiredWidth(wide)) { TripSharePage(ui) } }
        compose.onNodeWithTag("trip_numbers").performScrollTo().performClick()
        compose.onNodeWithTag("trip_numbers_sheet").assertExists()
        wide = 700.dp
        compose.onNodeWithTag("trip_numbers_sheet").assertExists()
    }

    @Test
    fun theVideoHasItsSwitchesAndItsProgressStaysWithTheButtons() {
        ui = ui.copy(kind = TripFile.VIDEO, file = card, look = TripShareLook(rises = true))
        show()
        compose.onNodeWithTag("trip_video_moving").assertDoesNotExist()
        compose.onNodeWithTag("trip_video_full").performScrollTo().performClick()
        ui = ui.copy(look = TripShareLook(solid = true, rises = true, fullHd = true), smaller = "720×1280")
        compose.onNodeWithTag("trip_video_moving").performScrollTo().performClick()
        compose.onNodeWithTag("trip_video_smaller").assertIsDisplayed().assertTextEquals("Este celular não conseguiu fazer nesse tamanho: o vídeo saiu em 720×1280")
        assertEquals(listOf("full true", "moving false"), done)
        ui = ui.copy(making = 40)
        compose.onNodeWithTag("trip_video_cancel").assertIsDisplayed()
        compose.onNodeWithTag("trip_video_send").assertDoesNotExist()
    }

    @Test
    fun severalTripsGoInOneFileAndHaveNoPicture() {
        ui = TripShareUi(numbers, hiding = 2, several = TripsSum(12, 523_000, 51_600_000), left = 2)
        show()
        compose.onNodeWithTag("trip_kind_trip_picture").assertDoesNotExist()
        compose.onNodeWithTag("trip_picture_send").assertDoesNotExist()
        compose.onNodeWithTag("trips_share_sum", useUnmergedTree = true).assertTextEquals("12 trajetos · 523 km · 14 h 20 min")
        compose.onNodeWithTag("trips_left_out").performScrollTo().assertTextEquals("2 trajetos ficaram de fora: com esta distância não sobra nada deles")
        compose.onNodeWithTag("trip_gpx_save").performClick()
        assertEquals(listOf("save GPX"), done)
        ui = ui.copy(busy = true)
        compose.onNodeWithTag("trip_share_busy").assertIsDisplayed()
    }

    /** Ten kilometres to the north at 15 m/s, in a file of its own. */
    private fun madeUp(): TripStore {
        folder.mkdirs()
        val store = TripStore(folder) { 0 }
        val points = (0..666).map { TripPoint(TripKind.MOVE, it * 1_000, 100_000_000 + it * 1_350, 200_000_000, 1_500) }
        store.fileOf(START).outputStream().use { out ->
            out.write(TripFormat.header(TripHeader(0)))
            for (point in points) out.write(TripFormat.record(point))
        }
        return store
    }

    private fun said() = compose.onAllNodesWithTag("trip_picture_preview").fetchSemanticsNodes().singleOrNull()?.config?.getOrNull(SemanticsProperties.ContentDescription)?.single()

    @Test
    fun thePictureSaysThatTheEndsAreHiddenAndIsMadeAgainWhenTheyAreNot() {
        val store = madeUp()
        val trip = store.entries().single()
        compose.setContent { TripShareScreen(listOf(trip), numbers, store) { done += "back" } }
        compose.waitUntil(WAIT_MS) { said() != null }
        val hidden = said()!!
        assertTrue(hidden, hidden.startsWith("Imagem que será compartilhada: ") && "O início e o fim estão escondidos" in hidden && "10,0 km" !in hidden)
        compose.onNodeWithTag("trip_hide").performScrollTo().performClick()
        compose.onNodeWithTag("trip_hide_0").performClick()
        compose.waitUntil(WAIT_MS) { said()?.contains("10,0 km") == true }
        assertFalse("escondidos" in said()!!)
        compose.onNodeWithTag("trip_numbers").performScrollTo().performClick()
        compose.onNodeWithTag("trip_top_remove").performScrollTo().performClick()
        compose.onNodeWithTag("trip_average_moving_remove").performScrollTo().performClick()
        compose.waitUntil(WAIT_MS) { said()?.contains("km/h") == false }
    }

    @Test
    fun anotherAppIsHandedThisFileAndNeverTheTripItself() {
        val authority = "${context.packageName}.fileprovider"
        val file = checkNotNull(TripPost.of(context).put { it.write("a trip".toByteArray()); "REau_2026-12-28.gpx" })
        try {
            val uri = FileProvider.getUriForFile(context, authority, file)
            assertEquals("a trip", context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() })
            assertTrue(uri.toString(), uri.lastPathSegment == file.name)
            assertThrows(IllegalArgumentException::class.java) { FileProvider.getUriForFile(context, authority, File(context.noBackupFilesDir, "trips/1.trip")) }
        } finally {
            TripPost.drop(file)
        }
        assertFalse(file.exists())
    }

    private companion object {
        const val START = 1_774_080_720_000L
        const val WAIT_MS = 10_000L
    }
}
