package com.reau.app.video

import com.reau.app.aa.AaVideoSize
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * What the phone's screen is, for the Tripper Pod mode's picture: the window's size in pixels as it is held now, the dots per inch the screen really has on each axis ([xdpi], [ydpi]),
 * the density the system calls its own ([densityDpi], for when the real ones are not believable), [barPx] of the fixed bar's thickness and [topInsetPx] the depth of the display cutout (on whichever edge it is).
 * The bar sits where the cutout is and covers it: what is taken from the picture is the larger of the two ([PodVideoPlan.barThickness]), not their sum.
 */
data class PodScreenSpec(
    val widthPx: Int,
    val heightPx: Int,
    val xdpi: Float,
    val ydpi: Float,
    val densityDpi: Int,
    val barPx: Int,
    val topInsetPx: Int,
)

/**
 * What the Tripper Pod mode asks of Android Auto, decided before a session begins (it goes out once, in the service discovery response): the size of the coded [size], the [margins] that give the
 * area under the bar its shape, where Android Auto is supposed to draw inside the frame ([anchor]), the [density] and whether it was worked out or the rider's own, and the numbers it came from
 * (the [areaW]×[areaH] given to the picture and the phone's [diagonalInches]), which the log says. [content] is the usable rectangle of the frame ([AaMargins.contentRect] for the [anchor]): what the
 * full screen cuts out of the picture and what the touch adds to a finger.
 */
data class PodVideo(
    val size: AaVideoSize,
    val margins: AaMargins,
    val anchor: AaAnchor,
    val density: Int,
    val densityAuto: Boolean,
    val areaW: Int,
    val areaH: Int,
    val diagonalInches: Double,
    /** Where the phone is held for the full screen; the frame is upright for [PodOrientation.DEG_0] and [PodOrientation.DEG_180] and landscape for the others. */
    val orientation: PodOrientation = PodOrientation.DEFAULT,
    /** The thickness of the fixed bar of the full screen, in pixels: what the area given to Android Auto was taken from, so the screen draws the very same bar. */
    val barPx: Int = 0,
    /** The size of the frame the decoder says Android Auto really sends, when it is not the one asked (0: as asked). The margins scale with it. */
    val seenW: Int = 0,
    val seenH: Int = 0,
    /** Why the size is the one asked, in words for the log ("auto: ..." or "chosen: ..."). */
    val sizeReason: String = "",
    /** Why the density is the one announced, in words for the log. */
    val densityReason: String = "",
) {
    /** Whether this is the plan B's picture ([PodVideoPlan.landscapeFallback]): the only way the dash's landscape size is asked for the pod. */
    val fallback: Boolean get() = size == AaVideoSize.LANDSCAPE_800X480

    /** The width of the frame that arrives. */
    val frameW: Int get() = if (seenW > 0 && seenH > 0) seenW else size.width

    /** The height of the frame that arrives. */
    val frameH: Int get() = if (seenW > 0 && seenH > 0) seenH else size.height

    /**
     * The usable rectangle of the frame that arrives: what the margins left, where the [anchor] puts it. For a frame that is not the size asked the rectangle of the one asked is scaled to it
     * (Android Auto scaled its whole picture, margins included).
     */
    val content: RectPx get() {
        val asked = margins.contentRect(size.width, size.height, anchor)
        if (frameW == size.width && frameH == size.height) return asked
        val sx = frameW.toDouble() / size.width
        val sy = frameH.toDouble() / size.height
        val x = (asked.x * sx).roundToInt()
        val y = (asked.y * sy).roundToInt()
        return RectPx(x, y, (asked.w * sx).roundToInt().coerceAtLeast(1), (asked.h * sy).roundToInt().coerceAtLeast(1))
    }

    /**
     * The usable rectangle in the frame that was ANNOUNCED (the size asked): the space of the touch screen Android Auto was told, whatever frame arrives. A finger is converted to this one, so the
     * coordinates are the ones Android Auto expects even when the frame that comes is another size; [content] is what is drawn from the frame that really comes.
     */
    val touchContent: RectPx get() = margins.contentRect(size.width, size.height, anchor)

    /** This plan once the decoder said the real size of the frame ([width]×[height]); the same size as asked is the plan itself. */
    fun withSeen(width: Int, height: Int): PodVideo =
        if (width == size.width && height == size.height) copy(seenW = 0, seenH = 0) else copy(seenW = width, seenH = height)

    /** The line of the ride log: all that Android Auto is told about the picture, and where the numbers came from. No identifier of the phone is in it. */
    fun logLine(): String =
        "pod video asked of Android Auto: ${size.label} (${orientation.degrees} degrees${sizeReason.takeIf { it.isNotEmpty() }?.let { "; $it" }.orEmpty()}), " +
            "margins ${margins.marginW}x${margins.marginH}, anchor $anchor " +
            "(usable ${content.w}x${content.h} at ${content.x},${content.y}), density $density " +
            "(${densityReason.ifEmpty { if (densityAuto) "worked out" else "chosen" }}, " +
            "phone diagonal ${"%.1f".format(java.util.Locale.ROOT, diagonalInches)} in), area given ${areaW}x$areaH"
}

