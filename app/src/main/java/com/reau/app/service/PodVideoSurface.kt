package com.reau.app.service

/**
 * Which surface the Tripper Pod's video goes to, as a decision with no Android in it: the compositor's if it came up, else the drain's. A compositor that did not come up (it said no, it gave no
 * surface, or it threw) is let go at once, before the drain is made, so that its thread and its EGL are not kept for a picture that will never use them; a drain that cannot be made is a failure
 * for the caller, with the compositor already gone.
 */
internal object PodVideoSurface {
    class Picked<S>(val surface: S, val viaCompositor: Boolean)

    @Suppress("TooGenericExceptionCaught") // whatever the compositor throws, it is let go and the drain takes the video
    fun <S : Any> pick(startCompositor: () -> S?, releaseCompositor: () -> Unit, makeDrain: () -> S, note: (String) -> Unit): Picked<S> {
        val input = try {
            startCompositor()
        } catch (e: Exception) {
            note("the picture's compositor failed to start (${e.javaClass.simpleName})")
            null
        }
        if (input != null) return Picked(input, viaCompositor = true)
        try {
            releaseCompositor()
        } catch (e: Exception) {
            note("letting the compositor go failed (${e.javaClass.simpleName})")
        }
        note("the picture's compositor did not start: Android Auto's video is thrown away, the preview stays black")
        return Picked(makeDrain(), viaCompositor = false)
    }
}
