package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The joins of the phone's Wi-Fi that began and did not reach the handshake ([JoinTries]), as the supplicant's states tell them (ride log of 04/12/2026:
 * ASSOCIATING, at most ASSOCIATED, then DISCONNECTED, 30 times in 3 min 50 s; the ride of 29/11/2026: six of them and then the handshake).
 */
class JoinTriesTest {
    private var now = 0L
    private val tries = JoinTries { now }

    private fun at(ms: Long, vararg states: String) {
        now = ms
        states.forEach(tries::state)
    }

    @Test
    fun `each ASSOCIATING that follows another state is a join, the same state twice is one`() {
        at(1_000, "ASSOCIATING", "ASSOCIATING")
        at(2_000, "DISCONNECTED")
        at(3_000, "ASSOCIATING", "ASSOCIATED", "DISCONNECTED")
        at(4_000, "SCANNING", "ASSOCIATING")
        assertEquals(3, tries.unfinished(10_000))
    }

    @Test
    fun `the four-way handshake, the group handshake or the completed join start the count over`() {
        for (reached in listOf("FOUR_WAY_HANDSHAKE", "GROUP_HANDSHAKE", "COMPLETED")) {
            at(1_000, "ASSOCIATING", "DISCONNECTED", "ASSOCIATING", "DISCONNECTED")
            assertEquals(2, tries.unfinished(10_000))
            at(2_000, "ASSOCIATING", reached)
            assertEquals(reached, 0, tries.unfinished(10_000))
            at(3_000, "DISCONNECTED", "ASSOCIATING")
            assertEquals("the join after it is the first of the new count", 1, tries.unfinished(10_000))
            at(4_000, "COMPLETED")
        }
    }

    @Test
    fun `only the joins of the last window count`() {
        at(0, "ASSOCIATING", "DISCONNECTED")
        at(60_000, "ASSOCIATING", "DISCONNECTED")
        at(119_999, "ASSOCIATING", "DISCONNECTED")
        now = 120_000
        assertEquals("the one at 0 is exactly 120 s old: in", 3, tries.unfinished(120_000))
        now = 120_001
        assertEquals(2, tries.unfinished(120_000))
        now = 240_000
        assertEquals(0, tries.unfinished(120_000))
    }

    @Test
    fun `the dash that was away starts the count over, and the join that follows is the first`() {
        at(1_000, "ASSOCIATING", "DISCONNECTED", "ASSOCIATING", "DISCONNECTED")
        assertEquals(2, tries.unfinished(10_000))
        tries.clear()
        assertEquals(0, tries.unfinished(10_000))
        at(2_000, "ASSOCIATING")
        assertEquals(1, tries.unfinished(10_000))
    }

    @Test
    fun `a state the broadcast does not name changes nothing and a repeated join after it counts`() {
        at(1_000, "ASSOCIATING")
        tries.state(null)
        tries.state("ASSOCIATING")
        assertEquals("the unnamed state came between: a new join", 2, tries.unfinished(10_000))
    }

    @Test
    fun `a flood of joins keeps only the latest ones`() {
        repeat(500) { at(it * 10L, "ASSOCIATING", "DISCONNECTED") }
        assertEquals(64, tries.unfinished(1_000_000))
    }

    @Test
    fun `under a request, the phone going back to another network is no join, and the dash's after it is one`() {
        var began = 7L
        val joins = RequestJoins { began }
        assertEquals("none yet, and nobody is asked", 0L, joins.begun { error("asked") })
        began++
        assertEquals(0L, joins.begun { false })
        assertEquals("settled", 0L, joins.begun { error("asked again") })
        began++
        assertEquals(1L, joins.begun { true })
        began++
        assertEquals("the phone may be back on the other one: the tap was made", 2L, joins.begun { false })
    }

    @Test
    fun `a join that nothing tells whose it is counts as the dash's, until something does`() {
        var began = 0L
        val joins = RequestJoins { began }
        began = 2
        assertEquals(2L, joins.begun { null })
        assertEquals(0L, joins.begun { false })
    }

    @Test
    fun `a join that begins while the phone is being looked at is for the next look`() {
        var began = 0L
        val joins = RequestJoins { began }
        began = 1
        assertEquals(0L, joins.begun { began = 2; false })
        assertEquals(1L, joins.begun { true })
    }

    @Test
    fun `a join that failed under a request is not taken back when the phone goes to another network once the request is over`() {
        var began = 0L
        val joins = RequestJoins { began }
        joins.over()
        began = 1
        assertEquals("nothing had begun", 0L, joins.begun { false })
        began = 2
        joins.over()
        assertEquals(1L, joins.begun { false })
    }

    @Test
    fun `the supplicant's broadcast feeds the count, and the manager reads it for each failed try`() {
        val events = File("src/main/java/com/reau/app/service/SystemEvents.kt").readText()
        assertTrue(events.substringAfter("private fun supplicantLine(").substringBefore("return supplicant.line").contains("JoinTries.shared.state(state?.name)"))
        val manager = File("src/main/java/com/reau/app/dash/DashWifiManager.kt").readText()
        val judge = manager.substringAfter("private fun judgeStuck(").substringBefore("StuckMemory.remember(")
        assertTrue(judge.contains("JoinTries.shared.unfinished(DashStuck.JOINS_WINDOW_MS)"))
        assertTrue(judge.contains("unfinishedJoins = unfinishedJoins"))
        assertTrue(judge.contains("DashStuck.line(verdict.visibleMs, verdict.absentMs, verdict.tries, rssi, verdict.joins)"))
    }
}
