package com.reau.app.card.motion

import java.io.EOFException
import java.io.InputStream

/** The bytes of a GIF as its format groups them; an [EOFException] where the file ends before what it announced. */
internal class GifStream(private val input: InputStream) {
    /** The sub-block read last. */
    val block = ByteArray(255)
    var length = 0
        private set
    private var at = 0
    private var endRead = false

    fun byte(): Int = input.read().also { if (it < 0) throw EOFException() }

    fun word(): Int = byte() or (byte() shl 8)

    fun palette(sizeBits: Int): IntArray {
        val colors = IntArray(256) { OPAQUE }
        for (i in 0 until (2 shl sizeBits)) colors[i] = OPAQUE or (byte() shl 16) or (byte() shl 8) or byte()
        return colors
    }

    /** Reads one sub-block into [block]; false when it is the empty one that ends a sequence of them. */
    fun readBlock(): Boolean {
        length = byte()
        at = 0
        var got = 0
        while (got < length) {
            val n = input.read(block, got, length - got)
            // A sub-block cut short still gives the bytes that came; the read after it says the file ended.
            if (n < 0) {
                length = got
                if (got == 0) throw EOFException()
            } else {
                got += n
            }
        }
        return length > 0
    }

    /** The next byte of the data that runs through the sub-blocks; -1 past the last one. */
    fun data(): Int {
        if (at == length && !readBlock()) {
            endRead = true
            return -1
        }
        return block[at++].toInt() and 0xFF
    }

    /** Skips what is left of a sequence of sub-blocks, up to and with the empty one (which [data] may already have read). */
    fun skipBlocks() {
        if (endRead) {
            endRead = false
            return
        }
        while (readBlock()) Unit
    }

    /** Starts a new sequence of sub-blocks for [data]. */
    fun startData() {
        length = 0
        at = 0
    }

    companion object {
        const val OPAQUE = 0xFF000000.toInt()
    }
}
