package com.reau.app.dash

// The pace of getting a lost bike network back: how long a request waits, the pause between requests, and how long the dash has been away.

// Once we've connected successfully this session, the system already approved this
// app+SSID pairing and won't show the dialog again — so a mid-ride reconnect attempt
// doesn't need the full 30s: a stuck request (e.g. the radio still coming back up after
// being toggled) should give up and retry sooner instead of camping on one dead request.
// Confirmed live: a reconnect attempt right as WiFi was re-enabled rode the full 30s
// timeout before the NEXT attempt (issued only 4s later) succeeded in under 3s.
internal const val RECONNECT_TIMEOUT = 10_000
internal const val RECONNECT_DELAY = 4_000L

/** How long a reconnection may go without a new request or a new loss before it counts as stuck. */
internal const val RECONNECT_WINDOW_MS: Long = RECONNECT_TIMEOUT + RECONNECT_DELAY + 2_000L

/**
 * The pause between the requests for a bike network that stays lost. A ride log of 20/10/2026 had 18 minutes (15:56 to 16:14) of the dash
 * away with a request every 14 s (10 s of request and the 4 s pause): 25 requests, 0.31 % of battery a minute, as much as streaming, for
 * a bike that was switched off. After [BACKOFF_AFTER_MS] away the pause is [BACKOFF_PAUSE_MS] (a cycle of about 45 s); a sighting of the dash
 * in the scan cuts the pause short at any time ([DashJoin.refileAfterLoss]), and a network that comes back starts the count over.
 */
internal object ReconnectPace {
    const val BACKOFF_AFTER_MS = 3 * 60_000L
    const val BACKOFF_PAUSE_MS = 35_000L

    /** The pause before the next request when the dash has been away for [awayMs] (0: it just went). */
    fun pauseMs(awayMs: Long): Long = if (awayMs >= BACKOFF_AFTER_MS) BACKOFF_PAUSE_MS else RECONNECT_DELAY
}

/**
 * How long the bike network has been lost, for [ReconnectPace]'s pause: [lost] notes the first loss (a second loss while it is still away
 * does not start the count over), [back] clears it (the network came back, or a new connection began), [pauseMs] is the pause before the
 * next request, and [backoffStarted] is true once, the first time the long pause is in force, so the log says it once.
 */
internal class AbsenceClock {
    @Volatile private var sinceMs = 0L
    @Volatile private var said = false

    fun lost(nowMs: Long) {
        if (sinceMs == 0L) sinceMs = nowMs
    }

    fun back() {
        sinceMs = 0L
        said = false
    }

    fun pauseMs(nowMs: Long): Long = ReconnectPace.pauseMs(if (sinceMs == 0L) 0L else nowMs - sinceMs)

    fun backoffStarted(nowMs: Long): Boolean {
        if (pauseMs(nowMs) == RECONNECT_DELAY || said) return false
        said = true
        return true
    }
}

/**
 * Whether the manager is in the middle of getting a lost bike network back on its own (a
 * loss after a connection, [RECONNECT_DELAY] then a request of [RECONNECT_TIMEOUT]), and recently enough to be
 * trusted: [sinceMs] is how long ago it last acted on that (the loss, or its last request). Past [RECONNECT_WINDOW_MS]
 * something is stuck and a fresh connection is the right thing. The projection's own retry joins a reconnection under
 * way instead of replacing it with a fresh connect(), which reset `everConnected` (back to the 30 s first-time wait,
 * and giving up on the next refusal) and cancelled the request already out. Pure, as the helpers of [JoinRules]
 * (DashWifiReconnectUnderWayTest).
 */
@Suppress("LongParameterList") // one decision with its facts
internal fun reconnectUnderWay(
    wantConnected: Boolean,
    everConnected: Boolean,
    status: WifiConnStatus,
    sinceMs: Long,
    pauseMs: Long = RECONNECT_DELAY,
    timeoutMs: Int = RECONNECT_TIMEOUT,
): Boolean = wantConnected && everConnected && status == WifiConnStatus.REQUESTING && sinceMs in 0..(timeoutMs + pauseMs + 2_000L)

