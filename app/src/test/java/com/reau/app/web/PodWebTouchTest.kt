package com.reau.app.web

import com.reau.app.aa.PhoneTouch
import com.reau.app.aa.PodFingers
import com.reau.app.aa.PodTouch
import com.reau.app.aa.PodTouchOffset
import com.reau.app.aa.PodTouchOffsetReader
import com.reau.app.video.AaAnchor
import com.reau.app.video.PodOrientation
import com.reau.app.video.PodVideo
import com.reau.app.video.PodVideoPlan
import com.reau.app.video.RectPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The browser's touch in the pod's mode: the same conversion as the full screen's finger, in the four positions the pod is held, with the offset, the announced rectangle and the fingers of a session.
 */
class PodWebTouchTest {
    private fun planOf(orientation: PodOrientation, anchor: AaAnchor = AaAnchor.CENTER): PodVideo =
        PodVideoPlan.plan(PodVideoPlan.REFERENCE_SCREEN, orientation = orientation, anchor = anchor)

    private class Rig(plan: PodVideo, offset: () -> PodTouchOffset = { PodTouchOffset.NO_OFFSET }) {
        var plan = plan
        val sent = mutableListOf<PodFingers.Sent>()
        val touch = PodWebTouch({ this.plan }, { WebPicture.forPod(this.plan.touchContent.w, this.plan.touchContent.h) }, PodTouchOffsetReader(offset)) { sent += it }
        val picture: WebPicture get() = WebPicture.forPod(plan.touchContent.w, plan.touchContent.h)
    }

    private fun down(x: Int, y: Int) = PhoneTouch.Sent(PhoneTouch.Action.DOWN, x, y)

    @Test
    fun `a point of the browser's picture lands in the announced usable rectangle, by the same rule as the full screen's finger, in the four positions`() {
        for (orientation in PodOrientation.entries) {
            val rig = Rig(planOf(orientation))
            val content = rig.plan.touchContent
            val shown = rig.picture
            val points = listOf(0 to 0, shown.width - 1 to shown.height - 1, shown.width / 2 to shown.height / 2, 7 to shown.height - 3, shown.width - 5 to 11, 2 to 2, 6 to 6, 10 to 10)
            for ((x, y) in points) {
                rig.sent.clear()
                val sent = assertNotNull_(rig.touch.touched(down(x, y)))
                val finger = sent.fingers.single()
                val wantX = ((x + 0.5) * content.w / shown.width).toInt().coerceIn(0, content.w - 1)
                val wantY = ((y + 0.5) * content.h / shown.height).toInt().coerceIn(0, content.h - 1)
                assertEquals("${orientation.degrees}: x of $x,$y", wantX, finger.x)
                assertEquals("${orientation.degrees}: y of $x,$y", wantY, finger.y)
                assertTrue("inside the announced rectangle", finger.x in 0 until content.w && finger.y in 0 until content.h)
                assertEquals(listOf(sent), rig.sent)
                rig.touch.touched(PhoneTouch.Sent(PhoneTouch.Action.UP, x, y))
            }
        }
    }

    private fun assertNotNull_(sent: PodFingers.Sent?): PodFingers.Sent = sent.also { assertNotNull("something was sent", it) }!!

    @Test
    fun `it is the very conversion of a finger on a full screen that shows the same rectangle`() {
        for (orientation in PodOrientation.entries) {
            val plan = planOf(orientation)
            val content = plan.touchContent
            val rig = Rig(plan)
            val shown = rig.picture
            // A full screen of exactly the usable rectangle's size: the finger at the same fraction of it.
            val viewport = PodFingers.viewport(plan.content, content.w, content.h)
            assertEquals(RectPx(0, 0, content.w, content.h), viewport)
            for ((x, y) in listOf(3 to 5, shown.width / 3 to shown.height / 2, shown.width - 2 to shown.height - 2)) {
                val fullScreen = PodFingers()
                val pointer = PodTouch.Pointer(0, (x + 0.5f) * content.w / shown.width, (y + 0.5f) * content.h / shown.height)
                val want = fullScreen.next(PodTouch(PodTouch.Action.DOWN, 0, listOf(pointer)), viewport, content, PodTouchOffset.NO_OFFSET)!!
                val got = rig.touch.touched(down(x, y))!!
                assertEquals("${orientation.degrees} at $x,$y", want.fingers.single().x, got.fingers.single().x)
                assertEquals("${orientation.degrees} at $x,$y", want.fingers.single().y, got.fingers.single().y)
                assertEquals(want.action, got.action)
                rig.touch.touched(PhoneTouch.Sent(PhoneTouch.Action.UP, x, y))
            }
        }
    }

    @Test
    fun `the offset is the debug build's key, read when a touch begins and held to its end, and adds the rectangle's corner for the centre offset`() {
        var offset = PodTouchOffset.NO_OFFSET
        val plan = planOf(PodOrientation.DEG_0)
        val content = plan.touchContent
        assertTrue("the plan has a margin, or the test says nothing", content.x > 0)
        val rig = Rig(plan) { offset }
        val shown = rig.picture
        val plain = rig.touch.touched(down(100, 200))!!.fingers.single()
        rig.touch.touched(PhoneTouch.Sent(PhoneTouch.Action.MOVE, 100, 200))
        offset = PodTouchOffset.CENTER_OFFSET
        val moved = rig.touch.touched(PhoneTouch.Sent(PhoneTouch.Action.MOVE, 100, 200))!!.fingers.single()
        assertEquals("held to the end of the touch", plain.x, moved.x)
        rig.touch.touched(PhoneTouch.Sent(PhoneTouch.Action.UP, 100, 200))
        val centred = rig.touch.touched(down(100, 200))!!.fingers.single()
        assertEquals(plain.x + content.x, centred.x)
        assertEquals(plain.y + content.y, centred.y)
        assertTrue(centred.x < content.x + content.w && shown.width > 0)
    }

