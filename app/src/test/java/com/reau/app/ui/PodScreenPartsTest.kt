package com.reau.app.ui

import android.view.MotionEvent
import com.reau.app.aa.PodTouch
import com.reau.app.video.PodOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure parts of the Pod's full screen: the question on Back, the screen's events as fingers, and the check of the rotation the system gave. */
class PodScreenPartsTest {
    @Test
    fun `the system's Back asks and does not leave, the bar's arrow leaves at once`() {
        var left = 0
        val back = PodScreenBack { left++ }
        assertFalse(back.asking)
        back.systemBack()
        assertTrue(back.asking)
        assertEquals("the question only asks", 0, left)
        back.barBack()
        assertEquals(1, left)
        assertFalse(back.asking)
    }

    @Test
    fun `yes on the question leaves, stay and the dialog's own Back keep the screen`() {
        var left = 0
        val back = PodScreenBack { left++ }
        back.systemBack()
        back.stay()
        assertFalse(back.asking)
        assertEquals(0, left)
        back.systemBack()
        back.confirm()
        assertEquals(1, left)
        assertFalse(back.asking)
    }

    @Test
    fun `the bar's arrow leaves even with the question open`() {
        var left = 0
        val back = PodScreenBack { left++ }
        back.systemBack()
        back.barBack()
        assertEquals(1, left)
        assertFalse(back.asking)
    }

    @Test
    fun `the six actions are fingers with every pointer, its id and the action index, the others are nothing`() {
        val ids = intArrayOf(3, 8)
        val xs = floatArrayOf(10f, 20f)
        val ys = floatArrayOf(30f, 40f)
        val pairs = listOf(
            MotionEvent.ACTION_DOWN to PodTouch.Action.DOWN, MotionEvent.ACTION_POINTER_DOWN to PodTouch.Action.POINTER_DOWN, MotionEvent.ACTION_MOVE to PodTouch.Action.MOVE,
            MotionEvent.ACTION_POINTER_UP to PodTouch.Action.POINTER_UP, MotionEvent.ACTION_UP to PodTouch.Action.UP, MotionEvent.ACTION_CANCEL to PodTouch.Action.CANCEL,
        )
        for ((raw, action) in pairs) {
            val touch = PodTouch(action, 1, listOf(PodTouch.Pointer(3, 10f, 30f), PodTouch.Pointer(8, 20f, 40f)))
            assertEquals(touch, PodTouchEvents.of(raw, 1, ids, xs, ys))
        }
        for (other in listOf(MotionEvent.ACTION_OUTSIDE, MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_SCROLL)) assertNull("$other", PodTouchEvents.of(other, 0, ids, xs, ys))
    }

    @Test
    fun `a rotation the system did not give is a line for the log, the one it gave is none`() {
        for (o in PodOrientation.entries) assertNull(PodRotationCheck.line(o, o.displayRotation))
        val ignored = PodRotationCheck.line(PodOrientation.DEG_180, 0)!!
        assertTrue(ignored, "180 degrees" in ignored && "rotation 2" in ignored && "rotation 0" in ignored && "ignored" in ignored)
        assertTrue("not known" in PodRotationCheck.line(PodOrientation.DEG_90, null)!!)
    }

    @Test
    fun `no system bar shows only when every room is nothing, and the room at an edge is that edge's`() {
        val zero = androidx.compose.ui.unit.Dp(0f)
        val one = androidx.compose.ui.unit.Dp(1f)
        assertTrue(BarPads(zero, zero, zero, zero).none)
        assertFalse(BarPads(one, zero, zero, zero).none)
        assertFalse(BarPads(zero, one, zero, zero).none)
        assertFalse(BarPads(zero, zero, one, zero).none)
        assertFalse(BarPads(zero, zero, zero, one).none)
        val pads = BarPads(androidx.compose.ui.unit.Dp(1f), androidx.compose.ui.unit.Dp(2f), androidx.compose.ui.unit.Dp(3f), androidx.compose.ui.unit.Dp(4f))
        assertEquals(listOf(1f, 3f, 2f, 4f), PodOrientation.BarEdge.entries.map { pads.at(it).value })
    }
}
