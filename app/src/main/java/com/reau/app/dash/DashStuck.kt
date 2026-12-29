package com.reau.app.dash

/**
 * The dash whose Wi-Fi hung (ride log of 01/11/2026, 19:12 to 19:16): the dash went quiet in the middle of the ride, Android lost its
 * network, and for 3 min 54 s the dash stayed in the Wi-Fi scan with a good signal (-47 to -63 dBm, the same channel) while 23 requests in a
 * row ended unavailable in 6 s each. The rest of the dash (speed, trip) worked, only the picture was gone; it came back when the rider switched
 * the ignition off and on. REau cannot undo that, but it can tell the rider what does: a notification, once for the absence.
 *
 * Told apart from the bike being switched off by the scan: a dash that is off leaves it, a hung one stays. Pure, so the JVM tests cover it
 * (StuckDashWatchTest); the Wi-Fi manager feeds it the facts and shows the notification.
 *
 * This covers the dash that hangs **in the middle of a ride** (the Wi-Fi was joined, spoke, was lost). The older detection,
 * [JoinRules.Refusal.DASH_STUCK] (tested by DashStuckTest), is only evaluated in the manager's "initial connect" branch (before any join
 * of the projection, or after a quick refusal of a network that had worked) and only puts the words `dash_err_dash_stuck` on the screen; it
 * raises no notification. The two are independent.
 */
internal object DashStuck {
    /**
     * Failed tries in a row, with the dash in the scan, that make it hung. Each try is about 10 to 15 s of request and pause (19:12:55 to 19:13:36:
     * five), so [MIN_VISIBLE_MS] holds eight or more of them; the floor of three only matters when the tries come slowly (a request of 45 s in a long
     * absence), so that one or two refusals are never the whole evidence.
     */
    const val MIN_TRIES = 3

    /**
     * And the dash must have been in the scan, refusing, at least this long **since it was first seen after the loss** (ride log of 29/11/2026:
     * the dash was out of the scan for 9 min, then refused for about 100 s (101 s) in the scan before it joined by itself; counting from the loss gave
     * "581 s" and a false alarm). A restarting dash is back in the scan within a minute and joins within about a minute of showing up; 120 s of
     * refusing with the dash in sight is past that.
     */
    const val MIN_VISIBLE_MS = 120_000L

    /**
     * The one rule of "the dash was away": a dash missing from the scan list counts as gone (the bike off: the count, the clock of the first sighting and the joins that never
     * reached the handshake start over, [StuckDashWatch.count]; and the growing pause of [RefusalLadder] goes back to the usual one) only when it has been missing this long since the last
     * time it was in sight at a good signal. A quick off and on of the ignition keeps its Wi-Fi off the air for about 25 to 30 s, so 20 s is the shortest absence that can be one, and the dash
     * that comes back refusing for its first half minute must not be told as a hung one. Shorter than that it is a scan that missed the dash (ride log of 04/12/2026, a hung dash at -48 to
     * -60 dBm the whole time: the list lost it for one try 14 s after it was seen, and later 26 s between two sightings), and the count goes on. The log of 29/11/2026, nine minutes out
     * of the scan, is far over it.
     */
    const val GONE_AFTER_MS = 20_000L

    /**
     * Second evidence of a hung dash, next to [MIN_TRIES] and [MIN_VISIBLE_MS]: this many joins of the phone's Wi-Fi in a row that ended without
     * reaching the handshake ([JoinTries]), within [JOINS_WINDOW_MS], with the dash in sight for [JOINS_MIN_VISIBLE_MS]. Ride log of 04/12/2026: 30 joins in
     * 3 min 50 s, none of them past the association, the sixth 55 s after the first. A dash that is only coming back (log of 29/11/2026) also
     * fails some joins at first, 6 in 43 s, and then reaches the handshake, which starts the count over; the 60 s in sight are the margin for the join
     * that is about to work.
     */
    const val MIN_UNFINISHED_JOINS = 6

