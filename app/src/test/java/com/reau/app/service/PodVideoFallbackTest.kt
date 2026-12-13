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
    fun `a session shorter than five seconds is no failure of its own and one of five seconds is`() {
        // Isolated short ones, a minute and more apart (an ignition's change of USB): left out, however many.
        repeat(5) {
            fallback.link(true)
            assertNull(fallback.link(false, seconds = 4))
            now += 70_000L
        }
        assertFalse(fallback.landscape)
        fallback.link(true)
        assertEquals(PodVideoFallback.Failure(1, false), fallback.link(false, seconds = 5))
        assertEquals(5_000L, PodVideoFallback.MIN_SESSION_MS)
    }

    @Test
    fun `three quick drops far apart never take the run to the landscape size`() {
        repeat(3) {
            fallback.link(true)
            fallback.link(false, seconds = 2)
            now += 90_000L
        }
        assertFalse(fallback.landscape)
    }

    @Test
    fun `three sessions that end in a second or two within a minute are a refusal of the size, and the third falls back`() {
        fallback.link(true)
        assertNull(fallback.link(false, seconds = 2))
        fallback.link(true, seconds = 5)
        assertNull(fallback.link(false, seconds = 2))
        fallback.link(true, seconds = 5)
        assertEquals(PodVideoFallback.Failure(3, true), fallback.link(false, seconds = 2))
        assertTrue(fallback.landscape)
        fallback.link(true)
        assertNull("after the plan B nothing more is counted", fallback.link(false, seconds = 2))
    }

    @Test
    fun `quick sessions spread over more than a minute, with a stop asked, or with a picture between them are no refusal`() {
        // The first one falls out of the window of a minute before the third ends.
        fallback.link(true)
        fallback.link(false, seconds = 2)
        fallback.link(true, seconds = 40)
        fallback.link(false, seconds = 2)
        fallback.link(true, seconds = 30)
        assertNull(fallback.link(false, seconds = 2))
        assertFalse(fallback.landscape)
        // A stop asked is not counted among them.
        val b = PodVideoFallback()
        repeat(5) {
            b.link(true)
            b.stopAsked()
            assertNull(b.link(false, seconds = 1))
        }
        assertFalse(b.landscape)
        assertEquals(60_000L, PodVideoFallback.QUICK_WINDOW_MS)
    }

    @Test
    fun `the window of a minute is exact - the third at exactly sixty seconds from the first counts, one millisecond more does not`() {
        val a = PodVideoFallback()
        a.link(true, 0L); a.link(false, 1_000L)
        a.link(true, 2_000L); a.link(false, 3_000L)
        a.link(true, 60_000L)
        assertEquals(PodVideoFallback.Failure(3, true), a.link(false, 61_000L)) // 60 s after the first's end at 1 s
        val b = PodVideoFallback()
        b.link(true, 0L); b.link(false, 1_000L)
        b.link(true, 2_000L); b.link(false, 3_000L)
        b.link(true, 60_001L)
        assertNull(b.link(false, 61_001L))
    }

    @Test
    fun `quick sessions before the picture do not make a refusal with the ones after it`() {
        val f = PodVideoFallback()
        f.link(true, 0L); assertNull(f.link(false, 1_000L))
        f.link(true, 2_000L); assertNull(f.link(false, 3_000L))
        f.link(true, 4_000L)
        f.picture()
        assertNull(f.link(false, 20_000L))
        f.link(true, 21_000L)
        assertNull("the size is proven: this is no third refusal", f.link(false, 22_000L))
        assertFalse(f.landscape)
    }

    @Test
    fun `once a picture came in the run, quick ends are never a refusal of the size`() {
        val f = PodVideoFallback()
        f.link(true, 0L)
        f.picture()
        assertNull(f.link(false, 20_000L))
        // Later in the same run three quick sessions with no picture within a minute: the size is proven, so nothing falls back.
        for (i in 0 until 6) {
            val t = 30_000L + i * 4_000L
            f.link(true, t)
            assertNull("quick end $i", f.link(false, t + 1_000L))
        }
        assertFalse(f.landscape)
        // A long one with no picture is still counted as before.
        f.link(true, 100_000L)
        assertEquals(PodVideoFallback.Failure(1, false), f.link(false, 110_000L))
    }
}
