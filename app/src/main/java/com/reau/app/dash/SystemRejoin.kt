package com.reau.app.dash

// Ride log of 28/11/2026, 18:55:57 to 18:56:31 (the "fall 3"): REau's request for the dash's Wi-Fi (#3) was answered at 18:56:01 by a network that
// the phone had joined by itself (the auto-join suggestion beat the request by a second), and 24 s later Android dropped that very network and
// joined the dash again, as another network (475 to 476): the session was redone, 5.1 s without the picture. No call of REau's was in between.
//
// The cause, from the AOSP (android14-release, WifiNetworkFactory): a request with a WifiNetworkSpecifier is "active" in the factory from the
// request until the factory's OWN connection succeeds (setupForConnectedRequest). The phone's join is not the factory's, so the request stays active,
// the factory keeps scanning for it every 10 s (startPeriodicScans, scheduleNextPeriodicScan) with the dialog already approved (mSkipUserDialogue),
// and the first scan result that holds the dash goes to handleScanResults, which "bypasses the user dialog" and connects: it removes the config
// the phone joined with, adds its own (the "Credential changed" line) and connects again. Nothing in REau asked for that.
//
// What cannot be done: letting the request go while the network is the request's own (releaseNetworkFor on a connected request tears the network
// down), and putting another request out (needNetworkFor starts over from the cached scan, which holds the dash, and connects at once). What can:
// know that the network is NOT the factory's, and then keep it by something that is not the specifier request. The proof is the Wi-Fi settings
// entry the join used: the factory adds a NEW entry for each of its connections (ids 236, 237, 238 in the log, and 239 to 242 afterwards), while the
// phone's own join uses the entry that was there before (230), whose id is lower than the ones the factory has made since.

/** What the entry (the "network id" of the phone's Wi-Fi settings) a join used says of who joined. */
internal enum class ConfigAge {
    /** The entry is older than a join REau already saw (its id is not above the highest seen): the phone joined by itself, the factory makes new entries. */
    PRE_EXISTING,

    /** The first join seen, or one with an entry newer than any seen: the factory's own, as far as this can tell (nothing is done for it). */
    NOT_PROVEN,

    /** Android did not say (no location permission, API without it): nothing is known. */
    UNKNOWN,
}

/**
 * The ids of the Wi-Fi settings entries the dash's Wi-Fi was joined with, in the order they were seen (one process). The ids grow: a new entry takes the
 * next number and an ephemeral one (the factory's) is removed at the end of its connection and never reused. Only the highest is kept: an id that is
 * not above it was made before a join already seen. The id is a small number, not an address or a name.
 */
internal class JoinedConfigIds {
    private var highest = NONE

    /** Notes the entry of a join of the dash's Wi-Fi and says what it shows; [networkId] null or negative is "not said" and changes nothing. */
    @Synchronized
    fun note(networkId: Int?): ConfigAge {
        if (networkId == null || networkId < 0) return ConfigAge.UNKNOWN
        val before = highest
        highest = maxOf(before, networkId)
        return if (before != NONE && networkId <= before) ConfigAge.PRE_EXISTING else ConfigAge.NOT_PROVEN
    }

    companion object {
        private const val NONE = -1

        /** The one of the app, fed by the manager at each network of the dash it takes. */
        val shared = JoinedConfigIds()
    }
}

/** The rules of the system's own re-join of the dash's Wi-Fi, and the lines of the ride log that tell it; pure, so the JVM tests cover them. */
internal object SystemRejoin {
    /**
     * The network came back this soon after it went and Android had done it by itself. Shorter than the pause of REau's own reconnection
     * ([RECONNECT_DELAY], 4 s), so a network that came after REau's request is never taken for it.
     */
    const val WINDOW_MS = 3_000L

    /** How long the watcher that is to keep the network is waited for before the request is left as it was. */
    const val KEEPER_WAIT_MS = 1_500L

    /** The loss of the dash's Wi-Fi as it is noted for the judgement of the network that comes next: when, the request out then and the network that went. */
    class Loss(val atMs: Long, val request: Int, val network: Any?)

    /**
     * Whether a network that came is the system re-joining by itself: it is another network than the one that went ([Loss.network], [now]), the same
     * request is the one out (no request of REau's was filed since the loss: [Loss.request] is [requestNow]) and it came within [WINDOW_MS] of the loss.
     * A network lost for real, which REau asks for again, gets a new request and comes later: not this.
     */
    fun detected(loss: Loss?, nowMs: Long, requestNow: Int, now: Any?): Boolean =
        loss != null && loss.atMs > 0L && loss.network != null && now != null && loss.network != now &&
            requestNow == loss.request && nowMs - loss.atMs in 0..WINDOW_MS

    /** The line for a re-join that happened. */
    fun detectedLine(loss: Loss, nowMs: Long, now: Any?): String =
        "the dash's Wi-Fi came back as network $now ${nowMs - loss.atMs} ms after network ${loss.network} went, under request #${loss.request} and with no " +
            "request of REau's in between: Android joined it again by itself (the request handler of the system, which still held that request open)"

    /** Whether the answer to the request is to be kept by a watcher instead of the request: only when the entry proves the phone joined by itself. */
    fun keepByWatcher(age: ConfigAge): Boolean = age == ConfigAge.PRE_EXISTING

    /** The line for a network that is kept by a watcher, the request let go. */
    fun keptLine(request: Int, configId: Int): String =
        "the answer to request #$request is a network the phone joined by itself (its Wi-Fi settings entry, $configId, is older than the ones the request " +
            "handler has made): the request is let go and a watcher keeps the network, so the system does not join it again and drop it"

    /** The line for a hand-over that was not done and left the request as it was. */
    fun leftLine(request: Int, why: String): String =
        "the network of request #$request was not handed to a watcher ($why): the request stays as it was"
}