    /** The joins of [MIN_UNFINISHED_JOINS] must all be in this last stretch: 6 in 120 s is a join about every 20 s, and a hung dash gives 8 a minute. */
    const val JOINS_WINDOW_MS = 120_000L

    /** And the dash must have been in sight at least this long since its first sighting (half of [MIN_VISIBLE_MS]: no handshake at all is more than a refusal). */
    const val JOINS_MIN_VISIBLE_MS = 60_000L

    /** A signal at least this good is a dash within reach: one that refuses is not too far to join. */
    const val GOOD_SIGNAL_DBM = -75

    /** The sighting must be at most this old to count as "there now" (the logs show them 3 to 20 s old with the screen on). */
    const val FRESH_SIGHTING_MS = 15_000L

    /**
     * The dash counts as missing from a scan list when its newest result is this much older than the list's newest result of any network: the
     * networks of one scan are stamped within a few seconds of each other, so a dash heard in the newest scan is never this far behind.
     */
    const val MISSED_BY_MS = 10_000L

    private const val MICROS_PER_MILLI = 1_000L

    /** What the scan says of the dash at the end of a try: it counts, it says nothing, or the dash is gone. */
    enum class Sighting { GOOD, UNKNOWN, GONE }

    /**
     * The scan [seen] as it bears on "the dash is there and could be joined" at [nowUs] (microseconds since boot, as the scan's stamps).
     * A readable scan with the dash not in it, or only as an entry older than [DashJoin.SIGHTING_FRESH_MS] (the list keeps a switched-off
     * dash for minutes), is [Sighting.GONE]: the bike is off or away. Fresh and at [GOOD_SIGNAL_DBM] or better is [Sighting.GOOD]. A scan that
     * cannot be read or is empty (the screen is off), a sighting between the two ages or a weak one say nothing: [Sighting.UNKNOWN].
     */
    fun sighting(seen: List<ScanSeen>?, wantedSsid: String, wantedIsPrefix: Boolean, nowUs: Long): Sighting {
        val dash = seen.orEmpty().filter { DashSsid.matchesPendingSsid(it.ssid, wantedSsid, wantedIsPrefix) }
        val freshest = dash.filter { it.timestampUs in 1..nowUs }.maxByOrNull { it.timestampUs }
        val ageMs = freshest?.let { (nowUs - it.timestampUs) / MICROS_PER_MILLI }
        return when {
            seen.isNullOrEmpty() -> Sighting.UNKNOWN
            dash.isEmpty() || !DashJoin.seenRecently(dash, wantedSsid, wantedIsPrefix, nowUs) -> Sighting.GONE
            ageMs != null && ageMs <= FRESH_SIGHTING_MS && dash.maxOf { it.level } >= GOOD_SIGNAL_DBM -> Sighting.GOOD
            else -> Sighting.UNKNOWN
        }
    }

    /** One look at the scan list for a failed try: the list as read ([seen], null when unreadable) and what it says of the dash. */
    data class Look(val seen: List<ScanSeen>?, val sighting: Sighting)

    /**
     * Whether [seen] shows the dash gone since [notBeforeUs] (microseconds since boot, as the scan's stamps; [nowUs] is now in the same base):
     * the list has a result of some network stamped at or after [notBeforeUs] (a scan made after that moment, not an old list read again) and
     * the dash is not in it, or only with results older than that newest one by [MISSED_BY_MS] (that scan did not hear it). A short ignition
     * off and on shows up so, minutes before the list lets go of the dash ([DashJoin.SIGHTING_FRESH_MS]). Unreadable, empty, unstamped lists
     * and a dash with an unstamped result say nothing: false.
     */
    fun vanishedFromList(seen: List<ScanSeen>?, wantedSsid: String, wantedIsPrefix: Boolean, nowUs: Long, notBeforeUs: Long): Boolean {
        val newest = seen.orEmpty().map { it.timestampUs }.filter { it in 1..nowUs }.maxOrNull() ?: return false
        if (newest < notBeforeUs) return false
        return seen.orEmpty().filter { DashSsid.matchesPendingSsid(it.ssid, wantedSsid, wantedIsPrefix) }
            .all { it.timestampUs in 1..nowUs && newest - it.timestampUs > MISSED_BY_MS * MICROS_PER_MILLI }
    }

