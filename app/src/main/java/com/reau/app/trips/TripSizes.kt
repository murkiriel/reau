package com.reau.app.trips

/**
 * A size that the video of a trip may be written in: [wide] by [high] as the encoder takes it, [turned] when the standing picture lies on its side in it, its top to the left, and the file says to turn it back. [most] is
 * the highest bitrate that it is asked in.
 */
internal data class TripSize(val wide: Int, val high: Int, val turned: Boolean, val most: Int) {
    /** How wide the standing picture is in it. */
    val upright: Int get() = if (turned) high else wide
}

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
 * What to try to make a video with, in order: the chip's encoders first, each with the sizes that it takes from the best on; then those in software, the largest pictures first whoever takes them. One that fails is
 * followed by the next.
 */
internal fun tripPicks(codecs: List<TripCodec>): List<TripPick> {
    val all = codecs.flatMap { codec ->
        TRIP_SIZES.filter { codec.takes(it.wide, it.high) }.map { TripPick(codec.name, codec.hardware, it, it.most.coerceIn(codec.bitrates)) }
    }
    val (chip, software) = all.partition { it.hardware }
    // The sorting keeps, among equals, the order that they were in: an encoder's standing picture before its turned one.
    return chip + software.sortedByDescending { it.size.wide * it.size.high }
}
