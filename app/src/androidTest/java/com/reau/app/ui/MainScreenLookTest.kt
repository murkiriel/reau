package com.reau.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.aa.AaLinkState
import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.ui.theme.LocalREauNight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the redesign ("Tela principal") adds to the main screen:
 * the time on Desligar, the shortcuts and what an unavailable one says.
 */
@RunWith(AndroidJUnit4::class)
class MainScreenLookTest {
    @get:Rule val compose = createComposeRule()

    private val opened = mutableListOf<String>()

    private fun show(state: MainUiState, now: Long = 0L, night: Boolean = true) {
        val extras = MainExtras(
            onShowAndroidAuto = { opened += "aa_screen" },
            onOpenPermissions = { opened += "permissions" },
            onOpenAboutData = { opened += "about_data" },
            onOpenWifi = { opened += "wifi" },
            onOpenWeather = { opened += "weather" },
            onOpenWallpaper = { opened += "wallpaper" },
        )
        compose.setContent {
            CompositionLocalProvider(LocalREauNight provides night) {
                MainScreen(state, {}, { opened += "aa_settings" }, { opened += "settings" }, extras, clock = { now })
            }
        }
    }

    private fun tile(tag: String) = compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()

    private fun tileSub(tag: String, expected: String) =
        compose.onNodeWithTag("${tag}_sub", useUnmergedTree = true).assertTextEquals(expected)

