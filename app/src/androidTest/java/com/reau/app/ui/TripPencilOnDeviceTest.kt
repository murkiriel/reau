package com.reau.app.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.R
import com.reau.app.trips.TripWatch
import com.reau.app.trips.openGpx
import com.reau.app.trips.takeIn
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The page of a trip as the app shows it, on the app's own trips: what the pencil of a place asks is written, a place taken away comes back with "Desfazer", and all the places asked for stay so after the screen that
 * shares the trip. The trip is a made-up one, received from a file, and it alone is erased at the end.
 */
@RunWith(AndroidJUnit4::class)
class TripPencilOnDeviceTest {
    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = TripWatch.store(context)
    private var id = 0L

    @Before
    fun setUp() {
        val had = store.ids().toSet()
        val gpx = buildString {
            append("""<?xml version="1.0"?><gpx version="1.1" creator="t" xmlns="http://www.topografix.com/GPX/1/1">""")
            for (i in 1..PLACES) append("""<wpt lat="${lat(i * 20)}" lon="-30.0"><name>Place $i</name></wpt>""")
            append("<trk><trkseg>")
            for (i in 0..300) append("""<trkpt lat="${lat(i)}" lon="-30.0"><time>2019-05-05T12:${"%02d".format(Locale.ROOT, i / 60)}:${"%02d".format(Locale.ROOT, i % 60)}Z</time></trkpt>""")
            append("</trkseg></trk></gpx>")
        }.toByteArray()
        val opened = openGpx({ gpx.inputStream() }, { 0 }, System.currentTimeMillis())
        assertEquals(1, store.takeIn(opened.offers).added)
        id = (store.ids().toSet() - had).single()
    }

    @After
    fun tearDown() {
        if (id != 0L) store.erase(id)
    }

    private fun lat(i: Int) = -10.0 + i * 0.0001

    private fun names() = store.pins.of(id).map { it.name }

    private fun show() {
        val trip = checkNotNull(store.entry(id))
        compose.setContent {
            val status by TripWatch.status.collectAsState()
            TripScreen(
                trip, listOf(trip), status, today = 0, numbers = TripNumbers(miles = false, Locale.ROOT), store = store, onErase = {},
                onShareLogs = {}, onOpen = {}, onBack = {}, logShown = false,
            )
        }
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag("trip_way_edit").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun pencil(at: Int) = compose.onAllNodesWithTag("trip_way_edit")[at].performScrollTo().performClick()

    private fun awaitText(text: String) = compose.waitUntil(WAIT_MS) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun thePencilSavesDeletesAndUndoesOnTheTripsOfTheApp() {
        show()
        pencil(0)
        compose.onNodeWithTag("trip_place_name").performTextReplacement("Fonte")
        compose.onNodeWithTag("trip_place_save").performClick()
        awaitText("Fonte")
        assertEquals("Fonte", names().first())
        val before = names()
        pencil(1)
        compose.onNodeWithTag("trip_place_delete").performClick()
        compose.waitUntil(WAIT_MS) { names().size == PLACES - 1 }
        val undo = context.getString(R.string.trip_places_undo)
        awaitText(undo)
        compose.onNodeWithText(undo).performClick()
        compose.waitUntil(WAIT_MS) { names().size == PLACES }
        assertEquals("each at its line again", before, names())
    }

    @Test
    fun allThePlacesStayAfterTheSharingScreen() {
        show()
        compose.onNodeWithTag("trip_way_all").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("trip_share_top").performClick()
        compose.waitForIdle()
        Espresso.pressBack()
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag("trip_way_edit").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onAllNodesWithTag("trip_way_edit").assertCountEquals(PLACES)
    }

    private companion object {
        const val PLACES = 12
        const val WAIT_MS = 30_000L
    }
}
