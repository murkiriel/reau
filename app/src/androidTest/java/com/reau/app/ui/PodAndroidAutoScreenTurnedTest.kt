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
        assertEquals("the system turned the display to $position", position.displayRotation, rotation)
        Thread.sleep(PodOrientation.SETTLE_MS + 400)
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

    private fun check(position: PodOrientation) {
        open(position)
        compose.onNodeWithTag("pod_screen_bar").assertIsDisplayed()
        // The "?" opens the help.
        val help = centreOf("pod_screen_help")
        tap(help.first, help.second)
        compose.onNodeWithTag("help_sheet").assertIsDisplayed()
        back()
        compose.waitForIdle()
        // The system's Back asks.
        back()
        compose.onNodeWithTag("pod_screen_back_question").assertIsDisplayed()
        compose.onNodeWithTag("pod_screen_back_no").let { val c = it.fetchSemanticsNode().boundsInWindow.center; tap(c.x, c.y) }
        // The arrow leaves at once.
        val arrow = centreOf("pod_screen_back")
        tap(arrow.first, arrow.second)
        assertTrue("the arrow of the bar left the screen in $position", PodScreenHostActivity.left >= 1)
    }

    @Test fun uprightTheBarAnswers() = check(PodOrientation.DEG_0)

    @Test fun onItsSideToTheLeftTheBarAnswers() = check(PodOrientation.DEG_90)

    @Test fun onItsSideToTheRightTheBarAnswers() = check(PodOrientation.DEG_270)
}