/**
 * The pause between requests for a dash that is **in sight and refuses the join again and again** (ride log of 04/12/2026, 08:57:48 to 09:01:39: the dash on the air at
 * -48 to -60 dBm, 17 requests and 30 joins of the phone's Wi-Fi in 3 min 50 s, not one past the association, a request every 14 s with the pause cut short at every
 * sighting). Measured in the dash's behaviour, a dash that takes the joins badly takes more of them worse; and a request every 14 s costs the phone's battery as
 * a stream does ([ReconnectPace]). The first [FREE_REFUSALS] refusals keep the usual pause ([RECONNECT_DELAY]: a dash just switched on is in sight and refuses for the
 * first half minute while it starts, and the log of 07:38 of the same ride got back in 7 s); from the next the pause doubles (8, 16 s) up to [CAP_MS], and while it grows
 * a sighting does not cut it short ([allowsRefile]) unless the dash was away from the list for [AWAY_MS] before it (a switched-off dash that comes back, the cure the
 * rider is told to make: its sightings have a hole). Any join, any [reset] (the network back, a new connection, the stuck notice ended) starts it over.
 *
 * Pure: the times are given. Thread-safe: the manager's callbacks and watches call it.
 */
internal class RefusalLadder {
    private var refusals = 0
    private var lastSeenUs: Long? = null

    /** A request ended without the network with the dash in sight at a good signal ([DashStuck.Sighting.GOOD]); [sightingUs] is the newest stamp of the dash in the scan, null when unknown. */
    @Synchronized
    fun refused(sightingUs: Long?) {
        refusals++
        if (sightingUs != null) lastSeenUs = sightingUs
    }

    /** Whether the pause is growing: more refusals in a row than [FREE_REFUSALS]. */
    @Synchronized
    fun active(): Boolean = refusals > FREE_REFUSALS

    /** How many refusals in a row, for the ride log. */
    @Synchronized
    fun count(): Int = refusals

    /** The pause before the next request: the usual one, or the grown one. */
    @Synchronized
    fun pauseMs(): Long = pauseFor(refusals)

    /**
     * Whether a sighting of the dash, with [sightingUs] the newest stamp (microseconds since boot, as the scan's), may put a request out again before the pause is over:
     * always, while the pause is not growing; when it is, only if the dash was out of the list for [AWAY_MS] between the last time it was seen refusing and this sighting.
     */
    @Synchronized
    fun allowsRefile(sightingUs: Long?): Boolean {
        if (refusals <= FREE_REFUSALS) return true
        val last = lastSeenUs ?: return false
        return sightingUs != null && sightingUs - last >= AWAY_MS * MICROS_PER_MILLI
    }

    /** The dash joined, or was away, or the network is back: the next refusals count from none. */
    @Synchronized
    fun reset() {
        refusals = 0
        lastSeenUs = null
    }

    companion object {
        /** Refusals in a row, with the dash in sight, before the pause grows: three, about 40 s of the usual cycle. */
        const val FREE_REFUSALS = 3

        /** The longest pause of the ladder: 30 s, the same as the controller's longest wait for a dash that is not there ([ReconnectPace.BACKOFF_PAUSE_MS] comes after 3 minutes away). */
        const val CAP_MS = 30_000L

        /** A hole of this much in the sightings of the dash is a dash that was away: the same rule as [StuckDashWatch]'s ([DashStuck.GONE_AFTER_MS]). */
        const val AWAY_MS = DashStuck.GONE_AFTER_MS

        private const val MICROS_PER_MILLI = 1_000L

        /** The pause after [refusals] refusals in a row: [RECONNECT_DELAY] up to [FREE_REFUSALS], then doubled for each one more (8, 16, 32 s) up to [CAP_MS]. */
        fun pauseFor(refusals: Int): Long {
            if (refusals <= FREE_REFUSALS) return RECONNECT_DELAY
            return minOf(CAP_MS, RECONNECT_DELAY shl (refusals - FREE_REFUSALS).coerceAtMost(MAX_SHIFT))
        }

        private const val MAX_SHIFT = 4

        /** The ride log's line when the pause starts to grow. */
        fun line(refusals: Int, pauseMs: Long): String =
            "the dash is in sight and has refused $refusals requests in a row: the pause between requests grows " +
                "(now ${pauseMs / 1_000} s, up to ${CAP_MS / 1_000} s); a sighting after ${AWAY_MS / 1_000} s away brings it back at once"
    }
}
