package com.reau.app.ui

import android.view.MotionEvent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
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
    fun `the room of a system bar at an edge is that edge's`() {
        val pads = BarPads(Dp(1f), Dp(2f), Dp(3f), Dp(4f))
        assertEquals(listOf(1f, 3f, 2f, 4f), PodOrientation.BarEdge.entries.map { pads.at(it).value })
    }

    private val ldr = LayoutDirection.Ltr

    @Test
    fun `the picture leaves only the bar's thickness at the bar's edge, whatever the system's bars`() {
        val thick = Dp(32f)
        for (e in PodOrientation.BarEdge.entries) {
            val gap = pictureGap(e, thick)
            val sides = mapOf(
                PodOrientation.BarEdge.TOP to gap.calculateTopPadding(),
                PodOrientation.BarEdge.BOTTOM to gap.calculateBottomPadding(),
                PodOrientation.BarEdge.LEFT to gap.calculateLeftPadding(ldr),
                PodOrientation.BarEdge.RIGHT to gap.calculateRightPadding(ldr),
            )
            for ((side, room) in sides) assertEquals("$e bar, the picture's $side", if (side == e) 32f else 0f, room.value, 0f)
        }
    }

    @Test
    fun `the bar's box grows by the system bar's room at its edge only, and the picture's gap does not follow it`() {
        val thick = Dp(32f)
        val pads = BarPads(Dp(40f), Dp(105f), Dp(20f), Dp(25f))
        val none = BarPads(Dp(0f), Dp(0f), Dp(0f), Dp(0f))
        for (e in PodOrientation.BarEdge.entries) {
            assertEquals("$e: the box with no system bar", 32f, barRoom(e, thick, none).value, 0f)
            assertEquals("$e: the box with the bars", 32f + pads.at(e).value, barRoom(e, thick, pads).value, 0f)
        }
        assertEquals("the very bug: a navigation bar that shows for an instant at the bottom must not change the picture", 0f, pictureGap(PodOrientation.BarEdge.TOP, thick).calculateBottomPadding().value, 0f)
    }

    @Test
    fun `the bar's buttons keep out from under the system bars the bar reaches`() {
        val pads = BarPads(Dp(40f), Dp(105f), Dp(20f), Dp(25f))
        fun inner(e: PodOrientation.BarEdge) = barInner(e, pads).let { listOf(it.calculateTopPadding().value, it.calculateBottomPadding().value, it.calculateLeftPadding(ldr).value, it.calculateRightPadding(ldr).value) }
        // top, bottom, left, right
        assertEquals("a row at the top: the status bar and both sides", listOf(40f, 0f, 20f, 25f), inner(PodOrientation.BarEdge.TOP))
        assertEquals("a row at the bottom: the navigation bar and both sides", listOf(0f, 105f, 20f, 25f), inner(PodOrientation.BarEdge.BOTTOM))
        assertEquals("a column at the left: the left side and both ends", listOf(40f, 105f, 20f, 0f), inner(PodOrientation.BarEdge.LEFT))
        assertEquals("a column at the right: the right side and both ends", listOf(40f, 105f, 0f, 25f), inner(PodOrientation.BarEdge.RIGHT))
    }
}
