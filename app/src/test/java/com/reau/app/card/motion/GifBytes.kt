package com.reau.app.card.motion

import java.io.ByteArrayOutputStream

/**
 * A GIF written by hand, for the cases a tool does not make: a palette of four colours (black, red, green, blue) and data with no compression (a clear code before each pixel pair keeps
 * every code three bits wide).
 */
internal class GifBytes(private val width: Int, private val height: Int) {
    private val out = ByteArrayOutputStream()

    init {
        out.write("GIF89a".toByteArray())
        word(width)
        word(height)
        out.write(0x81) // a global palette of four
        out.write(0)
        out.write(0)
        for (c in listOf(0x000000, 0xFF0000, 0x00FF00, 0x0000FF)) {
            out.write(c shr 16)
            out.write(c shr 8)
            out.write(c)
        }
    }

    private fun word(n: Int) {
        out.write(n)
        out.write(n shr 8)
    }

    fun frame(pixels: IntArray, delayCs: Int = 10, disposal: Int = 1, transparent: Int = -1, x: Int = 0, y: Int = 0, w: Int = width, h: Int = height, minSize: Int = 2) = apply {
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, (disposal shl 2 or if (transparent >= 0) 1 else 0).toByte()))
        word(delayCs)
        out.write(maxOf(transparent, 0))
        out.write(0)
        out.write(0x2C)
        word(x)
        word(y)
        word(w)
        word(h)
        out.write(0)
        out.write(minSize)
        val data = ByteArrayOutputStream()
        var bits = 0
        var held = 0
        fun code(c: Int) {
            bits = bits or (c shl held)
            held += 3
            while (held >= 8) {
                data.write(bits)
                bits = bits ushr 8
                held -= 8
            }
        }
        pixels.forEachIndexed { i, p ->
            if (i % 2 == 0) code(CLEAR)
            code(p)
        }
        code(CLEAR + 1)
        if (held > 0) data.write(bits)
        data.toByteArray().asList().chunked(200).forEach {
            out.write(it.size)
            out.write(it.toByteArray())
        }
        out.write(0)
    }

    fun bytes(): ByteArray = out.toByteArray() + 0x3B

    private companion object {
        const val CLEAR = 4
    }
}
