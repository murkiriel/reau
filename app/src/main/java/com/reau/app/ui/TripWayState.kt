package com.reau.app.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import com.reau.app.trips.TripStop

/**
 * What the rider is doing on the card of the way: whether [all] the places were asked for, the place whose dialog is open ([editing], its [TripStop.key]) and what is [typed] there. Kept by who shows the page, so that a
 * turn of the phone, or another screen over the page, does not lose it.
 */
@Stable
internal class TripWayState(all: Boolean = false, editing: String? = null, typed: String = "") {
    var all by mutableStateOf(all)
    var editing by mutableStateOf(editing)
        private set
    var typed by mutableStateOf(typed)

    fun open(stop: TripStop) {
        typed = stop.name
        editing = stop.key
    }

    fun close() {
        editing = null
    }

    companion object {
        val Saver = listSaver<TripWayState, Any>(
            { listOf(it.all, it.editing.orEmpty(), it.typed) },
            { TripWayState(it[0] as Boolean, (it[1] as String).ifEmpty { null }, it[2] as String) },
        )
    }
}
