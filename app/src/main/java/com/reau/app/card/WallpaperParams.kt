package com.reau.app.card

import kotlin.math.roundToLong

/**
 * What is done about the weight of the picture's keyframe: how much it is softened, or [AUTO], the least that brings it under [WallpaperPixels.SHARP_BYTES], the video's cap. The rider is not asked:
 * the frame is always drawn with [AUTO] (the picture goes as it is when it weighs up to the video's cap, and only a heavier one is softened); the fixed blurs are what [AUTO] tries, one after another.
 */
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
 * Nothing in it names a file or an address. [sanitized] is what the editor and the store keep: every number in its range. A line kept by an earlier version may carry brightness,
 * contrast and softness: they are no longer read (the photo is neither toned nor given a blur of the rider's choosing), and the line is kept without them from the next save.
 */
data class WallpaperParams(
    val zoom: Double = 1.0,
    val cx: Double = CENTRE,
    val cy: Double = CENTRE,
    val turns: Int = 0,
) {
    /** The same, with every number in its range (a NaN, an infinity or a turn count out of range is its default) and rounded to four places, so that what is kept is short and compares as written. */
    fun sanitized(): WallpaperParams = WallpaperParams(
        zoom = zoom.finiteOr(1.0).coerceAtLeast(1.0).places(),
        cx = cx.finiteOr(CENTRE).coerceIn(0.0, 1.0).places(),
        cy = cy.finiteOr(CENTRE).coerceIn(0.0, 1.0).places(),
        turns = Math.floorMod(turns, TURNS),
    )

    /** The line kept in the store's `params.txt`: one version tag and the fields, always the same order. */
    fun serialized(): String {
        val p = sanitized()
        return "$VERSION;zoom=${p.zoom};cx=${p.cx};cy=${p.cy};turns=${p.turns}"
    }

    companion object {
        const val CENTRE = 0.5
        const val TURNS = 4
        private const val VERSION = "v1"
        private const val PLACES = 10_000.0

        /** The parameters of a photo just chosen: the whole photo, centred. */
        val DEFAULT = WallpaperParams()

        /** The parameters in [line] (what [serialized] wrote); [DEFAULT] for a line of another version, empty, or one that does not read. A field that does not read is its default; fields of an earlier version that are gone are left unread. */
        fun parse(line: String?): WallpaperParams {
            val parts = line?.trim()?.split(';').orEmpty()
            if (parts.firstOrNull() != VERSION) return DEFAULT
            val fields = parts.drop(1).mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            return WallpaperParams(
                zoom = fields["zoom"]?.toDoubleOrNull() ?: DEFAULT.zoom,
                cx = fields["cx"]?.toDoubleOrNull() ?: DEFAULT.cx,
                cy = fields["cy"]?.toDoubleOrNull() ?: DEFAULT.cy,
                turns = fields["turns"]?.toIntOrNull() ?: DEFAULT.turns,
            ).sanitized()
        }

        private fun Double.finiteOr(fallback: Double): Double = if (isFinite()) this else fallback

        private fun Double.places(): Double = (this * PLACES).roundToLong() / PLACES
    }
}
