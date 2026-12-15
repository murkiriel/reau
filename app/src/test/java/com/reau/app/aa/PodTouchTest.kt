package com.reau.app.aa

import com.reau.app.video.CompositorMath
import com.reau.app.video.PodOrientation
import com.reau.app.video.PodScreenSpec
import com.reau.app.video.PodVideoPlan
import com.reau.app.video.RectPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fingers of the Tripper Pod's full screen into Android Auto's frame: every finger in the message with its id and the action index, the actions passed on as they are, the conversion of a point of the
 * surface into one of the frame by the margin's usable rectangle, in the two places the touch may be measured from ([PodTouchOffset]) and in the four positions of the phone.
 */
class PodTouchTest {
    private val fingers = PodFingers()

    /** An upright frame 720x1280 with a margin of 124 on the width, centred: usable 596x1280 at x = 62. */
    private val content = RectPx(62, 0, 596, 1280)

    /** The surface of 1080x2320 (the area the margin was made for): the usable rectangle is shown as big as fits, which is all of it but a pixel or two. */
    private val surfaceW = 1080
    private val surfaceH = 2320
    private val viewport = CompositorMath.previewViewport(content.w, content.h, surfaceW, surfaceH)

    private fun p(id: Int, x: Float, y: Float) = PodTouch.Pointer(id, x, y)

    private fun next(action: PodTouch.Action, index: Int, vararg pointers: PodTouch.Pointer, offset: PodTouchOffset = PodTouchOffset.NO_OFFSET) =
        fingers.next(PodTouch(action, index, pointers.toList()), viewport, content, offset)

    @Test
    fun `the default is no offset, the way a head unit that works in the field is seen to send it`() {
        assertEquals(PodTouchOffset.NO_OFFSET, PodTouchOffset.DEFAULT)
        assertEquals(listOf(PodTouchOffset.NO_OFFSET, PodTouchOffset.CENTER_OFFSET), PodTouchOffset.entries)
    }

    @Test
    fun `with no offset the finger is measured from the usable rectangle's corner, and with the centre offset from the frame's`() {
        val centre = p(1, viewport.x + viewport.w / 2f, viewport.y + viewport.h / 2f)
        val plain = next(PodTouch.Action.DOWN, 0, centre)!!
        assertEquals(listOf(PodFingers.Finger(1, 298, 640)), plain.fingers)
        val other = PodFingers().next(PodTouch(PodTouch.Action.DOWN, 0, listOf(centre)), viewport, content, PodTouchOffset.CENTER_OFFSET)!!
        assertEquals("the frame's own centre: 62 + 298", listOf(PodFingers.Finger(1, 360, 640)), other.fingers)
    }

    @Test
    fun `the corners of the picture are the corners of the usable rectangle in both offsets and are held to it`() {
        val topLeft = p(0, viewport.x.toFloat(), viewport.y.toFloat())
        val bottomRight = p(1, viewport.right - 0.5f, viewport.bottom - 0.5f)
        assertEquals(PodFingers.Finger(0, 0, 0), next(PodTouch.Action.DOWN, 0, topLeft)!!.fingers.single())
        assertEquals(PodFingers.Finger(1, 595, 1279), next(PodTouch.Action.POINTER_DOWN, 1, topLeft, bottomRight)!!.fingers[1])
        val centre = PodFingers()
        assertEquals(PodFingers.Finger(0, 62, 0), centre.next(PodTouch(PodTouch.Action.DOWN, 0, listOf(topLeft)), viewport, content, PodTouchOffset.CENTER_OFFSET)!!.fingers.single())
        val far = centre.next(PodTouch(PodTouch.Action.MOVE, 0, listOf(p(0, 5000f, 9000f))), viewport, content, PodTouchOffset.CENTER_OFFSET)!!
        assertEquals("a finger that leaves the picture stays on the usable rectangle's edge", PodFingers.Finger(0, 657, 1279), far.fingers.single())
    }

