package com.reau.app.card

import kotlin.math.abs
import kotlin.math.roundToLong

/** What the rider's wallpaper does about the weight of the picture's keyframe: how much it is softened, or [AUTO], the least that brings it under [WallpaperPixels.TARGET_BYTES]. */
enum class WallpaperSoftness(
    /** The blur's sigma in frame pixels; null for [AUTO], which picks one of [WallpaperPixels.AUTO_SIGMAS] (or none) by the picture's weight. */
    val sigma: Double?,
) {
    AUTO(null),
    OFF(0.0),
    LIGHT(0.8),
    MEDIUM(1.2),
    STRONG(1.8),
}

/** The three one-touch fits of the editor, and the free one: where the rider left the picture. */
enum class WallpaperFit { WHOLE, HEIGHT, COVER, FREE }

/**
 * How the rider's photo is put on the dash's 526×300 frame, small enough to keep next to the copy of the photo and to draw the frame again from it:
 * - [zoom]: the photo's size relative to the photo whole in the frame (1.0 is the whole photo, the least; more fills the frame and then crops it);
 * - [cx], [cy]: the point of the photo (a fraction of its width and height, after the turns) that sits at the middle of the frame;
 * - [turns]: quarter turns clockwise;
 * - [brightness], [contrast]: from -1 to 1, 0 is the photo as it is;
 * - [softness]: the light blur that keeps the keyframe small.
 * Nothing in it names a file or an address. [sanitized] is what the editor and the store keep: every number in its range.
 */
data class WallpaperParams(
    val zoom: Double = 1.0,
    val cx: Double = CENTRE,
    val cy: Double = CENTRE,
    val turns: Int = 0,
    val brightness: Double = 0.0,
    val contrast: Double = 0.0,
    val softness: WallpaperSoftness = WallpaperSoftness.AUTO,
) {
    /** The same, with every number in its range (a NaN, an infinity or a turn count out of range is its default) and rounded to four places, so that what is kept is short and compares as written. */
    fun sanitized(): WallpaperParams = WallpaperParams(
        zoom = zoom.finiteOr(1.0).coerceAtLeast(1.0).places(),
        cx = cx.finiteOr(CENTRE).coerceIn(0.0, 1.0).places(),
        cy = cy.finiteOr(CENTRE).coerceIn(0.0, 1.0).places(),
        turns = Math.floorMod(turns, TURNS),
        brightness = brightness.finiteOr(0.0).coerceIn(-1.0, 1.0).places(),
        contrast = contrast.finiteOr(0.0).coerceIn(-1.0, 1.0).places(),
        softness = softness,
    )

    /** The shortcut "Sol": the middle tones lifted to read the picture in daylight, no more contrast (it costs bytes); the rest as it was. */
    fun withSun(on: Boolean): WallpaperParams = copy(brightness = if (on) SUN_BRIGHTNESS else 0.0, contrast = 0.0)

    /** Whether the brightness and contrast are exactly those of the shortcut "Sol". */
    val sunOn: Boolean get() = same(brightness, SUN_BRIGHTNESS) && same(contrast, 0.0)

    /** The line kept in the store's `params.txt`: one version tag and the fields, always the same order. */
    fun serialized(): String {
        val p = sanitized()
        return "$VERSION;zoom=${p.zoom};cx=${p.cx};cy=${p.cy};turns=${p.turns};brightness=${p.brightness};contrast=${p.contrast};softness=${p.softness.name}"
    }

    companion object {
        const val CENTRE = 0.5
        const val TURNS = 4
        const val SUN_BRIGHTNESS = 0.5
        private const val VERSION = "v1"
        private const val PLACES = 10_000.0

        /** The parameters of a photo just chosen: the whole photo, centred, as it is, with the light blur only if the keyframe needs it. */
        val DEFAULT = WallpaperParams()

        /** The parameters in [line] (what [serialized] wrote); [DEFAULT] for a line of another version, empty, or one that does not read. A field that does not read is its default. */
        fun parse(line: String?): WallpaperParams {
            val parts = line?.trim()?.split(';').orEmpty()
            if (parts.firstOrNull() != VERSION) return DEFAULT
            val fields = parts.drop(1).mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            return WallpaperParams(
                zoom = fields["zoom"]?.toDoubleOrNull() ?: DEFAULT.zoom,
                cx = fields["cx"]?.toDoubleOrNull() ?: DEFAULT.cx,
                cy = fields["cy"]?.toDoubleOrNull() ?: DEFAULT.cy,
                turns = fields["turns"]?.toIntOrNull() ?: DEFAULT.turns,
                brightness = fields["brightness"]?.toDoubleOrNull() ?: DEFAULT.brightness,
                contrast = fields["contrast"]?.toDoubleOrNull() ?: DEFAULT.contrast,
                softness = WallpaperSoftness.entries.firstOrNull { it.name == fields["softness"] } ?: DEFAULT.softness,
            ).sanitized()
        }

        /** Whether two numbers are the same to the four places the parameters keep. */
        fun same(a: Double, b: Double): Boolean = abs(a - b) < 1.0 / PLACES

        private fun Double.finiteOr(fallback: Double): Double = if (isFinite()) this else fallback

        private fun Double.places(): Double = (this * PLACES).roundToLong() / PLACES
    }
}
