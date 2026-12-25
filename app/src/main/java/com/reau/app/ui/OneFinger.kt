package com.reau.app.ui

import android.view.MotionEvent
import com.reau.app.aa.PhoneTouch

/**
 * The one finger of the dash mode's "Tela do Android Auto" ([PhoneTouch] has no more): the one that went down first is followed by its pointer id until it lifts, and every other one is ignored. When it
 * lifts with another still on the screen the touch ends where IT was, never jumping to the other one (whose moves then say nothing until a new first finger goes down). A cancel of the system ends the
 * touch too. No Android view in it: tested on the JVM.
 */
internal class OneFinger {
    private var followed: Int? = null

    /** [masked] is `MotionEvent.getActionMasked()`, [actionIndex] its `getActionIndex()` and [ids], [xs], [ys] the fingers in the event's order. Null when nothing goes to Android Auto. */
    fun next(masked: Int, actionIndex: Int, ids: IntArray, xs: FloatArray, ys: FloatArray): PhoneTouch? {
        if (masked == MotionEvent.ACTION_DOWN) followed = ids.getOrNull(0)
        val at = ids.indexOfFirst { it == followed }
        val action = when (masked) {
            MotionEvent.ACTION_DOWN -> PhoneTouch.Action.DOWN
            MotionEvent.ACTION_MOVE -> PhoneTouch.Action.MOVE
            MotionEvent.ACTION_POINTER_UP -> PhoneTouch.Action.UP.takeIf { at == actionIndex }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> PhoneTouch.Action.UP
            else -> null
        }
        if (action == null || at < 0) return null
        if (action == PhoneTouch.Action.UP) followed = null
        return PhoneTouch(action, xs[at], ys[at])
    }

    /** The same from a real event. */
    fun next(event: MotionEvent): PhoneTouch? {
        val n = event.pointerCount
        return next(
            event.actionMasked, event.actionIndex,
            IntArray(n) { event.getPointerId(it) }, FloatArray(n) { event.getX(it) }, FloatArray(n) { event.getY(it) },
        )
    }
}