    @Test
    fun `two fingers go in the same message with their own ids and the action index, the finger that goes up is still in the list`() {
        val a = p(7, 500f, 600f)
        val b = p(9, 700f, 900f)
        assertEquals(PodTouch.Action.DOWN, next(PodTouch.Action.DOWN, 0, a)!!.action)
        val second = next(PodTouch.Action.POINTER_DOWN, 1, a, b)!!
        assertEquals(PodTouch.Action.POINTER_DOWN, second.action)
        assertEquals(1, second.actionIndex)
        assertEquals(listOf(7, 9), second.fingers.map { it.id })
        val move = next(PodTouch.Action.MOVE, 0, p(7, 510f, 610f), p(9, 710f, 910f))!!
        assertEquals(PodTouch.Action.MOVE, move.action)
        assertEquals(0, move.actionIndex)
        assertEquals(2, move.fingers.size)
        val up = next(PodTouch.Action.POINTER_UP, 0, p(7, 510f, 610f), p(9, 710f, 910f))!!
        assertEquals("the middle lift goes as POINTER_UP", PodTouch.Action.POINTER_UP, up.action)
        assertEquals(0, up.actionIndex)
        assertEquals("the one that rises is still in the list; the index says which", listOf(7, 9), up.fingers.map { it.id })
        val last = next(PodTouch.Action.UP, 0, p(9, 710f, 910f))!!
        assertEquals(PodTouch.Action.UP, last.action)
        assertEquals(listOf(9), last.fingers.map { it.id })
        assertFalse(fingers.down)
    }

    @Test
    fun `the lift of the first finger in the middle keeps the second one going, and its own lift ends the touch`() {
        val a = p(0, 500f, 600f)
        val b = p(1, 700f, 900f)
        next(PodTouch.Action.DOWN, 0, a)
        next(PodTouch.Action.POINTER_DOWN, 1, a, b)
        assertEquals(PodTouch.Action.POINTER_UP, next(PodTouch.Action.POINTER_UP, 0, a, b)!!.action)
        assertEquals("only the second is left", listOf(1), next(PodTouch.Action.MOVE, 0, p(1, 705f, 905f))!!.fingers.map { it.id })
        assertEquals(PodTouch.Action.UP, next(PodTouch.Action.UP, 0, p(1, 705f, 905f))!!.action)
    }

    @Test
    fun `the lift of the second finger is a POINTER_UP with its own index, and the lift of the only finger taken is an UP though a dropped one is still down`() {
        val a = p(0, 500f, 600f)
        val b = p(1, 700f, 900f)
        next(PodTouch.Action.DOWN, 0, a)
        next(PodTouch.Action.POINTER_DOWN, 1, a, b)
        val second = next(PodTouch.Action.POINTER_UP, 1, a, b)!!
        assertEquals(PodTouch.Action.POINTER_UP, second.action)
        assertEquals("the index is the finger that rises", 1, second.actionIndex)
        // Now one taken finger and one that went down on the band (dropped, still on the glass): the lift of the taken one is the lift of the touch.
        val narrow = RectPx(100, 0, 500, 1000)
        val g = PodFingers()
        val onBand = p(5, 20f, 400f)
        val onPicture = p(6, 300f, 400f)
        val send = { act: PodTouch.Action, i: Int, ps: List<PodTouch.Pointer> -> g.next(PodTouch(act, i, ps), narrow, RectPx(0, 0, 500, 1000), PodTouchOffset.NO_OFFSET) }
        send(PodTouch.Action.DOWN, 0, listOf(onPicture))
        assertNull(send(PodTouch.Action.POINTER_DOWN, 1, listOf(onPicture, onBand)))
        val lift = send(PodTouch.Action.POINTER_UP, 0, listOf(onPicture, onBand))!!
        assertEquals(PodTouch.Action.UP, lift.action)
        assertEquals(0, lift.actionIndex)
        assertFalse(g.down)
    }

