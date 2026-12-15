package com.reau.app.aa

import com.reau.app.video.CompositorMath
import com.reau.app.video.RectPx

/**
 * Where a finger on the Tripper Pod's full screen lands in Android Auto's frame, the one place that says it. Android Auto draws its screen centred inside the margin it was told (measured on a test
 * phone), but where its touch is measured from is not known: from the usable rectangle's own corner ([NO_OFFSET], what a head unit that works in the field is seen to send) or from the frame's
 * ([CENTER_OFFSET], the usable rectangle's corner added to the finger). The phone test decides; until then the default is [NO_OFFSET], and a key of the debug build ([com.reau.app.settings.REauSettings.podTouchOffset])
 * changes it with no new build.
 */
enum class PodTouchOffset {
    /** The finger is measured from the usable rectangle's top left corner, whatever the margin. */
    NO_OFFSET,

    /** The finger is measured from the frame's top left corner: the usable rectangle's own corner (half the margin, centred) is added. */
    CENTER_OFFSET,
    ;

    companion object {
        val DEFAULT = NO_OFFSET
    }
}

/**
 * Every finger on the Tripper Pod's full screen, as one touch event of the screen: its [action] (the screen's own: [Action.POINTER_DOWN] and [Action.POINTER_UP] for the second finger and the others), the
 * [actionIndex] of the finger the action is about (0 for a move), and all the fingers present, in the surface's own pixels, each with the id Android gave it.
 */
data class PodTouch(val action: Action, val actionIndex: Int, val pointers: List<Pointer>) {
    enum class Action { DOWN, MOVE, UP, POINTER_DOWN, POINTER_UP, CANCEL }

    data class Pointer(val id: Int, val x: Float, val y: Float)
}

/**
 * The fingers of the Tripper Pod's full screen into what Android Auto is sent: every finger in the same message, with its `pointerId` and the `action_index`, DOWN, POINTER_DOWN, MOVE, POINTER_UP, UP and
 * CANCEL passed on as they are (the finger that goes up stays in its own message's list; the index says which). A finger that goes down off the picture (the black bands) is dropped for good, with no
 * effect on the others: Android Auto never gets a move or a lift of a finger it was not told went down, and when the dropped one was the first the next finger that is taken starts the touch with a DOWN
 * (and the last one that is taken lifts it with an UP). Called from one thread (the screen's).
 */
class PodFingers {
    /** One finger as Android Auto gets it: [id] and the point of the frame. */
    data class Finger(val id: Int, val x: Int, val y: Int)

    /** What goes to Android Auto, and, for a finger that just went down, the finger of the screen it came from ([pressed], for the log's line). */
    data class Sent(val action: PodTouch.Action, val actionIndex: Int, val fingers: List<Finger>, val pressed: PodTouch.Pointer? = null)

    /** The fingers taken (went down on the picture) and not yet up, with the last point of each sent. */
    private val live = LinkedHashMap<Int, Finger>()

    /** Forgets every finger: a new session of Android Auto knows none of them, so no move or lift of an old finger must reach it. */
    fun reset() {
        live.clear()
    }

    /** Whether a touch is on, as far as Android Auto knows. */
    val down: Boolean get() = live.isNotEmpty()

    /**
     * [touch], the screen's own, as what to send, or null when nothing goes (a finger off the picture, or a move with no finger taken). [viewport] is where the usable rectangle [content] of the frame is
     * shown on the surface, in the surface's pixels ([CompositorMath.previewViewport]); [offset] where the point is measured from ([PodTouchOffset]).
     */
    fun next(touch: PodTouch, viewport: RectPx, content: RectPx, offset: PodTouchOffset): Sent? {
        val ready = minOf(viewport.w, viewport.h, content.w, content.h) > 0
        // With no picture to convert by only the end of a touch goes on (a CANCEL from the screen that left, at the last points sent).
        if (!ready && touch.action != PodTouch.Action.CANCEL) return null
        val at = { p: PodTouch.Pointer -> toFrame(p, viewport, content, offset) }
        return when (touch.action) {
            PodTouch.Action.DOWN, PodTouch.Action.POINTER_DOWN -> pressed(touch, viewport, at)
            PodTouch.Action.MOVE -> moved(touch, at)
            PodTouch.Action.POINTER_UP -> lifted(touch, at)
            PodTouch.Action.UP -> ended(touch, PodTouch.Action.UP, at, ready)
            PodTouch.Action.CANCEL -> ended(touch, PodTouch.Action.CANCEL, at, ready)
        }
    }

