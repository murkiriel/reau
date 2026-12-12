package com.reau.app.video

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The upright picture the running Tripper Pod session asked of Android Auto ([PodVideo]): the size of the frame, the margins, the anchor and the density, for the screens that show or touch it
 * (the full screen's cut of the picture, the finger's conversion). Null while no pod session is running, so a screen of the dash's mode finds nothing here.
 */
object PodVideoNow {
    private val state = MutableStateFlow<PodVideo?>(null)

    val video: StateFlow<PodVideo?> get() = state

    fun set(video: PodVideo) {
        state.value = video
    }

    /** The session is over: [video] is no longer in force (a later session may have set another one, which stays). */
    fun clear(video: PodVideo) {
        state.compareAndSet(video, null)
    }
}
