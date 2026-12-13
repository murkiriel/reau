package com.reau.app.video

import com.reau.app.aa.AaVideoSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Pod's full screen in the four positions of the phone (the owner's decision of 12/12/2026): the frame asked of Android Auto and its margin for each, the bar that covers the cutout, the density's
 * ceiling, the measured area, and the real size of the frame.
 */
class PodVideoPlanOrientationTest {
    /** A 1080x2400 phone of 6.7 inches with an 80 px bar. */
    private val phone = PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 0)

    @Test
    fun `upright positions ask for 720x1280 with the margin on the width, on its side positions for 1280x720 with it on the height`() {
        for (o in listOf(PodOrientation.DEG_0, PodOrientation.DEG_180)) {
            val plan = PodVideoPlan.plan(phone, orientation = o)
            assertEquals(o.toString(), AaVideoSize.PORTRAIT_720X1280, plan.size)
            assertEquals(AaMargins(124, 0), plan.margins)
            assertEquals(1080 to 2320, plan.areaW to plan.areaH)
        }
        for (o in listOf(PodOrientation.DEG_90, PodOrientation.DEG_270)) {
            val plan = PodVideoPlan.plan(phone, orientation = o)
            assertEquals(o.toString(), AaVideoSize.LANDSCAPE_1280X720, plan.size)
            assertEquals("the margin is on the height: $o", AaMargins(0, 124), plan.margins)
            assertEquals(2320 to 1080, plan.areaW to plan.areaH)
            assertEquals(RectPx(0, 62, 1280, 596), plan.content)
        }
    }

    @Test
    fun `the rider's own 1080 picks the larger size of the position`() {
        assertEquals(AaVideoSize.PORTRAIT_1080X1920, PodVideoPlan.plan(phone, resolution = 1080, orientation = PodOrientation.DEG_180).size)
        assertEquals(AaVideoSize.LANDSCAPE_1920X1080, PodVideoPlan.plan(phone, resolution = 1080, orientation = PodOrientation.DEG_270).size)
        assertEquals(AaVideoSize.LANDSCAPE_1280X720, PodVideoPlan.chooseSize(480, landscape = true, resolution = 720, decoder = PodDecoderLimits.CAPABLE).size)
    }

    @Test
    fun `the default position is upright and the plan of before`() {
        assertEquals(PodOrientation.DEG_0, PodOrientation.DEFAULT)
        assertEquals(PodVideoPlan.plan(phone), PodVideoPlan.plan(phone, orientation = PodOrientation.DEG_0))
        assertEquals(PodOrientation.DEG_0, PodOrientation.ofDegrees(360))
        assertEquals(PodOrientation.DEG_0, PodOrientation.ofDegrees(45))
        assertEquals(PodOrientation.entries, listOf(0, 90, 180, 270).map { PodOrientation.ofDegrees(it) })
    }

    @Test
    fun `each position is locked with its own requested orientation and shows its own rotation, the bar at the edge of the phone's top`() {
        assertEquals(listOf(1, 0, 9, 8), PodOrientation.entries.map { it.activityOrientation })
        assertEquals(listOf(0, 1, 2, 3), PodOrientation.entries.map { it.displayRotation })
        assertEquals(
            listOf(PodOrientation.BarEdge.TOP, PodOrientation.BarEdge.LEFT, PodOrientation.BarEdge.BOTTOM, PodOrientation.BarEdge.RIGHT),
            PodOrientation.entries.map { it.barEdge },
        )
        assertEquals(listOf(false, true, false, true), PodOrientation.entries.map { it.landscape })
        assertEquals(listOf(false, true, false, true), PodOrientation.entries.map { it.barVertical })
    }

    @Test
    fun `the bar covers the cutout - the area loses the thicker of the two, not their sum`() {
        val notch = PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 90)
        assertEquals(90, PodVideoPlan.barThickness(notch))
        assertEquals(80, PodVideoPlan.barThickness(phone))
        assertEquals(2310, PodVideoPlan.plan(notch).areaH)
        assertEquals(2310, PodVideoPlan.plan(notch, orientation = PodOrientation.DEG_90).areaW)
        assertEquals("a cutout shallower than the bar costs nothing more", 2320, PodVideoPlan.plan(PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 60)).areaH)
        assertEquals(90, PodVideoPlan.plan(notch).barPx)
    }

    @Test
    fun `the density's ceiling is 190 upright and 240 on its side`() {
        assertEquals(190, PodVideoPlan.maxDensityFor(AaVideoSize.PORTRAIT_720X1280))
        assertEquals(190, PodVideoPlan.maxDensityFor(AaVideoSize.PORTRAIT_1080X1920))
        assertEquals(240, PodVideoPlan.maxDensityFor(AaVideoSize.LANDSCAPE_1280X720))
        assertEquals(240, PodVideoPlan.maxDensityFor(AaVideoSize.LANDSCAPE_1920X1080))
        // 1280x720: diagonal 1468.6 px; 6.7 inches gives 241, held to 240; 7 inches gives 230.8 -> 231; 15 inches 107.7, raised to 110.
        assertEquals(240, PodVideoPlan.densityFor(AaVideoSize.LANDSCAPE_1280X720, 6.7))
        assertEquals(231, PodVideoPlan.densityFor(AaVideoSize.LANDSCAPE_1280X720, 7.0))
        assertEquals(110, PodVideoPlan.densityFor(AaVideoSize.LANDSCAPE_1280X720, 15.0))
        assertEquals(190, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_720X1280, 6.7))
        assertEquals(240, PodVideoPlan.plan(phone, orientation = PodOrientation.DEG_270).density)
        assertEquals("upright 720: lowered to keep 730 dp of usable width", 130, PodVideoPlan.plan(phone, orientation = PodOrientation.DEG_180).density)
        assertEquals(190, PodVideoPlan.plan(phone, resolution = 1080, orientation = PodOrientation.DEG_180).density)
        assertEquals("the rider's own density is not held to the ceiling", 250, PodVideoPlan.plan(phone, chosenDensity = 250, orientation = PodOrientation.DEG_90).density)
    }

    @Test
    fun `the area measured on the surface replaces the computed one when it is plausible, and only then`() {
        val plan = PodVideoPlan.plan(phone, measured = 1080 to 2200)
        assertEquals(1080 to 2200, plan.areaW to plan.areaH)
        assertEquals(AaMargins.forAspect(720, 1280, 1080, 2200), plan.margins)
        assertEquals(PodVideoPlan.plan(phone), PodVideoPlan.plan(phone, measured = null))
        assertNull(PodVideoPlan.plausibleMeasured(1080, 2320, 1080, 1000))
        assertNull(PodVideoPlan.plausibleMeasured(1080, 2320, 2320, 1080))
        assertNull(PodVideoPlan.plausibleMeasured(1080, 2320, 0, 2320))
        assertEquals(756 to 1624, PodVideoPlan.plausibleMeasured(1080, 2320, 756, 1624))
        assertNull(PodVideoPlan.plausibleMeasured(1080, 2320, 755, 1624))
        assertEquals(1404 to 3016, PodVideoPlan.plausibleMeasured(1080, 2320, 1404, 3016))
        assertNull(PodVideoPlan.plausibleMeasured(1080, 2320, 1405, 3016))
        assertEquals("the measure is of the position's own area: on its side the width is the long one", 2200 to 1080, PodVideoPlan.plan(phone, orientation = PodOrientation.DEG_90, measured = 2200 to 1080).let { it.areaW to it.areaH })
    }

    @Test
    fun `the real size of the frame moves the usable rectangle with it, and the size asked brings the plan back`() {
        val plan = PodVideoPlan.plan(phone, resolution = 720)
        assertEquals(RectPx(62, 0, 596, 1280), plan.content)
        assertEquals(720 to 1280, plan.frameW to plan.frameH)
        val seen = plan.withSeen(1080, 1920)
        assertEquals(1080 to 1920, seen.frameW to seen.frameH)
        assertEquals("the margin is scaled with the picture", RectPx(93, 0, 894, 1920), seen.content)
        assertEquals(plan, seen.withSeen(720, 1280))
        assertEquals(plan.content, plan.withSeen(720, 1280).content)
        assertFalse(plan.logLine().isEmpty())
        assertTrue("the log says the position", "(0 degrees; chosen: 720)" in plan.logLine())
    }

    @Test
    fun `the plan B is the dash's frame with no margin, whatever was seen`() {
        val b = PodVideoPlan.landscapeFallback(PodVideoPlan.plan(phone).withSeen(1080, 1920), 180)
        assertEquals(AaVideoSize.LANDSCAPE_800X480, b.size)
        assertEquals(RectPx(0, 0, 800, 480), b.content)
        assertEquals(800 to 480, b.frameW to b.frameH)
        assertTrue(b.size.dash)
        assertFalse(AaVideoSize.LANDSCAPE_1280X720.dash)
    }

    @Test
    fun `the bar goes where the phone's top really is - the display's rotation, not the position asked`() {
        for (asked in PodOrientation.entries) {
            for (real in PodOrientation.entries) {
                assertEquals("asked ${asked.degrees}, real ${real.degrees}", real.barEdge, PodOrientation.barEdgeFor(asked, real.displayRotation))
            }
            assertEquals("no reading: the asked one's", asked.barEdge, PodOrientation.barEdgeFor(asked, null))
            assertEquals("a rotation that is none of the four: the asked one's", asked.barEdge, PodOrientation.barEdgeFor(asked, 7))
        }
        // The maker ignored 180 degrees and the display stays at rotation 0: the bar is at the top.
        assertEquals(PodOrientation.BarEdge.TOP, PodOrientation.barEdgeFor(PodOrientation.DEG_180, 0))
        assertTrue(PodOrientation.BarEdge.LEFT.vertical && PodOrientation.BarEdge.RIGHT.vertical)
        assertFalse(PodOrientation.BarEdge.TOP.vertical || PodOrientation.BarEdge.BOTTOM.vertical)
    }

    @Test
    fun `the orientation goes back to one fixed value, the manifest's unspecified, never to what was read`() {
        assertEquals(-1, PodOrientation.RESTORED)
        assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, PodOrientation.RESTORED)
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        val activity = manifest.substringAfter("android:name=\".MainActivity\"").substringBefore("</activity>")
        assertFalse("REau's activity has no fixed orientation of its own", "screenOrientation" in activity)
    }

    @Test
    fun `the announced frame's usable rectangle does not move with the frame that really arrives`() {
        val plan = PodVideoPlan.plan(phone)
        val seen = plan.withSeen(1080, 1920)
        assertEquals(RectPx(62, 0, 596, 1280), seen.touchContent)
        assertEquals(plan.touchContent, seen.touchContent)
        assertEquals(RectPx(93, 0, 894, 1920), seen.content)
        val b = PodVideoPlan.landscapeFallback(seen, 180)
        assertEquals(RectPx(0, 0, 800, 480), b.touchContent)
    }

    @Test
    fun `the bar's edge goes from the one asked to the real one only when the display's rotation has stood still on another`() {
        val settle = PodOrientation.SETTLE_MS
        val ignored = PodOrientation.IGNORED_MS
        for (asked in PodOrientation.entries) {
            // The display shows the asked rotation, or none is known: the edge is the asked one's whatever the clocks say.
            assertEquals(asked.barEdge, PodOrientation.barEdgeNow(asked, asked.displayRotation, 99_999L, 99_999L))
            assertEquals(asked.barEdge, PodOrientation.barEdgeNow(asked, null, 99_999L, 99_999L))
            assertEquals(null, PodOrientation.barEdgeWaitMs(asked, asked.displayRotation, 0L, null))
            assertEquals(null, PodOrientation.barEdgeWaitMs(asked, null, 0L, null))
        }
        // One that ignored 180 degrees: the display stays at rotation 0 with no change since the request. The edge is the asked one's (the bottom) until IGNORED_MS, then the real one (the top), once.
        assertEquals(PodOrientation.BarEdge.BOTTOM, PodOrientation.barEdgeNow(PodOrientation.DEG_180, 0, ignored - 1, null))
        assertEquals(PodOrientation.BarEdge.TOP, PodOrientation.barEdgeNow(PodOrientation.DEG_180, 0, ignored, null))
        assertEquals(1L, PodOrientation.barEdgeWaitMs(PodOrientation.DEG_180, 0, ignored - 1, null))
        assertEquals(null, PodOrientation.barEdgeWaitMs(PodOrientation.DEG_180, 0, ignored, null))
        // A turn that moved (a change was seen) to a rotation that is not the asked one is believed SETTLE_MS after the last change, whatever the time since the request.
        assertEquals(PodOrientation.BarEdge.BOTTOM, PodOrientation.barEdgeNow(PodOrientation.DEG_180, 1, 50_000L, settle - 1))
        assertEquals(PodOrientation.BarEdge.LEFT, PodOrientation.barEdgeNow(PodOrientation.DEG_180, 1, 50_000L, settle))
        assertEquals(settle - 100, PodOrientation.barEdgeWaitMs(PodOrientation.DEG_180, 1, 50_000L, 100L))
        // A slow turn that gets to the asked rotation never leaves the asked edge: no jump to the old one and back.
        assertEquals(PodOrientation.BarEdge.BOTTOM, PodOrientation.barEdgeNow(PodOrientation.DEG_180, 2, 4_000L, 3_900L))
        assertEquals("a rotation that is none of the four is not believed", PodOrientation.BarEdge.BOTTOM, PodOrientation.barEdgeNow(PodOrientation.DEG_180, 7, 99_999L, 99_999L))
        assertEquals(1_200L, PodOrientation.SETTLE_MS)
        assertEquals(3_000L, PodOrientation.IGNORED_MS)
    }
}
