package com.reau.app.video

import android.content.pm.ActivityInfo
import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the activity's orientation does when the Pod's full screen closes: what it had on the way in is given back, and the display too (the home screen stayed on its side after position 90). */
class PodOrientationRestoreTest {
    private val unspecified = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

    @Test
    fun `the request found on the way in is kept, unspecified included`() {
        assertEquals(PodOrientation.Saved(unspecified, Surface.ROTATION_0), PodOrientation.saved(unspecified, Surface.ROTATION_0))
        assertEquals(PodOrientation.Saved(ActivityInfo.SCREEN_ORIENTATION_SENSOR, Surface.ROTATION_90), PodOrientation.saved(ActivityInfo.SCREEN_ORIENTATION_SENSOR, Surface.ROTATION_90))
        assertEquals(PodOrientation.Saved(unspecified, null), PodOrientation.saved(unspecified, null))
    }

    @Test
    fun `a lock of this screen's own found on the way in is not the activity's request - the fixed unspecified and the upright rotation instead`() {
        for (o in PodOrientation.entries) {
            assertTrue(o.toString(), PodOrientation.isOurLock(o.activityOrientation))
            assertEquals(o.toString(), PodOrientation.Saved(PodOrientation.RESTORED, Surface.ROTATION_0), PodOrientation.saved(o.activityOrientation, Surface.ROTATION_90))
        }
        assertFalse(PodOrientation.isOurLock(unspecified))
        assertFalse(PodOrientation.isOurLock(ActivityInfo.SCREEN_ORIENTATION_SENSOR))
        assertFalse(PodOrientation.isOurLock(ActivityInfo.SCREEN_ORIENTATION_USER))
    }

    @Test
    fun `position 90 from an upright home screen with the request unspecified - held upright until the display is back, then the request`() {
        val saved = PodOrientation.saved(unspecified, Surface.ROTATION_0)
        val plan = PodOrientation.restorePlan(saved, rotationNow = Surface.ROTATION_90)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, plan.hold)
        assertEquals(unspecified, plan.finally)
        assertFalse(PodOrientation.holdOver(saved, Surface.ROTATION_90, 100))
        assertTrue(PodOrientation.holdOver(saved, Surface.ROTATION_0, 100))
    }

    @Test
    fun `every position puts the display back at the rotation it had, whatever the request was`() {
        for (before in PodOrientation.entries) for (now in PodOrientation.entries) {
            val saved = PodOrientation.saved(unspecified, before.displayRotation)
            val plan = PodOrientation.restorePlan(saved, now.displayRotation)
            if (before == now) {
                assertNull("nothing turned: $before", plan.hold)
            } else {
                assertEquals("$now back to $before", before.activityOrientation, plan.hold)
            }
            assertEquals(unspecified, plan.finally)
        }
    }

    @Test
    fun `no hold when the display never left its rotation, when the rotation was not read, or when the request is itself the fixed one`() {
        assertNull(PodOrientation.restorePlan(PodOrientation.saved(unspecified, Surface.ROTATION_0), Surface.ROTATION_0).hold)
        assertNull(PodOrientation.restorePlan(PodOrientation.saved(unspecified, null), Surface.ROTATION_90).hold)
        assertNull("a rotation that is none of the four", PodOrientation.restorePlan(PodOrientation.saved(unspecified, 7), Surface.ROTATION_90).hold)
        val fixed = PodOrientation.Saved(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Surface.ROTATION_0)
        val plan = PodOrientation.restorePlan(fixed, Surface.ROTATION_90)
        assertNull(plan.hold)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, plan.finally)
    }

    @Test
    fun `the hold ends at the latest after its cap, even when the display never comes back`() {
        val saved = PodOrientation.saved(unspecified, Surface.ROTATION_0)
        assertFalse(PodOrientation.holdOver(saved, Surface.ROTATION_90, PodOrientation.HOLD_MAX_MS - 1))
        assertTrue(PodOrientation.holdOver(saved, Surface.ROTATION_90, PodOrientation.HOLD_MAX_MS))
        assertTrue(PodOrientation.holdOver(saved, null, PodOrientation.HOLD_MAX_MS))
        assertEquals(1_500L, PodOrientation.HOLD_MAX_MS)
    }

    @Test
    fun `a screen opened again before the hold ends takes the first one's saved values, so the hold's own lock is never kept`() {
        val first = PodOrientation.saved(unspecified, Surface.ROTATION_0)
        // The second opening reads the hold's own lock (portrait) and would keep it as the request; the restorer hands over the first's saved values instead (here the rule that makes a lock harmless).
        val second = PodOrientation.saved(PodOrientation.DEG_0.activityOrientation, Surface.ROTATION_90)
        assertEquals(first, second)
    }
}
