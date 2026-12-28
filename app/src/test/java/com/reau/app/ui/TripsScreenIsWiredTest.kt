package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The way to the trips and what their page asks for. The screens need Android, so what joins them is read from the source; the taps are in the instrumented tests (TripsScreenTest). */
class TripsScreenIsWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private fun source(name: String) = File(main, name).readText()
    private val all = main.walkTopDown().filter { it.extension == "kt" }.associate { it.relativeTo(main).path to it.readText() }
    private val screen = source("ui/TripsScreen.kt")

    /** The lines of the code that have [text], with no space around them, in the file [name]. */
    private fun lines(name: String, text: String) = source(name).lines().map { it.trim() }.filter { text in it }

    @Test
    fun `the one way to the page is the shortcut, which a release does not have`() {
        assertEquals(setOf("MainActivity.kt", "MainScreens.kt"), all.filterValues { "SettingsPage.TRIPS" in it }.keys)
        assertEquals(listOf("onOpenWeather = { nav.page = SettingsPage.WEATHER }, onOpenTrips = { nav.page = SettingsPage.TRIPS },"), lines("MainActivity.kt", "SettingsPage.TRIPS"))
        assertEquals("only where it is opened", listOf("} else if (page == SettingsPage.TRIPS) {"), lines("MainScreens.kt", "SettingsPage.TRIPS"))
        assertEquals(setOf("ui/UiState.kt", "MainActivity.kt", "ui/TripTile.kt"), all.filterValues { "onOpenTrips" in it }.keys)
        assertEquals("what a release says of it is null", listOf("weatherOn = settings.dashWeather, tripsOn = com.reau.app.ui.TripLook.switch(settings),"), lines("MainActivity.kt", "tripsOn"))
        val parts = source("ui/MainParts.kt")
        assertTrue("val trips = state.tripsOn?.let { tripsSub(it) }" in parts)
        assertTrue("its words count for the one column", ".map { it.first } + ofTrips.map { it.first }" in parts && ".map { it.second } + ofTrips.map { it.second }" in parts)
        assertTrue("aaSub, weather, podData, trips,\n" in parts)
    }

    @Test
    fun `the shortcut comes before Seus dados, which is still the last one, and with none the rows are the ones they were`() {
        val rows = source("ui/MainShortcutRows.kt").substringAfter("WallpaperTile(extras, it) })\n").substringBefore("\n}\n")
        assertEquals(
            """
            if (trips == null) {
                TileRow(single, { if (pod) DataTile(extras, it) else WeatherTile(weather, extras, it) }, if (pod) null else { m -> DataTile(extras, m) })
            } else if (pod) {
                TileRow(single, { TripsTile(trips, extras, it) }, { DataTile(extras, it) })
            } else {
                TileRow(single, { WeatherTile(weather, extras, it) }, { TripsTile(trips, extras, it) })
                TileRow(single, { DataTile(extras, it) }, null)
            }
            """.trimIndent(),
            rows.trimIndent(),
        )
    }

    @Test
    fun `the page is given the settings, the panel in use and the question for the precise location, asked only at a tap`() {
        val opened = source("MainScreens.kt").substringAfter("} else if (page == SettingsPage.TRIPS) {").substringBefore("} else if").lines().map { it.trim() }.filter { it.isNotEmpty() }
        assertEquals(
            listOf(
                "BackHandler { nav.page = SettingsPage.NONE }", "com.reau.app.ui.TripsScreen(",
                "settings, live.saveSettings, com.reau.app.ui.PodLook.podSide(live.projection, settings.tripperPodInUse()),",
                "onAskPrecise = { live.activity.askRuntime(com.reau.app.settings.StartAsks.LOCATION) },", ") { nav.page = SettingsPage.NONE }",
            ),
            opened,
        )
        assertTrue("the switch asks Android for nothing", "onSwitch = { save(settings.copy(tripHistory = it)) }, onAskPrecise = onAskPrecise," in screen)
        assertTrue("onUseLocation = { save(settings.copy(useLocation = true)) }," in screen)
        val page = source("ui/TripsPage.kt")
        assertEquals("only the button's", listOf("onClick = actions.onAskPrecise"), Regex("""\S+ = actions\.onAskPrecise|actions\.onAskPrecise\(""").findAll(page).map { it.value }.toList())
        assertEquals(listOf("onClick = actions.onUseLocation"), Regex("""\S+ = actions\.onUseLocation|actions\.onUseLocation\(""").findAll(page).map { it.value }.toList())
    }

    @Test
    fun `what changed outside is looked at when the window is back, and the files are read off the main thread, again only when they changed`() {
        assertTrue("LaunchedEffect(focused, settings.tripHistory, settings.useLocation, status.moment == TripMoment.OFF) { if (settings.tripHistory) TripWatch.look(context) }" in screen)
        assertTrue("LocalWindowInfo.current.isWindowFocused" in screen)
        assertTrue("(null, status.changes) { value = withContext(Dispatchers.IO) { store.entries() to store.bytes() } }" in screen)
        val tile = source("ui/TripTile.kt")
        assertTrue("with the switch off the phone is asked nothing", "LaunchedEffect(focused, on, status.moment == TripMoment.OFF) { if (on) TripWatch.look(context) }" in tile)
        assertTrue("while a trip is recorded nothing is counted", "if (words == null) value = withContext(Dispatchers.IO) { store.entries().size }" in tile)
        assertFalse("nothing here reads a file while composing", Regex("""remember[^\n]*(entries|bytes|read)\(""").containsMatchIn(screen + tile + source("ui/TripsPage.kt")))
    }
}