    @Test
    fun `a cancel goes as a cancel with every finger and ends the touch`() {
        val a = p(0, 500f, 600f)
        val b = p(1, 700f, 900f)
        next(PodTouch.Action.DOWN, 0, a)
        next(PodTouch.Action.POINTER_DOWN, 1, a, b)
        val cancel = next(PodTouch.Action.CANCEL, 0, a, b)!!
        assertEquals(PodTouch.Action.CANCEL, cancel.action)
        assertEquals(listOf(0, 1), cancel.fingers.map { it.id })
        assertFalse(fingers.down)
        assertNull("nothing more of that touch", next(PodTouch.Action.MOVE, 0, a, b))
        assertNull("a cancel with nothing down sends nothing", next(PodTouch.Action.CANCEL, 0, a))
    }

    @Test
    fun `the screen that leaves takes the fingers back with a cancel at the last points, even with no picture shown`() {
        next(PodTouch.Action.DOWN, 0, p(3, 540f, 1160f))
        val left = fingers.next(PodTouch(PodTouch.Action.CANCEL, 0, emptyList()), RectPx(0, 0, 0, 0), content, PodTouchOffset.NO_OFFSET)!!
        assertEquals(PodTouch.Action.CANCEL, left.action)
        assertEquals(listOf(3), left.fingers.map { it.id })
        assertEquals(298, left.fingers.single().x)
    }

    @Test
    fun `a finger that goes down off the picture is dropped alone, with no harm to the other and no move or lift of its own`() {
        val narrow = RectPx(100, 0, 500, 1000) // the picture is narrower than the surface: black bands
        val onBand = p(5, 20f, 400f)
        val onPicture = p(6, 300f, 400f)
        val g = PodFingers()
        val send = { a: PodTouch.Action, i: Int, ps: List<PodTouch.Pointer> -> g.next(PodTouch(a, i, ps), narrow, RectPx(0, 0, 500, 1000), PodTouchOffset.NO_OFFSET) }
        assertNull("the first finger is on the band: dropped", send(PodTouch.Action.DOWN, 0, listOf(onBand)))
        val second = send(PodTouch.Action.POINTER_DOWN, 1, listOf(onBand, onPicture))!!
        assertEquals("the second finger starts the touch, with a DOWN", PodTouch.Action.DOWN, second.action)
        assertEquals(listOf(6), second.fingers.map { it.id })
        assertEquals(0, second.actionIndex)
        assertEquals("the dropped finger is not in the moves", listOf(6), send(PodTouch.Action.MOVE, 0, listOf(onBand, onPicture))!!.fingers.map { it.id })
        assertNull("its lift is not sent", send(PodTouch.Action.POINTER_UP, 0, listOf(onBand, onPicture)))
        assertEquals("the last finger taken lifts the touch", PodTouch.Action.UP, send(PodTouch.Action.UP, 0, listOf(onPicture))!!.action)
    }

    @Test
    fun `a move or a lift with nothing down, or with no picture, sends nothing`() {
        assertNull(next(PodTouch.Action.MOVE, 0, p(0, 500f, 600f)))
        assertNull(next(PodTouch.Action.UP, 0, p(0, 500f, 600f)))
        assertNull(next(PodTouch.Action.POINTER_UP, 0, p(0, 500f, 600f)))
        assertNull(PodFingers().next(PodTouch(PodTouch.Action.DOWN, 0, listOf(p(0, 5f, 5f))), RectPx(0, 0, 0, 0), content, PodTouchOffset.NO_OFFSET))
        assertNull(PodFingers().next(PodTouch(PodTouch.Action.DOWN, 0, emptyList()), viewport, content, PodTouchOffset.NO_OFFSET))
    }

    @Test
    fun `a new DOWN forgets what an earlier touch left, so a touch that was never lifted does not stick`() {
        next(PodTouch.Action.DOWN, 0, p(0, 500f, 600f))
        val again = next(PodTouch.Action.DOWN, 0, p(4, 520f, 620f))!!
        assertEquals(PodTouch.Action.DOWN, again.action)
        assertEquals(listOf(4), again.fingers.map { it.id })
    }

