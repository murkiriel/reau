package com.reau.app.trips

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
    fun `a chip that takes only pictures that lie gets the standing one on its side, and software a smaller one`() {
        val picks = tripPicks(listOf(small, chip))
        assertEquals(listOf("chip 1280x720", "chip 432x768", "chip 768x432", "software 432x768", "software 768x432"), said(picks))
        assertTrue(picks.first().size.turned)
        assertEquals(720, picks.first().size.upright)
        assertEquals(listOf(432, 432), picks.drop(3).map { it.size.upright })
    }

    @Test
    fun `a phone that takes it standing has it so, the chip's before any in software`() {
        val picks = tripPicks(listOf(codec("software", false, 2_048, 2_048), codec("chip", true, 2_048, 2_048)))
        assertEquals("chip 720x1280", said(picks).first())
        assertEquals(4, picks.takeWhile { it.hardware }.size)
        assertEquals("software 720x1280", said(picks)[4])
    }

    @Test
    fun `in software the largest picture is first, whoever takes it`() {
        val picks = tripPicks(listOf(small, codec("other", false, 1_920, 1_088)))
        assertEquals(listOf("other 1280x720", "software 432x768", "software 768x432", "other 432x768", "other 768x432"), said(picks))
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
