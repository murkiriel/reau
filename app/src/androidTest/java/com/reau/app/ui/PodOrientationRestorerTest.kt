package com.reau.app.ui

import android.content.pm.ActivityInfo
import android.view.Surface
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.MainActivity
import com.reau.app.video.PodOrientation
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The real activity (which handles the turn itself) locked on its side by the pod's full screen and given back: the display comes back upright by itself, with the request the activity had
 * ([PodOrientationRestorer]).
 */
@RunWith(AndroidJUnit4::class)
class PodOrientationRestorerTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun rotation(): Int? {
        var r: Int? = null
        compose.activityRule.scenario.onActivity { r = readRotation(it.window.decorView) }
        return r
    }

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < end && !ok()) Thread.sleep(100)
        assertEquals(what, true, ok())
    }

    @Test
    fun theActivityGoesBackUprightAndToItsOwnRequestAfterPosition90() {
        var saved: PodOrientation.Saved? = null
        compose.activityRule.scenario.onActivity {
            assertEquals("the activity asks nothing of its own", ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, it.requestedOrientation)
            saved = PodOrientationRestorer.engine.open(ActivityHost(it))
            it.requestedOrientation = PodOrientation.DEG_90.activityOrientation
        }
        assertEquals(PodOrientation.Saved(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0), saved)
        waitFor("the display is on its side") { rotation() == Surface.ROTATION_90 }
        compose.activityRule.scenario.onActivity { PodOrientationRestorer.engine.close(ActivityHost(it), saved) }
        waitFor("the display is upright again") { rotation() == Surface.ROTATION_0 }
        waitFor("and the activity asks what it asked before") {
            var r = Int.MIN_VALUE
            compose.activityRule.scenario.onActivity { r = it.requestedOrientation }
            r == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    @Test
    fun aScreenOpenedAgainBeforeTheHoldEndsKeepsTheFirstOnesValues() {
        var first: PodOrientation.Saved? = null
        var second: PodOrientation.Saved? = null
        compose.activityRule.scenario.onActivity {
            first = PodOrientationRestorer.engine.open(ActivityHost(it))
            it.requestedOrientation = PodOrientation.DEG_90.activityOrientation
        }
        waitFor("on its side") { rotation() == Surface.ROTATION_90 }
        compose.activityRule.scenario.onActivity {
            PodOrientationRestorer.engine.close(ActivityHost(it), first)
            second = PodOrientationRestorer.engine.open(ActivityHost(it))
            PodOrientationRestorer.engine.close(ActivityHost(it), second)
        }
        assertEquals(first, second)
        waitFor("upright") { rotation() == Surface.ROTATION_0 }
    }
}
