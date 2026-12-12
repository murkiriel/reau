package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The plan B of the pod's upright picture: failures counted, three in a row in the run, the landscape size asked from then on. */
class PodVideoFallbackTest {
    private val fallback = PodVideoFallback()
    private var now = 1_000L

    /** [PodVideoFallback.link] at the clock, which moves on [seconds] each call (10 s: a session long enough to count). */
    private fun PodVideoFallback.link(active: Boolean, seconds: Int = 10): PodVideoFallback.Failure? {
        now += seconds * 1_000L
        return link(active, now)
    }

    private fun sessionWithNoPicture() = run {
        fallback.link(true)
        fallback.link(false)
    }

    @Test
    fun `a session that ends with no picture is a failure, the third in a row is the last`() {
        assertEquals(PodVideoFallback.Failure(1, false), sessionWithNoPicture())
        assertEquals(PodVideoFallback.Failure(2, false), sessionWithNoPicture())
        assertFalse(fallback.landscape)
        assertEquals(PodVideoFallback.Failure(3, true), sessionWithNoPicture())
        assertTrue(fallback.landscape)
    }

    @Test
    fun `a session with a picture is no failure and starts the count again`() {
        sessionWithNoPicture()
        sessionWithNoPicture()
        fallback.link(true)
        fallback.picture()
        assertNull(fallback.link(false))
        assertEquals(PodVideoFallback.Failure(1, false), sessionWithNoPicture())
        assertFalse(fallback.landscape)
    }

    @Test
    fun `a picture in the middle of a session clears the failures already counted`() {
        sessionWithNoPicture()
        sessionWithNoPicture()
        fallback.link(true)
        fallback.picture()
        assertEquals(PodVideoFallback.Failure(1, false), run { fallback.link(false); sessionWithNoPicture() })
    }

    @Test
    fun `a session that stays open and silent is one failure, counted once, and not again when it ends`() {
        fallback.link(true)
        assertEquals(PodVideoFallback.Failure(1, false), fallback.silent())
        assertNull("the same session is counted once", fallback.silent())
        assertNull(fallback.link(false))
        fallback.link(true)
        assertEquals(PodVideoFallback.Failure(2, false), fallback.silent())
    }

    @Test
    fun `silence of a session that had a picture, or of none open, is nothing`() {
        assertNull(fallback.silent())
        fallback.link(true)
        fallback.picture()
        assertNull(fallback.silent())
    }

    @Test
    fun `the same state twice is no event`() {
        assertNull(fallback.link(false))
        fallback.link(true)
        assertNull(fallback.link(true))
        assertEquals(PodVideoFallback.Failure(1, false), fallback.link(false))
        assertNull(fallback.link(false))
    }

    @Test
    fun `after the plan B nothing more is counted, and a run that never asked for the upright size has none`() {
        repeat(3) { sessionWithNoPicture() }
        assertNull(sessionWithNoPicture())
        val landscape = PodVideoFallback(upright = false)
        assertTrue(landscape.landscape)
        landscape.link(true)
        assertNull(landscape.link(false))
    }

    @Test
    fun `another limit is the limit`() {
        val two = PodVideoFallback(limit = 2)
        two.link(true)
        assertEquals(PodVideoFallback.Failure(1, false), two.link(false))
        two.link(true)
        assertEquals(PodVideoFallback.Failure(2, true), two.link(false))
        assertEquals(3, PodVideoFallback.LIMIT)
    }

    @Test
    fun `a session that began before the picture and ends after it is not a failure even when the silence was told first`() {
        fallback.link(true)
        fallback.silent()
        fallback.picture()
        assertNull(fallback.link(false))
        assertEquals(PodVideoFallback.Failure(1, false), sessionWithNoPicture())
    }

    @Test
    fun `a session that ends because the pod was asked to stop is no failure, however many`() {
        repeat(5) {
            fallback.link(true)
            fallback.stopAsked()
            assertNull(fallback.link(false))
        }
        assertFalse(fallback.landscape)
        assertEquals("the stop is of that session only: the next one that ends alone counts", PodVideoFallback.Failure(1, false), sessionWithNoPicture())
    }

    @Test
    fun `a session shorter than five seconds is no failure and one of five seconds is`() {
        repeat(5) {
            fallback.link(true)
            assertNull(fallback.link(false, seconds = 4))
        }
        assertFalse(fallback.landscape)
        fallback.link(true)
        assertEquals(PodVideoFallback.Failure(1, false), fallback.link(false, seconds = 5))
        assertEquals(5_000L, PodVideoFallback.MIN_SESSION_MS)
    }

    @Test
    fun `three quick drops in a row never take the run to the landscape size`() {
        repeat(3) {
            fallback.link(true)
            fallback.link(false, seconds = 2)
        }
        assertFalse(fallback.landscape)
    }
}
