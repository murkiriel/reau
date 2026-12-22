package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wallpaper is a shortcut of the main screen with a screen of its own, and no longer a group of the settings (the owner's decision of 22/12/2026). The screens need Android, so what joins
 * them is read from the source; the taps are in the instrumented tests (MainScreenLookTest, WallpaperScreenTest, MainActivityTest).
 */
class WallpaperShortcutTest {
    private val main = File("src/main/java/com/reau/app")
    private fun source(name: String) = File(main, name).readText()
    private val rows = source("ui/MainShortcutRows.kt")
    private val parts = source("ui/MainParts.kt")
    private val screens = source("MainScreens.kt")
    private val activity = source("MainActivity.kt")

    /** The tags of the shortcuts in the order the rows place them, for the mode where the pod side is [pod]. */
    private fun order(pod: Boolean): List<String> {
        val body = rows.substringAfter("internal fun ShortcutRows(").substringBefore("\n@Composable")
        val tiles = mapOf("WeatherTile(" to "tile_weather", "DataTile(" to "open_about_data", "WallpaperTile(" to "open_wallpaper")
        val text = body.lines().filterNot { it.trim().startsWith("//") }.joinToString("\n")
            .replace("if (pod) WeatherTile(weather, extras, it) else WallpaperTile(extras, it)", if (pod) "WeatherTile(" else "WallpaperTile(")
            .replace("if (pod) DataTile(extras, it) else WeatherTile(weather, extras, it)", if (pod) "DataTile(" else "WeatherTile(")
            .replace("if (pod) null else { m -> DataTile(extras, m) }", if (pod) "" else "DataTile(")
        // The Wi-Fi's tile is written once for each mode: the first of the two counts.
        return Regex("""WeatherTile\(|DataTile\(|WallpaperTile\(|tag = "([a-z_]+)"""").findAll(text)
            .map { tiles[it.value] ?: it.groupValues[1] }.toList().distinct()
    }

    @Test
    fun `in the dash mode the eight shortcuts have the wallpaper before the weather and Seus dados last`() {
        assertEquals(
            listOf("show_aa_screen", "tile_wifi", "aa_settings_shortcut", "open_settings", "open_permissions", "open_wallpaper", "tile_weather", "open_about_data"),
            order(pod = false),
        )
    }

    @Test
    fun `in the pod mode there is no wallpaper and Seus dados is still last`() {
        assertEquals(
            listOf("show_aa_screen", "tile_wifi", "aa_settings_shortcut", "open_settings", "open_permissions", "tile_weather", "open_about_data"),
            order(pod = true),
        )
    }

    @Test
    fun `the shortcut has the wallpaper's own word, a fixed line and the picture's icon, and reads nothing`() {
        val tile = rows.substringAfter("private fun WallpaperTile(").substringBefore("@Composable")
        assertTrue(tile, "R.drawable.ic_ms_image, stringResource(R.string.group_card), stringResource(R.string.tile_card_sub), extras.onOpenWallpaper" in tile)
        assertTrue(tile, "tag = \"open_wallpaper\"" in tile)
        assertFalse(tile, "Gallery" in tile)
    }

    @Test
    fun `its words are measured for the one column only in the dash mode`() {
        assertTrue(parts, "val wallpaper = if (podData == null) listOf(stringResource(R.string.group_card) to stringResource(R.string.tile_card_sub)) else emptyList()" in parts)
        assertTrue(parts, ") + wallpaper.map { it.first }" in parts && ") + wallpaper.map { it.second }" in parts)
    }

    @Test
    fun `the shortcut opens the wallpaper's screen, which keeps its place under the editor and goes back to the main screen`() {
        assertTrue(activity, "onOpenWallpaper = { live.reload(); nav.page = SettingsPage.WALLPAPER }," in activity)
        assertTrue(screens, "BackHandler(onBack = nav::leaveWallpaper)" in screens)
        assertTrue(screens, "nav.kept.SaveableStateProvider(WALLPAPER_SCREEN) { com.reau.app.ui.WallpaperScreen(settings, live.actions, nav::leaveWallpaper) }" in screens)
        val leave = screens.substringAfter("fun leaveWallpaper() {").substringBefore("}")
        assertTrue(leave, "page = SettingsPage.NONE" in leave && "kept.removeState(WALLPAPER_SCREEN)" in leave)
    }

    @Test
    fun `the screen has the bar with back and the whole group, saved by the settings' own way, and the settings no longer have it`() {
        val screen = source("ui/WallpaperScreen.kt")
        assertTrue(screen, "REauTopBar(stringResource(R.string.group_card), onBack, titleTag = \"wallpaper_title\")" in screen)
        assertTrue(screen, "val change: (REauSettings) -> Unit = { actions.onSettings(it.sanitized()) }" in screen)
        assertTrue(screen, "CardGroup(settings, change, actions)" in screen)
        assertTrue("the name is said once, by the bar", "SettingsGroup(null, null, rows, tag = \"group_card\")" in screen)
        for (tag in listOf("group_card", "card_now", "card_pick", "card_adjust", "card_remove", "card_legibility", "card_problem", "card_preview")) {
            assertTrue(tag, "\"$tag\"" in screen)
        }
        val settings = source("ui/SettingsScreen.kt")
        assertFalse(settings, "CardGroup" in settings || "group_card" in settings)
        assertFalse(SettingsSection.entries.any { it.name == "CARD" })
    }

    @Test
    fun `the editor's words for a picture that does not open send the rider to the wallpaper's screen, in every language`() {
        val res = File("src/main/res")
        for (folder in res.listFiles { f -> File(f, "strings.xml").exists() }.orEmpty()) {
            val xml = File(folder, "strings.xml").readText()
            fun text(name: String) = Regex("""<string name="$name">([^<]*)</string>""").find(xml)?.groupValues?.get(1)
            val words = text("wallpaper_editor_unreadable") ?: continue
            assertTrue("${folder.name}: $words", text("group_card")!! in words)
            assertFalse("${folder.name}: $words", text("settings_title")!! in words)
            assertTrue(folder.name, !text("tile_card_sub").isNullOrBlank())
        }
    }
}
