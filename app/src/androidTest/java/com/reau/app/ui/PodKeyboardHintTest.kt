package com.reau.app.ui

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.aa.PodTouch
import com.reau.app.service.PodHintStore
import com.reau.app.video.PhonePreview
import com.reau.app.video.PodOrientation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The one-time keyboard tip of the Tripper Pod's full screen on a device or an emulator: it shows in the first three openings and not after, "Got it" turns it off for good, a tap on it opens the help on the
 * keyboard's question, it lies beside the bar without touching the picture's size, and a finger anywhere else still reaches Android Auto.
 */
@RunWith(AndroidJUnit4::class)
class PodKeyboardHintTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private var open by mutableStateOf(true)
    private val fingers = mutableListOf<PodTouch>()
    private val listener: (PodTouch, PhonePreview.Shown?) -> Unit = { t, _ -> fingers += t }

    private fun prefs() = context.applicationContext.getSharedPreferences("pod_hint", Context.MODE_PRIVATE)

    @Before
    fun fresh() {
        prefs().edit().clear().commit()
    }

    @After
    fun tearDown() {
        PhonePreview.detachFingers(listener)
        PhonePreview.hide()
        // Quiet for the other tests.
        PodHintStore.open(context).turnOff()
    }

    private fun show() {
        compose.setContent { if (open) PodAndroidAutoScreen(onBack = {}, chosen = PodOrientation.DEG_0) }
        compose.waitForIdle()
    }

    private fun reopen() {
        open = false
        compose.waitForIdle()
        open = true
        compose.waitForIdle()
    }

    @Test
    fun theTipShowsBesideTheBarInTheFirstOpeningAndTheBarAndThePictureStayWhereTheyAre() {
        show()
        compose.onNodeWithTag("pod_keyboard_hint").assertIsDisplayed()
        val bar = compose.onNodeWithTag("pod_screen_bar").fetchSemanticsNode().boundsInRoot
        val picture = compose.onNodeWithTag("pod_screen_picture").fetchSemanticsNode().boundsInRoot
        val tip = compose.onNodeWithTag("pod_keyboard_hint").fetchSemanticsNode().boundsInRoot
        assertTrue("the tip is a card, not a layer: ${tip.width} x ${tip.height} of ${picture.width} x ${picture.height}", tip.height < picture.height / 6 && tip.width <= picture.width)
        assertTrue("the tip lies just under the thin bar: $tip, $bar", tip.top >= bar.bottom - 1f)
        // The picture is the window less the bar, with the tip and without it.
        assertEquals(bar.bottom, picture.top, 1f)
        compose.onNodeWithTag("pod_keyboard_hint_ok").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("pod_keyboard_hint").assertDoesNotExist()
        assertEquals("the picture did not change size when the tip went", picture, compose.onNodeWithTag("pod_screen_picture").fetchSemanticsNode().boundsInRoot)
        assertEquals(bar, compose.onNodeWithTag("pod_screen_bar").fetchSemanticsNode().boundsInRoot)
    }

    /** The tip alone in a screen [screen] wide, with the bar at the top: its width and its room at the left and at the right, in dp. */
    private fun tipIn(screen: Int): Triple<Float, Float, Float> {
        compose.setContent {
            Box(Modifier.requiredWidth(screen.dp).fillMaxHeight().testTag("narrow")) {
                PodKeyboardHint(PodOrientation.BarEdge.TOP, 48.dp, BarPads(0.dp, 0.dp, 0.dp, 0.dp), waits = false)
            }
        }
        compose.waitForIdle()
        val box = compose.onNodeWithTag("narrow").getUnclippedBoundsInRoot()
        val tip = compose.onNodeWithTag("pod_keyboard_hint").getUnclippedBoundsInRoot()
        return Triple((tip.right - tip.left).value, (tip.left - box.left).value, (box.right - tip.right).value)
    }

    @Test
    fun onANarrowPhoneTheTipKeepsItsMarginFromBothSides() {
        val (width, left, right) = tipIn(360)
        assertTrue("room at the sides: $left and $right dp, card $width dp", left >= 27.5f && right >= 27.5f && width <= 304.5f)
    }

    @Test
    fun onAWideScreenTheTipKeepsItsOwnWidth() {
        val (width, left, right) = tipIn(600)
        assertEquals(320f, width, 1f)
        assertEquals("centred", left, right, 1f)
    }

    @Test
    fun aFingerOnThePictureOutsideTheTipReachesAndroidAutoWhileTheTipShows() {
        PhonePreview.attachFingers(listener)
        show()
        compose.onNodeWithTag("pod_keyboard_hint").assertIsDisplayed()
        // The middle of the picture (far from a card beside the bar, which the tip's own test shows is small).
        compose.onNodeWithTag("pod_screen_picture").performTouchInput { down(center) }
        compose.waitForIdle()
        assertTrue("the finger went down to the picture: $fingers", fingers.any { it.action == PodTouch.Action.DOWN && it.pointers.size == 1 })
        compose.onNodeWithTag("pod_keyboard_hint").assertIsDisplayed()
    }

    private fun opened() = prefs().getInt("opened", 0)

    /** Waits until the openings counted are [n]: an opening is counted once the tip was on screen for a couple of seconds with REau in front. */
    private fun waitCounted(n: Int) = compose.waitUntil(PodHintStore.SEEN_MS + 4_000) { opened() == n }

    @Test
    fun theTipShowsInTheFirstThreeSeenOpeningsAndNotInTheFourth() {
        show()
        for (n in 1..3) {
            compose.onNodeWithTag("pod_keyboard_hint").assertIsDisplayed()
            waitCounted(n)
            if (n < 3) reopen()
        }
        reopen()
        compose.onNodeWithTag("pod_keyboard_hint").assertDoesNotExist()
        compose.onNodeWithTag("pod_screen_picture").assertIsDisplayed()
        assertTrue(PodHintStore(prefs()).over)
        assertEquals(3, opened())
    }

    @Test
    fun anOpeningLeftAtOnceSpendsNoTurn() {
        show()
        compose.onNodeWithTag("pod_keyboard_hint").assertIsDisplayed()
        repeat(3) { reopen() }
        assertEquals("three openings gone in an instant, none seen", 0, opened())
        compose.onNodeWithTag("pod_keyboard_hint").assertIsDisplayed()
    }

    /** A finger down and up at ([x], [y]) through the system's input, like a real one. */
    private fun tap(x: Float, y: Float) {
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        val down = SystemClock.uptimeMillis()
        for ((action, at) in listOf(MotionEvent.ACTION_DOWN to down, MotionEvent.ACTION_UP to down + 80)) {
            val event = MotionEvent.obtain(down, at, action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            ui.injectInputEvent(event, true)
            event.recycle()
            Thread.sleep(80)
        }
        compose.waitForIdle()
    }

    @Test
    fun aRealTapOnTheTipSendsNothingToAndroidAutoAndOpensTheHelp() {
        PhonePreview.attachFingers(listener)
        show()
        val tip = compose.onNodeWithTag("pod_keyboard_hint").fetchSemanticsNode().boundsInWindow
        // The card's middle, away from its "Got it" button (the left part is the text).
        tap(tip.left + tip.width / 4, tip.center.y)
        compose.onNodeWithTag("help_sheet").assertIsDisplayed()
        assertTrue("no finger reached Android Auto: $fingers", fingers.isEmpty())
        assertEquals("the tap on the tip counts as seeing it", 1, opened())
    }

    @Test
    fun aRealTapBesideTheTipAtTheTopReachesAndroidAutoAndLeavesTheTipOn() {
        PhonePreview.attachFingers(listener)
        show()
        val tip = compose.onNodeWithTag("pod_keyboard_hint").fetchSemanticsNode().boundsInWindow
        val picture = compose.onNodeWithTag("pod_screen_picture").fetchSemanticsNode().boundsInWindow
        // Just under the card, still at the top of the picture, in the middle of its width.
        tap(tip.center.x, tip.bottom + 24f)
        assertTrue("the finger went to Android Auto: $fingers", fingers.any { it.action == PodTouch.Action.DOWN && it.pointers.size == 1 })
        assertTrue("that point is on the picture", tip.bottom + 24f < picture.bottom)
        compose.onNodeWithTag("pod_keyboard_hint").assertIsDisplayed()
        compose.onNodeWithTag("help_sheet").assertDoesNotExist()
    }

    @Test
    fun gotItTurnsTheTipOffForGood() {
        show()
        compose.onNodeWithTag("pod_keyboard_hint_ok").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("pod_keyboard_hint").assertDoesNotExist()
        reopen()
        compose.onNodeWithTag("pod_keyboard_hint").assertDoesNotExist()
        assertTrue(PodHintStore(prefs()).over)
    }

    @Test
    fun aTapOnTheTipOpensTheHelpOnTheKeyboardQuestionAlone() {
        show()
        compose.onNodeWithTag("pod_keyboard_hint").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("pod_keyboard_hint").assertDoesNotExist()
        compose.onNodeWithTag("help_sheet").assertIsDisplayed()
        compose.onNodeWithTag("help_q_destination_pod").assertIsDisplayed()
        compose.onNodeWithTag("help_q_offline_route_pod").assertDoesNotExist()
        assertFalse("a tap is not a got it: the tip is not turned off for good", prefs().getBoolean("off", false))
    }

    @Test
    fun theTipGoesByItselfAfterAFewSeconds() {
        show()
        compose.onNodeWithTag("pod_keyboard_hint").assertIsDisplayed()
        compose.waitUntil(PodHintStore.SHOWN_MS + 3_000) { compose.onAllNodesWithTagCount("pod_keyboard_hint") == 0 }
        compose.onNodeWithTag("pod_screen_picture").assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagCount(tag: String): Int =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().size
}
