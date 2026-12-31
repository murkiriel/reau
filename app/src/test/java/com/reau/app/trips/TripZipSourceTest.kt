package com.reau.app.trips

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The zip read once, to its end or to where it was cut. */
class TripZipSourceTest {
    /** A zip with one file of [size] bytes that do not pack, and [comment] characters after all. */
    private fun zip(size: Int, comment: Int = 0): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            zip.setComment("c".repeat(comment))
            zip.putNextEntry(ZipEntry("a"))
            zip.write(ByteArray(size).also(Random(1)::nextBytes))
        }
    }.toByteArray()

    private fun read(bytes: ByteArray): Boolean = eachEntry(ByteArrayInputStream(bytes), TripCopy.Most()) { zip, _ -> zip.readBytes() }

    @Test
    fun `the end of a zip is found wherever it falls, with the longest comment there may be after it`() {
        for (size in listOf(10, 40_000, 65_557, 65_600, 200_000, 262_144)) {
            for (comment in listOf(0, 1, 700, 65_535)) {
                val bytes = zip(size, comment)
                assertTrue("$size $comment", read(bytes))
                val cut = bytes.copyOf(bytes.size - comment - 30)
                assertEquals("$size $comment cut", false, runCatching { read(cut) }.getOrDefault(false))
            }
        }
    }

    /** A new copy of the last bytes at each read, of 512 of them, took twenty times as long as the reading. */
    @Test
    fun `reading takes no memory for each piece that is read`() {
        val bytes = zip(4 shl 20)
        val before = allocated()
        read(bytes)
        val taken = allocated() - before
        assertTrue("$taken", taken < 40L shl 20)
    }

    /** What this thread has taken of memory until now. By its name, since Android, against which the tests are compiled, has none of it. */
    private fun allocated(): Long {
        val threads = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
        val of = Class.forName("com.sun.management.ThreadMXBean").getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)
        @Suppress("DEPRECATION")
        return of.invoke(threads, Thread.currentThread().id) as Long
    }
}
