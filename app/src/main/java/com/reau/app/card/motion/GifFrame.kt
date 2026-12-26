package com.reau.app.card.motion

/** Where a picture of a GIF goes on the screen, and how its pixels come: [clear] is the index that leaves what is there. */
internal class GifImage(val area: MotionArea, val interlaced: Boolean, val colors: IntArray, val clear: Int)

/** The pixels of [image] put, index by index in the file's order, on [canvas] ([canvasW]×[canvasH]); what falls outside is dropped. */
internal class GifFrame(private val image: GifImage, private val canvas: IntArray, private val canvasW: Int, private val canvasH: Int) {
    var at = 0L
        private set
    private var x = 0
    private var y = 0
    private var pass = 0
    val done: Boolean get() = at >= image.area.width.toLong() * image.area.height

    fun put(index: Int) {
        if (done) return
        val cx = image.area.x + x
        val cy = image.area.y + y
        if (index != image.clear && cx < canvasW && cy < canvasH) canvas[cy * canvasW + cx] = image.colors[index]
        at++
        if (++x == image.area.width) {
            x = 0
            nextRow()
        }
    }

    /** An interlaced picture comes in four passes. */
    private fun nextRow() {
        if (!image.interlaced) {
            y++
            return
        }
        y += PASS_STEP[pass]
        while (y >= image.area.height && pass < PASS_STEP.lastIndex) y = PASS_START[++pass]
    }

    private companion object {
        val PASS_START = intArrayOf(0, 4, 2, 1)
        val PASS_STEP = intArrayOf(8, 8, 4, 2)
    }
}
