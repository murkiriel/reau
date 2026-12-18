package com.reau.app.video

import com.reau.app.aa.AaVideoSize
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The automatic choice of the Tripper Pod's resolution and density on a table of phone and tablet sizes of the market (the owner's decision of 13/12/2026: as the open-source head units do it, and right on any screen), and the
 * check that Android Auto's app bar fits: the usable width in dp is never less than the one those head units give the same screen. The reference below is their rule as read in their code (ideas, not code): the
 * ladder by the screen's short side (above 720 px a 1080 frame, else 720; no H.265 here, so no more than 1080), the density from the frame's diagonal over the screen's diagonal snapped to the sizes 6, 7.5, 10
 * and 12.5 inches, times 1.1, kept from 110 to 190 upright (240 on its side), and no bar and no cutout taken off the screen.
 */
class PodAutoVideoDevicesTest {
    private data class Device(val name: String, val w: Int, val h: Int, val inches: Double, val dpi: Int, val notch: Int = 80)

    private val devices = listOf(
        Device("Phone 1080x2400, 6.5 in", 1080, 2400, 6.5, 405),
        Device("Phone 1080x2400, 6.2 in", 1080, 2400, 6.2, 420),
        Device("Phone 1080x2340, 6.1 in", 1080, 2340, 6.1, 425),
        Device("Phone 1440x3088, 6.8 in", 1440, 3088, 6.8, 500),
        Device("Phone 1344x2992, 6.7 in", 1344, 2992, 6.7, 489),
        Device("Phone 720x1600, 6.5 in", 720, 1600, 6.5, 280),
        Device("Phone 1080x2408, 6.6 in", 1080, 2408, 6.6, 400),
        Device("Phone 720x1280, 5.0 in", 720, 1280, 5.0, 294),
        Device("Phone 1080x2400, 6.67 in", 1080, 2400, 6.67, 395),
        Device("Phone 1644x3840, 6.5 in (21:9)", 1644, 3840, 6.5, 643),
        Device("Tablet 1200x1920, 10.5 in", 1200, 1920, 10.5, 224, notch = 0),
        Device("Tablet 1600x2560, 11 in", 1600, 2560, 11.0, 274, notch = 0),
        Device("Foldable cover 904x2316, 6.2 in", 904, 2316, 6.2, 402),
        Device("Foldable inside 1840x2208, 7.6 in", 1840, 2208, 7.6, 380, notch = 0),
        Device("Phone 480x854, 4.0 in", 480, 854, 4.0, 240, notch = 0),
        Device("Tablet 1848x2960, 14.6 in", 1848, 2960, 14.6, 239, notch = 0),
    )

    private fun spec(d: Device): PodScreenSpec {
        val ppi = hypot(d.w.toDouble(), d.h.toDouble()) / d.inches
        return PodScreenSpec(d.w, d.h, ppi.toFloat(), ppi.toFloat(), d.dpi, Math.round(PodVideoPlan.BAR_DP * d.dpi / 160f), d.notch)
    }

    /** The open-source head units' choice for the same screen: the frame, its density and the usable width in dp (no bar, no cutout taken). */
    private data class Reference(val size: AaVideoSize, val density: Int, val usableDp: Double)

    private fun reference(d: Device, landscape: Boolean): Reference {
        val short = minOf(d.w, d.h)
        val large = short > 720
        val size = if (landscape) (if (large) AaVideoSize.LANDSCAPE_1920X1080 else AaVideoSize.LANDSCAPE_1280X720) else (if (large) AaVideoSize.PORTRAIT_1080X1920 else AaVideoSize.PORTRAIT_720X1280)
        val diagonal = d.inches
        val preset = listOf(6.0, 7.5, 10.0, 12.5).minByOrNull { kotlin.math.abs(it - diagonal) } ?: 10.0
        val cap = if (landscape) 240 else 190
        val density = (hypot(size.width.toDouble(), size.height.toDouble()) / preset * 1.1).toInt().coerceAtMost(cap).coerceAtLeast(110)
        // Upright the whole screen; on its side the bar of the REau screen is a column at the side and takes its thickness off the width (the head units have no such bar), so the same screen less that column.
        val bar = if (landscape) maxOf(spec(d).barPx, d.notch) else 0
        val areaW = if (landscape) maxOf(d.w, d.h) - bar else short
        val areaH = if (landscape) short else maxOf(d.w, d.h)
        val usableW = size.width - AaMargins.forAspect(size.width, size.height, areaW, areaH).marginW
        return Reference(size, density, usableW * 160.0 / density)
    }