    /**
     * Whether a try that ended without the dash's network says anything of the dash: only one of a request really out ([requestOut]) with the phone's
     * Wi-Fi on ([radioOn]). With the radio off Android still hands out scan lists with the dash in them while nothing is asked of it (ride of 19/12/2026:
     * nine sightings counted as refusals, and the rider was told to cycle the ignition of a dash that was fine).
     */
    internal fun refusalCounts(radioOn: Boolean, requestOut: Boolean): Boolean = radioOn && requestOut

    /**
     * Whether the request ended without the phone ever trying to join: then what ended it is Android's window (a Cancel, or no answer), also for a
     * network the app remembers as approved and Android has since forgotten, and it is no refusal of the dash's. A dash that refuses is tried first:
     * [began] joins of the phone's Wi-Fi started under the request. None only tells something on a phone whose joins are [heard]
     * ([JoinMemory.joinsHeard]) and that is not [onAnotherWifi], where the dash is joined beside it and that join may go unheard. In doubt, false:
     * a hung dash must still be told.
     */
    internal fun neverBeganToJoin(heard: Boolean, began: Long, onAnotherWifi: Boolean): Boolean = heard && began == 0L && !onAnotherWifi

    /**
     * Whether a request of a network the app remembers as approved may be waiting for the rider's tap: Android shows its window again when the
     * approval is gone (forgotten, or the dash answers from another address), and putting the request out again closes that window under the
     * rider's finger. Only when the phone's joins are heard here ([joinsHeard]), none began under the request ([joinsBegun]) and the screen is
     * on and unlocked, so the window can be tapped. A join that starts by itself begins within a few seconds and is not this. Being on another
     * Wi-Fi does not rule it out (unlike in [neverBeganToJoin]'s other use): the window waits with the phone still joined there.
     */
    fun windowMayBeUp(joinsHeard: Boolean, joinsBegun: Long, screenOn: Boolean, locked: Boolean): Boolean =
        neverBeganToJoin(joinsHeard, joinsBegun, onAnotherWifi = false) && screenOn && !locked

    /**
     * The line for the ride log, said once for an absence: the time since the first sighting ([visibleMs], what the verdict stands on) and the one since the
     * loss. [joins]: the verdict stands on the joins of the phone's Wi-Fi that ended before the handshake ([Verdict.joins]), said at the end of the brackets.
     */
    fun line(visibleMs: Long, absentMs: Long, tries: Int, rssiDbm: Int?, joins: Int = 0): String =
        "dash visible and refusing for ${visibleMs / 1_000} s since first seen (${absentMs / 1_000} s since the Wi-Fi was lost; " +
            "$tries tries${rssiDbm?.let { ", $it dBm" } ?: ""}${if (joins > 0) "; $joins joins of the phone's Wi-Fi ended before the handshake" else ""}) — " +
            "dash Wi-Fi likely hung; rider told to cycle ignition"

    /**
     * What a verdict says: how many tries and how long, since the dash was first seen after the loss ([visibleMs]) and since the loss
     * ([absentMs]). [remembered]: it was given at the first try because [StuckMemory] still held the last verdict of the same dash, not because
     * [MIN_TRIES] tries and [MIN_VISIBLE_MS] went by (then [visibleMs] is only what the watch happens to know).
     */
    data class Verdict(
        val tries: Int,
        val absentMs: Long,
        val remembered: Boolean = false,
        val visibleMs: Long = 0L,
        /** The joins that ended without the handshake when the verdict stands on them ([MIN_UNFINISHED_JOINS]), 0 when it stands on the tries and the time. */
        val joins: Int = 0,
    )

