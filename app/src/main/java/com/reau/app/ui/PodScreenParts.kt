package com.reau.app.ui

import android.view.MotionEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.reau.app.aa.PodTouch
import com.reau.app.video.PodOrientation

/**
 * What the Tripper Pod's full screen asks when the rider leaves it. The arrow of the thin bar leaves at once; the system's Back (a gesture, a key) only asks "Back to REau?", and the answer decides.
 * Leaving the screen never turns the projection off: the arrows keep going to the pod. No Android view in it: tested on the JVM.
 */
internal class PodScreenBack(private val leave: () -> Unit) {
    /** Whether the question is on the screen. */
    var asking by mutableStateOf(false)
        private set

    /** The system's Back: the question, never leaving by itself. */
    fun systemBack() {
        asking = true
    }

    /** The bar's arrow: leaves at once, with no question. */
    fun barBack() {
        asking = false
        leave()
    }

    /** "Back" on the question: leaves. */
    fun confirm() {
        asking = false
        leave()
    }

    /** "Stay" on the question, or Back on it (the dialog's own): the screen stays. */
    fun stay() {
        asking = false
    }
}

/** The screen's own touch events into [PodTouch]s: every finger present, in the surface's pixels, with its id. */
internal object PodTouchEvents {
    /**
     * [masked] is `MotionEvent.getActionMasked()`, [actionIndex] its `getActionIndex()` and [ids], [xs], [ys] the fingers in the event's order. An action that is not one of the six is null
     * (hover, outside, scroll): nothing goes of it.
     */
    fun of(masked: Int, actionIndex: Int, ids: IntArray, xs: FloatArray, ys: FloatArray): PodTouch? {
        val action = when (masked) {
            MotionEvent.ACTION_DOWN -> PodTouch.Action.DOWN
            MotionEvent.ACTION_POINTER_DOWN -> PodTouch.Action.POINTER_DOWN
            MotionEvent.ACTION_MOVE -> PodTouch.Action.MOVE
            MotionEvent.ACTION_POINTER_UP -> PodTouch.Action.POINTER_UP
            MotionEvent.ACTION_UP -> PodTouch.Action.UP
            MotionEvent.ACTION_CANCEL -> PodTouch.Action.CANCEL
            else -> return null
        }
        val pointers = ids.indices.map { PodTouch.Pointer(ids[it], xs[it], ys[it]) }
        return PodTouch(action, actionIndex, pointers)
    }

    /** The same from a real event. */
    fun of(event: MotionEvent): PodTouch? {
        val n = event.pointerCount
        return of(
            event.actionMasked, event.actionIndex,
            IntArray(n) { event.getPointerId(it) }, FloatArray(n) { event.getX(it) }, FloatArray(n) { event.getY(it) },
        )
    }
}

/** Whether the system gave the full screen the position asked for: some makers ignore the upside-down ones. No Android view in it. */
internal object PodRotationCheck {
    /** The line for the ride log when the display's [rotation] is not the one [asked] needs, or null when it is. */
    fun line(asked: PodOrientation, rotation: Int?): String? = when {
        rotation == null -> "pod screen: asked ${asked.degrees} degrees, the display's rotation is not known"
        rotation == asked.displayRotation -> null
        else ->
            "pod screen: asked ${asked.degrees} degrees (rotation ${asked.displayRotation}) but the system is at rotation $rotation: " +
                "ignored, or this display counts its rotations another way"
    }
}
