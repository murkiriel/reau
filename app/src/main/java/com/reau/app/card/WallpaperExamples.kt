package com.reau.app.card

import androidx.annotation.RawRes
import androidx.annotation.StringRes
import com.reau.app.R

/**
 * The wallpapers built into REau, made for the dash's glass (a round picture with the corners black, already 526×300): they are in the gallery for the rider to look at and mark; the first time he marks or looks at one it becomes
 * a kept copy like a photo of his own, so he can adjust it in the editor. Each is a small WebP in the raw resources (the store reads it as a file, as it reads a photo of the rider's); its name here and in the texts is its own.
 */
object WallpaperExamples {
    class Example(val id: String, @param:StringRes val title: Int, @param:RawRes val image: Int) {
        /** The gallery's name of the example ([WallpaperGalleryState.exampleId]). */
        val entryId: String = WallpaperGalleryState.exampleId(id)
    }

    /** The example the gallery's [entry] names, null if it is none. */
    fun ofEntry(entry: String): Example? = all.firstOrNull { it.entryId == entry }

    val all: List<Example> = listOf(
        Example("dusk_road", R.string.wallpaper_example_dusk_road, R.raw.wallpaper_example_dusk_road),
        Example("night_road", R.string.wallpaper_example_night_road, R.raw.wallpaper_example_night_road),
        Example("dunes", R.string.wallpaper_example_dunes, R.raw.wallpaper_example_dunes),
        Example("speed_lines", R.string.wallpaper_example_speed_lines, R.raw.wallpaper_example_speed_lines),
        Example("light_rivers", R.string.wallpaper_example_light_rivers, R.raw.wallpaper_example_light_rivers),
        // The five lightest first, then the heavier ones: the lightness of the editor decides what is sent to the dash.
        Example("amber_waves", R.string.wallpaper_example_amber_waves, R.raw.wallpaper_example_amber_waves),
        Example("relief", R.string.wallpaper_example_relief, R.raw.wallpaper_example_relief),
        Example("sepia_plain", R.string.wallpaper_example_sepia_plain, R.raw.wallpaper_example_sepia_plain),
        Example("misty_forest", R.string.wallpaper_example_misty_forest, R.raw.wallpaper_example_misty_forest),
        Example("aurora", R.string.wallpaper_example_aurora, R.raw.wallpaper_example_aurora),
    )

    /** The gallery's names of all the examples, in the order of [all]. */
    val entryIds: List<String> by lazy { all.map { it.entryId } }
}