    @Test
    fun `the picture's four corners are the usable rectangle's four corners in every position of the phone and both offsets`() {
        // The window is turned by the system with the activity, so a finger comes in the surface's own pixels whatever the position: the same arithmetic, the plan's own frame and area.
        for (orientation in PodOrientation.entries) {
            val plan = PodVideoPlan.plan(PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 0), orientation = orientation)
            val usable = plan.content
            val area = CompositorMath.previewViewport(usable.w, usable.h, plan.areaW, plan.areaH)
            for (offset in PodTouchOffset.entries) {
                val dx = if (offset == PodTouchOffset.CENTER_OFFSET) usable.x else 0
                val dy = if (offset == PodTouchOffset.CENTER_OFFSET) usable.y else 0
                val first = PodFingers()
                val corner = { x: Float, y: Float -> first.next(PodTouch(PodTouch.Action.DOWN, 0, listOf(p(0, x, y))), area, usable, offset)!!.fingers.single().also { first.next(PodTouch(PodTouch.Action.UP, 0, listOf(p(0, x, y))), area, usable, offset) } }
                val tl = corner(area.x.toFloat(), area.y.toFloat())
                val br = corner(area.right - 0.01f, area.bottom - 0.01f)
                assertEquals("$orientation $offset left", dx to dy, tl.x to tl.y)
                assertEquals("$orientation $offset right", dx + usable.w - 1 to dy + usable.h - 1, br.x to br.y)
                assertEquals("landscape frames for the phone on its side", orientation.landscape, plan.size.width > plan.size.height)
            }
        }
    }

    @Test
    fun `a message of several fingers is the proto's pointer data with each id and the action index`() {
        val out = mutableListOf<AapMessage>()
        val input = AaInput(send = { out += it }, log = {}, touchClockUs = { 5L })
        input.sendFingers(PodTouch.Action.POINTER_DOWN, 1, listOf(PodFingers.Finger(4, 10, 20), PodFingers.Finger(8, 30, 40)))
        val report = com.reau.app.aa.proto.Input.InputReport.parseFrom(out.single().data.copyOfRange(out.single().dataOffset, out.single().size))
        val touch = report.touchEvent
        assertEquals(com.reau.app.aa.proto.Input.TouchEvent.PointerAction.TOUCH_ACTION_POINTER_DOWN, touch.action)
        assertEquals(1, touch.actionIndex)
        assertEquals(listOf(4 to (10 to 20), 8 to (30 to 40)), touch.pointerDataList.map { it.pointerId to (it.x to it.y) })
        assertEquals(5L, report.timestamp)
        for ((action, proto) in mapOf(
            PodTouch.Action.DOWN to com.reau.app.aa.proto.Input.TouchEvent.PointerAction.TOUCH_ACTION_DOWN,
            PodTouch.Action.MOVE to com.reau.app.aa.proto.Input.TouchEvent.PointerAction.TOUCH_ACTION_MOVE,
            PodTouch.Action.UP to com.reau.app.aa.proto.Input.TouchEvent.PointerAction.TOUCH_ACTION_UP,
            PodTouch.Action.POINTER_UP to com.reau.app.aa.proto.Input.TouchEvent.PointerAction.TOUCH_ACTION_POINTER_UP,
            PodTouch.Action.CANCEL to com.reau.app.aa.proto.Input.TouchEvent.PointerAction.TOUCH_ACTION_CANCEL,
        )) {
            out.clear()
            input.sendFingers(action, 0, listOf(PodFingers.Finger(0, 1, 2)))
            val sentAction = com.reau.app.aa.proto.Input.InputReport.parseFrom(out.single().data.copyOfRange(out.single().dataOffset, out.single().size)).touchEvent.action
            assertEquals(action.name, proto, sentAction)
        }
    }

    @Test
    fun `one finger with id 0 is the very bytes of the dash's one-finger touch`() {
        val one = mutableListOf<AapMessage>()
        val many = mutableListOf<AapMessage>()
        AaInput(send = { one += it }, log = {}, touchClockUs = { 9L }).sendTouch(PhoneTouch.Action.DOWN, 120, 340)
        AaInput(send = { many += it }, log = {}, touchClockUs = { 9L }).sendFingers(PodTouch.Action.DOWN, 0, listOf(PodFingers.Finger(0, 120, 340)))
        assertTrue(one.single().data.copyOfRange(one.single().dataOffset, one.single().size).contentEquals(many.single().data.copyOfRange(many.single().dataOffset, many.single().size)))
    }

    @Test
    fun `a frame that arrives in another size than the announced one gets the fingers in the announced frame's space`() {
        val plan = PodVideoPlan.plan(PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 0)).withSeen(1080, 1920)
        val shown = CompositorMath.previewViewport(plan.content.w, plan.content.h, plan.areaW, plan.areaH)
        val g = PodFingers()
        // What PodSides does: the viewport of the real frame's rectangle, the conversion by the announced frame's.
        val tl = g.next(PodTouch(PodTouch.Action.DOWN, 0, listOf(p(0, shown.x.toFloat(), shown.y.toFloat()))), shown, plan.touchContent, PodTouchOffset.NO_OFFSET)!!
        assertEquals(PodFingers.Finger(0, 0, 0), tl.fingers.single())
        val br = g.next(PodTouch(PodTouch.Action.MOVE, 0, listOf(p(0, shown.right - 0.01f, shown.bottom - 0.01f))), shown, plan.touchContent, PodTouchOffset.NO_OFFSET)!!
        assertEquals("the corner of the announced 720x1280's usable rectangle (596x1280), not of the real frame's", PodFingers.Finger(0, 595, 1279), br.fingers.single())
        val real = PodFingers().next(PodTouch(PodTouch.Action.DOWN, 0, listOf(p(0, shown.right - 0.01f, shown.bottom - 0.01f))), shown, plan.content, PodTouchOffset.NO_OFFSET)!!
        assertEquals("with the real frame it would have been another space", PodFingers.Finger(0, 893, 1919), real.fingers.single())
    }

    @Test
    fun `a reset forgets every finger, so no move or lift of an old one goes to a new session`() {
        next(PodTouch.Action.DOWN, 0, p(0, 500f, 600f))
        next(PodTouch.Action.POINTER_DOWN, 1, p(0, 500f, 600f), p(1, 700f, 900f))
        assertTrue(fingers.down)
        fingers.reset()
        assertFalse(fingers.down)
        assertNull(next(PodTouch.Action.MOVE, 0, p(0, 510f, 610f), p(1, 710f, 910f)))
        assertNull(next(PodTouch.Action.POINTER_UP, 1, p(0, 510f, 610f), p(1, 710f, 910f)))
        assertNull(next(PodTouch.Action.UP, 0, p(0, 510f, 610f)))
        assertNull(next(PodTouch.Action.CANCEL, 0, p(0, 510f, 610f)))
        assertEquals("a new touch starts clean", PodTouch.Action.DOWN, next(PodTouch.Action.DOWN, 0, p(2, 500f, 600f))!!.action)
    }

    @Test
    fun `the offset is read when a new touch begins and held to its end, so the test key counts at once and never in the middle of a touch`() {
        var saved = PodTouchOffset.NO_OFFSET
        var reads = 0
        val reader = PodTouchOffsetReader { reads++; saved }
        assertEquals(PodTouchOffset.NO_OFFSET, reader.forEvent(newTouch = true))
        saved = PodTouchOffset.CENTER_OFFSET
        assertEquals("a move of the same touch keeps its offset", PodTouchOffset.NO_OFFSET, reader.forEvent(newTouch = false))
        assertEquals("the lift too", PodTouchOffset.NO_OFFSET, reader.forEvent(newTouch = false))
        assertEquals("the next touch reads what is saved now", PodTouchOffset.CENTER_OFFSET, reader.forEvent(newTouch = true))
        saved = PodTouchOffset.NO_OFFSET
        assertEquals(PodTouchOffset.CENTER_OFFSET, reader.forEvent(newTouch = false))
        assertEquals(PodTouchOffset.NO_OFFSET, reader.forEvent(newTouch = true))
        assertEquals("only a new touch reads", 3, reads)
        assertEquals("before any touch it is the default", PodTouchOffset.DEFAULT, PodTouchOffsetReader { PodTouchOffset.CENTER_OFFSET }.forEvent(newTouch = false))
    }
}
