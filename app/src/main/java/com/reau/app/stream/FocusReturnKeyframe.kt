package com.reau.app.stream

import com.reau.app.data.RideDiagnostics

/**
 * A quick keyframe to the dash when Android Auto's video focus comes back, a debug build's tool (the owner's decision of 29/11/2026; nothing of it is built in a release: [forBuild] answers none).
 * The focus comes back when the dash is digital again after its analog screen ([com.reau.app.service.AnalogHold]), when Android Auto itself asks for the projected focus again (the phone going back to the
 * projection), and with the focus cycle that Android Auto is given to make it send a keyframe (a broken picture, the nudge of a debug build). Android Auto draws a new picture as it gets the focus; [DELAY_MS]
 * later the encoder is asked for a keyframe, so the dash has the new picture whole and not after the encoder's own next one. At most one such keyframe every [MIN_GAP_MS]: a request inside the gap is not made
 * (the log says it). A new stream (the end of the analog screen builds one) already opens with a keyframe, which this does not duplicate: the line of the log gives the time from the focus to the FIRST keyframe that
 * went to the dash, whoever asked for it, and whether this asked for one too.
 *
 * Pure: the clock, the wait and the encoder are passed in, so a JVM test runs it with no real time.
 */
internal class FocusReturnKeyframe(
    /** Waits [Long] ms (off the caller's thread) and runs the action. */
    private val after: (Long, () -> Unit) -> Unit,
    /** Asks the running loop's encoder for a keyframe; false when no loop runs. */
    private val ask: () -> Boolean,
    /** Whether the video to the dash is held now (nothing to ask for then). */
    private val held: () -> Boolean = { false },
    private val nowMs: () -> Long,
    private val log: (String) -> Unit = { RideDiagnostics.log("stream", it) },
) {
    private var lastAskedMs: Long? = null
    private var backAtMs: Long? = null
    private var backWhy = ""
    private var asked = "not asked"
    private var generation = 0

    /** The focus came back ([why], for the log): the quick keyframe is arranged. */
    @Synchronized
    fun focusBack(why: String) {
        val now = nowMs()
        val mine = ++generation
        backAtMs = now
        backWhy = why
        val last = lastAskedMs
        if (last != null && now - last < MIN_GAP_MS) {
            asked = "not asked, ${(now - last) / MS_PER_S_INT} s since the last quick keyframe"
            return
        }
        asked = "asked at $DELAY_MS ms"
        after(DELAY_MS) { due(mine) }
    }

    private fun due(mine: Int) {
        val now = nowMs()
        synchronized(this) {
            if (mine != generation) return
            if (held()) {
                asked = "not asked, the dash is analog"
                return
            }
            lastAskedMs = now
        }
        val went = ask()
        synchronized(this) { if (!went && mine == generation) asked = "not asked, no video loop runs" }
    }

    /** A keyframe went out to the dash at [atMs] (the encoder's output): the first one after the focus came back is told, with the time since. */
    @Synchronized
    fun keyframeOut(atMs: Long) {
        val back = backAtMs ?: return
        backAtMs = null
        log("focus back ($backWhy): the first keyframe to the dash ${(atMs - back).coerceAtLeast(0)} ms after it ($asked)")
    }

    /** The video to the dash stopped (or the dash went analog): a keyframe still waited for is not waited for. */
    @Synchronized
    fun forget() {
        generation++
        backAtMs = null
    }

    companion object {
        /** The wait between the focus coming back and the keyframe asked for. */
        const val DELAY_MS = 400L

        /** No two quick keyframes closer than this. */
        const val MIN_GAP_MS = 5_000L

        private const val MS_PER_S_INT = 1_000L

        /** The tool of this build: none in a release (nothing is made, so nothing runs), the one [make] builds in a debug build. */
        fun forBuild(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG, make: () -> FocusReturnKeyframe): FocusReturnKeyframe? =
            if (debugBuild) make() else null
    }
}
