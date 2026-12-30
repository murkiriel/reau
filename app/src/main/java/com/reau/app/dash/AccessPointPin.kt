package com.reau.app.dash

/** An access point of the dash and when it was last heard. Its address is compared and given to Android, never written to a log or kept on disk. */
internal data class ApSeen(val address: String, val level: Int, val timestampUs: Long)

/**
 * The addresses of dashes that a request of REau's connected to. Android keeps the rider's approval by address, so on 11 and 12 naming one of these
 * opens no window; Android 10 opens it and closes it by itself. Only their fingerprints are kept, and the next process has them from the pairing
 * ([JoinMemory.joinedPoints]): with the phone in the rider's pocket nothing else is asked for.
 */
internal class ApprovedAddresses {
    private val known = LinkedHashSet<Int>()

    /** A request that named an address connected once: this phone takes such requests, and the name alone has little to add. */
    @Volatile var namingWorks = false
        private set

    @Synchronized
    fun add(address: String, named: Boolean) {
        if (named) namingWorks = true
        val point = NetNotes.apFingerprint(address) ?: return
        known.remove(point)
        known.add(point)
        if (known.size > KEPT) known.remove(known.first())
    }

    @Synchronized
    fun has(address: String): Boolean = NetNotes.apFingerprint(address) in known

    /** What is known, the latest last, to be kept for [recall]. */
    @Synchronized
    fun points(): List<Int> = known.toList()

    /** Takes what was kept in the place of what is known: that is nothing once the rider has had the dash forgotten. */
    @Synchronized
    fun recall(points: List<Int>) {
        known.clear()
        known.addAll(points.takeLast(KEPT))
    }

    companion object {
        const val KEPT = 16

        /** The one in the app: Desligar and Ligar make a new manager, and Android's approval outlives both. */
        val shared = ApprovedAddresses()
    }
}

/** What the phone shows when a request is about to be decided ([AccessPointPin]). */
internal data class AskFacts(
    /** The dash's access points in the last scan. */
    val seen: List<ApSeen>,
    /** [DashWindow.presence] of the dash. */
    val present: Boolean?,
    /** The screen is on and unlocked: a window would be seen and could be tapped. */
    val tappable: Boolean,
    /** A window may open now: the screen is [tappable], no wait of [WindowGate] is running and no scan is on its way. */
    val windowOk: Boolean,
    /** The phone is on another Wi-Fi: Android 11 and 12 leave it at once to look for an approved address, there or not. */
    val elsewhere: Boolean,
    /** A join of the phone's Wi-Fi began since the last request went out. */
    val joinBegun: Boolean,
    val nowUs: Long,
    /** A scan that REau asked for is on its way, with no list since and no sign of the dash: a request made now would cut it (Android ends a scan to begin a join). */
    val scanAwaited: Boolean = false,
    /** Android has scanned by itself since the last request went out, with no join begun: its window does that, and the join of an approved address does not. */
    val windowCame: Boolean = false,
)

/**
 * Which address, if any, a request on Android 10 to 12 names, and whether Android's window may come of it.
 *
 * It is the last one the dash was known at: in the newest scan that has it or, when the dash's Wi-Fi went after that, the one the phone was joined to
 * (while riding nobody scans, so at an ignition cycle the list is old or empty). With the phone on another Wi-Fi only a fresh sighting will do.
 *
 * A request by the name alone always needs the rider's tap on these versions, so it is only the way out of an address that is wrong, or of a phone
 * that takes none, with the rider able to tap: after [MAX_MISSES] requests in a row that named one and ended with no join begun or, where naming has
 * worked, after [patience] of them and only if the scan says nothing. A dash known to be away explains such an end, which then counts for nothing.
 */
@Suppress("TooManyFunctions") // one small question or note each, all of the one address; splitting them would scatter one state
internal class AccessPointPin(private val sdk: Int, private val approvals: ApprovedAddresses = ApprovedAddresses.shared) {
    // The requests in a row that named an address and ended with no join begun, and whether the last one is still to be counted.
    private var misses = 0
    private var uncounted = false

    // The address of the network in use, and the one of the network that went, with the moment it did.
    private var link: String? = null
    private var left: ApSeen? = null

    // The address that the last request to take no tap named, as it had been seen. In a first connection nothing else keeps it once a newer scan does not have
    // the dash, and with the ignition still off the request would wait for a scan that has it, in place of being out when the dash comes.
    private var lastNamed: ApSeen? = null

    // The address whose window was tapped with the join that followed still to bring the network ([noteTap]).
    @Volatile private var tapped: String? = null

    /** The address the last request named; null for the name alone. */
    @Volatile var out: String? = null
        private set

    /** Whether the last request was one to be answered with no window ([silent]). */
    @Volatile var outSilent = false
        private set

    /** The last request joins an approved address by itself as soon as its own scans, one every 10 s, show it (Android 10): asked again, it starts over. */
    val outScans: Boolean get() = out != null && sdk == DashWindow.ALWAYS_SHOWN_SDK

