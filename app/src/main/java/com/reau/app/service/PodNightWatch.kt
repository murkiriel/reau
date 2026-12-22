package com.reau.app.service

/**
 * Day or night for Android Auto's night sensor in the Tripper Pod mode, with no Android in it: asked and told at [start], then every [everyMs] until [stop], and at once when the rider's settings
 * change ([now]). The answer is the dash's mode own rule ([DayNight], with the map theme and the saved place); Android Auto is sent only what changes ([com.reau.app.aa.AaReceiver.setNight]).
 * Called from one thread (the pod's handler).
 */
internal class PodNightWatch(
    private val night: () -> Boolean,
    private val tell: (Boolean) -> Unit,
    /** Runs the action once, after the delay, and returns what calls it off. */
    private val schedule: (delayMs: Long, action: () -> Unit) -> (() -> Unit),
    private val everyMs: Long,
) {
    private var callOff: (() -> Unit)? = null
    private var watching = false

    /** The session starts: told now and looked at from then on. Started again, there is still one wait only. */
    fun start() {
        stop()
        watching = true
        look()
    }

    /** The settings changed: told now, with the next look as it was; nothing when no session is watched. */
    fun now() {
        if (watching) tell(night())
    }

    /** The session ends: no look outlives it. */
    fun stop() {
        watching = false
        callOff?.invoke()
        callOff = null
    }

    private fun look() {
        tell(night())
        callOff = schedule(everyMs) { if (watching) look() }
    }
}
