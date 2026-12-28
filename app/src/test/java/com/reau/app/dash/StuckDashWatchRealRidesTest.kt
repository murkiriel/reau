package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [StuckDashWatch] over the real sequences of two rides, event by event (the tries of the Wi-Fi manager and the supplicant's joins of the phone, in the
 * order of the log), with [JoinTries] counting the joins as in the app.
 *
 * Ride of 04/12/2026: the dash's Wi-Fi went away at 08:57:17 and came back to the scan refusing every join (30 of them in 3 min 50 s, none past the
 * association, the dash at -48 to -60 dBm); the rider had no image for 5 min 32 s and the notice never came, because one list without the dash (the
 * 25th request) started the 120 s over, 4 s before the end. Ride of 29/11/2026: nine minutes out of reach and then a dash that refused for 95 s in
 * sight and joined by itself: no notice.
 */
class StuckDashWatchRealRidesTest {
    private val good = DashStuck.Sighting.GOOD
    private val gone = DashStuck.Sighting.GONE
    private val unknown = DashStuck.Sighting.UNKNOWN

    /** One event of the log: a failed try with what the list said of the dash, or a join of the phone that began, or its handshake. */
    private class Event(val atMs: Long, val sighting: DashStuck.Sighting? = null, val join: Boolean = false)

    private class Result(val atMs: Long, val verdict: DashStuck.Verdict)

    /** The events in order: the joins feed the count, each try is judged with the joins of the last window ([withJoins]) and the first verdict is returned. */
    private fun run(events: List<Event>, lostMs: Long, withJoins: Boolean = true): Result? {
        var clock = 0L
        val counter = JoinTries { clock }
        val watch = StuckDashWatch(onAway = counter::clear)
        watch.lost(lostMs, dashSpoke = true)
        for (e in events.sortedBy { it.atMs }) {
            clock = e.atMs
            when {
                e.join -> {
                    counter.state("DISCONNECTED")
                    counter.state("ASSOCIATING")
                }
                e.sighting == null -> counter.state("FOUR_WAY_HANDSHAKE")
                else -> {
                    val joins = if (withJoins) counter.unfinished(DashStuck.JOINS_WINDOW_MS) else 0
                    watch.failedTry(e.atMs, e.sighting, unfinishedJoins = joins)?.let { return Result(e.atMs, it) }
                }
            }
        }
        return null
    }

    // ── 04/12/2026 (the clock starts at 08:57:00) ───────────────────────────────────────────────────

    private fun t1204(minute: Int, second: Double): Long = (((minute - 57) * 60 + second) * 1000).toLong()

    /** The phone's joins that began (the supplicant's ASSOCIATING after another state), from the loss to the stop; not one reached the handshake. */
    private val joins1204 = listOf(
        41_709L, 51_873L, 91_045L, 95_603L, 96_430L, 96_558L, 110_104L, 119_293L, 123_519L, 124_099L, 124_238L, 133_507L, 136_972L, 137_684L, 137_818L,
        147_183L, 163_289L, 175_937L, 184_982L, 189_186L, 190_355L, 190_509L, 220_785L, 229_078L, 244_576L, 253_631L, 258_163L, 264_047L, 264_285L, 271_243L,
    ).map { Event(it, join = true) }

    /**
     * The tries that ended without the dash's network and what the list said of the dash then (read from the line of the next request, the same instant):
     * not among the networks (GONE), or in it at -54 to -61 dBm, 2 to 9 s old (GOOD); the 22nd request's list had it 16 s old, which says nothing.
     */
    private val tries1204 = listOf(
        t1204(57, 35.184) to gone, t1204(57, 48.453) to good, t1204(58, 2.510) to gone, t1204(58, 16.550) to gone, t1204(58, 30.613) to gone,
        t1204(58, 35.885) to good, t1204(58, 49.946) to unknown, t1204(59, 3.606) to good, t1204(59, 17.195) to good, t1204(59, 31.310) to gone,
        t1204(59, 43.078) to good, t1204(59, 55.766) to good, t1204(60, 9.857) to good, t1204(60, 40.604) to good, t1204(61, 4.385) to good,
        t1204(61, 20.792) to good, t1204(61, 31.088) to good,
    ).map { Event(it.first, it.second) }

    private val lost1204 = t1204(57, 17.07)

    @Test
    fun `the log of 04 12 gives the verdict by the time at 09 00 40, a list that missed the dash for 14 s does not start it over`() {
        val result = run(tries1204 + joins1204, lost1204, withJoins = false)
        assertNotNull("the notice that never came", result)
        assertEquals(t1204(60, 40.604), result!!.atMs)
        assertEquals("from the first sighting after the 28 s the lists had no dash, at 08:58:35", 124_719L, result.verdict.visibleMs)
        assertEquals("and 203 s since the Wi-Fi was lost", 203_533L, result.verdict.absentMs)
        assertEquals(7, result.verdict.tries)
        assertEquals("by the time", 0, result.verdict.joins)
    }

    @Test
    fun `the log of 04 12 gives the verdict by the joins a minute after the dash came back, 146 s after the loss`() {
        val result = run(tries1204 + joins1204, lost1204)
        assertNotNull(result)
        assertEquals("the first try after a minute in sight, with the joins since the dash was away", t1204(59, 43.078), result!!.atMs)
        assertEquals(14, result.verdict.joins)
        assertEquals(67_194L, result.verdict.visibleMs)
        assertEquals(146_008L, result.verdict.absentMs)
    }

