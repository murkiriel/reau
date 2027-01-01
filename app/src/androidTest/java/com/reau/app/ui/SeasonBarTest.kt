package com.reau.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.SystemChanges
import com.reau.app.TestDevice
import com.reau.app.aa.AaLinkState
import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.season.LocalToday
import com.reau.app.ui.season.SeasonPace
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The name at the top of the main screen on the days it is dressed up, as the screen behaves: the dressing comes and goes at midnight and at a return to the app, moves only
 * when it may, takes no touch and is on no other screen. The date is the test's ([LocalToday]).
 */
@RunWith(AndroidJUnit4::class)
class SeasonBarTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Volatile private var date = LocalDate.parse("2026-12-23")
    private val opened = ArrayList<String>()

    @After
    fun tearDown() = SystemChanges.undoAll()

    private fun show(content: @Composable () -> Unit) {
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        compose.setContent { CompositionLocalProvider(LocalToday provides { date }, LocalUriHandler provides handler) { content() } }
    }

    private fun christmas() = compose.onAllNodesWithTag("season_christmas").fetchSemanticsNodes().size

    /** A day goes by with the screen open: the date is looked at once a minute. */
    private fun midnight(next: String) {
        date = LocalDate.parse(next)
        compose.mainClock.advanceTimeBy(61_000)
        compose.waitForIdle()
    }

    /** A button of the bar that remembers how often it was tapped: what a sheet one of them holds open would do. */
    @Composable
    private fun Counter() {
        var taps by remember { mutableIntStateOf(0) }
        TextButton(onClick = { taps++ }) { Text("taps $taps") }
    }

    @Test
    fun theDressingComesAndGoesAtMidnightAndTheBarKeepsWhatItHeld() {
        show { REauTopBar(seasonPace = SeasonPace.STILL, actions = { Counter() }) }
        assertEquals(0, christmas())
        compose.onNodeWithText("taps 0").performClick()
        midnight("2026-12-24")
        assertEquals("dressed at midnight", 1, christmas())
        compose.onNodeWithText("taps 1").assertExists("the same bar after midnight")
        midnight("2026-12-26")
        assertEquals("gone at midnight", 0, christmas())
        compose.onNodeWithText("taps 1").assertExists("and after the next one")
    }

    @Test
    fun aReturnToTheAppLooksAtTheDateAtOnce() {
        show { REauTopBar(seasonPace = SeasonPace.STILL) }
        assertEquals(0, christmas())
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        date = LocalDate.parse("2026-12-24")
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertEquals(1, christmas())
    }

    private fun picture(): IntArray {
        val bitmap = compose.onNodeWithTag("top_bar").captureToImage().asAndroidBitmap()
        val pixels = IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
        // Without the donation heart, which beats by itself also with the projection on: a beat is not the drawing moving, nor the drawing having come.
        val bar = compose.onNodeWithTag("top_bar").fetchSemanticsNode().boundsInRoot
        val heart = compose.onNodeWithTag("open_donate").fetchSemanticsNode().boundsInRoot.translate(-bar.left, -bar.top)
        for (y in heart.top.toInt().coerceAtLeast(0) until heart.bottom.toInt().coerceAtMost(bitmap.height)) {
            val from = y * bitmap.width
            pixels.fill(0, from + heart.left.toInt().coerceAtLeast(0), from + heart.right.toInt().coerceAtMost(bitmap.width))
        }
        return pixels
    }

    /**
     * Whether the bar's picture changes over three seconds of frames, once the drawing is on it (it is made on another thread, so the wait is for the picture to differ from
     * the common day's).
     */
    private fun dressedBarMoves(content: @Composable () -> Unit): Boolean {
        // By hand: a test with the clock running by itself cancels every endless animation.
        compose.mainClock.autoAdvance = false
        show(content)
        compose.mainClock.advanceTimeBy(1_000)
        val common = picture()
        date = LocalDate.parse("2026-12-24")
        compose.mainClock.advanceTimeBy(61_000)
        compose.waitUntil(10_000) {
            compose.mainClock.advanceTimeByFrame()
            !picture().contentEquals(common)
        }
        compose.mainClock.advanceTimeBy(500)
        val first = picture()
        compose.mainClock.advanceTimeBy(3_000)
        return !picture().contentEquals(first)
    }

    private fun main(phase: Phase, covered: Boolean = false): @Composable () -> Unit = {
        val projection = Projection(phase = phase, androidAuto = AaLinkState.IDLE, dash = DashLink.OFF)
        MainScreen(MainUiState(projection = projection), {}, {}, {}, extras = MainExtras(screenCovered = covered))
    }

    /** Android's animations switched on or off; the phone's own value comes back ([SystemChanges.undoAll]). */
    private fun animations(on: Boolean) {
        assumeTrue("changes a setting of the phone", TestDevice.mayChangeTheSystem)
        SystemChanges.animations(on)
    }

    @Test
    fun theDressingMovesWithTheProjectionOffWhateverThePhonesAnimationsSay() {
        animations(on = false)
        assertEquals(true, dressedBarMoves(main(Phase.STOPPED)))
    }

    @Test
    fun theDressingStandsStillWithTheProjectionOn() {
        animations(on = true)
        assertFalse(dressedBarMoves(main(Phase.RUNNING)))
    }

    @Test
    fun theDressingStandsStillUnderTheLockMode() {
        animations(on = true)
        assertFalse(dressedBarMoves(main(Phase.STOPPED, covered = true)))
    }

    @Test
    fun theDrawingsTakeNoTouch() {
        date = LocalDate.parse("2026-12-24")
        show { REauTopBar(seasonPace = SeasonPace.STILL, brandLink = true, actions = { Counter() }) }
        assertEquals(1, christmas())
        compose.onNodeWithTag("title").performTouchInput { click() }
        compose.onNodeWithText("taps 0").performTouchInput { click() }
        compose.onNodeWithText("taps 1").assertExists()
        assertEquals(1, opened.size)
    }

    @Test
    fun onlyTheMainScreensBarIsDressed() {
        date = LocalDate.parse("2026-12-24")
        show { TermsScreen(false, {}, {}, {}) }
        compose.onNodeWithTag("brand_link").assertExists()
        assertEquals(0, christmas())
    }
}
