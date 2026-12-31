package com.reau.app.ui

import com.reau.app.ui.Shortcut.AA_SCREEN
import com.reau.app.ui.Shortcut.ANDROID_AUTO
import com.reau.app.ui.Shortcut.BIKE_DATA
import com.reau.app.ui.Shortcut.PERMISSIONS
import com.reau.app.ui.Shortcut.SETTINGS
import com.reau.app.ui.Shortcut.TRIPS
import com.reau.app.ui.Shortcut.WALLPAPER
import com.reau.app.ui.Shortcut.WEATHER
import com.reau.app.ui.Shortcut.YOUR_DATA
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The order of the main screen's shortcuts, and what each of them is. The taps and the places on the screen are in the instrumented MainScreenLookTest. */
class ShortcutOrderTest {
    private fun rows(pod: Boolean, trips: Boolean) = shortcuts(pod, trips).chunked(2)

    @Test
    fun `with the dash and the trips there are nine, and Seus dados has the last line to itself`() {
        assertEquals(
            listOf(listOf(AA_SCREEN, TRIPS), listOf(WALLPAPER, WEATHER), listOf(BIKE_DATA, SETTINGS), listOf(ANDROID_AUTO, PERMISSIONS), listOf(YOUR_DATA)),
            rows(pod = false, trips = true),
        )
    }

    @Test
    fun `without the trips the others close up, with no gap`() {
        assertEquals(
            listOf(listOf(AA_SCREEN, WALLPAPER), listOf(WEATHER, BIKE_DATA), listOf(SETTINGS, ANDROID_AUTO), listOf(PERMISSIONS, YOUR_DATA)),
            rows(pod = false, trips = false),
        )
    }

    @Test
    fun `with the pod there is no wallpaper, with the trips or without`() {
        assertEquals(
            listOf(listOf(AA_SCREEN, TRIPS), listOf(WEATHER, BIKE_DATA), listOf(SETTINGS, ANDROID_AUTO), listOf(PERMISSIONS, YOUR_DATA)),
            rows(pod = true, trips = true),
        )
        assertEquals(
            listOf(listOf(AA_SCREEN, WEATHER), listOf(BIKE_DATA, SETTINGS), listOf(ANDROID_AUTO, PERMISSIONS), listOf(YOUR_DATA)),
            rows(pod = true, trips = false),
        )
    }

    @Test
    fun `each shortcut draws its own tile, and one to a line they keep the order, the left of a pair first`() {
        val source = File("src/main/java/com/reau/app/ui/MainShortcutRows.kt").readText()
        for ((which, tile) in listOf(
            "TRIPS" to "TripsTile(", "WALLPAPER" to "WallpaperTile(", "WEATHER" to "WeatherTile(", "BIKE_DATA" to "BikeTile(", "YOUR_DATA" to "DataTile(",
        )) {
            assertTrue(which, "Shortcut.$which -> $tile" in source)
        }
        for ((which, tag) in listOf("AA_SCREEN" to "show_aa_screen", "SETTINGS" to "open_settings", "ANDROID_AUTO" to "aa_settings_shortcut", "PERMISSIONS" to "open_permissions")) {
            val tile = source.substringAfter("Shortcut.$which -> ShortcutTile(").substringBefore("Shortcut.")
            assertTrue("$which: $tile", "tag = \"$tag\"" in tile)
        }
        assertTrue("left(Modifier.fillMaxWidth())\n        right?.invoke(Modifier.fillMaxWidth())" in source)
    }
}
