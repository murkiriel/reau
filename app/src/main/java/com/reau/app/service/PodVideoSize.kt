package com.reau.app.service

import com.reau.app.aa.AaVideoSize

/** What the pod says when the picture Android Auto really sends is not the size that was asked of it. */
internal object PodVideoSize {
    /** The line to write for a picture of [width]x[height] when [asked] was the size, or null when they are the same. */
    fun warning(asked: AaVideoSize, width: Int, height: Int): String? =
        if (width == asked.width && height == asked.height) {
            null
        } else {
            "pod video: Android Auto's picture is ${width}x$height, not the ${asked.label} that was asked; the preview follows the real size"
        }
}
