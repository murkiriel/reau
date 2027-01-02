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

    /** Whether the places marked and the waypoints go in the picture and the video: they do until it is turned off. */
    var places: Boolean
        get() = !File(dir, NO_PLACES).isFile
        set(value) = keep(NO_PLACES, !value)

    /** Whether the points of attention do, which the Dev build alone has: they do not until it is chosen. */
    var signs: Boolean
        get() = File(dir, SIGNS).isFile
        set(value) = keep(SIGNS, value)

    /** Whether the picture and the video are light: they are dark until it is chosen, whatever the phone's theme. */
    var light: Boolean
        get() = File(dir, LIGHT).isFile
        set(value) = keep(LIGHT, value)

    /** The numbers that the picture has, in their order, by their tags; none when the rider never picked, or went back to what they are until then. What is read may be anything: who reads it sorts that out. */
    var pictureNumbers: List<String>
        get() = listed(PICTURE_NUMBERS)
        set(value) = list(PICTURE_NUMBERS, value)

    /** The same of the video, which are picked on their own. */
    var videoNumbers: List<String>
        get() = listed(VIDEO_NUMBERS)
        set(value) = list(VIDEO_NUMBERS, value)

    private fun listed(name: String): List<String> = runCatching { File(dir, name).readText().lines() }.getOrDefault(emptyList())

    private fun list(name: String, tags: List<String>) {
        val file = File(dir, name)
        if (tags.isEmpty()) file.vanish() else runCatching { dir.mkdirs(); file.writeText(tags.joinToString("\n")) }
    }

    /** A choice is a file that is there or not: with no room for it, the next page opens as the first one did. A backup may bring one before there is any trip, and so before the folder is there. */
    private fun keep(name: String, on: Boolean) {
        val file = File(dir, name)
        if (on) runCatching { dir.mkdirs(); file.createNewFile() } else file.vanish()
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
        const val LIGHT = "light.share"
        const val NO_PLACES = "noplaces.share"
        const val SIGNS = "signs.share"
        const val PICTURE_NUMBERS = "picture.numbers"
        const val VIDEO_NUMBERS = "video.numbers"
    }
}