/** What the phone's H.264 decoder says it can do, for the choice of the size ([PodDecoderProbe] reads it): `true` it sustains 1080p at 30 frames a second, `false` it does not, null it could not be read. */
data class PodDecoderLimits(val sustains1080p30: Boolean?) {
    companion object {
        val CAPABLE = PodDecoderLimits(true)
        val UNKNOWN = PodDecoderLimits(null)

        /**
         * The limits from the best H.264 decoder found: [hardware] says whether it is a hardware one (null: there is none) and [takes1080p30] what it says of 1080p at 30 frames a second, asked only of a hardware
         * one. A software decoder's own claim is not relied on, and no decoder is no reading: both are [UNKNOWN] (the size stays at 720).
         */
        fun of(hardware: Boolean?, takes1080p30: () -> Boolean): PodDecoderLimits = if (hardware == true) PodDecoderLimits(takes1080p30()) else UNKNOWN
    }
}

/**
 * The Tripper Pod mode's picture: which of Android Auto's four H.264 sizes (two upright, two landscape for the phone on its side), the margins for the area it is given, and the density. Pure arithmetic; the phone's own readings
 * come in as a [PodScreenSpec].
 *
 * The size: the default is [AaVideoSize.PORTRAIT_720X1280] always (a smaller picture is less heat for a phone that also draws and encodes for Android Auto: 1080x1920 is 2.25 times the pixels);
 * with the internal option [highRes] it is the one whose short side is the nearest to the phone's.
 * The margins: [AaMargins.forAspect] for the area under the bar, which trims only the axis that is too long. The density: the diagonal of the frame in pixels over the phone's
 * diagonal in inches, 1.1 times (so the controls come out as large as on a phone's own screen, a little more), from [MIN_DENSITY] to [MAX_DENSITY].
 */
object PodVideoPlan {
    /** The fixed bar of the full screen, in dp (its height decides how much of the screen is the picture's). */
    const val BAR_DP = 32

    /** An upright frame's density is never below this... */
    const val MIN_DENSITY = 110

    /** ...nor above this: a phone's own screen is read by Android Auto at about this many dots per inch when upright. */
    const val MAX_DENSITY = 190

    /**
     * The least width of Android Auto's usable picture, in dp, that the worked out density may leave: below it the app bar's icons are cut (measured on a phone at 720x1280 and 190 dpi, 502 dp wide) and the
     * map takes no touch (the head units' rule for an upright picture, about 730 dp). The density is lowered to keep this width, down to [MIN_DENSITY].
     */
    const val MIN_USABLE_DP = 730

    /** The 10 % that makes the text a little larger than the phone's own. */
    private const val LEGIBILITY = 1.1

    /** A phone's diagonal when nothing says it. */
    private const val PHONE_INCHES = 6.0
    private const val SANE_INCHES_MIN = 3.0
    private const val SANE_INCHES_MAX = 20.0

