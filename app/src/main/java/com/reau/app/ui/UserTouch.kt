package com.reau.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * What to do when the rider touches a window of its own: the activity's `onUserInteraction` never hears a dialog or a sheet (they are other windows), so the idle count
 * ([IdleLockWatch]) would run out in the middle of one. MainActivity provides [IdleLockWatch.touched]; the default does nothing (previews, tests).
 */
val LocalUserTouch = compositionLocalOf<() -> Unit> { {} }

/**
 * Put on the card of every dialog and sheet: each finger that goes down on it tells [LocalUserTouch]. It is read on the way down (the initial pass) and consumes nothing, so the
 * buttons under it work as before. A touch on the scrim, outside the card, is not counted (it only closes the dialog).
 */
@Composable
fun Modifier.countsAsTouch(): Modifier {
    val touch by rememberUpdatedState(LocalUserTouch.current)
    // The card of every dialog and sheet carries this, so while it is composed REau knows a window of its own is open over its screens ([OpenWindows]).
    DisposableEffect(Unit) {
        OpenWindows.opened()
        onDispose { OpenWindows.closed() }
    }
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            touch()
        }
    }
}

/**
 * How many dialogs and sheets of REau are open now: each card that [countsAsTouch] is one while it is composed (a test makes sure every one does). What a decision of the app's own, such as the Tripper Pod's screen
 * opening by itself, needs to know that nothing of REau's is in the way, with no help of the window's focus (which the phone does not always give: Android Auto's virtual screen can hold it with REau in front).
 */
object OpenWindows {
    private val open = java.util.concurrent.atomic.AtomicInteger()

    /** Whether any is open. */
    val any: Boolean get() = open.get() > 0

    internal fun opened() {
        open.incrementAndGet()
    }

    internal fun closed() {
        open.updateAndGet { (it - 1).coerceAtLeast(0) }
    }
}
