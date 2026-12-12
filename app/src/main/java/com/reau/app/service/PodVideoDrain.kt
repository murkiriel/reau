package com.reau.app.service

import android.graphics.ImageFormat
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface

/**
 * The reserve of the Tripper Pod mode's picture ([PodPicture]): the surface Android Auto's picture is thrown away on when the compositor that shows it on the phone cannot be started. Android Auto asks for its head unit to be alive, which means a decoder that takes its video; the
 * pod shows no picture, so every frame that is decoded here is let go the moment it arrives (an [ImageReader] whose images are closed at once, on a thread of its own, so the decoder is
 * never held up). Nothing is drawn, kept or sent anywhere.
 */
internal class PodVideoDrain(width: Int, height: Int) {
    private val thread = HandlerThread("pod-video-drain").apply { start() }

    // A reader that cannot be made (no memory, a size the device refuses) must not leave its thread running: the thread goes before the failure does.
    private val reader = runCatching { ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, IMAGES) }
        .getOrElse { thread.quitSafely(); throw it }

    /** Where the decoder draws. */
    val surface: Surface get() = reader.surface

    init {
        reader.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, Handler(thread.looper))
    }

    /** Lets the surface, the reader and the thread go. */
    fun release() {
        runCatching { reader.setOnImageAvailableListener(null, null) }
        runCatching { reader.close() }
        thread.quitSafely()
    }

    private companion object {
        /** Two: the decoder fills one while the listener empties the other. */
        const val IMAGES = 2
    }
}