    /** Android's density base: a dp is a pixel at this many dots per inch. */
    internal const val DP_BASE = 160

    /** Where Android Auto draws inside the margin: centred, measured on a test phone on 12/12/2026 (the bands on the two sides were 86 and 87 px). */
    val DEFAULT_ANCHOR = AaAnchor.CENTER

    /** The density's ceiling for a phone on its side (a wide frame has room to be read at a lower density: 240, against 190 upright). */
    const val MAX_DENSITY_LANDSCAPE = 240

    /** The resolution is worked out from the screen (the default). */
    const val RESOLUTION_AUTO = 0

    /** The rider's own override: always the 720 frame. */
    const val RESOLUTION_720 = 720

    /** The rider's own override: always the 1080 frame. */
    const val RESOLUTION_1080 = 1080

    /** The values [chooseSize] takes for a resolution. */
    val RESOLUTIONS = setOf(RESOLUTION_AUTO, RESOLUTION_720, RESOLUTION_1080)

    /** A screen whose short side is not more than this many pixels is shown by a 720 frame (a bigger one would be scaled down at every frame); a larger one warrants the 1080 frame. */
    const val FRAME_720_UP_TO_PX = 720

    /** The size asked and why (the words go to the log). */
    data class SizeChoice(val size: AaVideoSize, val reason: String)

    /**
     * The frame to ask of Android Auto, by the screen's short side in pixels ([shortSidePx]) and the position ([landscape]): the ladder of the open-source head units, which looks at the screen's short side
     * (above 720 px a 1080 frame, else 720) and is capped by what the decoder takes. REau asks H.264 only, so the 1440 and the 4K of the ladder (H.265 there) are the 1080 frame here. With the rider's own
     * [resolution] (720 or 1080) that is the answer; auto (0) is the ladder, and a decoder that does not sustain 1080p at 30 frames a second, or that could not be read, keeps it at 720.
     */
    fun chooseSize(shortSidePx: Int, landscape: Boolean, resolution: Int, decoder: PodDecoderLimits): SizeChoice {
        val small = if (landscape) AaVideoSize.LANDSCAPE_1280X720 else AaVideoSize.PORTRAIT_720X1280
        val large = if (landscape) AaVideoSize.LANDSCAPE_1920X1080 else AaVideoSize.PORTRAIT_1080X1920
        return when {
            resolution == RESOLUTION_720 -> SizeChoice(small, "chosen: 720")
            resolution == RESOLUTION_1080 -> SizeChoice(large, "chosen: 1080")
            shortSidePx <= FRAME_720_UP_TO_PX -> SizeChoice(small, "auto: the screen's short side is $shortSidePx px, 720 is all it shows")
            decoder.sustains1080p30 == true -> SizeChoice(
                large, "auto: the screen's short side is $shortSidePx px (more than $FRAME_720_UP_TO_PX), the decoder sustains 1080p",
            )
            decoder.sustains1080p30 == false -> SizeChoice(
                small, "auto: the screen's short side is $shortSidePx px but the decoder does not sustain 1080p at 30 frames a second: 720",
            )
            else -> SizeChoice(small, "auto: the screen's short side is $shortSidePx px but the decoder could not be read: 720")
        }
    }

    /** The ceiling of the worked out density for a frame of [size]: [MAX_DENSITY] upright, [MAX_DENSITY_LANDSCAPE] on its side. */
    fun maxDensityFor(size: AaVideoSize): Int = if (size.width > size.height) MAX_DENSITY_LANDSCAPE else MAX_DENSITY

    /** What is taken from the screen for the bar: the thicker of the bar and the cutout it covers (the bar is at the edge where the cutout is), never the two added. */
    fun barThickness(screen: PodScreenSpec): Int = maxOf(screen.barPx, screen.topInsetPx).coerceAtLeast(0)

