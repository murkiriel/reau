package com.reau.app.web

import kotlin.math.min

/**
 * What the web viewers' encoder makes and how fast the compositor feeds it: the picture's size, the most frames a second ([fps]), the bitrate and the least time between two frames drawn for it
 * ([minGapMs], 0 for no limit besides Android Auto's own pace). [note] says where the numbers came from, for the log; it is empty for the dash's picture.
 *
 * The dash mode's picture is [PANEL], the one the server always had: 800x480, 30 a second, about 1.5 Mbps, no limit of its own. The Tripper Pod mode's is [forPod]: the pod's picture (a rectangle of
 * the upright or landscape frame) shrunk to fit a box, never enlarged, with the frames limited to [POD_FPS] a second: the same number of pixels a second as the dash's picture at its fastest, so the
 * network server does not cost the phone more than it did in the dash mode (it already decodes the frame and draws the full screen at 30 a second).
 */
data class WebPicture(
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrate: Int,
    val minGapMs: Long = 0L,
    val note: String = "",
) {
    /** The line of the log for an encoder that is on with this picture: the dash's is the one it always was. */
    fun encoderLine(): String =
        if (note.isEmpty()) {
            "web: encoder on, ${width}x$height"
        } else {
            "web: encoder on, ${width}x$height, at most $fps frames a second, ${bitrate / KILO} kbps ($note)"
        }

    /** The line of the log for a server that serves this picture, said when it starts. */
    fun serverLine(): String = "web: the server serves ${width}x$height, at most $fps frames a second, ${bitrate / KILO} kbps ($note)"

    companion object {
        const val PANEL_WIDTH = 800
        const val PANEL_HEIGHT = 480
        const val PANEL_FPS = 30
        const val PANEL_BITRATE = 1_500_000

        /** The dash mode's picture. */
        val PANEL = WebPicture(PANEL_WIDTH, PANEL_HEIGHT, PANEL_FPS, PANEL_BITRATE)

        /** The long side of the box the pod's picture is fitted in, and the short one: 1024x576 is 0.59 million pixels, a little more than the dash's 0.38 (the dash's picture is a landscape one of that size). */
        const val POD_BOX_LONG = 1024
        const val POD_BOX_SHORT = 576

        /** The most frames a second the pod's picture is drawn at: half of Android Auto's own 30, so 0.59 million pixels at 15 a second are about the dash's 0.38 at 30. The gap between two is rounded up (67 ms), so it is never more than this. */
        const val POD_FPS = 15
        const val POD_BITRATE = 2_000_000

        /** The encoder takes sizes in whole blocks of this many pixels, as the dash's 800x480 is. */
        private const val BLOCK = 16
        private const val KILO = 1_000
        private const val MS_PER_SECOND = 1_000L

        /**
         * The pod's picture for a usable rectangle of [contentW]x[contentH] pixels: shrunk (never enlarged) to the largest that fits the box of its position (upright: [POD_BOX_SHORT] wide and [POD_BOX_LONG] high; landscape: the
         * other way round), each side down to a whole number of blocks and never under one. The shape is the rectangle's own, to within a block, so a point of the picture is the same point of the usable rectangle.
         */
        fun forPod(contentW: Int, contentH: Int): WebPicture {
            val landscape = contentW > contentH
            val boxW = if (landscape) POD_BOX_LONG else POD_BOX_SHORT
            val boxH = if (landscape) POD_BOX_SHORT else POD_BOX_LONG
            val picture = if (contentW <= 0 || contentH <= 0) {
                boxW to boxH
            } else {
                val scale = min(1.0, min(boxW.toDouble() / contentW, boxH.toDouble() / contentH))
                blocks((contentW * scale).toInt()) to blocks((contentH * scale).toInt())
            }
            return WebPicture(
                picture.first, picture.second, POD_FPS, POD_BITRATE, minGapMs = (MS_PER_SECOND + POD_FPS - 1) / POD_FPS,
                note = "the pod's usable ${contentW}x$contentH, shrunk to fit ${boxW}x$boxH",
            )
        }

        private fun blocks(side: Int): Int = (side / BLOCK * BLOCK).coerceAtLeast(BLOCK)
    }
}
