package com.reau.app.video

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The upright picture the running Tripper Pod session asked of Android Auto ([PodVideo]): the size of the frame, the margins, the anchor and the density, for the screens that show or touch it
 * (the full screen's cut of the picture, the finger's conversion). Null while no pod session is running, so a screen of the dash's mode finds nothing here.
 *
 * Each session that [set]s its picture gets a token and takes it back with [clear] by that token, never by what the picture is: two sessions with the very same plan are two owners, and the end of
 * the earlier one leaves the later one's picture in place.
 */
object PodVideoNow {
    private val state = MutableStateFlow<PodVideo?>(null)
    private var owner = NONE
    private var last = NONE

    val video: StateFlow<PodVideo?> get() = state

    /** [video] is now the picture of a new owner, whose token is returned. */
    @Synchronized
    fun set(video: PodVideo): Long {
        owner = ++last
        state.value = video
        return owner
    }

    /** The owner of [token] asked for another picture (the plan B): taken only while it is still the owner. */
    @Synchronized
    fun replace(token: Long, video: PodVideo) {
        if (token != NONE && owner == token) state.value = video
    }

    /** The session of [token] is over: its picture goes, unless a later session has set its own. */
    @Synchronized
    fun clear(token: Long) {
        if (token == NONE || owner != token) return
        owner = NONE
        state.value = null
    }

    /** The token of nobody: never given to an owner ([set] starts at 1), so a holder that has not set a picture yet clears and replaces nothing with it. */
    const val NONE = 0L
}