    /** The line for the ride log of a verdict given at once by [StuckMemory]: [sinceMs] after the last one, with the dash at [rssiDbm]. */
    fun rememberedLine(sinceMs: Long, rssiDbm: Int?): String =
        "dash still hung since the last verdict ${sinceMs / 1_000} s ago (first try of this start${rssiDbm?.let { ", $it dBm" } ?: ""}): " +
            "the notice is shown at once; only the ignition clears it"
}

/**
 * What the process remembers of a hung dash across the rider's switching REau's projection off and on (ride log of 21/11/2026, 07:25 to 07:29):
 * the dash's Wi-Fi hung for real at 07:25:25, [StuckDashWatch] gave the verdict at 07:26:00 and the rider was told to cycle the ignition. He
 * switched the projection off and on three times instead. Each switch-off took the notice away ([DashWifiManager.disconnect]) and the next start
 * needed three quick refusals again (47 s) before the words came back, with no notification at all in the initial connect. Only the ignition
 * clears a hung dash, so the verdict outlives the projection: the first failed try of the next start, with the dash in the scan at a good
 * signal ([DashStuck.Sighting.GOOD]), shows the notice at once.
 *
 * Forgotten when the dash is really joined (it is back), when a try ends with the dash gone from the scan ([DashStuck.Sighting.GONE]: the
 * ignition was switched off, which is what clears it), when a list read after the verdict shows the dash missing ([noteList]: the same, for an
 * ignition cycle so short that no try fell inside it; a hung dash never leaves the list), and [REMEMBER_MS] after the last verdict. NOT forgotten by the manual disconnect, which is
 * the very case. Pure: the monotonic clock is given, not read. Thread-safe: the manager's callbacks and the projection call it.
 */
internal object StuckMemory {
    /** How long a verdict is kept: a rider who gave up and tried again later than this deserves the full check again. */
    const val REMEMBER_MS = 300_000L

    private var ssid: String? = null
    private var prefix = false
    private var verdictAtMs = 0L
    private const val MICROS_PER_MILLI = 1_000L

    /** The dash called [pendingSsid] ([pendingPrefix]: it is a prefix) was judged hung at [nowMs]. */
    @Synchronized
    fun remember(pendingSsid: String, pendingPrefix: Boolean, nowMs: Long) {
        ssid = pendingSsid
        prefix = pendingPrefix
        verdictAtMs = nowMs
    }

    /**
     * A look at the scan list [seen] at [nowUs] (microseconds since boot, as the scan's stamps) and [nowMs] (this object's clock) for the dash
     * called [pendingSsid]: if it shows that dash gone since the verdict ([DashStuck.vanishedFromList]), the ignition was cycled and the
     * verdict goes, even when it is back in the list by the next try. Any look of the same dash may call it; another dash's list says nothing.
     */
    @Synchronized
    fun noteList(seen: List<ScanSeen>?, pendingSsid: String, pendingPrefix: Boolean, nowUs: Long, nowMs: Long) {
        val held = ssid ?: return
        if (!sameDash(held, prefix, pendingSsid, pendingPrefix)) return
        val verdictUs = nowUs - (nowMs - verdictAtMs) * MICROS_PER_MILLI
        if (DashStuck.vanishedFromList(seen, pendingSsid, pendingPrefix, nowUs, verdictUs)) ssid = null
    }

    /** The dash is back, or the ignition was switched off: nothing is held. */
    @Synchronized
    fun forget() {
        ssid = null
    }

    /**
     * For a try that just failed at [nowMs] with the dash [sighting] in the scan: how long ago the last verdict of the same dash was when it
     * still holds and the dash is there ([DashStuck.Sighting.GOOD]), else null. A try with the dash gone forgets the verdict
     * ([DashStuck.Sighting.GONE]); one the scan says nothing about ([DashStuck.Sighting.UNKNOWN]) neither fires nor forgets. A verdict older
     * than [REMEMBER_MS] is forgotten too.
     */
    @Synchronized
    fun sinceVerdictMs(pendingSsid: String, pendingPrefix: Boolean, sighting: DashStuck.Sighting, nowMs: Long): Long? {
        val held = ssid ?: return null
        val since = nowMs - verdictAtMs
        if (since !in 0..REMEMBER_MS || sighting == DashStuck.Sighting.GONE) {
            ssid = null
            return null
        }
        return since.takeIf { sighting == DashStuck.Sighting.GOOD && sameDash(held, prefix, pendingSsid, pendingPrefix) }
    }

