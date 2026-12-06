package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The long swipe that takes a phone out of the pocket's plan B ([PocketSwipe]): one finger, straight, long and quick; what the cloth does is not it. */
class PocketSwipeTest {
    private val width = 1_000f

    /** The finger goes from (x0, y0) to (x1, y1) in [steps] moves over [ms]; whether the gesture was done and at which move. */
    private fun PocketSwipe.drag(x0: Float, y0: Float, x1: Float, y1: Float, ms: Long, steps: Int = 10, fingers: Int = 1): Int? {
        begin(x0, y0, 0, width)
        for (i in 1..steps) {
            if (move(x0 + (x1 - x0) * i / steps, y0 + (y1 - y0) * i / steps, ms * i / steps, fingers)) return i
        }
        return null
    }

    @Test
    fun `one finger straight across sixty percent of the width in a second is the gesture, and it says so once`() {
        val swipe = PocketSwipe()
        assertEquals("done at the ninth of ten moves, 630 px", 9, swipe.drag(100f, 800f, 800f, 800f, 1_000))
        assertFalse("said once", swipe.move(900f, 800f, 1_100, 1))
        assertEquals("vertical and diagonal ones too", 9, PocketSwipe().drag(500f, 100f, 500f, 800f, 1_000))
        assertEquals(9, PocketSwipe().drag(100f, 100f, 700f, 500f, 1_000))
        assertEquals(0.6f, PocketSwipe.MIN_FRACTION, 0f)
    }

    @Test
    fun `a short one, a slow one and one that goes back are not the gesture`() {
        assertEquals("59 percent", null, PocketSwipe().drag(100f, 800f, 689f, 800f, 1_000, steps = 59))
        assertEquals("slow: 2.1 s", null, PocketSwipe().drag(100f, 800f, 700f, 800f, 2_100, steps = 21))
        val winding = PocketSwipe()
        winding.begin(100f, 100f, 0, width)
        // A line that wanders (1800 px of path) and ends 600 px from where it began: a scribble, not a swipe.
        val xs = listOf(400f, 100f, 400f, 100f, 700f)
        assertFalse(xs.withIndex().any { (i, x) -> winding.move(x, 100f, 100L * (i + 1), 1) })
        assertEquals(2_000L, PocketSwipe.MAX_MS)
    }

    @Test
    fun `just in time is the gesture, a long press and a second finger are not`() {
        assertEquals("600 px at exactly 2 s", 10, PocketSwipe().drag(100f, 800f, 700f, 800f, 2_000))
        // A finger held in place for as long as you like: no distance.
        val press = PocketSwipe()
        press.begin(500f, 500f, 0, width)
        assertFalse((1..50).any { press.move(500f + it % 3, 500f, 100L * it, 1) })
        // The cloth with two contacts: cancelled for the rest of the touch, however long the line.
        assertEquals(null, PocketSwipe().drag(100f, 800f, 900f, 800f, 1_000, fingers = 2))
        val two = PocketSwipe()
        two.begin(100f, 800f, 0, width)
        assertFalse(two.move(300f, 800f, 100, 2))
        assertFalse("back to one finger: still the same touch, so still cancelled", two.move(900f, 800f, 200, 1))
        assertFalse(two.following)
        two.end()
        assertEquals("a new touch begins again", 9, two.drag(100f, 800f, 800f, 800f, 1_000))
    }
}
