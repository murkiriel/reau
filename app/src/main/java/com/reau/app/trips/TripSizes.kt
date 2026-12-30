package com.reau.app.trips

/**
 * A size that the video of a trip may be written in: [wide] by [high] as the encoder takes it, [turned] when the standing picture lies on its side in it, its top to the left, and the file says to turn it back. [most] is
 * the highest bitrate that it is asked in. [margin] is what is left of its width, on each side of the standing picture, when the picture is not of whole blocks and the encoder takes only those: 1088 for 1080.
 */
internal data class TripSize(val wide: Int, val high: Int, val turned: Boolean, val most: Int, val margin: Int = 0) {
    /** How wide the standing picture is in it, without the margins. */
    val upright: Int get() = (if (turned) high else wide) - 2 * margin

    /** What the file says a player is to turn its pictures by, in degrees the way of the clock. */
    val hint: Int get() = if (turned) QUARTER else 0

    /** How a standing picture [drawn] pixels wide is drawn in it. */
    fun stand(drawn: Int): TripStand =
        TripStand(if (turned) 0f else margin.toFloat(), if (turned) (high - margin).toFloat() else 0f, -hint.toFloat(), upright / drawn.toFloat())

    private companion object {
        const val QUARTER = 90
    }
}

/** What a canvas does, in this order, before the standing picture is drawn on it: goes [across] and [down] so many pixels, turns by [turn] degrees and takes the [scale]. */
internal data class TripStand(val across: Float, val down: Float, val turn: Float, val scale: Float)

/** One H.264 encoder of the phone, as much of it as picking takes: whether it is one of the chip's, which sizes it takes, and its bitrates. */
internal class TripCodec(val name: String, val hardware: Boolean, val takes: (Int, Int) -> Boolean, val bitrates: IntRange)

/** An encoder and a size that it says it takes, with the bitrate to ask of it. */
internal data class TripPick(val name: String, val hardware: Boolean, val size: TripSize, val bitrate: Int)

/**
 * The sizes, the best first. Many phones' chips encode only pictures that lie, so the standing one goes on its side; and the encoder that Android has in software goes no further than 1620 blocks of 16 by 16 pixels,
 * 40500 of them a second and 2 Mbit/s: 432 by 768 is 1296 blocks, 38880 a second at 30 frames.
 */
internal val TRIP_SIZES = listOf(
    TripSize(720, 1_280, turned = false, most = 4_000_000), TripSize(1_280, 720, turned = true, most = 4_000_000),
    TripSize(432, 768, turned = false, most = 2_000_000), TripSize(768, 432, turned = true, most = 2_000_000),
)

/**
 * Full HD, asked for by the rider: standing or lying, and then in the 1088 of the chips that take only whole blocks, with the picture in the middle. 9 Mbit/s is the 4 of 720 by as many more pixels.
 */
internal val TRIP_SIZES_FULL = listOf(
    TripSize(1_080, 1_920, turned = false, most = 9_000_000), TripSize(1_920, 1_080, turned = true, most = 9_000_000),
    TripSize(1_088, 1_920, turned = false, most = 9_000_000, margin = 4), TripSize(1_920, 1_088, turned = true, most = 9_000_000, margin = 4),
)

/**
 * What to try to make a video with, in order: size by size, from the best on, and of each the chip's encoders before those in software. So a phone that takes the standing picture gets it from whoever takes it, before
 * any that would lay it on its side or make it smaller. One that fails is followed by the next. [fullHd] puts Full HD before all of those.
 */
internal fun tripPicks(codecs: List<TripCodec>, fullHd: Boolean = false): List<TripPick> {
    // The sorting keeps, among equals, the order that they were in.
    val chipFirst = codecs.sortedByDescending { it.hardware }
    return (if (fullHd) TRIP_SIZES_FULL + TRIP_SIZES else TRIP_SIZES).flatMap { size ->
        chipFirst.filter { it.takes(size.wide, size.high) }.map { TripPick(it.name, it.hardware, size, size.most.coerceIn(it.bitrates)) }
    }
}
