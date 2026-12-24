package com.reau.app.web

import com.reau.app.aa.PhoneTouch
import com.reau.app.aa.PhoneTouch.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The browsers' strokes in the pod's mode are in the pixels of the pod's picture; with no picture of its own they are Android Auto's 800x480, as always. */
class WebStrokesPictureTest {
    private val sent = mutableListOf<PhoneTouch.Sent>()
    private fun json(a: String, x: Int, y: Int) = "{\"a\":\"$a\",\"x\":$x,\"y\":$y}"

    @Test
    fun `with the pod's picture a point is read inside its size, upright or on its side`() {
        val upright = WebPicture.forPod(720, 1228)
        val strokes = WebStrokes({ upright }) { sent += it }
        strokes.take(json("d", 575, 975))
        strokes.take(json("m", 300, 900))
        strokes.take(json("u", 0, 0))
        assertEquals(listOf(PhoneTouch.Sent(Action.DOWN, 575, 975), PhoneTouch.Sent(Action.MOVE, 300, 900), PhoneTouch.Sent(Action.UP, 0, 0)), sent)
        sent.clear()
        strokes.take(json("d", 576, 10))
        strokes.take(json("d", 10, 976))
        assertTrue("outside the picture: nothing goes", sent.isEmpty())

        val landscape = WebPicture.forPod(1280, 690)
        val side = WebStrokes({ landscape }) { sent += it }
        side.take(json("d", 1023, 543))
        side.take(json("u", 1023, 543))
        assertEquals(listOf(PhoneTouch.Sent(Action.DOWN, 1023, 543), PhoneTouch.Sent(Action.UP, 1023, 543)), sent)
    }

    @Test
    fun `the picture that is asked for each stroke is the one that rules it, so the plan B's new size counts`() {
        var now = WebPicture.forPod(720, 1228)
        val strokes = WebStrokes({ now }) { sent += it }
        strokes.take(json("d", 700, 10))
        assertTrue("700 is outside 576", sent.isEmpty())
        now = WebPicture.forPod(800, 480)
        strokes.take(json("d", 700, 10))
        assertEquals(1, sent.size)
    }

    @Test
    fun `with no picture of its own the strokes are the dash's 800x480, edge to edge`() {
        val strokes = WebStrokes { sent += it }
        strokes.take(json("d", 799, 479))
        strokes.take(json("u", 799, 479))
        assertEquals(2, sent.size)
        sent.clear()
        strokes.take(json("d", 800, 10))
        strokes.take(json("d", 10, 480))
        assertTrue(sent.isEmpty())
        val explicitNull = WebStrokes({ null }) { sent += it }
        explicitNull.take(json("d", 799, 479))
        assertEquals(1, sent.size)
    }
}
