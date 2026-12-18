package com.reau.app.video

import com.reau.app.aa.AaVideoSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the Tripper Pod mode asks of Android Auto for the phone's screen: the upright size, the margins for the area under the bar, the anchor and the density
 * (the owner's decisions of 11/12/2026: 720x1280 by default, the density of the frame's diagonal over the phone's times 1.1, from 110 to 190).
 */
class PodVideoPlanTest {
    /** A phone of [w]×[h] pixels whose diagonal is [inches] (the same dots per inch on both axes), with [bar] pixels of bar and no cutout. */
    private fun phone(w: Int, h: Int, inches: Double, bar: Int = 0, inset: Int = 0, density: Int = 420): PodScreenSpec {
        val dpi = (Math.hypot(w.toDouble(), h.toDouble()) / inches).toFloat()
        return PodScreenSpec(w, h, dpi, dpi, density, bar, inset)
    }

    @Test
    fun `the rider's own 720 is the 720 frame whatever the phone, and the own 1080 the 1080 one, upright or on its side`() {
        for (short in listOf(480, 720, 1000, 1080, 1440, 2000)) {
            assertEquals("short side $short", AaVideoSize.PORTRAIT_720X1280, PodVideoPlan.chooseSize(short, false, 720, PodDecoderLimits.CAPABLE).size)
            assertEquals(AaVideoSize.PORTRAIT_1080X1920, PodVideoPlan.chooseSize(short, false, 1080, PodDecoderLimits.UNKNOWN).size)
            assertEquals(AaVideoSize.LANDSCAPE_1280X720, PodVideoPlan.chooseSize(short, true, 720, PodDecoderLimits.CAPABLE).size)
            assertEquals(AaVideoSize.LANDSCAPE_1920X1080, PodVideoPlan.chooseSize(short, true, 1080, PodDecoderLimits.UNKNOWN).size)
        }
    }

    @Test
    fun `automatic - a short side above 720 px is the 1080 frame when the decoder sustains it, 720 or less is the 720 frame`() {
        val auto = { short: Int, decoder: PodDecoderLimits -> PodVideoPlan.chooseSize(short, false, PodVideoPlan.RESOLUTION_AUTO, decoder).size }
        for (short in listOf(480, 600, 719, 720)) assertEquals("short side $short", AaVideoSize.PORTRAIT_720X1280, auto(short, PodDecoderLimits.CAPABLE))
        for (short in listOf(721, 800, 1080, 1200, 1440, 1600, 2160)) assertEquals("short side $short", AaVideoSize.PORTRAIT_1080X1920, auto(short, PodDecoderLimits.CAPABLE))
    }

    @Test
    fun `a decoder that does not sustain 1080p, or could not be read, keeps the automatic choice at 720, and says so`() {
        val weak = PodVideoPlan.chooseSize(1080, false, PodVideoPlan.RESOLUTION_AUTO, PodDecoderLimits(false))
        assertEquals(AaVideoSize.PORTRAIT_720X1280, weak.size)
        assertTrue(weak.reason, "does not sustain 1080p" in weak.reason)
        val unknown = PodVideoPlan.chooseSize(1080, false, PodVideoPlan.RESOLUTION_AUTO, PodDecoderLimits.UNKNOWN)
        assertEquals(AaVideoSize.PORTRAIT_720X1280, unknown.size)
        assertTrue(unknown.reason, "could not be read" in unknown.reason)
        assertTrue(PodVideoPlan.chooseSize(1080, true, 0, PodDecoderLimits.CAPABLE).reason, "sustains 1080p" in PodVideoPlan.chooseSize(1080, true, 0, PodDecoderLimits.CAPABLE).reason)
        assertEquals("the rider's own 1080 is honoured with a weak decoder", AaVideoSize.PORTRAIT_1080X1920, PodVideoPlan.chooseSize(1080, false, 1080, PodDecoderLimits(false)).size)
        assertEquals(setOf(0, 720, 1080), PodVideoPlan.RESOLUTIONS)
    }

    @Test
    fun `the density is the frame's diagonal over the phone's, 1,1 times, inside 110 and 190`() {
        // 720x1280: diagonal 1468.6 px. A 15 inch screen gives 107.7, which is raised to 110; 12 inches gives 134.6 -> 135; 10 inches 161.5 -> 162.
        assertEquals(110, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_720X1280, 15.0))
        assertEquals(135, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_720X1280, 12.0))
        assertEquals(162, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_720X1280, 10.0))
        // 1080x1920: diagonal 2203.4 px. 13 inches gives 186.4 -> 186; 12.5 inches gives 193.9, cut to 190.
        assertEquals(186, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_1080X1920, 13.0))
        assertEquals(190, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_1080X1920, 12.5))
        // A phone: everything is over the ceiling.
        assertEquals(190, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_720X1280, 6.7))
        assertEquals(190, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_1080X1920, 6.7))
    }

    @Test
    fun `the limits are exact - 110 and 190 are reached and never passed`() {
        // Just on the ceiling: 1468.6 * 1.1 / 190 = 8.50 inches (190.0 there), and just on the floor: 1468.6 * 1.1 / 110 = 14.69 inches.
        assertEquals(190, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_720X1280, 8.5))
        assertEquals(190, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_720X1280, 8.46))
        assertEquals(189, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_720X1280, 8.55))
        assertEquals(110, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_720X1280, 14.69))
        assertEquals(110, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_720X1280, 14.8))
        assertEquals(111, PodVideoPlan.densityFor(AaVideoSize.PORTRAIT_720X1280, 14.55))
        assertEquals(110, PodVideoPlan.MIN_DENSITY)
        assertEquals(190, PodVideoPlan.MAX_DENSITY)
    }

    @Test
    fun `a 1080x2400 phone of 6,7 inches under an 80 px bar with the rider's own 720 - 720x1280 with 124 of margin, density 130`() {
        val plan = PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 80))
        assertEquals(AaVideoSize.PORTRAIT_720X1280, plan.size)
        assertEquals(AaMargins(124, 0), plan.margins)
        assertEquals(130, plan.density)
        assertTrue(plan.densityAuto)
        assertEquals(1080, plan.areaW)
        assertEquals(2320, plan.areaH)
        assertEquals(6.7, plan.diagonalInches, 0.01)
        assertEquals(AaAnchor.CENTER, plan.anchor)
    }

    @Test
    fun `with the internal option the same phone asks for 1080x1920 with 186 of margin`() {
        val plan = PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 80), resolution = 1080)
        assertEquals(AaVideoSize.PORTRAIT_1080X1920, plan.size)
        assertEquals(AaMargins(186, 0), plan.margins)
        assertEquals(190, plan.density)
    }

    @Test
    fun `a 720x1600 phone asks for 720x1280 in the automatic mode and in the rider's own 720, trimming the width for a bar of 64 px`() {
        for (res in listOf(PodVideoPlan.RESOLUTION_AUTO, 720)) {
            val plan = PodVideoPlan.plan(phone(720, 1600, 6.5, bar = 64, density = 320), resolution = res)
            assertEquals(AaVideoSize.PORTRAIT_720X1280, plan.size)
            assertEquals(AaMargins(120, 0), plan.margins)
            assertEquals(720, plan.areaW)
            assertEquals(1536, plan.areaH)
            assertEquals("lowered to keep 730 dp of usable width: 600 px at 131", 131, plan.density)
        }
    }

    @Test
    fun `a phone as tall as the frame has no margin, and a shorter one trims the height`() {
        assertEquals(AaMargins.NONE, PodVideoPlan.plan(phone(720, 1280, 6.0)).margins)
        // 720x1100 under no bar: wider than the frame's shape, so the height is trimmed: 720 * 1100 / 720 -> area 720x1100, usable height 720 / 720 * 1100.
        assertEquals(AaMargins(0, 180), PodVideoPlan.plan(phone(720, 1100, 6.0)).margins)
    }

    @Test
    fun `the bar covers the cutout - the thicker of the two comes off the height, and the screen held on its side is read upright`() {
        val upright = PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 80, inset = 100))
        assertEquals(2300, upright.areaH)
        val sideways = PodVideoPlan.plan(phone(2400, 1080, 6.7, bar = 80, inset = 100))
        assertEquals(1080, sideways.areaW)
        assertEquals(2300, sideways.areaH)
        assertEquals(upright.margins, sideways.margins)
        assertEquals(upright.size, sideways.size)
        assertEquals(0, PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 3000)).areaH)
        assertEquals("no area, no margin", AaMargins.NONE, PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 3000)).margins)
    }

    @Test
    fun `the density the rider chose wins over the worked out one, and says so`() {
        val chosen = PodVideoPlan.plan(phone(1080, 2400, 6.7), chosenDensity = 126)
        assertEquals(126, chosen.density)
        assertFalse(chosen.densityAuto)
        val auto = PodVideoPlan.plan(phone(1080, 2400, 6.7), chosenDensity = 0)
        assertEquals("the 720 frame's usable 576 px are held to 730 dp", 126, auto.density)
        assertTrue(auto.densityAuto)
    }

    @Test
    fun `the diagonal comes from the real dots per inch, else from the system density, else 6 inches`() {
        assertEquals(6.7, PodVideoPlan.diagonalInches(phone(1080, 2400, 6.7)), 0.01)
        // The real readings are nonsense (0, negative, far too low or far too high): the diagonal is the pixels over the system's density.
        val bad = PodScreenSpec(1080, 2400, 0f, 0f, 420, 0, 0)
        assertEquals(2631.8 / 420, PodVideoPlan.diagonalInches(bad), 0.01)
        assertEquals(2631.8 / 420, PodVideoPlan.diagonalInches(PodScreenSpec(1080, 2400, 400f, 0f, 420, 0, 0)), 0.01)
        assertEquals(2631.8 / 420, PodVideoPlan.diagonalInches(PodScreenSpec(1080, 2400, -400f, -400f, 420, 0, 0)), 0.01)
        // One axis is believable and the other is not: neither is used (a negative one would otherwise pass for a real number).
        assertEquals(2631.8 / 420, PodVideoPlan.diagonalInches(PodScreenSpec(1080, 2400, 400f, -400f, 420, 0, 0)), 0.01)
        assertEquals(2631.8 / 420, PodVideoPlan.diagonalInches(PodScreenSpec(1080, 2400, -400f, 400f, 420, 0, 0)), 0.01)
        val tooBig = PodScreenSpec(1080, 2400, 20f, 20f, 420, 0, 0)
        assertEquals(2631.8 / 420, PodVideoPlan.diagonalInches(tooBig), 0.01)
        val tooSmall = PodScreenSpec(1080, 2400, 2000f, 2000f, 420, 0, 0)
        assertEquals(2631.8 / 420, PodVideoPlan.diagonalInches(tooSmall), 0.01)
        // The limits of a phone: 3 and 20 inches are believed, a hair outside is not.
        assertEquals(3.01, PodVideoPlan.diagonalInches(phone(1080, 2400, 3.01, density = 0)), 0.001)
        assertEquals(19.99, PodVideoPlan.diagonalInches(phone(1080, 2400, 19.99, density = 0)), 0.001)
        assertEquals(6.0, PodVideoPlan.diagonalInches(phone(1080, 2400, 2.99, density = 0)), 0.0)
        assertEquals(6.0, PodVideoPlan.diagonalInches(phone(1080, 2400, 20.01, density = 0)), 0.0)
        // Nothing believable at all.
        assertEquals(6.0, PodVideoPlan.diagonalInches(PodScreenSpec(1080, 2400, 0f, 0f, 0, 0, 0)), 0.0)
        assertEquals(6.0, PodVideoPlan.diagonalInches(PodScreenSpec(1080, 2400, 0f, 0f, 20, 0, 0)), 0.0)
        assertEquals(6.0, PodVideoPlan.diagonalInches(PodScreenSpec(0, 0, 400f, 400f, 420, 0, 0)), 0.0)
        // The two axes are not the same: the diagonal follows each.
        assertEquals(Math.hypot(1000.0 / 400, 2000.0 / 500), PodVideoPlan.diagonalInches(PodScreenSpec(1000, 2000, 400f, 500f, 420, 0, 0)), 0.001)
    }

    @Test
    fun `the anchor asked for is the one in the plan, the centre by default (measured on the phone)`() {
        assertEquals(AaAnchor.CENTER, PodVideoPlan.plan(phone(1080, 2400, 6.7)).anchor)
        assertEquals(AaAnchor.CENTER, PodVideoPlan.plan(phone(1080, 2400, 6.7), anchor = AaAnchor.CENTER).anchor)
        assertEquals(AaAnchor.TOP_LEFT, PodVideoPlan.plan(phone(1080, 2400, 6.7), anchor = AaAnchor.TOP_LEFT).anchor)
    }

    @Test
    fun `the usable rectangle follows the anchor`() {
        val plan = PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 80))
        assertEquals(RectPx(62, 0, 596, 1280), plan.content)
        assertEquals(RectPx(0, 0, 596, 1280), plan.copy(anchor = AaAnchor.TOP_LEFT).content)
    }

    @Test
    fun `the log line says the size, the margins, the anchor, the density and where they came from`() {
        val line = PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 80)).logLine()
        assertEquals(
            "pod video asked of Android Auto: 720x1280 (0 degrees; chosen: 720), margins 124x0, anchor CENTER (usable 596x1280 at 62,0), density 130 " +
                "(auto: lowered from 190 to 130 so that the usable 596 px are 730 dp wide, the app bar's icons fit, phone diagonal 6.7 in), area given 1080x2320",
            line,
        )
        assertTrue("density 140 (chosen" in PodVideoPlan.plan(phone(1080, 2400, 6.7), chosenDensity = 140).logLine())
    }

    @Test
    fun `the default anchor is the centre, as measured on the phone, the bar is 32 dp`() {
        assertEquals(AaAnchor.CENTER, PodVideoPlan.DEFAULT_ANCHOR)
        assertEquals(32, PodVideoPlan.BAR_DP)
    }

    @Test
    fun `the density chosen by hand ignores the limits of the worked out one`() {
        assertEquals(250, PodVideoPlan.plan(phone(1080, 2400, 6.7), chosenDensity = 250).density)
        assertEquals(100, PodVideoPlan.plan(phone(1080, 2400, 6.7), chosenDensity = 100).density)
        assertEquals(320, PodVideoPlan.plan(phone(1080, 2400, 6.7), chosenDensity = 320).density)
    }

    @Test
    fun `the cutout is as deep as its deepest edge, on any of the four`() {
        assertEquals(0, PodVideoPlan.cutoutDepth(0, 0, 0, 0))
        assertEquals(90, PodVideoPlan.cutoutDepth(90, 0, 0, 0))
        assertEquals(80, PodVideoPlan.cutoutDepth(0, 80, 0, 0))
        assertEquals(70, PodVideoPlan.cutoutDepth(0, 0, 70, 0))
        assertEquals(60, PodVideoPlan.cutoutDepth(0, 0, 0, 60))
        assertEquals(90, PodVideoPlan.cutoutDepth(90, 80, 70, 60))
        assertEquals(0, PodVideoPlan.cutoutDepth(-5, -1, -2, -3))
    }

    @Test
    fun `the plan B is the dash's landscape size with no margin at the dash's density, the rest of the plan kept`() {
        val plan = PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 80))
        val b = PodVideoPlan.landscapeFallback(plan, 180)
        assertEquals(AaVideoSize.LANDSCAPE_800X480, b.size)
        assertEquals(AaMargins.NONE, b.margins)
        assertEquals(180, b.density)
        assertFalse(b.densityAuto)
        assertEquals(plan.anchor, b.anchor)
        assertEquals(plan.areaW to plan.areaH, b.areaW to b.areaH)
        assertEquals(plan.diagonalInches, b.diagonalInches, 0.0)
        assertEquals(RectPx(0, 0, 800, 480), b.content)
    }

    @Test
    fun `with no reason given the log line says worked out or chosen`() {
        val plan = PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 80), resolution = 720)
        assertTrue(plan.copy(densityReason = "").logLine(), "density 130 (worked out, phone diagonal" in plan.copy(densityReason = "").logLine())
        val own = plan.copy(densityReason = "", densityAuto = false)
        assertTrue(own.logLine(), "(chosen, phone diagonal" in own.logLine())
        assertFalse("no reason, no words after the position", "; " in plan.copy(sizeReason = "").logLine().substringBefore("margins"))
    }

    @Test
    fun `on its side the size option sets the density, 240 280 or 320, and says so in the log`() {
        for (resolution in listOf(720, 1080)) {
            val normal = PodVideoPlan.plan(phone(1080, 2400, 6.7), resolution, orientation = PodOrientation.DEG_90)
            assertEquals(240, normal.density)
            assertTrue(normal.densityAuto)
            assertTrue(normal.logLine(), normal.densityReason.startsWith("auto"))
            for (turn in listOf(PodOrientation.DEG_90, PodOrientation.DEG_270)) {
                val large = PodVideoPlan.plan(phone(1080, 2400, 6.7), resolution, orientation = turn, landscapeSize = PodLandscapeSize.LARGE)
                assertEquals("$resolution $turn", 280, large.density)
                assertFalse(large.densityAuto)
                assertTrue(large.logLine(), "density 280 (chosen: size large (280) for the phone on its side" in large.logLine())
                val larger = PodVideoPlan.plan(phone(1080, 2400, 6.7), resolution, orientation = turn, landscapeSize = PodLandscapeSize.LARGER)
                assertEquals(320, larger.density)
                assertTrue(larger.logLine(), "density 320 (chosen: size larger (320)" in larger.logLine())
            }
        }
    }

    private fun usableDp(plan: PodVideo) = (plan.size.width - plan.margins.marginW) * 160.0 / plan.density

    /** The owner's phone, as measured on 18/12/2026: video 1080x1920, margins 176x0, usable width 904 px (a 1080x2400 screen under a 106 px bar). */
    private val owner = phone(1080, 2400, 6.7, bar = 106)

    @Test
    fun `the owner's phone upright - Large is 220 and Larger is 228, from the 190 of Normal, with the numbers in the log`() {
        for (turn in listOf(PodOrientation.DEG_0, PodOrientation.DEG_180)) {
            val normal = PodVideoPlan.plan(owner, 1080, orientation = turn)
            assertEquals(176, normal.margins.marginW)
            assertEquals(904, normal.size.width - normal.margins.marginW)
            assertEquals(190, normal.density)
            val large = PodVideoPlan.plan(owner, 1080, orientation = turn, landscapeSize = PodLandscapeSize.LARGE)
            // 1.16 x 190 = 220,4 -> 220 wanted; 904 x 160 / 655 = 220,8 -> 220 is the most that keeps 655 dp (4 apps in the bar): 657 dp wide.
            assertEquals("$turn", 220, large.density)
            assertFalse(large.densityAuto)
            assertTrue(large.logLine(), "density 220 (chosen: size large upright (220, from 190: wanted 220, the usable 904 px keep 655 dp up to 220; 657 dp wide)" in large.logLine())
            assertEquals(normal.copy(density = 220, densityAuto = false, densityReason = large.densityReason), large)
            val larger = PodVideoPlan.plan(owner, 1080, orientation = turn, landscapeSize = PodLandscapeSize.LARGER)
            // 1.2 x 190 = 228; 904 x 160 / 600 = 241 is far above: the wish decides. 634 dp wide, the bar whole with 3 apps.
            assertEquals("$turn", 228, larger.density)
            assertFalse(larger.densityAuto)
            assertTrue(larger.logLine(), "density 228 (chosen: size larger upright (228, from 190: wanted 228, the usable 904 px keep 600 dp up to 241; 634 dp wide)" in larger.logLine())
            assertEquals(normal.copy(density = 228, densityAuto = false, densityReason = larger.densityReason), larger)
        }
    }

    @Test
    fun `a narrower usable width holds Large at its 655 dp and Larger at its 600 dp, 894 px give 218 and 228`() {
        val screen = phone(1080, 2400, 6.7, bar = 80)
        val large = PodVideoPlan.plan(screen, 1080, landscapeSize = PodLandscapeSize.LARGE)
        assertEquals(894, large.size.width - large.margins.marginW)
        assertEquals(218, large.density)
        assertTrue(large.logLine(), "(218, from 190: wanted 220, the usable 894 px keep 655 dp up to 218; 656 dp wide)" in large.logLine())
        assertEquals(228, PodVideoPlan.plan(screen, 1080, landscapeSize = PodLandscapeSize.LARGER).density)
    }

    @Test
    fun `upright a roomier screen gets the 16 and 20 percent, not the dp ceilings`() {
        // A tablet's usable width is 1080 px: 655 dp would allow 263 and 600 dp 288, so the wishes decide, 1.16 x 166 = 193 and 1.2 x 166 = 199.
        val tablet = phone(1848, 2960, 14.6, bar = 48)
        assertEquals(166, PodVideoPlan.plan(tablet, 1080).density)
        val large = PodVideoPlan.plan(tablet, 1080, landscapeSize = PodLandscapeSize.LARGE)
        assertEquals(193, large.density)
        assertTrue(large.logLine(), "wanted 193, the usable 1080 px keep 655 dp up to 263" in large.logLine())
        assertEquals(199, PodVideoPlan.plan(tablet, 1080, landscapeSize = PodLandscapeSize.LARGER).density)
    }

    @Test
    fun `upright without the 1080 frame the size does nothing and the log says why`() {
        val screen = phone(1080, 2400, 6.7, bar = 80)
        val normal720 = PodVideoPlan.plan(screen, 720)
        for (size in listOf(PodLandscapeSize.LARGE, PodLandscapeSize.LARGER)) {
            val plan = PodVideoPlan.plan(screen, 720, landscapeSize = size)
            assertEquals(AaVideoSize.PORTRAIT_720X1280, plan.size)
            assertEquals(normal720.density, plan.density)
            assertTrue(plan.densityAuto)
            assertEquals(normal720.margins, plan.margins)
            assertTrue(plan.logLine(), plan.densityReason.startsWith(normal720.densityReason + "; size ${size.name.lowercase()} not applied upright: the picture is 720x1280"))
            // The automatic choice that ends in a 720 frame (a decoder that does not sustain 1080p, a screen of 720 px) is the same.
            val byDecoder = PodVideoPlan.plan(screen, PodVideoPlan.RESOLUTION_AUTO, decoder = PodDecoderLimits(false), landscapeSize = size)
            assertEquals(PodVideoPlan.plan(screen, PodVideoPlan.RESOLUTION_AUTO, decoder = PodDecoderLimits(false)).density, byDecoder.density)
            assertTrue(byDecoder.densityReason, "not applied upright: the picture is 720x1280" in byDecoder.densityReason)
            val narrow = PodVideoPlan.plan(phone(720, 1600, 6.5, bar = 56), PodVideoPlan.RESOLUTION_AUTO, landscapeSize = size)
            assertEquals(AaVideoSize.PORTRAIT_720X1280, narrow.size)
            assertEquals(PodVideoPlan.plan(phone(720, 1600, 6.5, bar = 56), PodVideoPlan.RESOLUTION_AUTO).density, narrow.density)
        }
    }

    @Test
    fun `upright Normal is the worked out density in every case, with no word of size in the log`() {
        for (turn in listOf(PodOrientation.DEG_0, PodOrientation.DEG_180)) for (resolution in listOf(720, 1080)) {
            val base = PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 80), resolution, orientation = turn)
            val normal = PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 80), resolution, orientation = turn, landscapeSize = PodLandscapeSize.NORMAL)
            assertEquals("$turn $resolution", base, normal)
            assertTrue(normal.densityAuto)
            assertFalse(normal.densityReason, "size" in normal.densityReason)
        }
    }

    @Test
    fun `upright the 655 dp ceiling holds Large at 211 on 864 px, and a width too narrow for the size changes nothing with the log saying there is no room`() {
        // No bar: the usable width is 864 px and Normal is 189 (the 730 dp). The wish of Large is round(1,16 x 189) = 219, but 864 x 160 / 655 = 211 (the `most` of the 655 dp) is lower, so 211 decides.
        val screen = phone(1080, 2400, 6.7)
        val normal = PodVideoPlan.plan(screen, 1080)
        assertEquals(189, normal.density)
        assertEquals(211, PodVideoPlan.plan(screen, 1080, landscapeSize = PodLandscapeSize.LARGE).density)
        // A usable width of 700 px: Large holds 655 dp up to 170 and Larger 600 dp up to 186, both under the 190 that is there.
        val none = PodLandscapeSize.uprightLarge(AaVideoSize.PORTRAIT_1080X1920, 190, 700, PodLandscapeSize.LARGE)
        assertEquals(null, none.density)
        assertTrue(none.reason, "size large not applied upright: the usable 700 px keep 655 dp only up to 170, no room above 190" == none.reason)
        assertEquals(null, PodLandscapeSize.uprightLarge(AaVideoSize.PORTRAIT_1080X1920, 190, 700, PodLandscapeSize.LARGER).density)
        // The edge: 779 px hold 655 dp exactly up to the 190 that is there (190,3): the same density is no change, no "chosen" in the log.
        val same = PodLandscapeSize.uprightLarge(AaVideoSize.PORTRAIT_1080X1920, 190, 779, PodLandscapeSize.LARGE)
        assertEquals(null, same.density)
        assertTrue(same.reason, "only up to 190, no room above 190" in same.reason)
        assertEquals(191, PodLandscapeSize.uprightLarge(AaVideoSize.PORTRAIT_1080X1920, 190, 783, PodLandscapeSize.LARGE).density)
    }

    @Test
    fun `the uprightLarge numbers by hand, the 655 and 600 dp edges to the pixel`() {
        val frame = AaVideoSize.PORTRAIT_1080X1920
        val large = PodLandscapeSize.LARGE
        val larger = PodLandscapeSize.LARGER
        // Large: 904 px hold 655 dp up to 220 (220,8), 903 only up to 220 (220,56), 901 up to 220 (220,1), 900 up to 219 (219,8); the wish is 220 (1,16 x 190 = 220,4).
        assertEquals(220, PodLandscapeSize.uprightLarge(frame, 190, 904, large).density)
        assertEquals(220, PodLandscapeSize.uprightLarge(frame, 190, 901, large).density)
        assertEquals(219, PodLandscapeSize.uprightLarge(frame, 190, 900, large).density)
        assertEquals(220, PodLandscapeSize.uprightLarge(frame, 190, 1080, large).density)
        // Larger: the wish is 228 (1,2 x 190); 855 px hold 600 dp up to 228 (228,0), 854 only up to 227.
        assertEquals(228, PodLandscapeSize.uprightLarge(frame, 190, 855, larger).density)
        assertEquals(227, PodLandscapeSize.uprightLarge(frame, 190, 854, larger).density)
        assertEquals(228, PodLandscapeSize.uprightLarge(frame, 190, 1080, larger).density)
        // The worked out density is never lowered, and the 720 frame never takes the size.
        assertEquals(null, PodLandscapeSize.uprightLarge(frame, 190, 740, large).density)
        assertEquals(null, PodLandscapeSize.uprightLarge(frame, 190, 600, larger).density)
        assertEquals(null, PodLandscapeSize.uprightLarge(AaVideoSize.PORTRAIT_720X1280, 130, 1080, large).density)
    }

    @Test
    fun `the rider's own density wins over the upright Large too, with no word of size`() {
        val plan = PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 80), 1080, chosenDensity = 150, landscapeSize = PodLandscapeSize.LARGE)
        assertEquals(150, plan.density)
        assertFalse(plan.densityAuto)
        assertTrue(plan.logLine(), "density 150 (chosen: override of the density" in plan.logLine())
    }

    @Test
    fun `on its side nothing changes, 240 280 and 320 whatever the app bar`() {
        for (resolution in listOf(720, 1080)) {
            val screen = phone(1080, 2400, 6.7, bar = 80)
            assertEquals(240, PodVideoPlan.plan(screen, resolution, orientation = PodOrientation.DEG_90).density)
            assertEquals(280, PodVideoPlan.plan(screen, resolution, orientation = PodOrientation.DEG_270, landscapeSize = PodLandscapeSize.LARGE).density)
            assertEquals(320, PodVideoPlan.plan(screen, resolution, orientation = PodOrientation.DEG_90, landscapeSize = PodLandscapeSize.LARGER).density)
        }
    }

    @Test
    fun `the rider's own density wins over the size option, on its side too, and says it is an override`() {
        val plan = PodVideoPlan.plan(phone(1080, 2400, 6.7), chosenDensity = 150, orientation = PodOrientation.DEG_90, landscapeSize = PodLandscapeSize.LARGER)
        assertEquals(150, plan.density)
        assertFalse(plan.densityAuto)
        assertTrue(plan.logLine(), "density 150 (chosen: override of the density" in plan.logLine())
        assertEquals(PodLandscapeSize.NORMAL, PodLandscapeSize.DEFAULT)
        assertEquals(PodVideoPlan.MAX_DENSITY_LANDSCAPE, PodLandscapeSize.NORMAL.density)
        assertEquals(listOf(240, 280, 320), PodLandscapeSize.entries.map { it.density })
    }

    @Test
    fun `the size option changes nothing but the density`() {
        val normal = PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 80), 1080, orientation = PodOrientation.DEG_90)
        val larger = PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 80), 1080, orientation = PodOrientation.DEG_90, landscapeSize = PodLandscapeSize.LARGER)
        assertEquals(normal.copy(density = 320, densityAuto = false, densityReason = larger.densityReason), larger)
    }

    @Test
    fun `the plan B keeps the dash's density whatever the size option, on its side with the large or the larger size`() {
        for (size in listOf(PodLandscapeSize.LARGE, PodLandscapeSize.LARGER)) for (turn in listOf(PodOrientation.DEG_90, PodOrientation.DEG_270)) {
            val plan = PodVideoPlan.plan(phone(1080, 2400, 6.7, bar = 80), 1080, orientation = turn, landscapeSize = size)
            assertEquals("$size $turn", size.density, plan.density)
            val b = PodVideoPlan.landscapeFallback(plan, 180)
            assertEquals("$size $turn: the dash's density, not ${size.density}", 180, b.density)
            assertEquals(AaVideoSize.LANDSCAPE_800X480, b.size)
            assertEquals(AaMargins.NONE, b.margins)
            assertFalse(b.densityAuto)
        }
    }
}
