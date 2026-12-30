package com.reau.app.trips

import java.io.File

/** The trip chosen for the main screen, with its name; null when none is, or it is no more, and then none is chosen. Only its own files are read. */
internal fun TripStore.homeTrip(): TripEntry? {
    val id = choices.home ?: return null
    val note = notes.peek(id)?.takeIf { it.name.isNotEmpty() }
    val trip = note?.let { entry(id)?.copy(note = it) }
    if (trip == null) choices.drop(id)
    return trip
}

/** Has the trip [id] on the main screen, in place of any other; false when it cannot be: with no name, or not here. */
internal fun TripStore.chooseHome(id: Long): Boolean {
    if (notes.peek(id)?.name.isNullOrEmpty() || !fileOf(id).isFile) return false
    choices.home = id
    return choices.home == id
}

/**
 * What the rider chose of the way the trips are shown, kept in [dir], beside the trips and their names: out of the backup and of anything that leaves the phone. It goes with no preference of REau's, so that it is in
 * no log, report or zip.
 */
internal class TripChoices(private val dir: File) {
    /** Whether the paths are seen in three dimensions: they are flat until it is chosen. */
    var solid: Boolean
        get() = File(dir, SOLID).isFile
        set(value) = keep(SOLID, value)

    /** Whether the video in three dimensions goes around the path, as it does until it is turned off; still, it is seen as the page was left. */
    var moving: Boolean
        get() = !File(dir, STILL).isFile
        set(value) = keep(STILL, !value)

    /** Whether the video is made in Full HD: it is not until it is chosen. */
    var fullHd: Boolean
        get() = File(dir, FULL).isFile
        set(value) = keep(FULL, value)

    /** A choice is a file that is there or not: with no room for it, or no folder, the next page opens as the first one did. */
    private fun keep(name: String, on: Boolean) {
        val file = File(dir, name)
        if (on) runCatching { file.createNewFile() } else file.vanish()
    }

    /**
     * The trip that the rider chose to see on the main screen, one alone; null when none is. Its number is all that is kept: the name and the numbers are read from the trip itself.
     */
    var home: Long?
        @Synchronized get() {
            val file = File(dir, HOME)
            val text = runCatching { file.readText() }.getOrNull() ?: return null
            // One cut short while it was written says nothing, and would hold a place on the main screen for ever.
            return text.toLongOrNull() ?: null.also { file.vanish() }
        }
        @Synchronized set(value) {
            val file = File(dir, HOME)
            if (value == null) file.vanish() else runCatching { file.writeText("$value") }
        }

    /** Whether one is chosen, without reading which: for a screen that is being drawn. */
    val hasHome: Boolean get() = File(dir, HOME).isFile

    /** The trip [id] is no more, or has no name any more: it is not on the main screen. */
    @Synchronized
    fun drop(id: Long) {
        if (home == id) home = null
    }

    private companion object {
        const val SOLID = "solid.view"
        const val HOME = "home.pick"
        const val STILL = "still.view"
        const val FULL = "full.video"
    }
}
