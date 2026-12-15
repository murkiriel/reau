package com.reau.app.service

import android.view.Surface
import com.reau.app.data.RideDiagnostics
import com.reau.app.video.DashCompositor
import com.reau.app.video.PhonePreview
import com.reau.app.video.PodVideo
import com.reau.app.video.RectPx
import com.reau.app.web.WebPicture
import com.reau.app.web.WebVideoOutput
import com.reau.app.web.WebVideoSource

/**
 * Where Android Auto's upright video goes in the Tripper Pod mode: a [DashCompositor] with no dash behind it (no output, no clock, no encoder), whose input surface is the decoder's. The picture
 * is latched as each frame arrives, so the decoder is never held and Android Auto's own pace (30 a second) is the preview's; while no screen shows it nothing is drawn, only latched, and the
 * 6 frames a second of the dash belong to the dash alone. The screen "Tela do Android Auto" says what it shows through [PhonePreview], which this listens to from the start to [release].
 *
 * One surface for the whole session, whatever the screen does: opening and closing the screen never stops the decoder, asks for a keyframe or moves Android Auto's video focus. If the compositor
 * cannot be started (OpenGL refused) it is let go at once and the picture goes to a [PodVideoDrain] instead, as it did before there was a preview ([PodVideoSurface]), and says so.
 * The size of the picture is the one asked until the decoder tells the real one ([sizeSeen]). The preview shows only the usable rectangle of the frame ([PodVideo.content]), the margin Android Auto
 * left cut off equally on all sides, so its screen fills the surface of the full screen; the rectangle follows the real size and the plan B ([setContent]).
 *
 * The network server's video ([webVideo]) is drawn by the same compositor, from the same picture and the same usable rectangle, into its own encoder: no second decoder. The browser shows what the full screen shows.
 */
internal class PodPicture(
    private val video: PodVideo,
    private val note: (String) -> Unit,
    /** Where the steps that wait for the GL thread run (a worker of the pod's, in order, never the main thread); on the caller's own thread by default. */
    private val later: (() -> Unit) -> Unit = { it() },
) {
    private val compositor = DashCompositor { RideDiagnostics.log("compositor", it) }
    private var drain: PodVideoDrain? = null

    private val picked = PodVideoSurface.pick(
        startCompositor = { if (compositor.start(video.size.width, video.size.height)) compositor.inputSurface else null },
        releaseCompositor = compositor::release,
        makeDrain = { PodVideoDrain(video.size.width, video.size.height).also { drain = it }.surface },
        note = note,
    )

    /** Where the decoder draws. */
    val surface: Surface = picked.surface

    /** A screen shows the picture (the full screen is open) as the screen last said, whatever the compositor did with it; read at once, from any thread. */
    @Volatile var previewShown: Boolean = false
        private set

    /** Told when [previewShown] changes (the pod's "someone looks": [PodSides]); set by the owner after the construction, which is when the screen's first word has already come. */
    @Volatile var onPreviewShown: (() -> Unit)? = null

    private val target: (PhonePreview.Shown?) -> Unit = { shown ->
        when (val step = PodPreviewRoute.of(shown) { it is Surface }) {
            is PodPreviewRoute.Step.Show -> compositor.setPreview(step.surface as Surface, step.width, step.height)
            PodPreviewRoute.Step.Clear -> compositor.clearPreview()
        }
        val now = shown != null
        if (now != previewShown) {
            previewShown = now
            onPreviewShown?.invoke()
        }
    }

    /** Whether a screen is showing the picture now. */
    val previewActive: Boolean get() = picked.viaCompositor && compositor.previewActive

    /** How many pictures the preview has drawn since the start. */
    val previewFrames: Int get() = compositor.previewFrames

    /** The size of the frame Android Auto sends: the one asked until the decoder says another ([sizeSeen]). */
    @Volatile var frameWidth: Int = video.size.width
        private set
    @Volatile var frameHeight: Int = video.size.height
        private set

    /** Whether the picture has a compositor to draw the network server's video from (it has not when OpenGL refused: the picture is thrown away). */
    val canServeWeb: Boolean get() = picked.viaCompositor

    init {
        if (picked.viaCompositor) compositor.setPreviewContent(video.content)
        if (picked.viaCompositor) compositor.setWebContent(video.content)
        if (picked.viaCompositor) PhonePreview.attach(target)
    }

    /**
     * The network server's video: this picture's compositor drawing the usable rectangle into an encoder of [picture]'s size and pace, which is made when the first browser comes and let go after the last. Null when
     * the picture has no compositor ([canServeWeb]).
     */
    fun webVideo(onOutput: (ByteArray, Boolean, Boolean) -> Unit, log: (String) -> Unit, picture: () -> WebPicture): WebVideoSource? =
        if (picked.viaCompositor) WebVideoOutput(compositor, onOutput, picture, log) else null

    /**
     * The decoder knows the real size of the picture: the line says it at once, and the compositor takes it and the usable rectangle [content] of that frame (off the caller's thread: the GL thread may take
     * its time, and the two steps keep their order).
     */
    fun sizeSeen(width: Int, height: Int, content: RectPx, webContent: RectPx) {
        frameWidth = width
        frameHeight = height
        if (picked.viaCompositor) later { compositor.setSource(width, height); compositor.setPreviewContent(content); compositor.setWebContent(webContent) }
    }

    /** The plan B changed the frame: the preview shows [content] of it (after what was asked before). The network server's picture does not change with it, but in [setWebContent]. */
    fun setContent(content: RectPx) {
        if (picked.viaCompositor) later { compositor.setPreviewContent(content) }
    }

    /**
     * The network server's picture is cut from [content] of the frame from now on: only when the server is down (it is told to the compositor at once, which only posts it to its thread), so that an encoder
     * that is running is never drawn from a rectangle of another shape.
     */
    fun setWebContent(content: RectPx) {
        if (picked.viaCompositor) compositor.setWebContent(content)
    }

    /** Lets the preview, the compositor and its thread go (and the drain, if it was needed). The web output is let go first whatever became of the server, so no encoder's surface is left attached to the compositor. */
    fun release() {
        runCatching { PhonePreview.detach(target) }
        if (picked.viaCompositor) runCatching { compositor.clearWebOutput() }
        if (picked.viaCompositor) runCatching { compositor.release() }
        runCatching { drain?.release() }
    }
}