    @Test
    fun `on every device the resolution follows the screen's short side and the density keeps the app bar whole`() {
        val lines = mutableListOf<String>()
        for (d in devices) {
            for (landscape in listOf(false, true)) {
                val orientation = if (landscape) PodOrientation.DEG_90 else PodOrientation.DEG_0
                val plan = PodVideoPlan.plan(spec(d), PodVideoPlan.RESOLUTION_AUTO, orientation = orientation, decoder = PodDecoderLimits.CAPABLE)
                val ref = reference(d, landscape)
                val usableDp = (plan.size.width - plan.margins.marginW) * 160.0 / plan.density
                val where = "${d.name} ${if (landscape) "on its side" else "upright"}"
                assertEquals("$where: the frame", ref.size, plan.size)
                assertTrue("$where: density ${plan.density} is from 110 to ${PodVideoPlan.maxDensityFor(plan.size)}", plan.density in 110..PodVideoPlan.maxDensityFor(plan.size))
                assertTrue("$where: usable ${usableDp.roundToInt()} dp, the head units' ${ref.usableDp.roundToInt()}", usableDp >= ref.usableDp - 0.5)
                if (!landscape) assertTrue("$where: the app bar needs ${PodVideoPlan.MIN_USABLE_DP} dp, has ${usableDp.roundToInt()}", usableDp >= PodVideoPlan.MIN_USABLE_DP - 1)
                assertTrue("$where: the reason is in the log", plan.sizeReason.startsWith("auto") && plan.densityReason.startsWith("auto"))
                lines += "TABLE|${d.name}|${d.w}x${d.h}|${if (landscape) "side" else "upright"}|REau ${plan.size.label} dpi ${plan.density} usable ${usableDp.roundToInt()} dp|OHU ${ref.size.label} dpi ${ref.density} usable ${ref.usableDp.roundToInt()} dp"
            }
        }
        lines.forEach(::println)
        assertTrue(devices.size >= 10)
    }

    @Test
    fun `the measured case - the 1080x2400 phone of 6,6 inches gets the 1080 frame at 190, as the head unit installed on it, and 720 at 127 fits too`() {
        val moto = Device("Phone 1080x2400, 6.6 in", 1080, 2400, 6.6, 405)
        val auto = PodVideoPlan.plan(spec(moto), PodVideoPlan.RESOLUTION_AUTO)
        assertEquals(AaVideoSize.PORTRAIT_1080X1920, auto.size)
        assertEquals(190, auto.density)
        val small = PodVideoPlan.plan(spec(moto), PodVideoPlan.RESOLUTION_720)
        // The 720 frame at the 190 of before cut the app bar (502 dp); now it is lowered to keep 730 dp.
        assertEquals(130, small.density)
        assertTrue((small.size.width - small.margins.marginW) * 160.0 / small.density >= 730)
    }

    @Test
    fun `upright Large and Larger on every device keep the bar's dp, never lower the density and never pass 20 percent`() {
        for (d in devices) {
            val normal = PodVideoPlan.plan(spec(d), PodVideoPlan.RESOLUTION_AUTO, decoder = PodDecoderLimits.CAPABLE)
            val plans = listOf(PodLandscapeSize.LARGE to 655, PodLandscapeSize.LARGER to 600).map { (size, minDp) ->
                val plan = PodVideoPlan.plan(spec(d), PodVideoPlan.RESOLUTION_AUTO, decoder = PodDecoderLimits.CAPABLE, landscapeSize = size)
                val where = "${d.name} $size"
                assertEquals("$where: the frame", normal.size, plan.size)
                assertEquals("$where: the margins", normal.margins, plan.margins)
                assertTrue("$where: ${plan.density} is not lower than ${normal.density}", plan.density >= normal.density)
                assertTrue("$where: ${plan.density} is more than 20 percent over ${normal.density}", plan.density <= Math.round(normal.density * 1.2).toInt())
                val usableDp = (plan.size.width - plan.margins.marginW) * 160.0 / plan.density
                if (plan.size == AaVideoSize.PORTRAIT_1080X1920 && plan.density > normal.density) {
                    assertTrue("$where: needs $minDp dp, has ${usableDp.roundToInt()}", usableDp >= minDp - 1)
                } else {
                    assertEquals("$where: no 1080 frame or no room, no change", normal.density, plan.density)
                }
                println("UPRIGHT_SIZE|${d.name}|${plan.size.label}|normal ${normal.density} $size ${plan.density} usable ${usableDp.roundToInt()} dp")
                plan
            }
            assertTrue("${d.name}: Larger is not below Large", plans[1].density >= plans[0].density)
        }
    }

