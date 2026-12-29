package com.reau.app.trips

import java.io.File
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which encoder of the phone makes the video of a trip, and in which size: what each says it takes is made up here as phones have said it. */
class TripSizesTest {
    /** An encoder that takes pictures of up to [wide] by [high] pixels and [blocks] blocks of 16 by 16. */
    private fun codec(name: String, hardware: Boolean, wide: Int, high: Int, blocks: Int = Int.MAX_VALUE, rates: IntRange = 1..50_000_000) =
        TripCodec(name, hardware, { w, h -> w <= wide && h <= high && (w + 15) / 16 * ((h + 15) / 16) <= blocks }, rates)

    private val chip = codec("chip", true, 1_920, 1_088)
    private val small = codec("software", false, 1_920, 1_088, blocks = 1_620, rates = 1..2_000_000)

    private fun said(picks: List<TripPick>) = picks.map { "${it.name} ${it.size.wide}x${it.size.high}" }

    @Test
    fun `a chip that takes only pictures that lie comes after who takes the picture standing, and before a smaller one`() {
        val picks = tripPicks(listOf(small, chip))
        assertEquals(listOf("chip 1280x720", "chip 432x768", "software 432x768", "chip 768x432", "software 768x432"), said(picks))
        assertTrue(picks.first().size.turned)
        assertEquals(720, picks.first().size.upright)
        val any = tripPicks(listOf(chip, codec("software", false, 2_048, 2_048)))
        assertEquals("standing in software before the chip lying", listOf("software 720x1280", "chip 1280x720", "software 1280x720"), said(any).take(3))
    }

    @Test
    fun `a phone that takes it standing has it so, the chip's before software in each size`() {
        val picks = tripPicks(listOf(codec("software", false, 2_048, 2_048), codec("chip", true, 2_048, 2_048)))
        assertEquals(
            listOf("chip 720x1280", "software 720x1280", "chip 1280x720", "software 1280x720", "chip 432x768", "software 432x768", "chip 768x432", "software 768x432"),
            said(picks),
        )
    }

    @Test
    fun `a chip that does not take 720 leaves it to software before a smaller one`() {
        val weak = codec("chip", true, 768, 768)
        assertEquals("software 720x1280", said(tripPicks(listOf(weak, codec("software", false, 2_048, 2_048)))).first())
    }

    @Test
    fun `the standing picture is drawn whole in every size, and the file's turn stands it up again`() {
        for (size in TRIP_SIZES) {
            val stand = size.stand(TripEncoder.WIDE)
            for ((x, y) in listOf(0f to 0f, 720f to 0f, 0f to 1_280f, 720f to 1_280f)) {
                // As a canvas does it: the last asked for is done first to the point.
                val turn = Math.toRadians(stand.turn.toDouble())
                val across = x * stand.scale
                val down = y * stand.scale
                val u = (across * cos(turn) - down * sin(turn)).roundToInt()
                val v = (across * sin(turn) + down * cos(turn) + stand.down).roundToInt()
                assertTrue("$size: $u, $v is on the picture", u in 0..size.wide && v in 0..size.high)
                // As a player does it, a quarter the way of the clock.
                val seen = if (size.hint == 90) size.high - v to u else u to v
                assertEquals("$size: $x, $y", (x * stand.scale).roundToInt() to (y * stand.scale).roundToInt(), seen)
            }
        }
    }

    @Test
    fun `the encoder draws so and tells the file so, and what fails in the file is said to be the file's`() {
        val encoder = File("src/main/java/com/reau/app/trips/TripEncoder.kt").readText()
        assertTrue("val stand = pick.size.stand(WIDE)\n" in encoder)
        assertTrue("canvas.translate(0f, stand.down)\n            canvas.rotate(stand.turn)\n            canvas.scale(stand.scale, stand.scale)\n" in encoder)
        assertTrue("stand(canvas)\n                draw(canvas, frame)\n" in encoder)
        assertTrue("muxer.setOrientationHint(pick.size.hint)\n" in encoder)
        assertTrue("writing { MediaMuxer(file.path, " in encoder)
        assertTrue("writing { muxer.writeSampleData(track, picture, info) }" in encoder)
    }

    @Test
    fun `the bitrate is that of the size, within what the encoder takes`() {
        assertEquals(listOf(4_000_000, 2_000_000, 2_000_000), tripPicks(listOf(chip)).map { it.bitrate })
        assertEquals(listOf(2_000_000, 2_000_000), tripPicks(listOf(small)).map { it.bitrate })
        assertEquals(listOf(4_000_000, 3_000_000, 3_000_000), tripPicks(listOf(codec("odd", true, 1_920, 1_088, rates = 3_000_000..9_000_000))).map { it.bitrate })
        assertEquals(emptyList<TripPick>(), tripPicks(listOf(codec("tiny", true, 320, 240))))
    }

    @Test
    fun `every size is one of whole blocks, standing 9 by 16`() {
        for (size in TRIP_SIZES) {
            assertEquals("$size", 0, size.wide % 16 + size.high % 16)
            val (wide, high) = if (size.turned) size.high to size.wide else size.wide to size.high
            assertEquals("$size", wide * 16, high * 9)
        }
    }
}
