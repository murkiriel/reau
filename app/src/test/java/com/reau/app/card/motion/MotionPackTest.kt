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
    fun `no more pictures than the limit`() {
        MotionPack.Writer(folder.newFile()).use { w ->
            repeat(MotionLimits.MAX_FRAMES) { w.add(byteArrayOf(1)) }
            assertThrows(IllegalStateException::class.java) { w.add(byteArrayOf(1)) }
        }
    }
}
