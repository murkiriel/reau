package com.reau.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What "Mostrar o REau sobre o bloqueio" shares between the service and the app's own activity (the activity is already in front, with showWhenLocked and
 * turnScreenOn on since the ride began; the service only lights the screen and never starts an activity).
 * [armed]: the function and its lock-screen choice are on and the projection runs, so [com.reau.app.MainActivity] is to be shown over the lock screen and to turn the
 * screen on. [resumed]: whether that activity is the resumed one now, which [ScreenKeeper] reads a moment after it lights the screen to tell whether REau was in front.
 */
internal object ScreenKeepFront {
    private val armedFlow = MutableStateFlow(false)
    val armed: StateFlow<Boolean> = armedFlow.asStateFlow()

    /** Written by the activity's onResume and onPause, on the main thread; read on it too. */
    @Volatile var resumed = false
        set(value) {
            field = value
            if (value) resumeCount++
        }

    /** How many times the activity was resumed since the process began: the keeper tells "REau came back to the front since the last look" by it ([ScreenKeepWait]). */
    @Volatile var resumeCount = 0
        private set

    /**
     * The rider pressed "Apagar a tela nesta viagem": the screen is not lit again, and not armed, until the next projection ([clearPause]). The saved setting is not
     * changed. Written on the main thread, read by [ScreenKeeper] on it.
     */
    @Volatile var paused = false
        private set

    private val panelGoneFlow = MutableStateFlow(false)

    /**
     * The dash (the Pod) has been away past the limit of the screen kept lit ([ScreenKeepPanel.Hold.gone], told by [ScreenKeeper] while the lock mode's switch is on): REau's lock
     * mode lets its own keep-on flag go, so the phone's timeout can turn the screen off, and takes it back when this goes false.
     */
    val panelGone: StateFlow<Boolean> = panelGoneFlow.asStateFlow()

    /** Told on the main thread. */
    fun panel(gone: Boolean) {
        panelGoneFlow.value = gone
    }

    /**
     * The screen went off because REau let it go ([panelGone]) and the phone may have locked itself: that lock is not the rider's choosing, so the dash is not told "phone lock
     * in use" ([LockPillRule]) until the phone is seen unlocked.
     */
    @Volatile var letGo = false

    /** The service switches the choice on or off (always on the main thread); with the rider's pause it stays off. */
    fun arm(on: Boolean) {
        armedFlow.value = on && !paused
    }

    /** The rider's pause: nothing lights the screen and the app's activity is not kept over the lock screen until [clearPause]. */
    fun pauseByRider() {
        paused = true
        armedFlow.value = false
    }

    /** A projection ended (or the function went off): the next one goes back to what the setting says. */
    fun clearPause() {
        paused = false
    }
}
