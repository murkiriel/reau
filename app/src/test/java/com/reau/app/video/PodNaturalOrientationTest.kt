package com.reau.app.video

import android.content.pm.ActivityInfo
import android.view.Surface
import com.reau.app.ui.PodRotationGuard
import com.reau.app.video.PodOrientation.BarEdge
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PodNaturalOrientationTest {
    private val rotations = listOf(Surface.ROTATION_0, Surface.ROTATION_90, Surface.ROTATION_180, Surface.ROTATION_270)

    private fun edge(asked: PodOrientation, rotation: Int, naturalLandscape: Boolean) =
        PodOrientation.barEdgeNow(asked, PodOrientation.phoneRotation(rotation, naturalLandscape), 99_999L, 99_999L)

    @Test
    fun aPhoneIsExactlyAsBeforeInTheFourRotations() {
        // shown on its side at each rotation of a naturally upright display
        val shown = listOf(false, true, false, true)
        val edges = listOf(BarEdge.TOP, BarEdge.LEFT, BarEdge.BOTTOM, BarEdge.RIGHT)
        for (r in rotations) {
            assertFalse("rotation $r", PodRotationGuard.naturalLandscapeOf(shown[r], r))
            assertEquals(r, PodOrientation.phoneRotation(r, false))
            for (asked in PodOrientation.entries) assertEquals("asked ${asked.degrees}, rotation $r", edges[r], edge(asked, r, false))
        }
    }

    @Test
    fun aDisplayNaturallyOnItsSideIsReadByItsShapeAndRotation() {
        val shown = listOf(true, false, true, false)
        for (r in rotations) assertTrue("rotation $r", PodRotationGuard.naturalLandscapeOf(shown[r], r))
        // Upright is rotation 270 there, on its side 0, upside down 90, the other side 180: the system obeying, the bar is where the position asks.
        val obeyed = mapOf(PodOrientation.DEG_0 to 3, PodOrientation.DEG_90 to 0, PodOrientation.DEG_180 to 1, PodOrientation.DEG_270 to 2)
        for ((asked, r) in obeyed) {
            assertEquals("asked ${asked.degrees}", asked.barEdge, edge(asked, r, true))
            assertEquals(asked.landscape, shown[r])
        }
        // Ignored: a row on an upright screen and a column on one on its side, as the screen really is.
        for (r in rotations) assertEquals("rotation $r", !shown[r], !edge(PodOrientation.DEG_0, r, true).vertical)
    }

    @Test
    fun withNothingReadItIsAPhone() {
        assertFalse(PodRotationGuard.naturalLandscapeOf(null, Surface.ROTATION_0))
        assertFalse(PodRotationGuard.naturalLandscapeOf(true, null))
        assertEquals(null, PodOrientation.phoneRotation(null, true))
        assertEquals(7, PodOrientation.phoneRotation(7, true))
    }

    @Test
    fun closingHoldsTheOldRotationByTheNaturalPositionToo() {
        val saved = PodOrientation.saved(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, Surface.ROTATION_0)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, PodOrientation.restorePlan(saved, Surface.ROTATION_270, naturalLandscape = true).hold)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, PodOrientation.restorePlan(saved, Surface.ROTATION_270).hold)
    }

    @Test
    fun theScreenAndTheRestoreReadTheNaturalPosition() {
        val window = File("src/main/java/com/reau/app/ui/PodScreenWindow.kt").readText()
        val shape = File("src/main/java/com/reau/app/ui/PodDisplayShape.kt").readText()
        assertTrue("val seen = PodOrientation.phoneRotation(rotation, natural)" in window)
        assertTrue("PodRotationGuard.naturalLandscapeOf(readLandscape(view), readRotation(view))" in shape)
        val restorer = File("src/main/java/com/reau/app/ui/PodOrientationRestorer.kt").readText()
        assertTrue("override val naturalLandscape: Boolean get() = readNaturalLandscape(activity.window.decorView)" in restorer)
        assertTrue("host.rotation(), host.naturalLandscape)" in restorer)
    }
}
