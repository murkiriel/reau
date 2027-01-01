package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the card of the way is put together, which only a screen shows: what is kept where, what the pencil reaches and what is made once. The screen tests are TripWayCardTest and TripPencilOnDeviceTest. */
class TripWayCardIsWiredTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the pencil reaches the files of the trips, and what it takes away can be undone`() {
        val screen = source("ui/TripScreen.kt")
        assertTrue("onPlace = placer(changer, trip.id), way = way,\n" in screen)
        assertTrue("val asked = stopStep(id, stop, name)\n" in screen)
        assertTrue("if (back == null) changer.change(failed, step = asked.step) else changer.remove(failed, gone, undo, asked.step, back)\n" in screen)
    }

    @Test
    fun `what is being done on the card outlives the other screens and a turn of the phone`() {
        assertTrue("val way = rememberSaveable(trip.id, saver = TripWayState.Saver) { TripWayState() }\n" in source("ui/TripScreen.kt"))
        val page = source("ui/TripPage.kt")
        // Beside the columns, not inside one of them.
        assertTrue("                TripSnackbar(snackbar)\n            }\n            TripWayDialog(ui, way, onPlace)\n" in page)
    }

    @Test
    fun `the dialog keeps to its place, and each row is read at once under a title that is a heading`() {
        val card = source("ui/TripWayCard.kt")
        assertTrue("val index = listed.indexOfFirst { it.key == key }\n" in source("ui/TripPlaceDialog.kt"))
        assertTrue(".semantics(mergeDescendants = true) {}.testTag(\"trip_way_row\"),\n" in card)
        assertTrue("semantics(mergeDescendants = true) { heading() }" in card)
    }

    @Test
    fun `the rows are made once, and the numbers of a drawing with one paint`() {
        assertTrue("return remember(ui.stops, timed, numbers.miles, locale) {\n" in source("ui/TripWayRows.kt"))
        assertTrue("val paint = pen.paint.also { it.textSize = NUMBER_TEXT.toPx() }\n" in source("ui/TripInk.kt"))
    }
}