    /**
     * The area measured on the surface of the screen ([measuredW]×[measuredH], what the full screen really gave) in place of the computed one, when it is the same kind of rectangle (each side within
     * 70 to 130 percent of the computed one, on the right way round): the margin is then worked out for what the screen really is. Null when there is none or it is not plausible.
     */
    fun plausibleMeasured(computedW: Int, computedH: Int, measuredW: Int, measuredH: Int): Pair<Int, Int>? {
        if (minOf(computedW, computedH, measuredW, measuredH) <= 0) return null
        val okW = measuredW * 10 in computedW * 7..computedW * 13
        val okH = measuredH * 10 in computedH * 7..computedH * 13
        return if (okW && okH) measuredW to measuredH else null
    }

    /**
     * How deep the display cutout is, from the four edges' insets: the cutout is at one edge (or two), and what the picture keeps clear at the top is its depth whichever edge the phone
     * reports it on (the screen is read upright, but the window may be asked while the phone lies on its side).
     */
    fun cutoutDepth(top: Int, bottom: Int, left: Int, right: Int): Int = maxOf(maxOf(top, bottom), maxOf(left, right)).coerceAtLeast(0)

    /** The phone's diagonal in inches from its real dots per inch, or, when that is not a phone's or a tablet's (3 to 20 inches), from the density the system calls its own, or a phone's usual 6 inches. */
    fun diagonalInches(screen: PodScreenSpec): Double {
        val w = screen.widthPx.toDouble()
        val h = screen.heightPx.toDouble()
        val sized = w > 0 && h > 0
        val real = if (sized && screen.xdpi > 0f && screen.ydpi > 0f) hypot(w / screen.xdpi, h / screen.ydpi) else 0.0
        val byDensity = if (sized && screen.densityDpi > 0) hypot(w, h) / screen.densityDpi else 0.0
        return listOf(real, byDensity).firstOrNull { it in SANE_INCHES_MIN..SANE_INCHES_MAX } ?: PHONE_INCHES
    }

    /** The density for the frame [size] on a phone of [diagonalInches]: its diagonal in pixels over the phone's, times 1.1, kept from [MIN_DENSITY] to [maxDensityFor] the frame. */
    fun densityFor(size: AaVideoSize, diagonalInches: Double): Int =
        (hypot(size.width.toDouble(), size.height.toDouble()) / diagonalInches * LEGIBILITY).roundToInt().coerceIn(MIN_DENSITY, maxDensityFor(size))

    /**
     * The density for the worked out case: [densityFor] the frame, then lowered, not below [MIN_DENSITY], so that Android Auto's usable width ([usableWidthPx], what the margin leaves) is at least [MIN_USABLE_DP] dp.
     * The words say which of the two decided.
     */
    fun autoDensity(size: AaVideoSize, diagonalInches: Double, usableWidthPx: Int): Pair<Int, String> {
        val worked = densityFor(size, diagonalInches)
        val most = (usableWidthPx * DP_BASE / MIN_USABLE_DP).coerceAtLeast(MIN_DENSITY)
        val diag = "%.1f".format(java.util.Locale.ROOT, diagonalInches)
        return if (worked <= most) {
            worked to "auto: frame diagonal over the phone's $diag in, x1.1, kept from $MIN_DENSITY to ${maxDensityFor(size)}; " +
                "${usableWidthPx * DP_BASE / worked} dp wide"
        } else {
            most to "auto: lowered from $worked to $most so that the usable $usableWidthPx px are $MIN_USABLE_DP dp wide, the app bar's icons fit"
        }
    }

