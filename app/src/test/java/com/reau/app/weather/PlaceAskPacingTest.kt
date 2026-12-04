package com.reau.app.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How often a current place is asked of Android ([PlaceAskPacing]): the first time at once, then not before the gap, and again after a reset. */
class PlaceAskPacingTest {
    @Test
    fun `the first ask is always allowed`() {
        assertTrue(PlaceAskPacing().mayAsk(0L))
        assertTrue(PlaceAskPacing().mayAsk(123L))
    }

    @Test
    fun `after an ask the next one waits the whole gap`() {
        val pacing = PlaceAskPacing()
        pacing.asked(1_000_000L)
        assertFalse(pacing.mayAsk(1_000_000L))
        assertFalse(pacing.mayAsk(1_000_000L + PlaceAskPacing.GAP_MS - 1))
        assertTrue(pacing.mayAsk(1_000_000L + PlaceAskPacing.GAP_MS))
    }

    @Test
    fun `the gap is shorter than the pace of the fetch, so each fetch has its own ask`() {
        assertEquals(5 * 60_000L, PlaceAskPacing.GAP_MS)
        assertTrue(PlaceAskPacing.GAP_MS < WeatherKeeper.REFRESH_MS)
        val pacing = PlaceAskPacing()
        pacing.asked(0L)
        assertTrue(pacing.mayAsk(WeatherKeeper.REFRESH_MS))
    }

    @Test
    fun `a reset (the weather was switched off) lets the next ask go at once`() {
        val pacing = PlaceAskPacing()
        pacing.asked(1_000_000L)
        pacing.reset()
        assertTrue(pacing.mayAsk(1_000_001L))
    }
}
