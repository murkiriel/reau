package com.reau.app.aa

import com.reau.app.video.AaMargins
import com.reau.app.video.CompositorMath
import com.reau.app.video.RectPx

/**
 * Android Auto in high resolution (the Dev build's switch [com.reau.app.dash.DashTrial.AA_HIGH_RES], off as it comes), and the ONE place where REau's 800×480 coordinates meet the 1280×720
 * frame asked for. Everything REau keeps and works with stays in the 800×480 of [AaVideo]: the settings (crop, centre, move, margins, density, zoom, the bar's side), the compositor's mappings, the
 * touches, the side bar and the looks. Only here are they taken to the frame: what the service discovery says ([wire]), where the picture is inside the frame ([windowFor], for the compositor) and
 * where a touch goes ([touch]).
 *
 * The frame is asked with [MARGIN_W] columns for Android Auto to leave empty, so its usable area is 1200×720: 1.5 times 800×480, at 1.5 times the density, which is the same screen in dp with more pixels.
 */
object AaHighRes {
    val SIZE = AaVideoSize.LANDSCAPE_1280X720

    /** The columns of the frame announced as margin, beside the rider's own margins. */
    const val MARGIN_W = 80

    /** Where the usable area starts in the frame: the margin centred, half on each side ([AaMargins]' rule). If a phone shows otherwise, this is the line to change. */
    const val LEFT = MARGIN_W / 2

    /** One and a half times [v], halves up. */
    private fun scaled(v: Int) = (v * 3 + 1) / 2

    /** Where the 800×480 picture sits in the frame, in the frame's pixels. */
    val content = RectPx(LEFT, 0, scaled(AaVideo.WIDTH), scaled(AaVideo.HEIGHT))

    /** [content] as a window of the frame's texture. */
    private val window = CompositorMath.texWindow(content, SIZE.width, SIZE.height)

    /** [config] as Android Auto is told it: unchanged (the same object) unless [AaConfig.highRes], then the frame, the margins and the density of the high resolution. */
    fun wire(config: AaConfig): AaConfig = if (!config.highRes) {
        config
    } else {
        config.copy(
            highRes = false,
            video = SIZE,
            margins = AaMargins(scaled(config.margins.marginW) + MARGIN_W, scaled(config.margins.marginH)),
            density = scaled(config.density),
        )
    }

    /** Whether a picture of [width] wide is the frame asked for. */
    fun isAsked(width: Int): Boolean = width == SIZE.width

    /** Where the 800×480 picture is in the texture of a frame [width] pixels wide: null when the frame is the 800×480 itself. */
    fun windowFor(width: Int): CompositorMath.TexWindow? = window.takeIf { isAsked(width) }

    /**
     * A touch's coordinate in the 800×480 (x or y) as Android Auto takes it. Android Auto measures its touches from the corner of its usable area, not of the frame (seen on the Tripper Pod's
     * picture, [PodFingers.toFrame]), so the margin is not added.
     */
    fun touch(highRes: Boolean, v: Int): Int = if (highRes) v * 3 / 2 else v
}