    /** The same dash: equal names, or one a prefix of the other's (a start by `RE_` and one by the exact name saved from the first). */
    private fun sameDash(a: String, aPrefix: Boolean, b: String, bPrefix: Boolean): Boolean = when {
        aPrefix && bPrefix -> a.startsWith(b) || b.startsWith(a)
        aPrefix -> DashSsid.matchesPendingSsid(b, a, true)
        bPrefix -> DashSsid.matchesPendingSsid(a, b, true)
        else -> a == b
    }
}

/**
 * Keeps the facts of one absence of the dash (from the Wi-Fi lost to the Wi-Fi back) and says, once, when it is a hung dash: it had spoken
 * in this projection ([lost] with `spoke`), and [DashStuck.MIN_TRIES] tries in a row ended with the dash in the scan with a good signal
 * ([failedTry]), over at least [DashStuck.MIN_VISIBLE_MS] **counted from the first such sighting after the loss**, not from the loss: a dash that
 * was out of the scan for minutes and then refuses for a few seconds is a dash that is coming back (ride of 29/11/2026). A try with the dash
 * gone from the scan (no result of it for [DashJoin.SIGHTING_FRESH_MS]: in the ride logs the newest result of a dash that is in sight is never
 * over 49 s old, and the gaps of 10 to 44 s in the lists are scans that missed it, not the dash leaving) starts the count over, tries and
 * sighting clock both: that is the bike switched off, and the next sighting starts the clock again. A dash missing from a list for less than
 * [DashStuck.GONE_AFTER_MS] since it was last in sight is not that: scans do miss a dash that is there (ride of 04/12/2026: three tries in a row, and
 * one more later, with the dash at -60 dBm in the lists on both sides), and each such miss used to throw the whole count away, the last one 4 s before
 * the verdict.
 *
 * A second evidence stands beside the clock: [DashStuck.MIN_UNFINISHED_JOINS] joins of the phone's Wi-Fi in a row that ended before the handshake
 * ([failedTry]'s `unfinishedJoins`, from [JoinTries]), with the dash in sight for [DashStuck.JOINS_MIN_VISIBLE_MS]. The same guards hold for both:
 * the dash had spoken, the first sighting counts from the loss or from the last long absence, and the rider is told once for an absence. Times are
 * given (monotonic milliseconds), not read. Thread-safe: the system's callbacks and the watch call it.
 */