    private fun pressed(touch: PodTouch, viewport: RectPx, at: (PodTouch.Pointer) -> Finger): Sent? {
        if (touch.action == PodTouch.Action.DOWN) live.clear()
        val pointer = touch.pointers.getOrNull(touch.actionIndex)
        val inside = pointer != null && pointer.x >= viewport.x && pointer.x < viewport.right && pointer.y >= viewport.y && pointer.y < viewport.bottom
        if (pointer == null || !inside) return null
        val first = live.isEmpty()
        live[pointer.id] = at(pointer)
        val fingers = taken(touch, at)
        val action = if (first) PodTouch.Action.DOWN else PodTouch.Action.POINTER_DOWN
        return Sent(action, fingers.indexOfFirst { it.id == pointer.id }.coerceAtLeast(0), fingers, pressed = pointer)
    }

    private fun moved(touch: PodTouch, at: (PodTouch.Pointer) -> Finger): Sent? {
        val fingers = taken(touch, at)
        return if (fingers.isEmpty()) null else Sent(PodTouch.Action.MOVE, 0, fingers)
    }

    private fun lifted(touch: PodTouch, at: (PodTouch.Pointer) -> Finger): Sent? {
        val pointer = touch.pointers.getOrNull(touch.actionIndex) ?: return null
        if (pointer.id !in live) return null
        val fingers = taken(touch, at)
        val last = live.size == 1
        val index = fingers.indexOfFirst { it.id == pointer.id }.coerceAtLeast(0)
        live.remove(pointer.id)
        return Sent(if (last) PodTouch.Action.UP else PodTouch.Action.POINTER_UP, if (last) 0 else index, fingers)
    }

    /** The end of the touch ([action] UP or CANCEL): everything taken is let go; with no finger in the event (the screen left), the last points are what is sent. */
    private fun ended(touch: PodTouch, action: PodTouch.Action, at: (PodTouch.Pointer) -> Finger, ready: Boolean): Sent? {
        if (live.isEmpty()) return null
        val fingers = (if (ready) taken(touch, at) else emptyList()).ifEmpty { live.values.toList() }
        live.clear()
        return Sent(action, 0, fingers)
    }

    /** The fingers of [touch] that were taken, in the event's order, converted now; the last points are kept. */
    private fun taken(touch: PodTouch, at: (PodTouch.Pointer) -> Finger): List<Finger> =
        touch.pointers.filter { it.id in live }.map(at).also { for (f in it) live[f.id] = f }

    companion object {
        /** Where the usable rectangle [content] is shown on a surface of [width]×[height]: as big as fits, centred (nothing with no surface). */
        fun viewport(content: RectPx, width: Int, height: Int): RectPx = CompositorMath.previewViewport(content.w, content.h, width, height)

        /** The point of the frame under [p]: from the usable rectangle's own corner or from the frame's by [offset], held to the usable rectangle. */
        fun toFrame(p: PodTouch.Pointer, viewport: RectPx, content: RectPx, offset: PodTouchOffset): Finger {
            val ux = ((p.x - viewport.x) * content.w / viewport.w).toInt().coerceIn(0, content.w - 1)
            val uy = ((p.y - viewport.y) * content.h / viewport.h).toInt().coerceIn(0, content.h - 1)
            return when (offset) {
                PodTouchOffset.NO_OFFSET -> Finger(p.id, ux, uy)
                PodTouchOffset.CENTER_OFFSET -> Finger(p.id, content.x + ux, content.y + uy)
            }
        }
    }
}

/**
 * The finger's offset for each touch, read when a NEW touch begins and held to its end: the test key of the debug build ([com.reau.app.settings.REauSettings.podTouchOffset]) counts at once, with no Desligar and
 * Ligar, and a touch never changes its way of measuring in the middle. [read] gives the offset as it is saved now.
 */
class PodTouchOffsetReader(private val read: () -> PodTouchOffset) {
    private var held = PodTouchOffset.DEFAULT

    /** The offset for an event of the screen: [newTouch] (a DOWN with no finger down) reads it again, the others keep the one the touch began with. */
    fun forEvent(newTouch: Boolean): PodTouchOffset {
        if (newTouch) held = read()
        return held
    }
}