    @Test
    fun `the point is measured in the announced rectangle, not in the frame that really arrives`() {
        val announced = planOf(PodOrientation.DEG_0)
        // The decoder says the frame is 1080x1920, not the 720x1280 asked: the real rectangle is larger, the one Android Auto was told is not.
        val seen = announced.withSeen(1080, 1920)
        assertTrue("the test needs a frame of another size", seen.content != seen.touchContent)
        val rig = Rig(seen)
        val shown = rig.picture
        val got = rig.touch.touched(down(shown.width - 1, shown.height - 1))!!.fingers.single()
        assertEquals(((shown.width - 0.5) * announced.touchContent.w / shown.width).toInt(), got.x)
        assertTrue(got.x < announced.touchContent.w && got.y < announced.touchContent.h)
    }

    @Test
    fun `the browser's finger has an id the screen's fingers never have`() {
        assertTrue(PodWebTouch.FINGER_ID >= 100)
    }

    @Test
    fun `every action of the browser is the screen's own, one for one`() {
        assertEquals(PodTouch.Action.DOWN, PodWebTouch.actionOf(PhoneTouch.Action.DOWN))
        assertEquals(PodTouch.Action.MOVE, PodWebTouch.actionOf(PhoneTouch.Action.MOVE))
        assertEquals(PodTouch.Action.UP, PodWebTouch.actionOf(PhoneTouch.Action.UP))
        assertEquals(PodTouch.Action.CANCEL, PodWebTouch.actionOf(PhoneTouch.Action.CANCEL))
    }

    @Test
    fun `a stroke goes down, moves and lifts as one finger with the browser's own id, and the end goes with the last point`() {
        val rig = Rig(planOf(PodOrientation.DEG_90))
        val a = rig.touch.touched(down(10, 10))!!
        assertEquals(PodTouch.Action.DOWN, a.action)
        assertEquals(PodWebTouch.FINGER_ID, a.fingers.single().id)
        assertEquals(PodTouch.Action.MOVE, rig.touch.touched(PhoneTouch.Sent(PhoneTouch.Action.MOVE, 20, 30))!!.action)
        assertEquals(PodTouch.Action.UP, rig.touch.touched(PhoneTouch.Sent(PhoneTouch.Action.UP, 21, 31))!!.action)
        assertNull("a lift with nothing down is dropped", rig.touch.touched(PhoneTouch.Sent(PhoneTouch.Action.UP, 1, 1)))
        assertNull("so is a move", rig.touch.touched(PhoneTouch.Sent(PhoneTouch.Action.MOVE, 1, 1)))
        rig.touch.touched(down(40, 40))
        val cancelled = rig.touch.touched(PhoneTouch.Sent(PhoneTouch.Action.CANCEL, 41, 42))!!
        assertEquals(PodTouch.Action.CANCEL, cancelled.action)
        assertFalse(rig.sent.isEmpty())
    }

    @Test
    fun `a new session knows no finger of the old one`() {
        val rig = Rig(planOf(PodOrientation.DEG_0))
        rig.touch.touched(down(10, 10))
        rig.touch.reset()
        assertNull("no move of a finger the new session was never told of", rig.touch.touched(PhoneTouch.Sent(PhoneTouch.Action.MOVE, 12, 12)))
        assertNull(rig.touch.touched(PhoneTouch.Sent(PhoneTouch.Action.UP, 12, 12)))
    }

    @Test
    fun `the plan B's new rectangle is the one a point is converted into`() {
        val rig = Rig(planOf(PodOrientation.DEG_0))
        val before = rig.touch.touched(down(100, 100))!!.fingers.single()
        rig.touch.touched(PhoneTouch.Sent(PhoneTouch.Action.UP, 100, 100))
        rig.plan = PodVideoPlan.landscapeFallback(rig.plan, 160)
        val after = rig.touch.touched(down(100, 100))!!.fingers.single()
        val content = rig.plan.touchContent
        assertEquals(800, content.w)
        assertEquals(((100.5) * content.w / rig.picture.width).toInt(), after.x)
        assertTrue(before.x != after.x)
    }

    @Test
    fun `the touch of the browser and the touch of the full screen do not share a finger`() {
        val rig = Rig(planOf(PodOrientation.DEG_0))
        val fullScreen = PodFingers()
        val plan = rig.plan
        val viewport = PodFingers.viewport(plan.content, 700, 1200)
        fullScreen.next(PodTouch(PodTouch.Action.DOWN, 0, listOf(PodTouch.Pointer(0, 100f, 100f))), viewport, plan.touchContent, PodTouchOffset.NO_OFFSET)
        assertTrue(fullScreen.down)
        val web = rig.touch.touched(down(50, 50))!!
        assertEquals("the browser's first finger is a DOWN, whatever the screen's finger is doing", PodTouch.Action.DOWN, web.action)
        assertTrue(fullScreen.down)
    }
}
