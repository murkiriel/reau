package com.reau.app.trips

import java.io.File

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

    /** Takes away the file of a choice that REau no longer has, the trip put on the main screen, which a phone may still have. The trip and its name stay. */
    fun dropRetired() {
        File(dir, RETIRED_HOME).vanish()
    }

    private companion object {
        const val SOLID = "solid.view"
        const val RETIRED_HOME = "home.pick"
        const val STILL = "still.view"
        const val FULL = "full.video"
    }
}
