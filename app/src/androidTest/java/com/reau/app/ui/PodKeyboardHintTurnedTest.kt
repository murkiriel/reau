package com.reau.app.ui

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.debug.PodScreenHostActivity
import com.reau.app.service.PodHintStore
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
 * The keyboard tip of the Tripper Pod's full screen in each position of the phone: the card is on the picture, at its top (where Android Auto's keyboard never is), beside the bar and never over it, with the bar
 * at whatever edge the display really puts it (an upside-down position the system ignores leaves the display upright, and the bar at the edge of the phone's real top).
 */
@RunWith(AndroidJUnit4::class)
class PodKeyboardHintTurnedTest {
    @get:Rule val compose = createEmptyComposeRule()
    private var scenario: ActivityScenario<PodScreenHostActivity>? = null
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext

    @Before
    fun fresh() {
        context.applicationContext.getSharedPreferences("pod_hint", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        scenario?.close()
        PodHintStore.open(context).turnOff()
        instrumentation.uiAutomation.executeShellCommand("settings put system accelerometer_rotation 1").close()
    }

    private fun open(position: PodOrientation) {
        PodScreenHostActivity.left = 0
        val intent = Intent(context, PodScreenHostActivity::class.java).putExtra(PodScreenHostActivity.DEGREES, position.degrees)
        scenario = ActivityScenario.launch(intent)
        val until = SystemClock.elapsedRealtime() + 6_000
        var rotation = -1
        while (SystemClock.elapsedRealtime() < until) {
            scenario!!.onActivity { rotation = it.display?.rotation ?: -1 }
            if (rotation == position.displayRotation) break
            Thread.sleep(100)
        }
        // Most phones do not turn upside down: the display stays upright and the bar goes where the phone's top really is, after the wait for it.
        if (position == PodOrientation.DEG_180) Thread.sleep(PodOrientation.IGNORED_MS + 600) else Thread.sleep(PodOrientation.SETTLE_MS + 400)
        compose.waitForIdle()
    }

    private fun check(position: PodOrientation) {
        open(position)
        compose.onNodeWithTag("pod_keyboard_hint").assertIsDisplayed()
        val tip = compose.onNodeWithTag("pod_keyboard_hint").fetchSemanticsNode().boundsInWindow
        val bar = compose.onNodeWithTag("pod_screen_bar").fetchSemanticsNode().boundsInWindow
        val picture = compose.onNodeWithTag("pod_screen_picture").fetchSemanticsNode().boundsInWindow
        val screen = compose.onNodeWithTag("pod_screen").fetchSemanticsNode().boundsInWindow
        assertFalse("the card is not over the bar in $position: tip $tip bar $bar", tip.overlaps(bar))
        assertTrue("the card is on the picture in $position: tip $tip picture $picture", tip.left >= picture.left - 1f && tip.right <= picture.right + 1f && tip.top >= picture.top - 1f && tip.bottom <= picture.bottom + 1f)
        assertTrue("the card is in the top half of the picture, away from the keyboard, in $position: tip $tip picture $picture", tip.center.y < picture.center.y)
        // At the top centre of the picture, away from both top corners (Android Auto's gear and clock are there), whatever the edge of the bar.
        assertTrue("the card is centred on the picture in $position: tip $tip picture $picture", kotlin.math.abs(tip.center.x - picture.center.x) < 80f)
        assertTrue("the card is clear of the picture's top corners in $position: tip $tip picture $picture", tip.left > picture.left + 48f && tip.right < picture.right - 48f)
        assertTrue("the card is a card in $position: $tip of $screen", tip.height < minOf(screen.width, screen.height) / 4)
        // The picture is the same with the tip on and after it went.
        compose.onNodeWithTag("pod_keyboard_hint_ok").performClickNode()
        compose.onNodeWithTag("pod_keyboard_hint").assertDoesNotExist()
        assertEquals("the picture did not change when the tip went in $position", picture, compose.onNodeWithTag("pod_screen_picture").fetchSemanticsNode().boundsInWindow)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performClickNode() {
        performClick()
        compose.waitForIdle()
    }

    @Test fun upright() = check(PodOrientation.DEG_0)

    @Test fun upsideDown() = check(PodOrientation.DEG_180)

    @Test fun onItsSideToTheLeft() = check(PodOrientation.DEG_90)

    @Test fun onItsSideToTheRight() = check(PodOrientation.DEG_270)
}
