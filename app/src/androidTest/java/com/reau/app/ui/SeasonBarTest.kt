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
import com.reau.app.ui.components.rememberAnimationsOn
import com.reau.app.ui.season.LocalToday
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
        show { REauTopBar(seasonMoving = false, actions = { Counter() }) }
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
        show { REauTopBar(seasonMoving = false) }
        assertEquals(0, christmas())
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        date = LocalDate.parse("2026-12-24")
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertEquals(1, christmas())
    }

    private fun picture(): IntArray {
        val bitmap = compose.onNodeWithTag("top_bar").captureToImage().asAndroidBitmap()
        return IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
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
    fun theDressingMovesWithTheProjectionOff() {
        animations(on = true)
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
    fun aReturnToTheAppReadsAndroidsAnimationSettingAgain() {
        animations(on = true)
        var on = false
        show { on = rememberAnimationsOn() }
        compose.waitForIdle()
        assertEquals(true, on)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        animations(on = false)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertFalse(on)
    }

    @Test
    fun androidsAnimationSettingIsSeenWithTheScreenOpen() {
        animations(on = true)
        var on = false
        show { on = rememberAnimationsOn() }
        compose.waitForIdle()
        assertEquals(true, on)
        animations(on = false)
        compose.waitUntil(5_000) { !on }
        animations(on = true)
        compose.waitUntil(5_000) { on }
    }

    @Test
    fun theDressingStopsWhenAnimationsAreSwitchedOffWithTheScreenOpen() {
        animations(on = true)
        assertEquals(true, dressedBarMoves(main(Phase.STOPPED)))
        animations(on = false)
        // The clock is by hand: it comes to stand still once the setting is seen and the still moment is drawn.
        compose.waitUntil(20_000) {
            compose.mainClock.advanceTimeBy(500)
            val first = picture()
            compose.mainClock.advanceTimeBy(3_000)
            picture().contentEquals(first)
        }
    }

    @Test
    fun theDrawingsTakeNoTouch() {
        date = LocalDate.parse("2026-12-24")
        show { REauTopBar(seasonMoving = false, brandLink = true, actions = { Counter() }) }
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
