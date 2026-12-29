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
        set(value) {
            val file = File(dir, SOLID)
            // With no room for it, or no folder, the next page opens as the first one did.
            if (value) runCatching { file.createNewFile() } else file.vanish()
        }

    private companion object {
        const val SOLID = "solid.view"
    }
}
