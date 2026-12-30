package com.reau.app.video

import android.opengl.EGL14
import android.os.Process
import android.os.SystemClock

/**
 * The shader of the picture's look ([CompositorGl.look]) compiled once, apart from the compositor's thread. With none in the driver's cache (the first time after an install or an update) a
 * Moto G Play took 9 to 19 s to compile it inside the first look, and nothing went to the dash meanwhile (bench of 30/12/2026). Here it is compiled on a thread of its own, with an EGL context
 * of its own, so the driver's cache has it when the compositor asks for it; until then the compositor takes no look ([ready]).
 *
 * Nothing waits for that thread: it ends by itself and lets go of what it made. A compile that fails, or one still not over after [LIMIT_MS], leaves the looks as they always were (the first
 * one compiles the shader). One per process ([shared]), as the driver's cache is.
 */
internal class LookWarmUp(
    private val compile: () -> Unit,
    private val now: () -> Long,
    private val launch: (Runnable) -> Unit,
) {
    private var startedAt = NOT_STARTED
    private var done = false
    private var say: (String) -> Unit = {}

    /** Starts the compile the first time it is called; [log] takes the one line that says how long it took. */
    @Synchronized
    fun begin(log: (String) -> Unit) {
        if (startedAt != NOT_STARTED) return
        startedAt = now()
        say = log
        runCatching { launch(Runnable { run() }) }.onFailure { finish(it) }
    }

    /** Whether a look may be taken: the compile is over, or it was never started, or it has taken too long to be waited for. */
    @Synchronized
    fun ready(): Boolean {
        if (done || startedAt == NOT_STARTED) return true
        if (now() - startedAt < LIMIT_MS) return false
        done = true
        say("compositor: the look's shader is not compiled apart after $LIMIT_MS ms: the looks go on")
        return true
    }

    private fun run() = finish(runCatching(compile).exceptionOrNull())

    @Synchronized
    private fun finish(failure: Throwable?) {
        done = true
        val ms = now() - startedAt
        say(
            if (failure == null) {
                "compositor: the look's shader compiled apart in $ms ms"
            } else {
                "compositor: the look's shader not compiled apart after $ms ms ($failure): the first look compiles it"
            },
        )
    }

    companion object {
        /** Three times the longest compile seen (19 s). */
        const val LIMIT_MS = 60_000L
        private const val NOT_STARTED = -1L

        // Behind the video's threads, and short of Android's background level, which would hold it to the little share of the CPU that level gets.
        private const val NICE = 5

        val shared: LookWarmUp by lazy {
            LookWarmUp(::compileLookShader, SystemClock::uptimeMillis) { task -> Thread(task, "look-shader").apply { isDaemon = true }.start() }
        }

        // The same code that takes a look, on a context of its own: the shader's source and state are the compositor's, so the pixels the classifier reads are too.
        private fun compileLookShader() {
            Process.setThreadPriority(NICE)
            val gl = CompositorGl()
            try {
                gl.start()
                checkNotNull(gl.look()) { "the look's framebuffer is not complete" }
            } finally {
                gl.release()
                EGL14.eglReleaseThread()
            }
        }
    }
}
