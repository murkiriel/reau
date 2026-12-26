package com.reau.app.card.motion

/** The LZW of a GIF's picture: the codes read from [stream] come out as the palette's indexes, one at a time. */
internal class GifLzw(private val stream: GifStream) {
    private val prefix = IntArray(CODES)
    private val suffix = ByteArray(CODES)
    private val stack = ByteArray(CODES + 1)
    private var clear = 0
    private var size = 0
    private var free = 0
    private var old = -1
    private var first = 0
    private var bits = 0
    private var held = 0

    /** Gives [frame] its indexes; stops at the end code, at the frame's last pixel, at the end of the data or at a code that cannot be. */
    fun expand(minSize: Int, frame: GifFrame) {
        stream.startData()
        clear = 1 shl minSize
        bits = 0
        held = 0
        reset(minSize)
        var going = true
        while (going && !frame.done) {
            val code = code()
            going = when {
                code < 0 || code == clear + 1 -> false
                code == clear -> true.also { reset(minSize) }
                // A code not yet made, or a first code that is not a single pixel.
                code > free || old < 0 && code >= clear -> false
                else -> true.also { put(code, frame) }
            }
        }
    }

    private fun reset(minSize: Int) {
        size = minSize + 1
        free = clear + 2
        old = -1
    }

    /** The next code; -1 when the data ended. */
    private fun code(): Int {
        while (held < size) {
            val next = stream.data()
            if (next < 0) return -1
            bits = bits or (next shl held)
            held += 8
        }
        val code = bits and ((1 shl size) - 1)
        bits = bits ushr size
        held -= size
        return code
    }

    private fun put(said: Int, frame: GifFrame) {
        if (old < 0) {
            frame.put(said)
            first = said
        } else {
            var code = said
            var n = 0
            if (code == free) {
                stack[n++] = first.toByte()
                code = old
            }
            while (code >= clear && n < CODES) {
                stack[n++] = suffix[code]
                code = prefix[code]
            }
            first = code
            stack[n++] = first.toByte()
            while (n > 0) frame.put(stack[--n].toInt() and 0xFF)
            learn()
        }
        old = said
    }

    private fun learn() {
        if (free >= CODES) return
        prefix[free] = old
        suffix[free] = first.toByte()
        free++
        if (free == 1 shl size && size < MAX_BITS) size++
    }

    private companion object {
        const val MAX_BITS = 12
        const val CODES = 1 shl MAX_BITS
    }
}
