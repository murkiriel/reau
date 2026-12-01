package com.reau.app.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect

/**
 * What the "Bloquear a tela" button and the activity tell each other about the button's countdown ([com.reau.app.service.LockCountdown], run by [IdleLockWatch]): the button
 * reads [sinceMs] to draw its bar and its seconds, says its place on the window ([bounds]) so a touch on it is not taken for a touch beside it, and says when it comes on the
 * screen and when it leaves ([onVisible], which the watch sets). Main thread.
 */
internal class LockCountdownUi {
    /** When the count began, on [android.os.SystemClock.elapsedRealtime]'s clock; null while there is no count. */
    var sinceMs by mutableStateOf<Long?>(null)

    /** The button's rectangle in the window's own coordinates, as the touch's are; null until it is laid out and after it leaves. */
    var bounds: Rect? = null

    /** Told when the button's composition comes on the screen or leaves it. */
    var onVisible: (Boolean) -> Unit = {}
}

/** The countdown the button of the main screen reads; null where there is none (previews, tests), and then the button is the plain one. */
internal val LocalLockCountdown = compositionLocalOf<LockCountdownUi?> { null }
