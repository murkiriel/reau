package com.reau.app.ui

import com.reau.app.R
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.trips.TripMarked
import com.reau.app.trips.TripPlaceMark
import com.reau.app.trips.TripRig
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The card "Lugares marcados" of the main screen, and the flags of the page of a trip: in the Dev build alone. */
class TripPlacesCardTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the card is there in the Dev build alone, with the projection on and the trips recorded`() {
        assertTrue(tripPlacesShown(debugBuild = true, TripRig.DASH, tripsOn = true))
        assertTrue("with the panel still to come, too", tripPlacesShown(debugBuild = true, TripRig.SEARCHING, tripsOn = true))
        assertFalse(tripPlacesShown(debugBuild = false, TripRig.DASH, tripsOn = true))
        assertFalse(tripPlacesShown(debugBuild = true, Projection(), tripsOn = true))
        assertFalse(tripPlacesShown(debugBuild = true, Projection(Phase.PREPARING), tripsOn = true))
        assertFalse(tripPlacesShown(debugBuild = true, TripRig.DASH, tripsOn = false))
        assertFalse(tripPlacesShown(debugBuild = true, TripRig.DASH, tripsOn = null))
    }

    @Test
    fun `the screen asks by its build, and puts the card over where the bike was left`() {
        val home = source("ui/TripHomeCard.kt")
        assertTrue("debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG) {\n    if (tripPlacesShown(debugBuild, state.projection, state.tripsOn)) TripPlacesCard(snackbar, state.useLocation)\n" in home)
        assertTrue(home.indexOf("TripPlacesCard(snackbar,") < home.indexOf("TripHomeCard(state, extras, snackbar, side,"))
    }

    @Test
    fun `the public app names no mark for a file that goes out, and flags none on the page`() {
        assertTrue("if (debugBuild) { number -> context.getString(R.string.trip_places_gpx_name, number) } else null" in source("ui/TripPlacesCard.kt"))
        assertTrue("debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): ((Int) -> String)?" in source("ui/TripPlacesCard.kt"))
        val screen = source("ui/TripScreen.kt")
        assertTrue("placesShown: Boolean = com.reau.app.BuildConfig.DEBUG,\n" in screen)
        assertTrue("val marks = if (placesShown) store.marksOf(trip.id) else emptyList()\n" in screen)
        assertTrue("TripExport(store, meters, placeName, alive)" in source("ui/TripShareScreen.kt"))
        assertTrue("sheet, tripPlaceNames(LocalContext.current))" in source("ui/TripShareScreen.kt"))
        assertTrue("val placeName = tripPlaceNames(context)\n" in source("ui/TripsCopying.kt"))
    }

    @Test
    fun `the button goes under the words with large letters or on a narrow screen`() {
        assertFalse(tripPlacesStacked(320f, 1f))
        assertTrue(tripPlacesStacked(320f, 1.3f))
        assertTrue(tripPlacesStacked(280f, 1f))
        val card = source("ui/TripPlacesCard.kt")
        assertTrue("for a glove", "modifier.heightIn(min = 48.dp).widthIn(min = 112.dp)" in card)
        assertTrue("PlacesButton(onMark, Modifier.fillMaxWidth())" in card)
    }

    @Test
    fun `a tap says how it went, and the mark can be taken back`() {
        val card = source("ui/TripPlacesCard.kt")
        assertTrue("showSnackbar(said, undo, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed" in card)
        assertTrue("TripWatch.change(context) { it.unmark(mark.atMs, TripWatch.status.value, System.currentTimeMillis()) }" in card)
        assertTrue("snackbar.showSnackbar(resources.getString(tripPlaceRefusal(marking.how, blocker)))\n" in card)
        assertTrue("val blocker = parkedBlockerNow(context, useLocation)\n" in card)
        assertTrue("parkedBlocker(useLocation, TripParkedSense.fine(context), TripParkedSense.locationOn(context))\n" in source("ui/TripHomeCard.kt"))
        assertTrue("runs?.run?.mark() ?: TripMarking(TripMarked.NO_TRIP)" in source("trips/TripMarks.kt"))
        assertTrue("val done = FutureTask { if (taken.compareAndSet(false, true)) recorder.mark() else notKept }" in source("trips/TripThread.kt"))
    }

    @Test
    fun `a tap that marks nothing says why, the permission and the phone's Location first`() {
        assertEquals(R.string.trip_places_no_fix, tripPlaceRefusal(TripMarked.NO_POSITION, null))
        assertEquals(R.string.trip_places_no_trip, tripPlaceRefusal(TripMarked.NO_TRIP, null))
        for (how in listOf(TripMarked.NO_POSITION, TripMarked.NO_TRIP)) {
            assertEquals(R.string.parked_not_used, tripPlaceRefusal(how, ParkedUpdate.NOT_USED))
            assertEquals(R.string.parked_no_permission, tripPlaceRefusal(how, ParkedUpdate.NO_PERMISSION))
            assertEquals(R.string.parked_location_off, tripPlaceRefusal(how, ParkedUpdate.LOCATION_OFF))
        }
        assertEquals("a file that fails is said as that", R.string.trip_places_failed, tripPlaceRefusal(TripMarked.NOT_KEPT, ParkedUpdate.NO_PERMISSION))
    }

    @Test
    fun `the card counts the places of the trip under way alone, never those of the one before`() {
        val read = 7L to listOf(TripPlaceMark(8, 0, 1, 2))
        assertEquals(read.second, tripPlacesOf(7, read))
        assertEquals("over", emptyList<TripPlaceMark>(), tripPlacesOf(null, read))
        assertEquals("another began and is not read yet", emptyList<TripPlaceMark>(), tripPlacesOf(9, read))
        val card = source("ui/TripPlacesCard.kt")
        assertTrue("val trip = status.markable\n" in card)
        assertTrue("TripPlacesView(tripPlacesOf(trip, read), " in card)
    }

    @Test
    fun `the page numbers each mark on the flat drawing`() {
        val page = source("ui/TripPage.kt")
        assertTrue("val marked = remember(shape, flags) { flags.map(shape::placeOf) }" in page)
        assertTrue("numbers, highest, signs, marked, numbered = true) {" in page)
        val drawing = source("ui/TripDrawing.kt")
        assertTrue("for (place in spots.places) flagMark(at(place), ink)\n" in drawing && "if (spots.numbered) spots.places.forEachIndexed { i, place -> numberMark(at(place), i + 1, ink) }\n" in drawing)
        assertTrue("the area takes them in", "TripFrame.proportion(shape, places))" in drawing && "TripFrame(shape, widePx, highPx, places) }" in drawing)
    }
}
