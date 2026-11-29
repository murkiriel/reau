package com.reau.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The lock screen going into and out of the pocket's plan B, and then destroyed with its activity (28/11/2026). On the emulator the light sensor reads 0 lux, so the
 * plan B went in 5 s after every lock; the screen's content then returned half way (`return@REauTheme`), and the destruction of the activity threw
 * `ArrayIndexOutOfBoundsException` from the composition's dispose (SlotWriter.moveSlotGapTo), taking the whole run of the instrumented tests down. Each state is
 * composed, more than once, and the rule destroys the activity at the end: a broken slot table shows there.
 */
@RunWith(AndroidJUnit4::class)
class LockScreenComposeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var mode: ScreenLockMode

    private fun show() {
        compose.runOnUiThread { mode = ScreenLockMode(compose.activity, KeepScreenOn(compose.activity)) }
        compose.setContent { ScreenLockScreen(mode) }
    }

    private fun dark(on: Boolean) {
        compose.runOnUiThread { mode.testOnlyPocketDark(on) }
        compose.waitForIdle()
    }

    @Test
    fun theLockScreenGoesIntoThePlanBAndOutOfItAndIsDestroyedWhole() {
        show()
        compose.onNodeWithTag("lock_thumb", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("lock_hint_power", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("lock_pocket_dark").assertDoesNotExist()
        repeat(3) {
            dark(true)
            compose.onNodeWithTag("lock_pocket_dark").assertIsDisplayed()
            compose.onNodeWithTag("lock_thumb", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("lock_hint_power", useUnmergedTree = true).assertDoesNotExist()
            dark(false)
            compose.onNodeWithTag("lock_thumb", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithTag("lock_pocket_dark").assertDoesNotExist()
        }
    }

    @Test
    fun destroyedInThePlanBTheCompositionGoesWithNoError() {
        show()
        dark(true)
        compose.onNodeWithTag("lock_pocket_dark").assertIsDisplayed()
        // The activity is destroyed in this state (the phone in the pocket as the projection ends): the dispose of the composition must not throw.
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.DESTROYED)
    }

    @Test
    fun recreatedInThePlanBAndOutOfItTheCompositionGoesWithNoError() {
        show()
        dark(true)
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
    }

    @Test
    fun aLongSwipeAndATapOnThePlanBsBlackScreenAreTakenWithNoError() {
        // The mode is not active here (the swipe's way out needs it), so the screen stays black: what is tried is that the gesture's tracking and the swallowing of the
        // touches run in the composition with no error. The way out itself is in the unit tests (PocketDark, PocketSwipe).
        show()
        dark(true)
        compose.onNodeWithTag("lock_pocket_dark").performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithTag("lock_pocket_dark").performTouchInput { click() }
        compose.onNodeWithTag("lock_pocket_dark").assertIsDisplayed()
    }
}
