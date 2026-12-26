package com.reau.app.card.motion

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class MotionPackTest {
    @get:Rule val folder = TemporaryFolder()

    private val pictures = listOf(byteArrayOf(1, 2, 3), byteArrayOf(4), ByteArray(5_000) { it.toByte() })

    private fun pack(finished: Boolean = true): File = folder.newFile().also { file ->
        MotionPack.Writer(file, frameMs = 200).use { w ->
            pictures.forEach(w::add)
            if (finished) w.finish()
        }
    }

    @Test
    fun `what was written comes back, in order`() = MotionPack.Reader(pack()).use { r ->
        assertEquals(3, r.count)
        assertEquals(200, r.frameMs)
        for (i in listOf(2, 0, 1)) assertArrayEquals(pictures[i], r.jpeg(i))
    }

    @Test
    fun `the time goes round and round`() = MotionPack.Reader(pack()).use { r ->
        assertEquals(listOf(0, 0, 0, 1, 2, 0, 1), listOf(-5L, 0L, 199L, 200L, 599L, 600L, 800L).map(r::indexAt))
    }

    @Test
    fun `a pack that was not finished, or was cut or damaged, does not open`() {
        val whole = pack().readBytes()
        val bad = listOf(
            pack(finished = false).readBytes(), whole.copyOf(whole.size - 1), whole.copyOf(4), ByteArray(0),
            whole.copyOf().also { it[0] = 0 }, whole.copyOf().also { it[whole.size - 13] = 99 }, whole.copyOf().also { it[whole.size - 9] = 0 },
        )
        for ((i, bytes) in bad.withIndex()) {
            val file = folder.newFile().apply { writeBytes(bytes) }
            assertThrows("case $i", IOException::class.java) { MotionPack.Reader(file) }
        }
    }

    @Test
    fun `a whole minute made at 12 a second, 720 pictures 83 ms apart, still opens`() {
        // Written by hand, as the earlier app did: today's writer stops at its own, lower, limit.
        val file = folder.newFile()
        java.io.DataOutputStream(file.outputStream()).use { out ->
            out.writeInt(0x52454D31)
            out.writeInt(0)
            repeat(720) { out.writeByte(it % 100) }
            for (i in 0..720) out.writeLong(8L + i)
            out.writeInt(720)
            out.writeInt(83)
            out.writeInt(0x454E4431)
        }
        MotionPack.Reader(file).use { r ->
            assertEquals(listOf(720, 83), listOf(r.count, r.frameMs))
            assertArrayEquals(byteArrayOf(19), r.jpeg(719))
        }
        assertEquals(722, MotionLimits.MAX_READ_FRAMES)
    }

    @Test
    fun `no more pictures than the limit`() {
        MotionPack.Writer(folder.newFile()).use { w ->
            repeat(MotionLimits.MAX_FRAMES) { w.add(byteArrayOf(1)) }
            assertThrows(IllegalStateException::class.java) { w.add(byteArrayOf(1)) }
        }
    }
}
