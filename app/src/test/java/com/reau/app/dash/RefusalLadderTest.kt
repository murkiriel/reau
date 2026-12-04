package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The pause between requests for a dash that is in sight and refuses again and again ([RefusalLadder]), over the real sequence of the ride of 04/12/2026 (08:57:48 to
 * 09:01:39: 17 requests, 30 joins of the phone's Wi-Fi, a request every 14 s), and the normal cases that must stay fast: a dash just switched on, one that comes back from
 * the ignition's off and on.
 */
class RefusalLadderTest {
    private val sec = 1_000_000L
    private val ladder = RefusalLadder()

    @Test
    fun `the first three refusals keep the usual pause of 4 s, then 8, 16 and 30 s, the cap`() {
        assertEquals(listOf(4_000L, 4_000L, 4_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L, 30_000L), (0..8).map { RefusalLadder.pauseFor(it) })
        assertEquals("a long run of refusals does not overflow the shift", 30_000L, RefusalLadder.pauseFor(1_000))
        assertEquals("a shift of 64 is not a shift of 0", 30_000L, RefusalLadder.pauseFor(RefusalLadder.FREE_REFUSALS + 64))
        assertEquals(RECONNECT_DELAY, ladder.pauseMs())
        for (n in 1..3) {
            ladder.refused(n * 10 * sec)
            assertFalse("$n refusals", ladder.active())
            assertEquals(RECONNECT_DELAY, ladder.pauseMs())
        }
        ladder.refused(40 * sec)
        assertTrue(ladder.active())
        assertEquals(8_000L, ladder.pauseMs())
    }

    @Test
    fun `a dash just switched on, refusing for its first half minute, is asked at the usual pace`() {
        // Three or four requests of 14 s in 40 s: the pause is still 4 s, or 8 s at the fourth.
        repeat(3) { ladder.refused(it * 14 * sec) }
        assertEquals(RECONNECT_DELAY, ladder.pauseMs())
        assertTrue("and each sighting cuts the pause, as always", ladder.allowsRefile(45 * sec))
    }

    @Test
    fun `the requests of 04 12 from the first sighting grow the pause from the fourth refusal, and a sighting does not cut it`() {
        // Failed tries with the dash in sight, as the log has them: 57:48, 58:35, 59:03, 59:17, 59:43, 59:55, 00:09, 00:40, 01:04, 01:20, 01:31 (seconds since 08:57:00; stamps 2 s older).
        val tries = listOf(48, 95, 123, 137, 163, 175, 189, 220, 244, 260, 271)
        val pauses = tries.map { t -> ladder.refused((t - 2) * sec); ladder.pauseMs() }
        assertEquals(listOf(4_000L, 4_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L, 30_000L, 30_000L, 30_000L, 30_000L), pauses)
        assertFalse("a dash that was in the list at its last look and is in it now", ladder.allowsRefile(272 * sec))
        assertFalse("not even 19 s later", ladder.allowsRefile((269 + 19) * sec))
    }

    @Test
    fun `a dash that was away for 20 s or more and shows up again, the ignition's off and on, is asked at once and the count starts over`() {
        repeat(8) { ladder.refused(it * 14 * sec) }
        assertTrue(ladder.active())
        val lastSeen = 7 * 14 * sec
        assertFalse(ladder.allowsRefile(lastSeen + 19_999_999))
        assertTrue(ladder.allowsRefile(lastSeen + 20 * sec))
        ladder.reset()
        assertFalse(ladder.active())
        assertEquals(RECONNECT_DELAY, ladder.pauseMs())
        assertEquals(0, ladder.count())
    }

    @Test
    fun `a sighting with no stamp, or none ever seen, does not cut a growing pause`() {
        repeat(5) { ladder.refused(null) }
        assertFalse(ladder.allowsRefile(100 * sec))
        val seen = RefusalLadder()
        repeat(5) { seen.refused(10 * sec) }
        assertFalse(seen.allowsRefile(null))
    }

    @Test
    fun `the ride log says it once, when the pause starts to grow`() {
        assertEquals(
            "the dash is in sight and has refused 4 requests in a row: the pause between requests grows (now 8 s, up to 30 s); a sighting after 20 s away brings it back at once",
            RefusalLadder.line(4, 8_000L),
        )
    }

    @Test
    fun `the numbers of the ladder`() {
        assertEquals(3, RefusalLadder.FREE_REFUSALS)
        assertEquals(30_000L, RefusalLadder.CAP_MS)
        assertEquals(20_000L, RefusalLadder.AWAY_MS)
    }

    // ── The wiring, read from the source ────────────────────────────────────────────────────────────────

    private val manager = File("src/main/java/com/reau/app/dash/DashWifiManager.kt").readText()

    @Test
    fun `the manager counts the refusals with the dash in sight, grows the pause and keeps the sighting from cutting it`() {
        assertTrue("private fun currentPauseMs(nowMs: Long): Long = maxOf(absence.pauseMs(nowMs), holdOffMs, ladder.pauseMs(), QuietGrace.shared.remainingMs())" in manager)
        val failed = manager.substringAfter("private fun noteFailedTry()").substringBefore("private fun judgeStuck(")
        assertTrue(failed, "noteRefusal(look.sighting)" in failed)
        assertTrue(failed, "if (sighting != DashStuck.Sighting.GOOD) return" in failed)
        assertTrue(failed, "ladder.refused(scan.newestSightingUs(pendingSsid, pendingPrefix))" in failed)
        assertTrue(failed, "RefusalLadder.line(ladder.count(), ladder.pauseMs())" in failed)
        val refile = manager.substringAfter("private fun refileForSighting(").substringBefore("return decision == DashJoin.LossRefile.REFILE")
        assertTrue(refile, "if (QuietGrace.shared.remainingMs() > 0L || !ladder.allowsRefile(sightingUs)) return false" in refile)
        assertTrue(refile, "if (ladder.active()) {\n                    ladder.reset()\n                    JoinTries.shared.clear()\n                }" in refile)
        assertTrue("the dash that was away starts the joins over too", "StuckDashWatch(onAway = { JoinTries.shared.clear() })" in manager)
        val clear = manager.substringAfter("private fun clearStuck(").substringBefore("if (forgetVerdict)")
        assertTrue(clear, "ladder.reset()" in clear)
        assertTrue(manager.substringAfter("fun connect(ssid: String").substringBefore("requestNetwork()").contains("ladder.reset()"))
    }
}
