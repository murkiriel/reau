package com.reau.app.dash

import java.util.Locale

/**
 * What the phone knew of the dash's Wi-Fi network while it was up, kept for the line written when it is lost.
 * Every field is null when Android did not say; [upAtMs] is on the [com.reau.app.util.MonotonicClock]. No SSID, no BSSID.
 *
 * @property specifier the network came from REau's own request (a `WifiNetworkSpecifier`), not one the phone joined by itself.
 */
internal data class NetFacts(
    val upAtMs: Long,
    val mhz: Int? = null,
    val rssiDbm: Int? = null,
    val specifier: Boolean? = null,
    val validated: Boolean? = null,
    val notRestricted: Boolean? = null,
)

/**
 * The words of the dash's Wi-Fi going and coming back, for the ride log: the dash's access point is suspected of
 * restarting by itself (4 drops in 6 min in the "gaúcho" logs), and the channel it comes back on tells it. Pure, so the JVM tests cover it.
 */
internal object LinkLoss {
    private const val MS_PER_S = 1_000.0
    private const val MS_PER_SECOND = 1_000L
    private const val UNKNOWN = "unknown"

    /** Whether the dash came back on the channel it left. */
    enum class Channel { FIRST, SAME, OTHER }

    /** The channel of the new connection against the one of the last connection of this projection ([before] null: there was none known). */
    fun channel(before: Int?, now: Int): Channel = when {
        before == null -> Channel.FIRST
        before == now -> Channel.SAME
        else -> Channel.OTHER
    }

    /**
     * The one line for a lost network: `link lost — reconnecting in 4000ms (after 59 s on 2447 MHz; rssi -42, mechanism=specifier,
     * validated=false, restricted=false, last dash packet 0.2 s before, screen=on)`. It begins as it always did, so the log reader and the
     * old logs agree. What is not known says `unknown`, never a made-up number. [packetAgoMs] is how long before the loss the dash
     * last sent anything (null: nothing this projection).
     */
    fun lostLine(facts: NetFacts?, nowMs: Long, packetAgoMs: Long?, screenOn: Boolean?, reconnectInMs: Long): String {
        val after = facts?.let { "${(nowMs - it.upAtMs).coerceAtLeast(0) / MS_PER_SECOND} s" } ?: "an $UNKNOWN time"
        val channel = facts?.mhz?.let { "$it MHz" } ?: "an $UNKNOWN channel"
        val mechanism = when (facts?.specifier) {
            true -> "specifier"
            false -> "phone-joined"
            null -> UNKNOWN
        }
        val rest = listOf(
            "rssi ${facts?.rssiDbm ?: UNKNOWN}",
            "mechanism=$mechanism",
            "validated=${flag(facts?.validated)}",
            "restricted=${flag(facts?.notRestricted?.not())}",
            "last dash packet ${packetAgoMs?.let { "${tenths(it)} s before" } ?: UNKNOWN}",
            "screen=${flag(screenOn, "on", "off")}",
        ).joinToString(", ")
        return "link lost — reconnecting in ${reconnectInMs}ms (after $after on $channel; $rest)"
    }

    /** One network the phone had up at the loss: what it is (`wifi`, `cell`, `vpn`, `other`) and whether Android had validated it. */
    data class PhoneNet(val kind: String, val validated: Boolean)

    /**
     * The phone's own side of a loss, from what an ordinary app may ask Android at that moment (no `READ_LOGS`, so not the system's log): `phone side of
     * the loss: Wi-Fi radio enabled, main Wi-Fi DISCONNECTED, networks up: cell(validated) + wifi, default cell`. [radio] is the Wi-Fi radio's state
     * and [supplicant] that of the phone's MAIN Wi-Fi connection (the dash's own network, joined by a specifier, may be a second one: it says what the main
     * one was doing, e.g. DISCONNECTED/SCANNING, not why the dash's went); [nets] the networks Android still had up (the lost one is not among them),
     * [default] the one the phone's traffic uses. No name, no address. What is not known says `unknown`.
     */
    fun phoneSideLine(radio: String?, supplicant: String?, nets: List<PhoneNet>, default: PhoneNet?): String {
        fun net(n: PhoneNet) = n.kind + if (n.validated) "(validated)" else ""
        val up = if (nets.isEmpty()) "none" else nets.joinToString(" + ") { net(it) }
        val usual = default?.let { net(it) } ?: "none"
        return "phone side of the loss: Wi-Fi radio ${radio ?: UNKNOWN}, main Wi-Fi ${supplicant ?: UNKNOWN}, networks up: $up, default $usual"
    }

