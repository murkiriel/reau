package com.reau.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.aa.PodTouch
import com.reau.app.video.PhonePreview
import com.reau.app.video.PodOrientation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Tripper Pod's full screen on a device or an emulator: the thin bar with the back arrow and the "?" and nothing of the dash's tools, the system's Back that asks "Back to REau?", the bar's
 * arrow that leaves at once, the window held in the chosen position and given back, the screen kept lit, and a finger on the picture reaching the pod's picture.
 */
@RunWith(AndroidJUnit4::class)
class PodAndroidAutoScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var left = 0
    private var open by mutableStateOf(true)
    private var cutoutBefore = -1
    private var phase by mutableStateOf(0)
    private val fingers = mutableListOf<PodTouch>()
    private val listener: (PodTouch, PhonePreview.Shown?) -> Unit = { t, _ -> fingers += t }

    /** The keyboard tip has its own test; here it is turned off so it never lies over the picture these tests look at. */
    @org.junit.Before
    fun noTip() {
        com.reau.app.service.PodHintStore.open(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext).turnOff()
    }

    @After
    fun tearDown() {
        PhonePreview.detachFingers(listener)
        PhonePreview.hide()
    }

    private fun show(orientation: PodOrientation = PodOrientation.DEG_0) {
        compose.setContent { if (open) PodAndroidAutoScreen(onBack = { left++ }, chosen = orientation) }
    }

    @Test
    fun thereIsOnlyTheThinBarAndThePicture() {
        show()
        compose.onNodeWithTag("pod_screen_bar").assertIsDisplayed()
        compose.onNodeWithTag("pod_screen_back").assertIsDisplayed()
        compose.onNodeWithTag("pod_screen_help").assertIsDisplayed()
        compose.onNodeWithTag("pod_screen_picture").assertIsDisplayed()
        for (gone in listOf("aa_screen_title", "aa_screen_mask_switch", "aa_screen_mask", "fit_tab_nav", "aa_screen_view_only")) compose.onNodeWithTag(gone).assertDoesNotExist()
        val bar = compose.onNodeWithTag("pod_screen_bar").fetchSemanticsNode().boundsInRoot
        val picture = compose.onNodeWithTag("pod_screen_picture").fetchSemanticsNode().boundsInRoot
        assertTrue("the bar is thin: ${bar.height} px", bar.height < picture.height / 8)
        assertEquals("the picture starts where the bar ends", bar.bottom, picture.top, 1f)
    }

    @Test
    fun thePictureReachesTheEdgesOfTheWholeScreenFromTheFirstOpening() {
        val why = "SKIPPED: the display's own size is read with WindowManager.maximumWindowMetrics, Android 11's"
        assumeTrue(why, android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R)
        show()
        compose.onNodeWithTag("pod_screen_picture").assertIsDisplayed()
        // Not after a relayout, not after a wait: the system's bars are out of the window and the picture is the whole window less the thin bar.
        val window = compose.onNodeWithTag("pod_screen").fetchSemanticsNode().boundsInRoot
        val bar = compose.onNodeWithTag("pod_screen_bar").fetchSemanticsNode().boundsInRoot
        val picture = compose.onNodeWithTag("pod_screen_picture").fetchSemanticsNode().boundsInRoot
        val real = compose.activity.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
        android.util.Log.i("PodDetalhes", "window $window bar $bar picture $picture real $real")
        assertEquals("the window is the whole display", real.height().toFloat(), window.height, 1f)
        assertEquals("the picture reaches the bottom edge", window.bottom, picture.bottom, 1f)
        assertEquals("and the side edges", window.width, picture.width, 1f)
        assertEquals(bar.bottom, picture.top, 1f)
    }

    @Test
    fun theBarAndThePictureStayWhereTheyAreWhenTheWaitForTheRotationIsOver() {
        show()
        compose.onNodeWithTag("pod_screen_bar").assertIsDisplayed()
        val bar = compose.onNodeWithTag("pod_screen_bar").fetchSemanticsNode().boundsInRoot
        val picture = compose.onNodeWithTag("pod_screen_picture").fetchSemanticsNode().boundsInRoot
        Thread.sleep(PodOrientation.SETTLE_MS + 600)
        compose.waitForIdle()
        // The phone is already in the asked position: the edge does not change after the wait and the picture's view is not made again.
        assertEquals(bar, compose.onNodeWithTag("pod_screen_bar").fetchSemanticsNode().boundsInRoot)
        assertEquals(picture, compose.onNodeWithTag("pod_screen_picture").fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun theBarsArrowLeavesAtOnceAndTheSystemsBackOnlyAsks() {
        show()
        compose.onNodeWithTag("pod_screen_back_question").assertDoesNotExist()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        compose.onNodeWithTag("pod_screen_back_question").assertIsDisplayed()
        assertEquals(0, left)
        compose.onNodeWithTag("pod_screen_back_no").performClick()
        compose.onNodeWithTag("pod_screen_back_question").assertDoesNotExist()
        assertEquals(0, left)
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        compose.onNodeWithTag("pod_screen_back_yes").performClick()
        assertEquals(1, left)
        compose.onNodeWithTag("pod_screen_back").performClick()
        assertEquals("the arrow leaves with no question", 2, left)
    }

    @Test
    fun theWindowIsHeldInTheChosenPositionAndGoesBackToTheFixedValueWhenTheScreenCloses() {
        // The upright position, which the phone is already in: a test activity that does not handle the turn would be rebuilt by another one (the app's own activity handles it; the turn is for the phone test).
        // The activity is locked upright BEFORE the screen opens, as after a process that died with the screen open: what closes the screen puts back the fixed value, not what it found.
        compose.activityRule.scenario.onActivity {
            it.requestedOrientation = PodOrientation.DEG_0.activityOrientation
            cutoutBefore = it.window.attributes.layoutInDisplayCutoutMode
        }
        show(PodOrientation.DEG_0)
        compose.waitForIdle()
        compose.activityRule.scenario.onActivity {
            assertEquals(PodOrientation.DEG_0.activityOrientation, it.requestedOrientation)
            assertEquals("the activity draws into the cutout of a short edge while the screen is open", ACTIVITY_CUTOUT_WHILE_OPEN, it.window.attributes.layoutInDisplayCutoutMode)
        }
        open = false
        compose.waitForIdle()
        compose.activityRule.scenario.onActivity {
            assertEquals("the fixed value, not the lock it found", PodOrientation.RESTORED, it.requestedOrientation)
            assertEquals("and the cutout mode the one it had on the way in", cutoutBefore, it.window.attributes.layoutInDisplayCutoutMode)
        }
    }

    @Test
    fun anUprightScreenOverTheActivityLetsGoOfTheLockAndItIsAskedAgainWhenItGoesAway() {
        // The upright position (the phone is already in it: a test activity that does not handle the turn would be rebuilt by another one).
        show(PodOrientation.DEG_0)
        compose.waitForIdle()
        lateinit var first: androidx.activity.ComponentActivity
        compose.activityRule.scenario.onActivity { first = it }
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        fun requested(): Int { var r = Int.MIN_VALUE; instrumentation.runOnMainSync { r = first.requestedOrientation }; return r }
        fun waitFor(what: String, ok: () -> Boolean) {
            val end = System.currentTimeMillis() + 8_000
            while (System.currentTimeMillis() < end && !ok()) Thread.sleep(100)
            assertTrue(what, ok())
        }
        assertEquals("held while REau is in front", PodOrientation.DEG_0.activityOrientation, requested())
        // Another screen over REau, in its own task as Android Auto's keyboard of the phone is: the lock is let go while it is in front...
        var other: android.app.Activity? = null
        val monitor = instrumentation.addMonitor(ComponentActivity::class.java.name, null, false)
        instrumentation.runOnMainSync { first.startActivity(android.content.Intent(first, ComponentActivity::class.java)) }
        other = monitor.waitForActivityWithTimeout(8_000)
        assertTrue("the other screen came up", other != null)
        waitFor("the lock is let go while another screen is in front") { requested() == PodOrientation.RESTORED }
        // ...and asked again when it goes away.
        instrumentation.runOnMainSync { other?.finish() }
        waitFor("the lock is asked again when REau is back in front") { requested() == PodOrientation.DEG_0.activityOrientation }
        compose.waitForIdle()
        compose.onNodeWithTag("pod_screen_picture").assertIsDisplayed()
    }

    @Test
    fun aFingerOnThePictureReachesThePodsPictureAndTheScreenLeavingTakesItBack() {
        PhonePreview.attachFingers(listener)
        show()
        compose.waitForIdle()
        val node = compose.onNodeWithTag("pod_screen_picture")
        node.performTouchInput { down(center) }
        compose.waitForIdle()
        assertTrue("the first finger went down: $fingers", fingers.any { it.action == PodTouch.Action.DOWN && it.pointers.size == 1 })
        open = false
        compose.waitForIdle()
        assertTrue("a cancel of the fingers when the screen is gone", fingers.last().action == PodTouch.Action.CANCEL)
    }

    @Test
    fun leavingTheScreenLeavesTheTopOfTheOtherScreensAsItWas() {
        // A screen that places itself by the status bar's inset, as REau's own do: its top before the Pod's screen, and after it closed.
        compose.setContent {
            if (phase == 1) {
                PodAndroidAutoScreen(onBack = {}, chosen = PodOrientation.DEG_0)
            } else {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                    androidx.compose.foundation.layout.Box(
                        androidx.compose.ui.Modifier.statusBarsPadding().size(10.dp).testTag("probe"),
                    )
                }
            }
        }
        compose.waitForIdle()
        val before = compose.onNodeWithTag("probe").fetchSemanticsNode().boundsInWindow.top
        phase = 1
        compose.waitForIdle()
        compose.onNodeWithTag("pod_screen_bar").assertIsDisplayed()
        Thread.sleep(1_500)
        phase = 2
        compose.waitForIdle()
        Thread.sleep(1_500)
        compose.waitForIdle()
        val after = compose.onNodeWithTag("probe").fetchSemanticsNode().boundsInWindow.top
        assertEquals("the inset at the top is the same after the screen closed (a band over every screen otherwise)", before, after, 0.5f)
    }

    @Test
    fun theActivityGetsBackTheCutoutModeItHadWhateverItWas() {
        // A mode other than the default on the way in: it is that one that comes back, not a fixed one.
        compose.activityRule.scenario.onActivity {
            it.window.attributes = it.window.attributes.also { a -> a.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER }
        }
        show(PodOrientation.DEG_0)
        compose.waitForIdle()
        compose.activityRule.scenario.onActivity { assertEquals(ACTIVITY_CUTOUT_WHILE_OPEN, it.window.attributes.layoutInDisplayCutoutMode) }
        open = false
        compose.waitForIdle()
        compose.activityRule.scenario.onActivity {
            assertEquals(android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER, it.window.attributes.layoutInDisplayCutoutMode)
        }
    }
}