    /**
     * The whole decision for [screen]. [landscapeSize] is the rider's size option ([PodLandscapeSize]): on its side it sets the density of the landscape frame (240, 280 or 320); upright only Large (16 % over, 655 dp of usable width) and Larger (20 % over, 600 dp) count, only for the 1080 frame
     * ([PodLandscapeSize.uprightLarge]), else the worked out density stays and the log says why.
     * [chosenDensity] is the rider's own density (0: worked out) and wins over it; it is used as it is and is NOT held to [MIN_DENSITY]..[MAX_DENSITY], which are the
     * limits of the worked out one only (the legibility test needs values like 126 or 250). [resolution] is [RESOLUTION_AUTO] (the ladder by the screen and [decoder]: [chooseSize]) or the rider's own 720 or 1080.
     * The area given to Android Auto is the whole screen in the position of [orientation] less the bar ([barThickness], which covers the cutout): the full screen is the picture and one thin bar, the
     * picture going to the screen's other edges. [measured] is the area the full screen really gave the last time ([plausibleMeasured]), width and height in that position: the margin is then for that.
     */
    @Suppress("LongParameterList") // the screen and the things that shape the plan, each with a default
    fun plan(
        screen: PodScreenSpec,
        resolution: Int = RESOLUTION_720,
        chosenDensity: Int = 0,
        anchor: AaAnchor = DEFAULT_ANCHOR,
        orientation: PodOrientation = PodOrientation.DEFAULT,
        measured: Pair<Int, Int>? = null,
        decoder: PodDecoderLimits = PodDecoderLimits.CAPABLE,
        landscapeSize: PodLandscapeSize = PodLandscapeSize.DEFAULT,
    ): PodVideo {
        val short = minOf(screen.widthPx, screen.heightPx)
        val long = maxOf(screen.widthPx, screen.heightPx)
        val sized = chooseSize(short, orientation.landscape, resolution, decoder)
        val size = sized.size
        val bar = barThickness(screen)
        // The bar takes its thickness off the screen's long side: a row at the top or the bottom of the upright screen, a column at the left or the right of the one on its side.
        val computedW = if (orientation.landscape) (long - bar).coerceAtLeast(0) else short
        val computedH = if (orientation.landscape) short else (long - bar).coerceAtLeast(0)
        val used = measured?.let { plausibleMeasured(computedW, computedH, it.first, it.second) }
        val areaW = used?.first ?: computedW
        val areaH = used?.second ?: computedH
        val diagonal = diagonalInches(screen)
        val margins = AaMargins.forAspect(size.width, size.height, areaW, areaH)
        val landscapeFrame = size.width > size.height
        // The density's origins, in this order: the rider's own number (a test key, wins over all), the size option (on its side, or upright Large or Larger with room for it; never the automatic one), the worked out one.
        val worked = autoDensity(size, diagonal, size.width - margins.marginW)
        val sizeAsked = chosenDensity <= 0 && !landscapeSize.automatic
        val usableW = size.width - margins.marginW
        val upright = if (sizeAsked && !landscapeFrame) PodLandscapeSize.uprightLarge(size, worked.first, usableW, landscapeSize) else null
        val ownSize = (sizeAsked && landscapeFrame) || upright?.density != null
        val auto = chosenDensity <= 0 && !ownSize
        return PodVideo(
            size = size,
            margins = margins,
            anchor = anchor,
            density = when {
                upright?.density != null -> upright.density
                ownSize -> landscapeSize.density
                auto -> worked.first
                else -> chosenDensity
            },
            densityAuto = auto,
            areaW = areaW,
            areaH = areaH,
            diagonalInches = diagonal,
            orientation = orientation,
            barPx = bar,
            sizeReason = sized.reason,
            densityReason = when {
                upright?.density != null -> upright.reason
                ownSize -> "chosen: size ${landscapeSize.name.lowercase()} (${landscapeSize.density}) for the phone on its side"
                upright != null -> "${worked.second}; ${upright.reason}"
                auto -> worked.second
                else -> "chosen: override of the density"
            },
        )
    }

    /**
     * The plan B: the dash's landscape 800x480, with no margin, at [density] (the dash's own), when Android Auto refuses the upright size again and again. Same anchor, area and phone as [plan].
     */
    fun landscapeFallback(plan: PodVideo, density: Int): PodVideo =
        plan.copy(size = AaVideoSize.LANDSCAPE_800X480, margins = AaMargins.NONE, density = density, densityAuto = false, seenW = 0, seenH = 0)

    /** What the plan is with no phone to ask (a test, or the phone's window not answering): a 1080x2400 phone of 6.7 inches under a 32 dp bar. */
    val REFERENCE_SCREEN = PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 0)
}