    @Test
    fun `a decoder that cannot do 1080p takes every device to 720, with the density lowered to keep the bar whole`() {
        for (d in devices) {
            val plan = PodVideoPlan.plan(spec(d), PodVideoPlan.RESOLUTION_AUTO, decoder = PodDecoderLimits(false))
            assertEquals(d.name, AaVideoSize.PORTRAIT_720X1280, plan.size)
            assertTrue(d.name, (plan.size.width - plan.margins.marginW) * 160.0 / plan.density >= 729)
        }
    }

    @Test
    fun `the rider's own density and resolution are used as they are`() {
        val moto = Device("Phone 1080x2400, 6.6 in", 1080, 2400, 6.6, 405)
        val own = PodVideoPlan.plan(spec(moto), PodVideoPlan.RESOLUTION_720, chosenDensity = 190)
        assertEquals(190, own.density)
        assertEquals(AaVideoSize.PORTRAIT_720X1280, own.size)
        assertTrue(own.logLine(), "chosen" in own.logLine())
        assertEquals(AaVideoSize.PORTRAIT_1080X1920, PodVideoPlan.plan(spec(moto), PodVideoPlan.RESOLUTION_1080).size)
    }

    @Test
    fun `the density is lowered only when the worked out one leaves less than 730 dp, never below 110, and the words say which decided`() {
        val frame = AaVideoSize.PORTRAIT_720X1280
        // Exactly 730 dp at 160: the worked out density of a 10.1 inch screen is 160 and is kept as it is.
        val equal = PodVideoPlan.autoDensity(frame, 10.1, 730)
        assertEquals(160, equal.first)
        assertTrue(equal.second, equal.second.startsWith("auto: frame diagonal") && "lowered" !in equal.second)
        // One pixel less of usable width: lowered to the most that keeps the 730 dp.
        val lowered = PodVideoPlan.autoDensity(frame, 10.1, 729)
        assertEquals(159, lowered.first)
        assertTrue(lowered.second, "lowered from 160 to 159" in lowered.second)
        // A very narrow usable picture would ask for less than the floor: the floor holds.
        val floor = PodVideoPlan.autoDensity(frame, 6.0, 400)
        assertEquals(110, floor.first)
        assertTrue(floor.second, "lowered from 190 to 110" in floor.second)
        assertEquals(190, PodVideoPlan.autoDensity(AaVideoSize.PORTRAIT_1080X1920, 6.6, 894).first)
    }

    @Test
    fun `only a hardware decoder's word is believed - a software one or none is no reading, and its claim is never asked`() {
        var asked = 0
        assertEquals(PodDecoderLimits(true), PodDecoderLimits.of(hardware = true) { asked++; true })
        assertEquals(PodDecoderLimits(false), PodDecoderLimits.of(hardware = true) { asked++; false })
        assertEquals(2, asked)
        assertEquals("a software decoder that claims 1080p", PodDecoderLimits.UNKNOWN, PodDecoderLimits.of(hardware = false) { asked++; true })
        assertEquals("no decoder at all", PodDecoderLimits.UNKNOWN, PodDecoderLimits.of(hardware = null) { asked++; true })
        assertEquals("a claim is asked of a hardware decoder only", 2, asked)
        val auto = PodVideoPlan.chooseSize(1080, false, PodVideoPlan.RESOLUTION_AUTO, PodDecoderLimits.of(hardware = false) { true })
        assertEquals(AaVideoSize.PORTRAIT_720X1280, auto.size)
    }
}
