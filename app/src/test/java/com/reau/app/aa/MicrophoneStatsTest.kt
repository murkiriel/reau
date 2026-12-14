package com.reau.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The line of the ride log about one listening of the microphone (the pod's measuring, 14/12/2026): counts, times and the loudest peak, never the samples or a device. */
class MicrophoneStatsTest {
    private var now = 1_000L
    private val stats = MicrophoneStats { now }

    private fun chunk(vararg samples: Int) = ShortArray(samples.size) { samples[it].toShort() }.also { stats.add(it, it.size) }

    @Test
    fun `a chunk of zeros and of a faint hiss is silent, one that goes past the threshold is not`() {
        chunk(0, 0, 0)
        chunk(MicrophoneStats.SILENT_PEAK, -MicrophoneStats.SILENT_PEAK)
        chunk(0, MicrophoneStats.SILENT_PEAK + 1)
        val line = stats.line()
        assertTrue(line, "heard 3 chunks, 2 silent" in line)
    }

    @Test
    fun `the first sound is told by the time from the request, and the open by the time the voice took`() {
        now += 700
        stats.opened()
        now += 300
        chunk(0, 0)
        now += 100
        chunk(0, 500)
        now += 20
        chunk(0, 900)
        now += 20
        val line = stats.line()
        assertTrue(line, "first sound after 1100 ms" in line)
        assertTrue(line, "opened after 700 ms" in line)
        assertTrue(line, "3 chunks, 1 silent" in line)
        assertTrue(line, "listened 1140 ms" in line)
        assertFalse("not all silent: $line", "ALL SILENT" in line)
    }

    @Test
    fun `the loudest peak counts the negative side, even the most negative sample`() {
        chunk(5, -700, 20)
        chunk(Short.MIN_VALUE.toInt())
        assertTrue(stats.line(), "loudest peak 32768" in stats.line())
    }

    @Test
    fun `a listening of silence only says so, with the reasons to look at`() {
        chunk(0, 0)
        chunk(1, -1)
        val line = stats.line()
        assertTrue(line, "no sound at all" in line)
        assertTrue(line, "ALL SILENT" in line)
        assertTrue(line, "loudest peak 1" in line)
    }

    @Test
    fun `only the first count of the samples are looked at`() {
        stats.add(shortArrayOf(0, 0, 9000), 2)
        assertTrue(stats.line(), "1 silent" in stats.line() && "loudest peak 0" in stats.line())
    }

    @Test
    fun `no chunk at all is its own line, and an open that did not happen says so`() {
        now += 50
        val line = stats.line()
        assertEquals("microphone: heard no chunk in 50 ms (opened after ?)", line)
    }

    @Test
    fun `the threshold is the one written here - 3 is still silent and a room's hiss of 20 is sound`() {
        assertEquals(3, MicrophoneStats.SILENT_PEAK)
        chunk(0, -3, 3)
        chunk(0, 20, -20)
        val line = stats.line()
        assertTrue(line, "heard 2 chunks, 1 silent" in line && "loudest peak 20" in line)
    }
}
