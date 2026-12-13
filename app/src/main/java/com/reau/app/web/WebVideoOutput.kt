package com.reau.app.web

import com.reau.app.video.DashCompositor

/**
 * The web viewers' video, for [WebStream]: a [WebEncoder] fed by the compositor's web output. The encoder and the
 * output exist only between [start] and [stop], so with no browser watching nothing runs. The dash mode's picture is 800x480; the pod's mode gives its own ([WebPicture.forPod]). What the encoder gives goes to
 * [onOutput] (the stream's cache and broadcast). Only compiled by the build; it is proved on a device.
 */
internal class WebVideoOutput(
    private val compositor: DashCompositor,
    private val onOutput: (ByteArray, Boolean, Boolean) -> Unit,
    /** The picture the encoder makes, asked each time it starts: the dash mode's [WebPicture.PANEL] unless the pod's mode says another. */
    private val picture: () -> WebPicture = { WebPicture.PANEL },
    private val log: (String) -> Unit,
) : WebVideoSource {
    private var encoder: WebEncoder? = null

    override fun start(): Boolean {
        val made = picture()
        val e = WebEncoder(onOutput, made)
        val surface = if (e.prepare()) e.inputSurface else null
        if (surface == null) {
            log("web: encoder did not start (${e.lastError ?: "no input surface"})")
            e.release()
            return false
        }
        compositor.setWebOutput(surface, made.width, made.height, made.minGapMs)
        encoder = e
        log(made.encoderLine())
        return true
    }

    override fun stop() {
        compositor.clearWebOutput()
        encoder?.release()
        encoder = null
        log("web: encoder off")
    }

    override fun requestKeyFrame() {
        encoder?.requestSyncFrame()
    }
}
