package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ride log of 01/11/2026, 19:12:44 to 19:16:41: the dash spoke for 26 minutes, went quiet, and stayed in the scan at -47 to -63 dBm while 23 requests
 * in a row ended unavailable in 6 s each; only the rider's ignition off and on brought it back. A dash that is switched off leaves the scan.
 *
 * This is the mid-ride detection ([DashStuck], [StuckDashWatch]); [DashStuckTest] keeps the older one, [JoinRules.Refusal.DASH_STUCK] of the initial connect.
 */
class StuckDashWatchTest {
    private val sec = 1_000_000L
    private fun dash(level: Int, stampSec: Long, name: String = "RE_AB12_345678") = ScanSeen(name, level, 2422, stampSec * sec)
    private val others = listOf(ScanSeen("Casa", -40, 2437, 99 * sec), ScanSeen("Vizinho", -70, 5180, 99 * sec))

    private fun sighting(seen: List<ScanSeen>?, nowSec: Long = 100) = DashStuck.sighting(seen, "RE_", true, nowSec * sec)

    // ── What the scan says ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `the dash seen a few seconds ago at a good signal counts`() {
        assertEquals(DashStuck.Sighting.GOOD, sighting(others + dash(-58, 97)))
        assertEquals("-75 dBm is still good", DashStuck.Sighting.GOOD, sighting(others + dash(-75, 97)))
        assertEquals("15 s old is still there", DashStuck.Sighting.GOOD, sighting(others + dash(-58, 85)))
    }

    @Test
    fun `a dash that is not in the scan is gone, the bike is off or away`() {
        assertEquals(DashStuck.Sighting.GONE, sighting(others))
    }

    @Test
    fun `an old entry the scan list keeps for a switched off dash is gone too`() {
        assertEquals(DashStuck.Sighting.GONE, sighting(others + dash(-50, 100 - DashJoin.SIGHTING_FRESH_MS / 1_000 - 1)))
    }

    @Test
    fun `a weak signal, a middling age or a scan that says nothing neither count nor start over`() {
        assertEquals("weak", DashStuck.Sighting.UNKNOWN, sighting(others + dash(-80, 98)))
        assertEquals("16 s old but under a minute", DashStuck.Sighting.UNKNOWN, sighting(others + dash(-50, 84)))
        assertEquals("unreadable", DashStuck.Sighting.UNKNOWN, sighting(null))
        assertEquals("empty, as a background app is given", DashStuck.Sighting.UNKNOWN, sighting(emptyList()))
    }

    @Test
    fun `with several dashes in sight the best one decides`() {
        assertEquals(DashStuck.Sighting.GOOD, sighting(others + dash(-85, 98, "RE_ZZ99_000000") + dash(-60, 98)))
    }

    // ── The decision over an absence ───────────────────────────────────────────────────────────────

    private fun tries(watch: StuckDashWatch, startMs: Long, everyMs: Long, count: Int, sighting: DashStuck.Sighting = DashStuck.Sighting.GOOD) =
        (1..count).map { watch.failedTry(startMs + it * everyMs, sighting) }

    @Test
    fun `the log of 01 11 is a hung dash once it has refused for two minutes in sight`() {
        val watch = StuckDashWatch()
        watch.lost(nowMs = 1_000L, dashSpoke = true)
        // Tries about every 11 s (6 s of request and 5 s of pause), the dash in the scan from the first one: 19:12:55, 19:13:06, 19:13:17...
        val verdicts = tries(watch, 1_000L, 11_000L, 14)
        assertTrue("nothing in the first two minutes", verdicts.take(10).all { it == null })
        val told = verdicts[11]
        assertNull("the 11th try is 110 s after the first sighting", verdicts[10])
        assertNotNull("the 12th, 121 s after the first sighting at 12 s", told)
        assertEquals(12, told!!.tries)
        assertEquals(121_000L, told.visibleMs)
        assertEquals("and 132 s since the loss", 132_000L, told.absentMs)
        assertTrue("told once for an absence", verdicts.drop(12).all { it == null })
    }

    @Test
    fun `the log of 29 11 is no alarm, nine minutes out of the scan and then 100 seconds of refusing in sight`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        // The tries of the long absence, the dash not among the networks: every 14 s for 9 minutes.
        assertTrue(tries(watch, 0L, 14_000L, 38, DashStuck.Sighting.GONE).all { it == null })
        // The dash is in the scan 549 s after the loss; the tries that follow end at 551, 566, 581 s... and the dash goes on refusing for about 100 s before it joins.
        val tail = listOf(551_000L, 566_000L, 581_000L, 596_000L, 611_000L, 626_000L, 641_000L, 650_000L).map { watch.failedTry(it, DashStuck.Sighting.GOOD) }
        assertTrue("eight tries are there but 99 s of sight are not 120 s", tail.all { it == null })
        // The dash joined by itself, 101 s after the first sighting: the rider was never told.
        assertFalse(watch.back())
    }

    @Test
    fun `the same refusal goes on for two minutes and then it is told, with both times`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        assertTrue(tries(watch, 0L, 14_000L, 38, DashStuck.Sighting.GONE).all { it == null })
        assertNull(watch.failedTry(551_000L, DashStuck.Sighting.GOOD))
        assertNull(watch.failedTry(600_000L, DashStuck.Sighting.GOOD))
        assertNull("one ms short of 120 s since the first sighting", watch.failedTry(551_000L + DashStuck.MIN_VISIBLE_MS - 1, DashStuck.Sighting.GOOD))
        val verdict = watch.failedTry(551_000L + DashStuck.MIN_VISIBLE_MS, DashStuck.Sighting.GOOD)
        assertNotNull(verdict)
        assertEquals(120_000L, verdict!!.visibleMs)
        assertEquals(671_000L, verdict.absentMs)
        assertEquals(4, verdict.tries)
    }

    @Test
    fun `enough time in sight but fewer than three tries is not enough, and three are`() {
        val slow = StuckDashWatch()
        slow.lost(0L, dashSpoke = true)
        assertNull(slow.failedTry(10_000L, DashStuck.Sighting.GOOD))
        assertNull("two tries over 125 s", slow.failedTry(135_000L, DashStuck.Sighting.GOOD))
        val third = slow.failedTry(150_000L, DashStuck.Sighting.GOOD)
        assertNotNull("the third, 140 s after the first", third)
        assertEquals(3, third!!.tries)
        val exact = StuckDashWatch()
        exact.lost(0L, dashSpoke = true)
        assertNull(exact.failedTry(10_000L, DashStuck.Sighting.GOOD))
        assertNull(exact.failedTry(70_000L, DashStuck.Sighting.GOOD))
        assertNotNull("120 s since the first, the third try", exact.failedTry(130_000L, DashStuck.Sighting.GOOD))
    }

    @Test
    fun `a dash that leaves the scan for 20 s starts the count over, it is the bike switched off, and the clock starts at its next sighting`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        // 100 s in sight (the last good one at 100 s): not yet.
        assertTrue(tries(watch, 0L, 10_000L, 10).all { it == null })
        assertNull("19 s 999 ms since the last good one: still a miss of the list", watch.failedTry(119_999L, DashStuck.Sighting.GONE))
        assertNull("20 s since the last good one: the bike is off", watch.failedTry(120_000L, DashStuck.Sighting.GONE))
        // Back in sight at 160 s: the 100 s before do not count, and 120 s from here are needed.
        assertNull(watch.failedTry(160_000L, DashStuck.Sighting.GOOD))
        assertTrue("two more are not three", listOf(200_000L, 240_000L).map { watch.failedTry(it, DashStuck.Sighting.GOOD) }.all { it == null })
        assertNull("119 s since the new first sighting", watch.failedTry(279_000L, DashStuck.Sighting.GOOD))
        val verdict = watch.failedTry(280_000L, DashStuck.Sighting.GOOD)
        assertNotNull(verdict)
        assertEquals("counted from 160 s, not from 10 s", 120_000L, verdict!!.visibleMs)
        assertEquals(5, verdict.tries)
        assertEquals("the loss stays where it was", 280_000L, verdict.absentMs)
    }

    @Test
    fun `a dash missing from the list for less than 20 s is a scan that missed it, the count and the clock go on`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        tries(watch, 0L, 10_000L, 3)
        assertNull(watch.failedTry(49_999L, DashStuck.Sighting.GONE))
        val verdict = watch.failedTry(130_000L, DashStuck.Sighting.GOOD)
        assertNotNull("120 s since the first sighting at 10 s, the miss in between did not start it over", verdict)
        assertEquals(120_000L, verdict!!.visibleMs)
        assertEquals("the three before the miss and the one after", 4, verdict.tries)
        // The same, one millisecond later for the miss: the clock starts over.
        val over = StuckDashWatch()
        over.lost(0L, dashSpoke = true)
        tries(over, 0L, 10_000L, 3)
        assertNull(over.failedTry(50_000L, DashStuck.Sighting.GONE))
        assertNull(over.failedTry(130_000L, DashStuck.Sighting.GOOD))
    }

    @Test
    fun `the dash that was away is told to whoever counts the joins, and a miss of the list is not`() {
        var away = 0
        val watch = StuckDashWatch(onAway = { away++ })
        watch.lost(0L, dashSpoke = true)
        assertNull(watch.failedTry(10_000L, DashStuck.Sighting.GONE))
        assertEquals("never in sight: nothing was counted, nothing to start over", 0, away)
        watch.failedTry(20_000L, DashStuck.Sighting.GOOD)
        watch.failedTry(39_999L, DashStuck.Sighting.GONE)
        assertEquals("19 s 999 ms: a miss", 0, away)
        watch.failedTry(40_000L, DashStuck.Sighting.GONE)
        assertEquals("20 s: the dash was away", 1, away)
        watch.failedTry(55_000L, DashStuck.Sighting.GONE)
        assertEquals("said once for each absence", 1, away)
    }

    @Test
    fun `a try that finds the dash missing from the list never gives the verdict, even inside the grace`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        listOf(10_000L, 20_000L, 115_000L).forEach { assertNull(watch.failedTry(it, DashStuck.Sighting.GOOD)) }
        assertNull("124 s since the first sighting and three tries, but the dash is not in this list", watch.failedTry(134_000L, DashStuck.Sighting.GONE))
        assertNotNull("the next try with the dash in sight tells", watch.failedTry(135_000L, DashStuck.Sighting.GOOD))
    }

    @Test
    fun `a dash that never left the scan, a moto off for good, is never told`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        assertTrue(tries(watch, 0L, 10_000L, 300, DashStuck.Sighting.GONE).all { it == null })
        assertFalse(watch.back())
    }

    @Test
    fun `a dash never in sight gives no verdict of this kind, whatever the time and the tries`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        // Readings that say nothing (a weak signal, an unreadable scan) do not start the clock either.
        assertTrue(tries(watch, 0L, 10_000L, 60, DashStuck.Sighting.UNKNOWN).all { it == null })
        assertTrue("the first good ones start the clock, they do not end it", tries(watch, 700_000L, 1_000L, 3).all { it == null })
    }

    @Test
    fun `readings that say nothing neither count nor start over`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        tries(watch, 0L, 40_000L, 2)
        assertNull(watch.failedTry(100_000L, DashStuck.Sighting.UNKNOWN))
        assertNull(watch.failedTry(110_000L, DashStuck.Sighting.UNKNOWN))
        assertNull("119 s 999 ms since the first sighting, at 40 s", watch.failedTry(159_999L, DashStuck.Sighting.GOOD))
        val verdict = watch.failedTry(160_000L, DashStuck.Sighting.GOOD)
        assertNotNull("the clock ran on through the readings that said nothing", verdict)
        assertEquals("the first sighting was at 40 s", 120_000L, verdict!!.visibleMs)
    }

    @Test
    fun `a dash that never spoke in this projection is not a hung one`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = false)
        assertTrue("not even after minutes in sight", tries(watch, 0L, 10_000L, 30).all { it == null })
    }

    @Test
    fun `no loss, no verdict`() {
        assertNull(StuckDashWatch().failedTry(100_000L, DashStuck.Sighting.GOOD))
    }

    @Test
    fun `the second loss of the same absence does not move its start`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        watch.lost(25_000L, dashSpoke = false)
        tries(watch, 0L, 10_000L, 2)
        val verdict = watch.failedTry(140_000L, DashStuck.Sighting.GOOD)
        assertNotNull("the dash that spoke at the first loss still counts", verdict)
        assertEquals("from the first loss", 140_000L, verdict!!.absentMs)
        assertEquals("and from the first sighting, at 10 s", 130_000L, verdict.visibleMs)
    }

    @Test
    fun `back says whether the rider was told, and the next absence is a new one`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        assertFalse("not told yet", watch.back())
        watch.lost(0L, dashSpoke = true)
        tries(watch, 0L, 11_000L, 12)
        assertTrue("told: the notice has to go", watch.back())
        assertFalse(watch.back())
        watch.lost(1_000_000L, dashSpoke = true)
        assertNull("a new count", watch.failedTry(1_011_000L, DashStuck.Sighting.GOOD))
        assertNull("and a new clock: two minutes after the old first sighting is not two minutes after this one", watch.failedTry(1_100_000L, DashStuck.Sighting.GOOD))
        assertNull(StuckDashWatch().also { it.lost(0L, true); it.back() }.failedTry(100_000L, DashStuck.Sighting.GOOD))
    }

    @Test
    fun `back, and a new absence, forget the first sighting of the one before`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        tries(watch, 0L, 10_000L, 3)
        watch.back()
        watch.lost(500_000L, dashSpoke = true)
        // Had the sighting of 10 s been kept, these three tries would be 600 s in sight.
        assertNull(watch.failedTry(510_000L, DashStuck.Sighting.GOOD))
        assertNull(watch.failedTry(520_000L, DashStuck.Sighting.GOOD))
        assertNull(watch.failedTry(530_000L, DashStuck.Sighting.GOOD))
    }

    @Test
    fun `the decision is made on the numbers proposed from the log`() {
        assertEquals(3, DashStuck.MIN_TRIES)
        assertEquals(120_000L, DashStuck.MIN_VISIBLE_MS)
        assertEquals(-75, DashStuck.GOOD_SIGNAL_DBM)
        assertEquals(15_000L, DashStuck.FRESH_SIGHTING_MS)
        assertEquals("the one rule of a dash that was away: the shortest absence of an ignition cycle", 20_000L, DashStuck.GONE_AFTER_MS)
        assertEquals("and the ladder's is that one", DashStuck.GONE_AFTER_MS, RefusalLadder.AWAY_MS)
        assertEquals(6, DashStuck.MIN_UNFINISHED_JOINS)
        assertEquals(120_000L, DashStuck.JOINS_WINDOW_MS)
        assertEquals(60_000L, DashStuck.JOINS_MIN_VISIBLE_MS)
    }

    @Test
    fun `the line of a verdict by the joins says them at the end of the brackets, and the reader's pattern still reads it`() {
        assertEquals(
            "dash visible and refusing for 61 s since first seen (92 s since the Wi-Fi was lost; 3 tries, -59 dBm; 6 joins of the phone's Wi-Fi ended before the handshake) — " +
                "dash Wi-Fi likely hung; rider told to cycle ignition",
            DashStuck.line(61_493L, 92_800L, 3, -59, joins = 6),
        )
        assertEquals(
            "dash visible and refusing for 60 s since first seen (75 s since the Wi-Fi was lost; 2 tries; 7 joins of the phone's Wi-Fi ended before the handshake) — " +
                "dash Wi-Fi likely hung; rider told to cycle ignition",
            DashStuck.line(60_000L, 75_000L, 2, null, joins = 7),
        )
    }

    // ── The second evidence: joins that never reach the handshake ──────────────────────────────────

    private fun byJoins(watch: StuckDashWatch, nowMs: Long, joins: Int, sighting: DashStuck.Sighting = DashStuck.Sighting.GOOD) =
        watch.failedTry(nowMs, sighting, unfinishedJoins = joins)

    @Test
    fun `six joins that never reached the handshake, with the dash in sight for a minute, are a hung dash`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        assertNull(byJoins(watch, 10_000L, 6))
        assertNull("one ms short of a minute in sight", byJoins(watch, 69_999L, 6))
        assertNull("five joins are not six", byJoins(watch, 70_000L, 5))
        val verdict = byJoins(watch, 70_000L, 6)
        assertNotNull(verdict)
        assertEquals("by the joins, not by the time", 6, verdict!!.joins)
        assertEquals(60_000L, verdict.visibleMs)
        assertEquals(70_000L, verdict.absentMs)
        assertNull("told once for an absence", byJoins(watch, 80_000L, 9))
    }

    @Test
    fun `the joins alone, with the dash never in sight, say nothing`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        assertTrue((1..30).map { byJoins(watch, it * 10_000L, 30, DashStuck.Sighting.UNKNOWN) }.all { it == null })
        assertTrue((1..30).map { byJoins(watch, 400_000L + it * 10_000L, 30, DashStuck.Sighting.GONE) }.all { it == null })
    }

    @Test
    fun `the joins of a try that finds the dash missing from the list wait for the next try, and a long miss starts the clock over`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        assertNull(byJoins(watch, 10_000L, 2))
        assertNull(byJoins(watch, 40_000L, 2))
        assertNull("a miss of the list: no verdict on it", byJoins(watch, 55_000L, 8, DashStuck.Sighting.GONE))
        assertNotNull("the next try in sight, 70 s after the first sighting", byJoins(watch, 80_000L, 8))
        val long = StuckDashWatch()
        long.lost(0L, dashSpoke = true)
        assertNull(byJoins(long, 10_000L, 2))
        assertNull(byJoins(long, 30_000L, 8, DashStuck.Sighting.GONE))
        assertNull("the bike was off for 20 s: the sighting is new, and a minute from here is needed", byJoins(long, 100_000L, 8))
        assertNotNull(byJoins(long, 160_000L, 8))
    }

    @Test
    fun `the joins need a dash that had spoken and a loss, as the time does`() {
        val mute = StuckDashWatch()
        mute.lost(0L, dashSpoke = false)
        assertNull(byJoins(mute, 10_000L, 9))
        assertNull(byJoins(mute, 100_000L, 9))
        assertNull(byJoins(StuckDashWatch(), 100_000L, 9))
    }

    @Test
    fun `the verdict by the time says the time, even with the joins`() {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        assertNull(byJoins(watch, 10_000L, 0))
        assertNull(byJoins(watch, 50_000L, 0))
        val verdict = byJoins(watch, 130_000L, 12)
        assertEquals("120 s in sight with three tries: the old verdict", 0, verdict!!.joins)
        assertEquals(3, verdict.tries)
    }

    @Test
    fun `the line of the log says both times, since the first sighting and since the Wi-Fi was lost`() {
        assertEquals(
            "dash visible and refusing for 121 s since first seen (581 s since the Wi-Fi was lost; 9 tries, -58 dBm) — " +
                "dash Wi-Fi likely hung; rider told to cycle ignition",
            DashStuck.line(121_400L, 581_900L, 9, -58),
        )
        assertEquals(
            "dash visible and refusing for 120 s since first seen (150 s since the Wi-Fi was lost; 3 tries) — dash Wi-Fi likely hung; rider told to cycle ignition",
            DashStuck.line(120_000L, 150_000L, 3, null),
        )
    }
}
