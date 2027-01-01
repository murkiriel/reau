package com.reau.app.ui

import android.content.Intent
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.debug.PodScreenHostActivity
import com.reau.app.video.PodOrientation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Tripper Pod's full screen turned to each of its four positions, with REAL touches and keys through the system's input (what a finger and the phone's Back do, gesture navigation included): the bar's arrow
 * leaves, the "?" opens the help, the system's Back asks "Back to REau?", in every position. The bar at the side of a phone on its side sits at the edge where the system's Back gesture lives.
 */
@RunWith(AndroidJUnit4::class)
class PodAndroidAutoScreenTurnedTest {
    @get:Rule val compose = createEmptyComposeRule()
    private var scenario: ActivityScenario<PodScreenHostActivity>? = null
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** The keyboard tip has its own test; here it is turned off so it never lies over the picture these tests look at. */
    @org.junit.Before
    fun noTip() {
        com.reau.app.service.PodHintStore.open(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext).turnOff()
    }

    @After
    fun tearDown() {
        scenario?.close()
        // The phone's own turn is given back to the sensor.
        instrumentation.uiAutomation.executeShellCommand("settings put system accelerometer_rotation 1").close()
    }

    private fun open(position: PodOrientation) {
        PodScreenHostActivity.left = 0
        val intent = Intent(instrumentation.targetContext, PodScreenHostActivity::class.java).putExtra(PodScreenHostActivity.DEGREES, position.degrees)
        scenario = ActivityScenario.launch(intent)
        // The screen locks the activity in the position; wait for the system to turn the display there.
        val until = SystemClock.elapsedRealtime() + 6_000
        var rotation = -1
        while (SystemClock.elapsedRealtime() < until) {
            scenario!!.onActivity { rotation = it.display?.rotation ?: -1 }
            if (rotation == position.displayRotation) break
            Thread.sleep(100)
        }
        if (position == PodOrientation.DEG_180) {
            // Most phones do not turn upside down (the system's own setting): the display stays upright and the bar goes where the phone's top really is, which the test finds the way a rider does.
            Thread.sleep(PodOrientation.IGNORED_MS + 600)
        } else {
            assertEquals("the system turned the display to $position", position.displayRotation, rotation)
            Thread.sleep(PodOrientation.SETTLE_MS + 400)
        }
        compose.waitForIdle()
    }

    private fun centreOf(tag: String): Pair<Float, Float> {
        val b = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow
        return b.center.x to b.center.y
    }

    /** A finger down and up at ([x], [y]) through the system's input, like a real one. */
    private fun tap(x: Float, y: Float) {
        val ui = instrumentation.uiAutomation
        val down = SystemClock.uptimeMillis()
        for ((action, at) in listOf(MotionEvent.ACTION_DOWN to down, MotionEvent.ACTION_UP to down + 80)) {
            val event = MotionEvent.obtain(down, at, action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            ui.injectInputEvent(event, true)
            event.recycle()
            Thread.sleep(80)
        }
        compose.waitForIdle()
    }

    private fun back() {
        val ui = instrumentation.uiAutomation
        val now = SystemClock.uptimeMillis()
        ui.injectInputEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0), true)
        ui.injectInputEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0), true)
        compose.waitForIdle()
    }

    /** The input windows of the phone now, one line each (what `dumpsys input` says), for the ones that are REau's. */
    private fun inputWindows(): String {
        val pipe = instrumentation.uiAutomation.executeShellCommand("dumpsys input")
        return java.io.FileInputStream(pipe.fileDescriptor).bufferedReader().readText()
    }

    private fun check(position: PodOrientation) {
        open(position)
        compose.onNodeWithTag("pod_screen_bar").assertIsDisplayed()
        // The activity draws into the cutout of a short edge while the screen is open, so the system has no letterbox of its own over the bar's side.
        var mode = -1
        scenario!!.onActivity { mode = it.window.attributes.layoutInDisplayCutoutMode }
        assertEquals("the activity's cutout mode in $position", ACTIVITY_CUTOUT_WHILE_OPEN, mode)
        // The bar is at the edge of the phone's top as the display REALLY is: with a position the system ignored (an upside-down one on most phones) that is the real rotation's edge, not the asked one's.
        var real = -1
        scenario!!.onActivity { real = readRotation(it.window.decorView) ?: -1 }
        val expected = PodOrientation.barEdgeFor(position, real)
        val screen = compose.onNodeWithTag("pod_screen").fetchSemanticsNode().boundsInWindow
        val bar = compose.onNodeWithTag("pod_screen_bar").fetchSemanticsNode().boundsInWindow
        val at = when (expected) {
            PodOrientation.BarEdge.TOP -> bar.top < screen.top + 4f
            PodOrientation.BarEdge.BOTTOM -> bar.bottom > screen.bottom - 4f
            PodOrientation.BarEdge.LEFT -> bar.left < screen.left + 4f
            PodOrientation.BarEdge.RIGHT -> bar.right > screen.right - 4f
        }
        assertTrue("the bar is at the $expected edge for rotation $real asked $position: bar $bar in $screen", at)
        val letterbox = LetterboxDump.linesOfReadable(inputWindows(), instrumentation.targetContext.packageName)
        assertTrue("no letterbox window of REau over the screen in $position: ${letterbox.take(2)}", letterbox.isEmpty())
        // The "?" opens the help.
        val help = centreOf("pod_screen_help")
        tap(help.first, help.second)
        compose.onNodeWithTag("help_sheet").assertIsDisplayed()
        back()
        compose.waitForIdle()
        // The system's Back asks.
        back()
        compose.onNodeWithTag("pod_screen_back_question").assertIsDisplayed()
        // The question is a dialog, a window of its own: the finger goes where its button is on the SCREEN, not in the dialog's window.
        compose.onNodeWithTag("pod_screen_back_no").fetchSemanticsNode().let { tap(it.positionOnScreen.x + it.size.width / 2f, it.positionOnScreen.y + it.size.height / 2f) }
        compose.onNodeWithTag("pod_screen_back_question").assertDoesNotExist()
        // The arrow leaves at once.
        val arrow = centreOf("pod_screen_back")
        tap(arrow.first, arrow.second)
        assertTrue("the arrow of the bar left the screen in $position", PodScreenHostActivity.left >= 1)
    }

    @Test fun uprightTheBarAnswers() = check(PodOrientation.DEG_0)

    @Test fun upsideDownTheBarAnswers() = check(PodOrientation.DEG_180)

    @Test fun onItsSideToTheLeftTheBarAnswers() = check(PodOrientation.DEG_90)

    @Test fun onItsSideToTheRightTheBarAnswers() = check(PodOrientation.DEG_270)
}
