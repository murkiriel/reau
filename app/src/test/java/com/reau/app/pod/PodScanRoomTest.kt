package com.reau.app.pod

import org.junit.Assert.assertEquals
import org.junit.Test

/** [PodScanRoom]: Android refuses an app's sixth scan in 30 s, and the window of a scan refused listens to nothing. */
class PodScanRoomTest {
    private var now = 1_000_000L
    private val room = PodScanRoom { now }

    private fun begin(vararg atMs: Long) = atMs.forEach {
        now = it
        room.taken()
    }

    @Test
    fun `five scans begin as they come, and the sixth when the first of them is 31 seconds old`() {
        assertEquals(0L to 0L, room.leftMs(light = false) to room.leftMs(light = true))
        for (n in 0L until PodScanRoom.MOST) {
            assertEquals("$n", 0L, room.leftMs(light = false))
            begin(n * 1_000L)
        }
        assertEquals(27_000L, room.leftMs(light = false))
        now = 30_999L
        assertEquals(1L, room.leftMs(light = false))
        now = 31_000L
        assertEquals(0L, room.leftMs(light = false))
        begin(31_000L)
        assertEquals("the second of them now", 1_000L, room.leftMs(light = false))
        now = 200_000L
        assertEquals(0L, room.leftMs(light = false))
        assertEquals("Android's own measure, with a second over", 30_000L + 1_000L to 5, PodScanRoom.IN_MS to PodScanRoom.MOST)
    }

    @Test
    fun `a light scan keeps its distance from the last one of either search, and waits for its room as the other does`() {
        begin(0L)
        now = 800L
        assertEquals("the other one does not wait for it", 0L to 7_000L, room.leftMs(light = false) to room.leftMs(light = true))
        now = 7_800L
        assertEquals(0L, room.leftMs(light = true))
        begin(8_000L, 9_000L, 10_000L, 11_000L)
        assertEquals("the later of the two: the room", 20_000L to 20_000L, room.leftMs(light = false) to room.leftMs(light = true))
        begin(39_000L)
        assertEquals("the later of the two: the distance", 0L to 7_800L, room.leftMs(light = false) to room.leftMs(light = true))
    }

    @Test
    fun `light scans as close as can be leave room for the one of a screen asked for right after them`() {
        val light = mutableListOf<Long>()
        now = 0L
        while (now < 120_000L) {
            if (room.leftMs(light = true) == 0L) {
                light += now
                room.taken()
            }
            now += 100L
        }
        assertEquals(List(light.size) { it * PodScanRoom.LIGHT_EVERY_MS }, light)
        assertEquals(PodScanRoom.MOST - 1, light.maxOf { from -> light.count { it in from until from + PodScanRoom.IN_MS } })
        now = light.last() + 1L
        assertEquals(0L, room.leftMs(light = false))
    }
}