    @Test
    fun `a bike off for 20 s or more is still a new sighting, in the same tries`() {
        // The dash missing from every list from 08:58:00 to 08:59:56 (the 22nd request's, which says nothing, stays): the bike was off, nothing to tell.
        val off = tries1204.map { if (it.atMs in t1204(58, 0.0)..t1204(59, 56.0) && it.sighting != unknown) Event(it.atMs, gone) else it }
        assertNull(run(off + joins1204.filter { it.atMs < t1204(58, 0.0) }, lost1204))
    }

    // ── 29/11/2026 (the clock starts at the loss, 18:41:55.7) ───────────────────────────────────────

    private fun t1129(minute: Int, second: Double): Long = (((minute - 41) * 60 + second - 55.7) * 1000).toLong()

    /** Every 14 s for 9 min the dash not among the networks, then in sight from 18:51:00 until it joined at 18:52:35. */
    private val tries1129 = (1..38).map { Event(it * 14_000L, gone) } + listOf(
        t1129(51, 0.424), t1129(51, 11.083), t1129(51, 26.725), t1129(51, 42.028), t1129(51, 56.147), t1129(52, 10.680), t1129(52, 34.624),
    ).map { Event(it, good) }

    /** The joins of the phone from 18:50:58: six without the handshake, the handshake at 18:51:41, and four more before the one that worked. */
    private val joins1129 = listOf(
        t1129(50, 58.839), t1129(51, 4.424), t1129(51, 4.764), t1129(51, 14.888), t1129(51, 26.872), t1129(51, 36.175), t1129(51, 40.761),
        t1129(51, 42.353), t1129(51, 51.931), t1129(51, 56.851), t1129(52, 11.496),
    ).map { Event(it, join = true) }

    @Test
    fun `the log of 29 11 is no alarm by the joins either, the handshake of 18 51 41 starts their count over`() {
        val handshake = Event(t1129(51, 41.271))
        assertNull(run(tries1129 + joins1129 + handshake, lostMs = 0L))
    }

    @Test
    fun `the six joins of 29 11 do not tell on their own, the dash had been in sight for less than a minute`() {
        // Up to the try of 18:51:56 (55.7 s after the first sighting) the six joins are all there, and the handshake that clears them is not yet in the picture.
        val upTo = t1129(51, 57.0)
        assertNull(run(tries1129.filter { it.atMs < upTo } + joins1129.take(6), lostMs = 0L))
    }

    // ── 19/12/2026: the phone's Wi-Fi switched off (the clock starts at its loss) ─────────────────────

    /** When the watch over the loss saw the dash in the scan and "asked again", with the radio off and so no request made. */
    private val looks1219 = listOf(25_987L, 30_075L, 34_147L, 38_213L, 62_654L, 66_731L, 74_880L, 78_961L, 339_131L)

    /** Each look is a try only if [DashStuck.refusalCounts] says so, as in the manager's `noteFailedTry`; the time of the first verdict, or null. */
    private fun verdictAt(radioOn: Boolean, requestOut: Boolean): Long? {
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        return looks1219.firstOrNull { DashStuck.refusalCounts(radioOn, requestOut) && watch.failedTry(it, good) != null }
    }

    @Test
    fun `with the phone's Wi-Fi off no look at the list is a refusal, and the rider is not told of a hung dash`() {
        assertNull(verdictAt(radioOn = false, requestOut = false))
        assertNull("a request that was out when the radio went off", verdictAt(radioOn = false, requestOut = true))
        assertNull("the radio back on and nothing asked yet", verdictAt(radioOn = true, requestOut = false))
    }

    @Test
    fun `the same looks with requests really out and the Wi-Fi on are a hung dash, when they were`() {
        assertEquals(339_131L, verdictAt(radioOn = true, requestOut = true))
    }

    @Test
    fun `the manager counts no try with the radio off or with no request out, and calls no first refusal the dash's`() {
        val manager = java.io.File("src/main/java/com/reau/app/dash/DashWifiManager.kt").readText()
        val note = manager.substringAfter("private fun noteFailedTry(").substringBefore("private fun noteRefusal(")
        val gate = note.indexOf("if (!DashStuck.refusalCounts(wifi.isWifiEnabled, requestOut)) return")
        assertTrue("before the list is judged", gate in 0 until note.indexOf("judgeStuck("))
        assertTrue("if (!pause) noteFailedTry(requestOut = callbackRegistered && !requestAnswered)" in manager)
        assertTrue("if (!wifi.isWifiEnabled || neverBeganToJoin()) return true" in manager.substringAfter("private fun awaitsRider()").substringBefore("private fun rememberJoined("))
        assertTrue("JoinRules.Attempt(tookMs, requestTimeoutMs, joinedOnce && !awaitsRider(), early, everJoined = joinedOnce)" in manager)
        assertTrue("refusal(seenInScan, tookMs, requestTimeoutMs, joinedFor(seenInScan, joinedOnce && !awaitsRider(), joinedOnce), quickRefusals)" in manager)
    }
}
