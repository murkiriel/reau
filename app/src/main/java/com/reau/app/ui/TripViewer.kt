package com.reau.app.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripView

/** What is drawn beside the path, each at its moment: the signs of the log and the places marked, which are [numbered] in their order on the page of a trip, and flags elsewhere. */
internal class TripBeside(val signs: List<TripPoint> = emptyList(), val places: List<TripPoint> = emptyList(), val numbered: Boolean = false)

/** What both drawings of a path say: the name of its end, the words for a screen reader, how high they may be, and what is beside the path. */
internal class TripSketch(val end: String, val arrived: Boolean, val distance: String, val hours: String, val highest: Dp, val beside: TripBeside)

/**
 * How the path of a trip is looked at: flat, as it opens the first time, or in three dimensions ([solid]), as the rider chose last ([keep] is given each choice), and from where ([view]). Apart from the replay
 * ([TripPlayer]), which goes on as it is when one is changed for the other.
 */
@Stable
internal class TripViewer(solid: Boolean = false, view: TripView = TripView(), private val keep: (Boolean) -> Unit = {}) {
    var solid by mutableStateOf(solid)
        private set
    var view by mutableStateOf(view)

    /** A finger is turning the drawing, or bringing it near: it is drawn the quick way ([TripSolidDrawing]). */
    var moving by mutableStateOf(false)

    /** Fingers may move it while [gestures] goes on. However that ends, none does afterwards. */
    inline fun moved(gestures: () -> Unit) {
        try {
            gestures()
        } finally {
            moving = false
        }
    }

    /** Whether the rider has chosen on this page: what was kept, read off the main thread, comes too late to change it. */
    private var chosen = false

    fun choose(three: Boolean) {
        chosen = true
        solid = three
        keep(three)
    }

    /** The choice as it was kept the last time. */
    fun opened(three: Boolean) {
        if (!chosen) solid = three
    }

    companion object {
        /** Over another screen and back, and over a turn of the phone, the drawing is seen from where it was. */
        fun saver(keep: (Boolean) -> Unit): Saver<TripViewer, Any> = listSaver(
            save = { listOf(it.view.yaw, it.view.pitch, it.view.zoom, it.view.panX, it.view.panY) },
            restore = { TripViewer(view = TripView(it[0], it[1], it[2], it[3], it[4]), keep = keep) },
        )
    }
}