internal class StuckDashWatch(
    /** Told when the dash has been away ([DashStuck.GONE_AFTER_MS]): what else counts a dash in sight starts over too (the joins of [JoinTries]). */
    private val onAway: () -> Unit = {},
) {
    private var lostAtMs: Long? = null
    private var spoke = false
    private var tries = 0
    private var told = false

    /** When the dash was first seen in the scan, at a good signal, since the loss or since it last left the scan; null while it is not in sight. */
    private var firstSeenAtMs: Long? = null

    /** The last try that saw the dash at a good signal, since the loss; null before the first. The misses of the list are measured from it ([DashStuck.GONE_AFTER_MS]). */
    private var lastGoodAtMs: Long? = null

    /** The Wi-Fi was lost at [nowMs]; [dashSpoke]: the dash had spoken in this projection. Only the first loss of an absence counts. */
    @Synchronized
    fun lost(nowMs: Long, dashSpoke: Boolean) {
        if (lostAtMs != null) return
        lostAtMs = nowMs
        spoke = dashSpoke
        tries = 0
        firstSeenAtMs = null
        lastGoodAtMs = null
        told = false
    }

    /**
     * A try for the dash's Wi-Fi ended without it, with the dash [sighting] in the scan; the verdict the first time it is a hung dash, else null.
     * The first try with the dash [DashStuck.Sighting.GOOD] after the loss (or after it was gone) is its first sighting: the clock of
     * [DashStuck.MIN_VISIBLE_MS] starts there.
     * [remembered]: [StuckMemory] still holds a verdict of this dash. Then the first try with the dash [DashStuck.Sighting.GOOD] is the verdict,
     * with no loss, no speech and no count needed (21/11/2026: a new start after the rider switched the projection off is not a new absence).
     * [unfinishedJoins]: how many joins of the phone's Wi-Fi in the last [DashStuck.JOINS_WINDOW_MS] ended before the handshake ([JoinTries]);
     * [DashStuck.MIN_UNFINISHED_JOINS] of them with the dash in sight for [DashStuck.JOINS_MIN_VISIBLE_MS] is a verdict too. No verdict on a try that
     * finds the dash missing from the list: it is not seen then.
     */
    @Synchronized
    fun failedTry(nowMs: Long, sighting: DashStuck.Sighting, remembered: Boolean = false, unfinishedJoins: Int = 0): DashStuck.Verdict? {
        if (remembered && sighting == DashStuck.Sighting.GOOD && !told) return rememberedVerdict(nowMs)
        val lostAt = lostAtMs ?: return null
        if (!spoke || told) return null
        count(nowMs, sighting)
        val visible = firstSeenAtMs?.let { nowMs - it } ?: 0L
        val byTime = tries >= DashStuck.MIN_TRIES && visible >= DashStuck.MIN_VISIBLE_MS
        if (!isHung(sighting, byTime, unfinishedJoins, visible)) return null
        told = true
        return DashStuck.Verdict(tries, absentMs = nowMs - lostAt, visibleMs = visible, joins = if (byTime) 0 else unfinishedJoins)
    }

    /** Whether this try is the verdict: not on a miss of the list, and by the time ([byTime]) or by the joins that never reached the handshake. */
    private fun isHung(sighting: DashStuck.Sighting, byTime: Boolean, unfinishedJoins: Int, visibleMs: Long): Boolean {
        val byJoins = unfinishedJoins >= DashStuck.MIN_UNFINISHED_JOINS && visibleMs >= DashStuck.JOINS_MIN_VISIBLE_MS
        return sighting != DashStuck.Sighting.GONE && (byTime || byJoins)
    }

    /** The verdict [StuckMemory] gives at once: said, so said once. */
    private fun rememberedVerdict(nowMs: Long): DashStuck.Verdict {
        told = true
        return DashStuck.Verdict(
            tries = 1, absentMs = lostAtMs?.let { nowMs - it } ?: 0L, remembered = true, visibleMs = firstSeenAtMs?.let { nowMs - it } ?: 0L,
        )
    }

    /**
     * What the scan says of the dash at the end of this try, on the count: good counts, and gone starts it over (and the clock of the first sighting)
     * only when the dash has been missing for [DashStuck.GONE_AFTER_MS] since the last good one; a shorter miss changes nothing (and with no good one yet there is nothing to start over).
     */
    private fun count(nowMs: Long, sighting: DashStuck.Sighting) {
        when (sighting) {
            DashStuck.Sighting.GONE -> {
                val lastGood = lastGoodAtMs
                if (lastGood != null && nowMs - lastGood >= DashStuck.GONE_AFTER_MS) {
                    tries = 0
                    firstSeenAtMs = null
                    lastGoodAtMs = null
                    onAway()
                }
            }
            DashStuck.Sighting.UNKNOWN -> Unit
            DashStuck.Sighting.GOOD -> {
                if (firstSeenAtMs == null) firstSeenAtMs = nowMs
                lastGoodAtMs = nowMs
                tries++
            }
        }
    }

    /** The dash is back (or the rider switched off): the absence is over. True when the rider had been told, so the notice goes. */
    @Synchronized
    fun back(): Boolean {
        val wasTold = told
        lostAtMs = null
        spoke = false
        tries = 0
        firstSeenAtMs = null
        lastGoodAtMs = null
        told = false
        return wasTold
    }
}