    @Test
    fun desligarShowsTheTimeSinceTheProjectionStarted() {
        val running = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE, dash = DashLink.READY)
        show(MainUiState(running, startedAtMs = 1_000L), now = 253_000L)
        compose.onNodeWithTag("elapsed", useUnmergedTree = true).assertTextEquals("04:12")
    }

    @Test
    fun stoppedThereIsNoTime() {
        show(MainUiState(Projection()), now = 253_000L)
        compose.onNodeWithTag("elapsed", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun stoppedTheAndroidAutoScreenSaysWhyAndDoesNotOpen() {
        show(MainUiState(Projection()))
        tileSub("show_aa_screen", "Ligue a projeção")
        tile("show_aa_screen").performClick()
        assertEquals(emptyList<String>(), opened)
        compose.onNodeWithTag("snackbar").assertIsDisplayed()
        compose.onNodeWithText("Tela do Android Auto: ligue a projeção.").assertIsDisplayed()
    }

    @Test
    fun runningTheAndroidAutoScreenOpensEvenWithoutTheDash() {
        show(MainUiState(Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE, dash = DashLink.CONNECTING)))
        tileSub("show_aa_screen", "Ver e encaixar a imagem")
        tile("show_aa_screen").performClick()
        assertEquals(listOf("aa_screen"), opened)
    }

    @Test
    fun inTheCardModeTheAndroidAutoScreenSaysSo() {
        show(MainUiState(Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.ACTIVE, dash = DashLink.READY, card = true)))
        tileSub("show_aa_screen", "Fora do modo wallpaper")
    }

    @Test
    fun theWifiShortcutNamesTheKnownDashAndOpensTheWifiScreen() {
        // Its own screen, no longer the settings.
        show(MainUiState(Projection(), dashName = "RE_AB12_345678"))
        tileSub("tile_wifi", "RE_••••78") // the name hidden on the main screen
        tile("tile_wifi").performClick()
        assertEquals(listOf("wifi"), opened)
    }

    @Test
    fun withoutAKnownDashTheWifiShortcutSaysSo() {
        show(MainUiState(Projection(), dashName = ""))
        tileSub("tile_wifi", "Nenhum painel conhecido")
    }

    @Test
    fun thePermissionsShortcutCountsWhatIsMissing() {
        show(MainUiState(Projection(), permissionsMissing = 0))
        tileSub("open_permissions", "Todas liberadas")
        tile("open_permissions").performClick()
        tile("open_about_data").performClick()
        tile("aa_settings_shortcut").performClick()
        assertEquals(listOf("permissions", "about_data", "aa_settings"), opened)
    }

    @Test
    fun reausOwnVersionIsUnderAndroidAutos() {
        show(MainUiState(Projection(), androidAutoVersion = "17.9.664004-release", reauVersion = "26.01.01-12.00"))
        compose.onNodeWithTag("reau_version").performScrollTo().assertTextEquals("REau · 26.01.01-12.00")
        val aa = compose.onNodeWithTag("aa_version").getUnclippedBoundsInRoot()
        val reau = compose.onNodeWithTag("reau_version").getUnclippedBoundsInRoot()
        assertTrue("REau's line under Android Auto's: $aa / $reau", reau.top >= aa.bottom)
    }

    /**
     * Stopped and with nothing wrong, the first six shortcuts fit without scrolling. The
     * permissions and the data, the last line, are a scroll away.
     */
    private fun shortcutsFitAndTheLastLineIsBelow(night: Boolean) {
        show(MainUiState(Projection(), androidAutoVersion = "17.9.664004-release", dashName = "RE_AB12_345678"), night = night)
        for (tag in listOf("show_aa_screen", "open_wallpaper", "tile_weather", "tile_wifi", "open_settings", "aa_settings_shortcut")) {
            compose.onNodeWithTag(tag).assertIsDisplayed()
        }
        compose.onNodeWithTag("open_permissions").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("open_about_data").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reau_version").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun stoppedShortcutsFitWithoutScrollingDark() = shortcutsFitAndTheLastLineIsBelow(night = true)

    @Test
    fun stoppedShortcutsFitWithoutScrollingLight() = shortcutsFitAndTheLastLineIsBelow(night = false)

    @Test
    fun theWeatherShortcutSaysItIsOffAndOpensItsScreen() {
        show(MainUiState(Projection()))
        tileSub("tile_weather", "Desligado")
        tile("tile_weather").performClick()
        assertEquals(listOf("weather"), opened)
    }

    @Test
    fun theWallpaperShortcutOpensItsScreen() {
        show(MainUiState(Projection()))
        tileSub("open_wallpaper", "Imagem para o painel")
        tile("open_wallpaper").performClick()
        assertEquals(listOf("wallpaper"), opened)
    }

    /** The trips' shortcut: beside the Android Auto screen's, and "Seus dados" goes to a line of its own; without it there is none. */
    @Test
    fun theTripsShortcutIsThereOnlyWhenGivenAndOpensItsScreen() {
        var state by mutableStateOf(MainUiState(Projection()))
        val extras = MainExtras(onOpenTrips = { opened += "trips" })
        compose.setContent { CompositionLocalProvider(LocalREauNight provides true) { MainScreen(state, {}, {}, {}, extras) } }
        // Read with no scrolling between them, so that the places compare.
        fun bounds(tag: String) = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()
        compose.onNodeWithTag("open_trips").assertDoesNotExist()
        assertEquals("with no trips the data have a pair", bounds("open_permissions").top, bounds("open_about_data").top)
        state = state.copy(tripsOn = false)
        tileSub("open_trips", "Gravação desligada")
        val screen = bounds("show_aa_screen")
        val trips = bounds("open_trips")
        assertEquals("$screen / $trips", screen.top, trips.top)
        assertTrue("$screen / $trips", trips.left > screen.left)
        val data = bounds("open_about_data")
        assertTrue("$data", data.top > bounds("open_permissions").top)
        assertTrue("$trips / $data", (data.right - data.left) > (trips.right - trips.left) * 1.8f)
        tile("open_trips").performClick()
        assertEquals(listOf("trips"), opened)
    }

    /** The wallpaper comes before the weather, and "Seus dados" is the last shortcut, side by side with the permissions. */
    @Test
    fun theWallpaperComesBeforeTheWeatherAndTheDataAreLast() {
        show(MainUiState(Projection()))
        // Read with no scrolling between them, so that the places compare.
        fun bounds(tag: String) = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()
        // Before: on a line above, or to the left on the same one.
        fun before(first: String, then: String): Boolean {
            val a = bounds(first)
            val b = bounds(then)
            return a.top < b.top || a.top == b.top && a.left < b.left
        }
        assertTrue(before("open_wallpaper", "tile_weather"))
        for (tag in listOf("show_aa_screen", "open_wallpaper", "tile_weather", "tile_wifi", "open_settings", "aa_settings_shortcut", "open_permissions")) {
            assertTrue(tag, before(tag, "open_about_data"))
        }
        assertEquals(bounds("open_permissions").top, bounds("open_about_data").top)
    }

    /** In the pod mode there is no wallpaper, and the data, with no pair, take the whole line. */
    @Test
    fun inThePodModeThereIsNoWallpaperAndTheDataAloneTakeTheWholeLine() {
        show(MainUiState(Projection(), podInUse = true))
        compose.onNodeWithTag("open_wallpaper").assertDoesNotExist()
        val alone = compose.onNodeWithTag("open_about_data").performScrollTo().getUnclippedBoundsInRoot()
        val paired = compose.onNodeWithTag("open_permissions").performScrollTo().getUnclippedBoundsInRoot()
        val width = { b: androidx.compose.ui.unit.DpRect -> (b.right - b.left).value }
        assertTrue("alone ${width(alone)} dp, paired ${width(paired)} dp", width(alone) > width(paired) * 1.8f)
    }

    @Test
    fun twoMissingPermissionsAreSaid() {
        show(MainUiState(Projection(), permissionsMissing = 2))
        tileSub("open_permissions", "Faltam 2")
    }
}
