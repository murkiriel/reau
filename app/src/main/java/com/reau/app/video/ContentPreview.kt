package com.reau.app.video

/**
 * The phone's preview of a picture with a usable rectangle of its own (the full screen of the pod mode): laid out for the buffer the surface really has now, not for a size it was told and has since left
 * ([CompositorMath.previewLayout]), and saying that real size in the log once, at the first drawing after each new surface.
 */
internal class ContentPreview(private val gl: CompositorGl, private val log: (String) -> Unit) {
    private var lastReal: Pair<Int, Int>? = null

    /** A new surface was attached: its real size is said again at the next drawing. */
    fun newSurface() {
        lastReal = null
    }

    /** Draws the [content] of a [source] picture on the preview; false if the surface refused it. */
    fun draw(source: Pair<Int, Int>, told: Pair<Int, Int>, content: RectPx): Boolean {
        var real: Pair<Int, Int>? = null
        val layout = CompositorMath.previewLayout(source, told, content) { gl.previewSize().also { real = it } }
        real?.let {
            if (it != lastReal) {
                lastReal = it
                log("compositor: the preview's surface is really ${it.first}x${it.second} (told ${told.first}x${told.second})")
            }
        }
        return gl.drawPreview(layout.canvasW, layout.canvasH, layout.draw.viewport, layout.draw.window)
    }
}
