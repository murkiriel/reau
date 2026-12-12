package com.reau.app.video

import com.reau.app.aa.AaVideoSize
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * What the phone's screen is, for the Tripper Pod mode's upright picture: the window's size in pixels as it is held now, the dots per inch the screen really has on each axis ([xdpi], [ydpi]),
 * the density the system calls its own ([densityDpi], for when the real ones are not believable), [barPx] of fixed bar at the top of the picture and [topInsetPx] of display cutout above it.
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
) {
    val content: RectPx get() = margins.contentRect(size.width, size.height, anchor)

    /** The line of the ride log: all that Android Auto is told about the picture, and where the numbers came from. No identifier of the phone is in it. */
    fun logLine(): String =
        "pod video asked of Android Auto: ${size.label}, margins ${margins.marginW}x${margins.marginH}, anchor $anchor " +
            "(usable ${content.w}x${content.h} at ${content.x},${content.y}), density $density (${if (densityAuto) "worked out" else "chosen"}, " +
            "phone diagonal ${"%.1f".format(java.util.Locale.ROOT, diagonalInches)} in), area given ${areaW}x$areaH"
}

/**
 * The Tripper Pod mode's upright picture: which of Android Auto's two H.264 upright sizes, the margins for the area it is given, and the density. Pure arithmetic; the phone's own readings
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

    /** The 10 % that makes the text a little larger than the phone's own. */
    private const val LEGIBILITY = 1.1

    /** A phone's diagonal when nothing says it. */
    private const val PHONE_INCHES = 6.0
    private const val SANE_INCHES_MIN = 3.0
    private const val SANE_INCHES_MAX = 13.0

    /** Where Android Auto draws inside the margin: centred, measured on the owner's phone on 12/12/2026 (the bands on the two sides were 86 and 87 px). */
    val DEFAULT_ANCHOR = AaAnchor.CENTER

    /** The upright size for a phone whose short side is [shortSidePx] pixels. */
    fun sizeFor(shortSidePx: Int, highRes: Boolean): AaVideoSize {
        if (!highRes) return AaVideoSize.PORTRAIT_720X1280
        val small = AaVideoSize.PORTRAIT_720X1280
        val large = AaVideoSize.PORTRAIT_1080X1920
        return if (kotlin.math.abs(shortSidePx - large.width) < kotlin.math.abs(shortSidePx - small.width)) large else small
    }

    /**
     * How deep the display cutout is, from the four edges' insets: the cutout is at one edge (or two), and what the picture keeps clear at the top is its depth whichever edge the phone
     * reports it on (the screen is read upright, but the window may be asked while the phone lies on its side).
     */
    fun cutoutDepth(top: Int, bottom: Int, left: Int, right: Int): Int = maxOf(maxOf(top, bottom), maxOf(left, right)).coerceAtLeast(0)

    /** The phone's diagonal in inches from its real dots per inch, or, when that is not a phone's (3 to 13 inches), from the density the system calls its own, or a phone's usual 6 inches. */
    fun diagonalInches(screen: PodScreenSpec): Double {
        val w = screen.widthPx.toDouble()
        val h = screen.heightPx.toDouble()
        val sized = w > 0 && h > 0
        val real = if (sized && screen.xdpi > 0f && screen.ydpi > 0f) hypot(w / screen.xdpi, h / screen.ydpi) else 0.0
        val byDensity = if (sized && screen.densityDpi > 0) hypot(w, h) / screen.densityDpi else 0.0
        return listOf(real, byDensity).firstOrNull { it in SANE_INCHES_MIN..SANE_INCHES_MAX } ?: PHONE_INCHES
    }

    /** The density for the frame [size] on a phone of [diagonalInches]: its diagonal in pixels over the phone's, times 1.1, kept from [MIN_DENSITY] to [MAX_DENSITY]. */
    fun densityFor(size: AaVideoSize, diagonalInches: Double): Int =
        (hypot(size.width.toDouble(), size.height.toDouble()) / diagonalInches * LEGIBILITY).roundToInt().coerceIn(MIN_DENSITY, MAX_DENSITY)

    /**
     * The whole decision for [screen]. [chosenDensity] is the rider's own density (0: worked out); it is used as it is and is NOT held to [MIN_DENSITY]..[MAX_DENSITY], which are the
     * limits of the worked out one only (the legibility test needs values like 126 or 250). [highRes] the internal option of the larger size.
     * The area given to Android Auto is the screen held upright, without the bar and the cutout above it.
     */
    fun plan(
        screen: PodScreenSpec,
        highRes: Boolean = false,
        chosenDensity: Int = 0,
        anchor: AaAnchor = DEFAULT_ANCHOR,
    ): PodVideo {
        val short = minOf(screen.widthPx, screen.heightPx)
        val long = maxOf(screen.widthPx, screen.heightPx)
        val size = sizeFor(short, highRes)
        val areaW = short
        val areaH = (long - screen.barPx - screen.topInsetPx).coerceAtLeast(0)
        val diagonal = diagonalInches(screen)
        val auto = chosenDensity <= 0
        return PodVideo(
            size = size,
            margins = AaMargins.forAspect(size.width, size.height, areaW, areaH),
            anchor = anchor,
            density = if (auto) densityFor(size, diagonal) else chosenDensity,
            densityAuto = auto,
            areaW = areaW,
            areaH = areaH,
            diagonalInches = diagonal,
        )
    }

    /**
     * The plan B: the dash's landscape 800x480, with no margin, at [density] (the dash's own), when Android Auto refuses the upright size again and again. Same anchor, area and phone as [plan].
     */
    fun landscapeFallback(plan: PodVideo, density: Int): PodVideo =
        plan.copy(size = AaVideoSize.LANDSCAPE_800X480, margins = AaMargins.NONE, density = density, densityAuto = false)

    /** What the plan is with no phone to ask (a test, or the phone's window not answering): a 1080x2400 phone of 6.7 inches under a 32 dp bar. */
    val REFERENCE_SCREEN = PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 0)
}