    /** The address a request made now would name, null for the name alone. It changes nothing. */
    @Synchronized
    fun next(byName: Boolean, facts: AskFacts): String? {
        val inARow = missesNow(facts)
        val wrongOne = if (approvals.namingWorks) facts.present == null && inARow >= patience(sdk) else inARow >= MAX_MISSES
        return if (byName || (facts.windowOk && wrongOne)) null else lastKnown(facts)
    }

    private fun missesNow(facts: AskFacts): Int = if (facts.joinBegun) 0 else if (uncounted) misses + 1 else misses

    /** The last address the dash was known at, for a request made now; null when none is good for it. */
    @Synchronized
    fun lastKnown(facts: AskFacts): String? {
        if (!facts.elsewhere) return DashWindow.address(facts.seen + listOfNotNull(left, lastNamed), facts.nowUs)
        val lostAtUs = left?.timestampUs ?: 0L
        return DashWindow.address(facts.seen.filter { it.timestampUs > lostAtUs }, facts.nowUs, DashWindow.PIN_FRESH_MS)
    }

    /**
     * The dash is in the list. On Android 10, whose window opens at every request, it is asked for no more where it was before it went once it was seen at another address:
     * with the list gone, as after the phone's Wi-Fi went off and on, that would open a window for nothing and leave Android's word in the place of the next.
     */
    @Synchronized
    fun seenAt(facts: AskFacts) {
        val now = DashWindow.address(facts.seen, facts.nowUs)
        if (sdk == DashWindow.ALWAYS_SHOWN_SDK && now != null) left = left?.takeIf { it.address == now }
    }

    /** Whether [address] is another than the one the last request named. */
    fun moved(address: String?): Boolean = out.let { it != null && address != null && it != address }

    /** Whether a request naming [address] gets in with no tap: REau connected to it before, or it was [tapped]. For the name alone (null), never. */
    fun approved(address: String?): Boolean = address != null && (address == tapped || approvals.has(address))

    /**
     * The last request is over, by Android's doing or by REau's, with the phone in the middle of joining the dash at [joining] (null: it is not), a join
     * begun under it. At the address it named that was the rider's tap on Connect, which Android keeps even if the join fails. Android ends such a request with
     * its last try, so a join that was over before the request was the phone's own; and so was one that brings the network with no request answered ([connected]).
     */
    @Synchronized
    fun noteTap(joining: String?) {
        if (joining != null && joining.equals(out, ignoreCase = true)) tapped = out
    }

    /**
     * Whether a request naming [address] is answered with no window: it is [approved], on Android 11 or 12. Not after [MAX_MISSES] with the dash in
     * sight: the approval may be gone.
     */
    @Synchronized
    fun silent(address: String?, facts: AskFacts): Boolean {
        val doubted = facts.present == true && missesNow(facts) >= MAX_MISSES
        return sdk != DashWindow.ALWAYS_SHOWN_SDK && approved(address) && !doubted
    }

    /**
     * [next], for the request that goes out now. An address given up for the name alone with the dash in sight stays given up until a join begins or the dash
     * goes away: named again at once, it would take the window from under the rider's finger ([WindowTurn.outdated]).
     */
    @Synchronized
    fun choose(byName: Boolean, facts: AskFacts): String? {
        val address = next(byName, facts)
        outSilent = silent(address, facts)
        misses = if (address == null && (byName || facts.present != true)) 0 else missesNow(facts)
        uncounted = address != null
        out = address
        if (outSilent) facts.seen.filter { it.address == address }.maxByOrNull { it.timestampUs }?.let { lastNamed = it }
        return address
    }

    /** The dash is known to be away: the last request says nothing of the address it named. */
    @Synchronized
    fun dashAway() {
        misses = 0
        uncounted = false
    }

    /**
     * The dash's network is up, by the request out ([asked]: tapped or approved, so Android lets that address in from now on) or by the phone's own
     * join; [seen] is read only when no request named the address.
     */
    @Synchronized
    fun connected(asked: Boolean, nowUs: Long, seen: () -> List<ApSeen>) {
        val named = out.takeIf { asked }
        link = named ?: link ?: DashWindow.address(seen(), nowUs, DashWindow.PIN_FRESH_MS)
        if (asked) link?.let { approvals.add(it, named = named != null) }
        tapped = null
        dashAway()
        left = null
        lastNamed = null
    }

    /** The network in use went, or is let go, at [nowUs]: the phone was on that address until now. */
    @Synchronized
    fun lost(nowUs: Long) {
        link?.let { left = ApSeen(it, Int.MIN_VALUE, nowUs) }
        link = null
    }

    @Synchronized
    fun forget() {
        dashAway()
        tapped = null
        lastNamed = null
        out = null
        outSilent = false
        link = null
        left = null
    }

    companion object {
        const val MAX_MISSES = 2

        /**
         * About three minutes of requests: 14 s apart on Android 11 and 12, most of a minute on Android 10 ([WindowGate]). With no scan to tell, most such
         * ends are a dash that is off, and a request by the name alone takes the turn of those that need no tap.
         */
        fun patience(sdk: Int): Int = if (sdk == DashWindow.ALWAYS_SHOWN_SDK) 4 else 12
    }
}
