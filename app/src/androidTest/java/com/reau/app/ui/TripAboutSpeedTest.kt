package com.reau.app.ui

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.R
import com.reau.app.trips.TripOffer
import com.reau.app.trips.TripOpened
import com.reau.app.trips.openGpx
import com.reau.app.ui.theme.LocalREauNight
import java.io.File
import java.time.Instant
import java.util.Locale
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A made-up trip of a GPX file with times and no speeds: its page, which says that they are approximate, and the page that opens the file, which says where the rider's own trips come back. It saves pictures of both in
 * the app's files, "velocidade/<name>.png", on a 360 dp phone, in both themes, in Portuguese and in German, and of the page that opens a file with large letters, standing and on its side.
 */
@RunWith(AndroidJUnit4::class)
class TripAboutSpeedTest {
    @get:Rule val compose = createComposeRule()

    private class Look(val tag: String, val night: Boolean, val scale: Float = 1f, val turned: Boolean = false) {
        val name = "$tag-${if (night) "escuro" else "claro"}${if (scale > 1f) "-letra-$scale" else ""}${if (turned) "-deitado" else ""}"
    }

    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val out = File(target.filesDir, "velocidade").apply { mkdirs() }
    private var look by mutableStateOf(Look("pt-BR", night = false))

    /** [count] tracks of twenty minutes each, a point a second, with how fast it went in each of them when [fast]. */
    private fun offers(count: Int, fast: Boolean = false): List<TripOffer> {
        var north = 0.0
        val tracks = (0 until count).joinToString("") { t ->
            val points = (0..1_200).joinToString("") { s ->
                val went = if (s in 500..560) 0.0 else 14 + 6 * sin(s / 50.0)
                north += went
                val speed = if (fast) "<speed>$went</speed>" else ""
                """<trkpt lat="${10 + north / 111_195}" lon="${20 + sin(s / 300.0) / 50}"><ele>${200 + s / 20}</ele><time>${Instant.ofEpochMilli(START + (t * 7_200 + s) * 1_000L)}</time>$speed</trkpt>"""
            }
            "<trk><name>Serra ${t + 1}</name><trkseg>$points</trkseg></trk>"
        }
        return openGpx({ "<gpx>$tracks</gpx>".byteInputStream() }, { -180 }, START + DAY_MS).offers
    }

    private val numbers get() = TripNumbers(miles = false, Locale.forLanguageTag(look.tag))

    private fun show(page: @Composable () -> Unit) = compose.setContent {
        val config = Configuration(LocalConfiguration.current).apply { setLocale(Locale.forLanguageTag(look.tag)) }
        val words = target.createConfigurationContext(config).resources
        key(look.name) {
            CompositionLocalProvider(LocalResources provides words, LocalConfiguration provides config, LocalREauNight provides look.night) {
                // On its side, at half the density so that all of it is on the screen of the phone, standing or not.
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density * if (look.turned) 0.45f else 1f, density.fontScale)) {
                    PhoneFrame(if (look.turned) 780 else 360, if (look.turned) 360 else 780, look.scale) { page() }
                }
            }
        }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val picture = compose.onNodeWithTag(PHONE_TAG).captureToImage().asAndroidBitmap()
        File(out, "$name-${look.name}.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun words(id: Int, vararg of: Any) =
        target.createConfigurationContext(Configuration(target.resources.configuration).apply { setLocale(Locale.forLanguageTag(look.tag)) }).getString(id, *of)

    private fun page(offer: TripOffer) {
        val path = TripPath.of(offer.reading(), guess = true)
        // Half of the way, so that the tile has a speed and the chart some of it gone.
        val player = TripPlayer(atMs = 300_000)
        show { TripPage(TripUi(offer.entry, path, today = START / DAY_MS, numbers = numbers, logShown = false), player = player) }
    }

    @Test
    fun theTripSaysOnceThatItsSpeedsAreApproximate() {
        page(offers(1).single())
        for (now in LOOKS) {
            look = now
            compose.waitForIdle()
            compose.onAllNodesWithTag("trip_speed_about").fetchSemanticsNodes().let { assertEquals(1, it.size) }
            compose.onNodeWithTag("trip_speed_about").performScrollTo().assertIsDisplayed().assertTextEquals(words(R.string.trip_speed_about))
            compose.onNodeWithTag("trip_pace", useUnmergedTree = true).performScrollTo()
            shot("trajeto")
            assertEquals("no dash in the tile of the speed", 0, compose.onAllNodes(hasTestTag("trip_replay_speed").and(hasText("–", substring = true))).fetchSemanticsNodes().size)
            compose.onNodeWithTag("trip_top").performScrollTo().assertIsDisplayed().assert(hasText("≈ ", substring = true).and(hasStateDescription(words(R.string.trip_speed_about))))
            shot("numeros")
        }
    }

    @Test
    fun oneWhoseFileHasItsSpeedsSaysNothingOfIt() {
        page(offers(1, fast = true).single())
        compose.onNodeWithTag("trip_pace", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("trip_speed_about").assertDoesNotExist()
    }

    private fun opening(count: Int, name: String) {
        val opened = TripOpened(offers(count))
        show { TripOpenPage(TripOpenUi(opened, numbers, START / DAY_MS), {}, {}) }
        for (now in LOOKS + LARGE) {
            look = now
            compose.waitForIdle()
            // With large letters it is at the end of what scrolls, and the foot is at its place before and after.
            val inPage = hasTestTag("trip_open_own").and(hasAnyAncestor(hasTestTag("trip_open")))
            assertEquals(now.name, now.scale > 1f, compose.onAllNodes(inPage).fetchSemanticsNodes().isNotEmpty())
            val (yes, no) = listOf("trip_open_yes", "trip_open_no").map { compose.onNodeWithTag(it).assertIsDisplayed().getUnclippedBoundsInRoot() }
            assertEquals("one over the other, ${now.name}", now.scale > 1f && !now.turned, yes.bottom <= no.top)
            shot("$name-topo")
            if (now.scale > 1f) compose.onNodeWithTag("trip_open_own").performScrollTo()
            compose.onNodeWithTag("trip_open_own").assertIsDisplayed()
                .assertTextEquals(words(R.string.trip_open_own, words(R.string.trips_back), words(R.string.trips_copy)))
            if (now.scale > 1f) shot("$name-fim")
        }
    }

    @Test
    fun theFileOfOneTripSaysWhereTheRidersOwnComeBack() = opening(1, "importar-um")

    @Test
    fun theFileOfSeveralSaysItToo() = opening(3, "importar-varios")

    private companion object {
        const val DAY_MS = 86_400_000L
        const val START = 1_798_000_000_000L
        val LARGE = listOf(1.3f, 1.6f).map { Look("de", night = true, scale = it) } + listOf("de", "pt-BR").map { Look(it, night = it == "de", scale = 1.6f, turned = true) }
        val LOOKS = listOf("pt-BR", "de").flatMap { tag -> listOf(Look(tag, night = false), Look(tag, night = true)) }
    }
}
