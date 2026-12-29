package com.reau.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** From where the drawing in three dimensions is seen, and whose the fingers on it are. */
class TripViewTest {
    @Test
    fun `it opens from the south, looking down, and knows when it was moved`() {
        assertEquals(TripView(0f, 35f, 1f, 0f, 0f), TripView())
        assertTrue(TripView().isHome)
        for (moved in listOf(TripView().turned(10f, 0f), TripView().turned(0f, 10f), TripView().pinched(2f, 0f, 0f))) assertFalse("$moved", moved.isHome)
    }

    @Test
    fun `a finger turns it around, and tilts it no further than the ground or the top`() {
        assertEquals(TripView(yaw = 50f, pitch = 38f), TripView().turned(100f, 10f))
        assertEquals("around once", 40f, TripView().turned(800f, 0f).yaw, 0.001f)
        assertEquals("and the other way", 310f, TripView().turned(-100f, 0f).yaw, 0.001f)
        assertEquals(75f to 15f, TripView().turned(0f, 9_000f).pitch to TripView().turned(0f, -9_000f).pitch)
    }

    @Test
    fun `two fingers bring it near, up to eight times, and move it only as far as it is near`() {
        assertEquals(1f, TripView().pinched(0.2f, 0f, 0f).zoom)
        assertEquals(8f, TripView().pinched(100f, 0f, 0f).zoom)
        assertEquals("nothing to move", TripView(), TripView().pinched(1f, 0.3f, 0.3f))
        val near = TripView().pinched(3f, 0.4f, -9f)
        assertEquals(0.4f to -1f, near.panX to near.panY)
        assertTrue("pinched back, it is where it was", near.pinched(0.01f, 0f, 0f).isHome)
    }

    private fun grip(fingers: Int, dx: Float, dy: Float, from: TripGrip = TripGrip.UNDECIDED, taken: Boolean = false) = from.next(fingers, dx, dy, 8f, taken)

    @Test
    fun `a finger that goes sideways is the drawing's, and one that goes up or down is the page's`() {
        assertEquals(TripGrip.UNDECIDED, grip(1, 5f, 5f))
        assertEquals(TripGrip.TURN, grip(1, -9f, 3f))
        assertEquals(TripGrip.PASS, grip(1, 3f, 9f))
        assertEquals(TripGrip.PASS, grip(1, 9f, -12f))
        assertEquals("once turning, it tilts too", TripGrip.TURN, grip(1, 9f, 90f, TripGrip.TURN))
        assertEquals("once the page's, it stays so", TripGrip.PASS, grip(1, 90f, 0f, TripGrip.PASS))
        assertEquals(TripGrip.PASS, grip(2, 0f, 0f, TripGrip.PASS))
    }

    @Test
    fun `two fingers are the drawing's, unless the page was scrolling already`() {
        assertEquals(TripGrip.PINCH, grip(2, 0f, 0f))
        assertEquals(TripGrip.PINCH, grip(2, 0f, 0f, TripGrip.TURN))
        assertEquals("with one lifted it does not turn all at once", TripGrip.PINCH, grip(1, 90f, 0f, TripGrip.PINCH))
        assertEquals(TripGrip.PASS, grip(2, 0f, 0f, taken = true))
        assertEquals(TripGrip.PASS, grip(1, 30f, 0f, taken = true))
    }
}
