package com.reau.app.service

import com.reau.app.video.PhonePreview

/**
 * What the Tripper Pod mode's picture does with what the screen "Tela do Android Auto" says it shows ([PhonePreview]): draw on its surface, or stop. A surface that is not one the compositor
 * can draw on (the screen sent something else) is a stop, as a screen that left. The dash's mode has its own, in its sides; this is the pod's alone.
 */
internal object PodPreviewRoute {
    sealed interface Step {
        /** Nothing is shown: the preview is switched off, the picture is latched and let go. */
        data object Clear : Step

        /** Draw the whole frame on [surface], [width]×[height] pixels. */
        data class Show(val surface: Any, val width: Int, val height: Int) : Step
    }

    fun of(shown: PhonePreview.Shown?, usable: (Any) -> Boolean): Step =
        if (shown == null || !usable(shown.surface)) Step.Clear else Step.Show(shown.surface, shown.width, shown.height)
}
