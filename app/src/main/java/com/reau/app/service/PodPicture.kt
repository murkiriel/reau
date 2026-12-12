package com.reau.app.service

import android.view.Surface
import com.reau.app.data.RideDiagnostics
import com.reau.app.video.DashCompositor
import com.reau.app.video.PhonePreview
import com.reau.app.video.PodVideo

/**
 * Where Android Auto's upright video goes in the Tripper Pod mode: a [DashCompositor] with no dash behind it (no output, no clock, no encoder), whose input surface is the decoder's. The picture
 * is latched as each frame arrives, so the decoder is never held and Android Auto's own pace (30 a second) is the preview's; while no screen shows it nothing is drawn, only latched, and the
 * 6 frames a second of the dash belong to the dash alone. The screen "Tela do Android Auto" says what it shows through [PhonePreview], which this listens to from the start to [release].
 *
 * One surface for the whole session, whatever the screen does: opening and closing the screen never stops the decoder, asks for a keyframe or moves Android Auto's video focus. If the compositor
 * cannot be started (OpenGL refused) the picture goes to a [PodVideoDrain] instead, as it did before there was a preview, and says so.
 */
internal class PodPicture(private val video: PodVideo, private val note: (String) -> Unit) {
    private val compositor = DashCompositor { RideDiagnostics.log("compositor", it) }
    private val input: Surface? = if (compositor.start(video.size.width, video.size.height)) compositor.inputSurface else null
    private val drain: PodVideoDrain? = if (input == null) PodVideoDrain(video.size.width, video.size.height) else null

    /** Where the decoder draws. */
    val surface: Surface = input ?: checkNotNull(drain).surface

    private val target: (PhonePreview.Shown?) -> Unit = { shown ->
        when (val step = PodPreviewRoute.of(shown) { it is Surface }) {
            is PodPreviewRoute.Step.Show -> compositor.setPreview(step.surface as Surface, step.width, step.height)
            PodPreviewRoute.Step.Clear -> compositor.clearPreview()
        }
    }

    /** Whether a screen is showing the picture now. */
    val previewActive: Boolean get() = input != null && compositor.previewActive

    /** How many pictures the preview has drawn since the start. */
    val previewFrames: Int get() = compositor.previewFrames

    val frameWidth: Int get() = video.size.width
    val frameHeight: Int get() = video.size.height

    init {
        if (input != null) {
            PhonePreview.attach(target)
        } else {
            note("the picture's compositor did not start: Android Auto's video is thrown away, the preview stays black")
        }
    }

    /** Lets the preview, the compositor and its thread go (and the drain, if it was needed). */
    fun release() {
        runCatching { PhonePreview.detach(target) }
        runCatching { compositor.release() }
        runCatching { drain?.release() }
    }
}
