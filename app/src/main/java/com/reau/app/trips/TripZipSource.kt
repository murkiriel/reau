package com.reau.app.trips

import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/**
 * Gives each entry of the zip [from] to [take], counting all that comes out of it, also of the entries that are passed over: to come to the next one they have to be read. More than [most] ends the reading
 * ([TripsTooMuch]). False when the zip does not go to its end: cut short between two entries, it reads as if it were whole.
 */
internal fun eachEntry(from: InputStream, most: TripCopy.Most, take: (ZipInputStream, ZipEntry) -> Unit): Boolean {
    val source = Source(from)
    val zip = Counted(source, most)
    for (entry in generateSequence { zip.nextEntry }) {
        take(zip, entry)
        zip.checkLeft()
    }
    return source.hasEnd()
}

/** Whether what [open] opens begins as a zip does. */
internal fun isZip(open: () -> InputStream): Boolean = open().use { from -> from.read() == 'P'.code && from.read() == 'K'.code }

/** The zip as it is in the file: how much of it was read, and its last bytes. */
private class Source(from: InputStream) : FilterInputStream(from) {
    var taken = 0L
        private set
    /** The last [TAIL] bytes read, round and round: the next goes [next], and [held] are there. */
    private val tail = ByteArray(TAIL)
    private var next = 0
    private var held = 0

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(some: ByteArray, at: Int, size: Int): Int {
        val had = super.read(some, at, size)
        if (had > 0) {
            taken += had
            keep(some, at + maxOf(0, had - TAIL), minOf(had, TAIL))
        }
        return had
    }

    private fun keep(some: ByteArray, from: Int, size: Int) {
        val first = minOf(size, TAIL - next)
        some.copyInto(tail, next, from, from + first)
        some.copyInto(tail, 0, from + first, from + size)
        next = (next + size) % TAIL
        held = minOf(TAIL, held + size)
    }

    /** The byte [at] bytes after the first of those kept. */
    private fun kept(at: Int): Byte = tail[(next - held + at + TAIL) % TAIL]

    /** Reads what is left, and says whether the record that ends a zip is there. */
    fun hasEnd(): Boolean {
        val some = ByteArray(BUFFER)
        while (read(some, 0, some.size) >= 0) Unit
        return (held - END_BYTES downTo 0).any { at -> END.indices.all { kept(at + it) == END[it] } }
    }

    private companion object {
        /** The record that ends a zip, "PK" 5 6, is of 22 bytes, and after it there may be a comment of up to 65,535. */
        val END = byteArrayOf(0x50, 0x4B, 0x05, 0x06)
        const val END_BYTES = 22
        const val TAIL = END_BYTES + 65_535
        const val BUFFER = 16 * 1024
    }
}

private class Counted(private val source: Source, private val most: TripCopy.Most) : ZipInputStream(source) {
    private var files = 0
    private var bytes = 0L

    override fun getNextEntry(): ZipEntry? = super.getNextEntry()?.also { if (++files > most.files) throw TripsTooMuch() }

    override fun read(some: ByteArray, at: Int, size: Int): Int = super.read(some, at, size).also {
        bytes += it.coerceAtLeast(0)
        checkLeft()
    }

    /** So much in all, and no more than a zip of trips unpacks to: a zip bomb says a thousand times what it has. */
    fun checkLeft() {
        if (bytes > most.bytes || bytes > most.free + most.ratio * source.taken) throw TripsTooMuch()
    }
}