    /**
     * `the dash's Wi-Fi is back on another channel (2447 → 2427 MHz): its access point restarted`; null on the projection's first connection.
     * [sameAp] says whether the access point is the one that was lost, compared in memory only (the address is never written, see [NetNotes.apFingerprint]):
     * true keeps the restart reading, false says it is another access point with the same name (a phone that jumps between two, as on the ride of
     * 19/11/2026), null (Android did not give the address) says both hypotheses.
     */
    fun backLine(before: Int?, now: Int, sameAp: Boolean? = null): String? = when (channel(before, now)) {
        Channel.FIRST -> null
        Channel.SAME ->
            "the dash's Wi-Fi is back on the same channel ($now MHz)" +
                if (sameAp == false) ": but another access point with the same name, not the one that was lost" else ""
        Channel.OTHER -> "the dash's Wi-Fi is back on another channel ($before → $now MHz): " + when (sameAp) {
            true -> "its access point restarted"
            false -> "another access point with the same name, not a restart"
            null -> "its access point restarted, or the phone joined another one with the same name"
        }
    }

    /** The line for Android's warning that a network is about to go. */
    fun losingLine(maxMsToLive: Int): String = "link losing: Android will drop the dash's Wi-Fi within $maxMsToLive ms"

    private fun tenths(ms: Long) = String.format(Locale.US, "%.1f", ms.coerceAtLeast(0) / MS_PER_S)

    private fun flag(v: Boolean?, yes: String = "true", no: String = "false") = when (v) {
        null -> UNKNOWN
        true -> yes
        false -> no
    }
}

/**
 * What the Wi-Fi manager asks of the dash session, which it has no handle on: when the dash last sent a packet (monotonic clock;
 * 0 = none yet) and the session's [PacketTrail], for the lines written when the Wi-Fi goes.
 */
internal object DashHeard {
    @Volatile var trail: PacketTrail? = null

    /** What the session sent in its last seconds ([SendTail]), written next to the trail when the Wi-Fi is lost. */
    @Volatile var tail: SendTail? = null

    /** The detail of the last 15 s ([FineTail]), written with the tail when a failure is not a silence ([claimDetail]). */
    @Volatile var fine: FineTail? = null

    /** The session's [BlackBox], where the phone's Wi-Fi events ([com.reau.app.service.SystemEvents]) are kept next to the datagrams; null before the first session. */
    @Volatile var box: BlackBox? = null

    // When the detail of an event was last written ([claimDetail]); far in the past at first and after each new link.
    @Volatile private var detailAtMs = Long.MIN_VALUE / 2

    /**
     * Whether the detail of an event is to be written now (0.4.1, the 0.3.100's flight recorder and 0.4.0's fine tail of 15 s in one branch): ONE dump per event, the
     * one that tells it best. A silence of the dash (the RX watchdog, the failure that follows it, the Wi-Fi lost) writes the [BlackBox] (each datagram in
     * microseconds, the Wi-Fi's events among them); a failure that is not a silence writes the [FineTail]. Whoever writes first takes the event: the other asks
     * within [DETAIL_ONCE_MS] and is told no, so the Wi-Fi's loss, the watchdog and the failure of one silence write the detail once.
     */
    @Synchronized
    fun claimDetail(nowMs: Long): Boolean {
        if (nowMs - detailAtMs in 0 until DETAIL_ONCE_MS) return false
        detailAtMs = nowMs
        return true
    }

    /** A new link: its first event writes its own detail. */
    @Synchronized
    fun releaseDetail() {
        detailAtMs = Long.MIN_VALUE / 2
    }

    /** How long one event's detail holds the others back: the fine tail's own once ([FineTail.ONCE_S]). */
    const val DETAIL_ONCE_MS = FineTail.ONCE_S * 1_000L

    @Volatile var atMs = 0L
        private set

    fun heard(nowMs: Long) {
        atMs = nowMs
    }

    /** How long before [nowMs] the dash was last heard, or null if never; a new projection starts over ([forget]). */
    fun agoMs(nowMs: Long): Long? = atMs.takeIf { it > 0 }?.let { (nowMs - it).coerceAtLeast(0) }

    fun forget() {
        atMs = 0L
        wifiLostAtMs = 0L
    }

    // When the Wi-Fi of the dash was lost (the manager's `link lost`), 0 while it is there: a new link starts with it there.
    @Volatile private var wifiLostAtMs = 0L

    /** The Wi-Fi of the dash was lost at [nowMs] (the Wi-Fi manager, which hears it from Android): a silence of the dash from here on is this loss's. */
    fun wifiLost(nowMs: Long) {
        wifiLostAtMs = nowMs.coerceAtLeast(1L)
    }

    /** A new link to the dash: its Wi-Fi is there again. */
    fun wifiBack() {
        wifiLostAtMs = 0L
    }

    /** How long before [nowMs] the Wi-Fi of the dash was lost, or null while it is there. */
    fun wifiLostAgoMs(nowMs: Long): Long? = wifiLostAtMs.takeIf { it > 0 }?.let { (nowMs - it).coerceAtLeast(0) }
}
