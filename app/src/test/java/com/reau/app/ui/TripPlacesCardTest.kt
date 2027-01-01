package com.reau.app.ui

import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.trips.TripRig
import java.io.File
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
        assertTrue("debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG) {\n    if (tripPlacesShown(debugBuild, state.projection, state.tripsOn)) TripPlacesCard(snackbar)\n" in home)
        assertTrue(home.indexOf("TripPlacesCard(snackbar)") < home.indexOf("TripHomeCard(state, extras, snackbar, pod)"))
    }

    @Test
    fun `the public app names no mark for a file that goes out, and flags none on the page`() {
        assertTrue("if (debugBuild) { number -> context.getString(R.string.trip_places_gpx_name, number) } else null" in source("ui/TripPlacesCard.kt"))
        assertTrue("debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): ((Int) -> String)?" in source("ui/TripPlacesCard.kt"))
        val screen = source("ui/TripScreen.kt")
        assertTrue("placesShown: Boolean = com.reau.app.BuildConfig.DEBUG,\n" in screen)
        assertTrue("if (placesShown) withContext(Dispatchers.IO) { store.marksOf(trip.id) } else emptyList()" in screen)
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
        assertTrue("TripWatch.change(context) { it.marks.remove(listOf(mark.atMs)) }" in card)
        assertTrue("TripMarked.NO_POSITION -> noPosition\n" in card && "TripMarked.NO_TRIP -> noTrip\n" in card)
        assertTrue("runs?.run?.mark() ?: TripMarking(TripMarked.NO_TRIP)" in source("trips/TripMarks.kt"))
        assertTrue("val done = FutureTask { recorder.mark() }" in source("trips/TripThread.kt"))
    }

    @Test
    fun `the page puts a flag at each mark on the flat drawing`() {
        val page = source("ui/TripPage.kt")
        assertTrue("remember(shape, ui.places) { ui.places.map { shape.placeOf(it.point()) } }" in page)
        assertTrue("numbers, highest, signs, marked) {" in page)
        assertTrue("for (place in places) flagMark(at(place), ink)\n" in source("ui/TripDrawing.kt"))
    }
}
