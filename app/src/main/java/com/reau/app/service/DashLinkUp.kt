package com.reau.app.service

import android.net.Network
import com.reau.app.dash.DashJoin
import com.reau.app.dash.DashName
import com.reau.app.dash.DashPairing
import com.reau.app.dash.WifiConnStatus
import com.reau.app.dash.WifiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How the dash side gets to where the dash session can connect: on the phone, onto the bike's Wi-Fi. */
@Suppress("TooManyFunctions") // one listener for each thing the screen is told
interface DashLinkUp {
    /** Gets there, then [onReady] with the dash's exact network name and the network; or [onFailed] with why. */
    fun start(onReady: (ssid: String, network: Network?) -> Unit, onFailed: (String) -> Unit)

    fun stop()

    /** The network the dash is reached through, while there is one (for the `device` line). */
    val bikeNetwork: Network? get() = null

    /** The last try found the dash's network in the scan but was refused: it is there, stuck or busy. */
    val dashVisible: Boolean get() = false

    /** Android asks the rider now, on a phone in use, for the network of a dash that is there (Android 10 to 12). */
    val tapPending: Boolean get() = false

    /** [listener] is told each time the bike's Wi-Fi comes up (again), on any thread; it replaces the one before. */
    fun onBikeNetwork(listener: () -> Unit) = Unit

    /** [listener] is told, on any thread, with the network that was lost each time the bike's Wi-Fi goes (the sockets bound to it send nothing more); it replaces the one before. */
    fun onBikeNetworkLost(listener: (Network) -> Unit) = Unit

    /**
     * Where the session tells how binding its sockets to the dash's network went (the network, and whether Android refused it with EPERM: a
     * network that is dead, set aside or held by a VPN); null when nothing listens. A refused network is dropped and asked for again; the next
     * [start] must not hand it back (ride log of 31/10/2026).
     */
    val onBindResult: ((network: Network?, refused: Boolean) -> Unit)? get() = null

    /**
     * [listener] is told, on any thread, whether the network a start is about to ask for is one the rider has not
     * approved yet AND the dash was seen in the last Wi-Fi scan (so Android will really ask them in its dialog), and again
     * with false once it is joined; it replaces the one before. With the dash out of range no dialog comes, so no hint.
     */
    fun onFirstJoin(listener: (Boolean) -> Unit) = Unit

    /**
     * Read when [onFirstJoin]'s listener is told false: true if this start asks Android for nothing and the window about the dash is still to come (the dash not
     * seen, the radio off, no name and no list). It means nothing for a dash already approved.
     */
    val windowLater: Boolean get() = false

    /**
     * [listener] is told, on any thread, by the starts that ask Android for nothing because the one time for this switch-on is gone (true), and by the
     * others (false); it replaces the one before.
     */
    fun onAskSpent(listener: (Boolean) -> Unit) = Unit

    /**
     * The rider tapped "Try again" ([com.reau.app.dash.DashAskAgain]). True when the last start said there was nothing left to ask ([onAskSpent]): the next one, which
     * the caller is to bring on, asks once more. False otherwise, a second tap included.
     */
    fun askAgain(): Boolean = false

    /** [listener] is told, on any thread, `true` when Android's window may be waiting for the rider's tap on the dash's network (Android 10 to 12), `false` when over. */
    fun onWindowMayBeUp(listener: (Boolean) -> Unit) = Unit

    /** [listener] is told, on any thread, the dash's masked name when its network had worked and it left the Wi-Fi scan (Android 10 to 12), null when back. */
    fun onDashAway(listener: (String?) -> Unit) = Unit

    /** Told at each start whether there is neither a name of the dash to ask for nor a Wi-Fi list to find one in. */
    fun onNameUnseen(listener: (Boolean) -> Unit) = Unit

    /**
     * Whether a [start] made now may have Android ask the rider about the dash's network: it was never joined from here. True also with the dash away,
     * which the start itself then tells ([onFirstJoin] with false). Changes nothing.
     */
    val mayAsk: Boolean get() = false

    /**
     * [listener] is told, on any thread, at every [start], whether the phone's Wi-Fi radio is on; it replaces the one before. With the radio off no
     * request for the dash's network is made (Android could not grant it): the start fails at once and the projection is told, to say it to the rider.
     */
    fun onWifiRadio(listener: (Boolean) -> Unit) = Unit

    /**
     * The dash went quiet and the app stays out of its way for a while ([com.reau.app.dash.QuietGrace]): the request for its network is let go, and made again when the wait
     * ends. Nothing for a link that has no request.
     */
    fun stepAside() = Unit
}

/**
 * Onto the bike's Wi-Fi with [DashWifiManager][com.reau.app.dash.DashWifiManager] (given here as its parts, so
 * a test needs no Android): by the exact name once the dash is known, by the beginning of its name until then.
 * The dash checks its own name inside the encrypted handshake, so the session is given the exact one, and a name
 * learned on the way is remembered for next time. A Wi-Fi already up from before is used at once.
 *
 * Each [start] reports once. What happens to the Wi-Fi after that is the session's to notice (its socket fails).
 *
 * The Wi-Fi manager gets a lost bike network back by itself (4 s, then a 10 s request,
 * again and again), and the projection's machine asks for the dash again on its own pace after the session's
 * watchdog. Were every one of those asks a fresh `connect()`, it would cancel the request the manager had
 * out and make it start over as a first-time attempt (30 s wait, giving up on the next refusal). So a [start] that
 * finds such a reconnection under way ([Joining.underWay], for the same dash) only waits for its outcome, at most
 * [Joining.waitMs]; past that it reports a failure, so the machine keeps its own pace, and the next start asks anew if the
 * manager has gone quiet meanwhile (see `DashWifiManager.reconnectUnderWay`).
 */
// One small function per case (start, the two watches, ask, report): splitting them would only scatter the same thing. The parameters are the
// manager's parts and the radio.
@Suppress("TooManyFunctions", "LongParameterList")
internal class WifiDashLinkUp(
    private val scope: CoroutineScope,
    private val wifiState: StateFlow<WifiState>,
    private val network: () -> Network?,
    private val connect: (ssid: String, password: String, prefixMatch: Boolean) -> Unit,
    private val disconnect: () -> Unit,
    private val pairing: Pairing,
    /** Whether the phone's Wi-Fi radio is on; the default (a test's) is on. */
    private val radioOn: () -> Boolean = { true },
) : DashLinkUp {
    /** Where the session's bind results go: the Wi-Fi manager, which drops a network the sockets could not be bound to. */
    @Volatile override var onBindResult: ((network: Network?, refused: Boolean) -> Unit)? = null

    /**
     * How a reconnection of the Wi-Fi manager's own is joined, set before the first [start]; the default
     * never joins (a test's). [Joining.underWay] says whether the manager is getting a lost bike network back by
     * itself right now; [Joining.waitMs] is how long a start waits on a reconnection it joined before reporting a
     * failure, or for as long as [Joining.worthWaiting] says so; [Joining.log] gets a line when one is joined.
     */
    @Volatile var joining: Joining = Joining()

    /** What lets go of the Wi-Fi request for a quiet dash's wait ([DashLinkUp.stepAside]): the Wi-Fi manager's. */
    @Volatile var stepAsideFor: () -> Unit = {}

    override fun stepAside() = stepAsideFor()

    class Joining(
        val underWay: () -> Boolean = { false },
        val waitMs: Long = JOIN_WAIT_MS,
        val worthWaiting: () -> Boolean = { false },
        val log: (String) -> Unit = {},
        val tapPending: () -> Boolean = { false },
    )

    /** What is remembered of the dash (DashPairing on the phone), and where its full name can be looked up. */
    interface Pairing {
        val ssid: String
        val ssidPrefix: String
        val password: String
        fun remember(ssid: String)

        /** The dash network the rider already let REau join (DashPairing); null: nothing is known, so no first approval is assumed. */
        val joinedSsid: String? get() = null

        /** The full name of a network starting with [prefix] in the last Wi-Fi scan, or null. */
        fun discover(prefix: String): String? = null

        /**
         * Whether the last Wi-Fi scan has the network asked for ([wanted]; only its beginning if [isPrefix]) seen recently
         * ([DashJoin.SIGHTING_FRESH_MS]): only then is Android's approval dialog worth opening, and the request of a first
         * approval is not made without it. False when the dash is not there or the scan cannot be read (no hint on a guess).
         */
        fun seenInScan(wanted: String, isPrefix: Boolean): Boolean = false

        /** Has Android make a new list for [seenInScan], if none was asked for a moment ago ([com.reau.app.dash.ScanPace]). */
        fun freshenScan() = Unit

        /**
         * Whether Android gives REau the list of Wi-Fi networks at all (the location permission, which is optional, and the phone's own Location switch): without it [seenInScan] is false for
         * ever, so a first approval cannot wait for a sighting ([askedWithNoList]). True for a pairing that does not say.
         */
        val scanReadable: Boolean get() = true

        /** The name the rider typed by hand and said to be done with ([com.reau.app.dash.DashSighting.nameEntered]): it is whole, not half typed. */
        val enteredName: String? get() = null
    }

    private var watch: Job? = null

    // The name a first approval was asked for with no list to see the dash in ([askedWithNoList]): once for each name and each Ligar.
    private var askedBlindFor: String? = null

    // What the last start told [onAskSpent], and the rider's "Try again" that the next start takes.
    @Volatile private var spent = false
    @Volatile private var tapped = false

    // The name the start before this one found typed ("" for none; null: this is the first start), to know one that is still being typed.
    private var nameBefore: String? = null

    // While a first approval waits for the dash to show up in the scan, the scan is looked at every [sightingPollMs]: the news goes
    // to the projection, which tries the dash at once instead of at the end of its 2, 4, 8, 16 s wait (11:47:38 seen, 11:47:45 asked).
    private var sightingWatch: Job? = null

    // The same look at the scan in the pause after a failed request for a network already approved ([watchPause]), and when the pause was last cut.
    private var pauseWatch: Job? = null
    @Volatile private var lastPauseCutNs: Long? = null

    // The last [ask] was answered that the rider has to unlock the phone first ([WifiState.untilUnlocked]): how it ends is told to a start that joins it.
    @Volatile private var leftToTheRider = false

    /** How often the scan is looked at while waiting for a sighting; a test makes it short. */
    @Volatile var sightingPollMs: Long = SIGHTING_POLL_MS

    /** The least between a failed request and the sighting that cuts the pause after it ([DashJoin.PAUSE_CUT_MIN_GAP_MS]); a test makes it short. */
    @Volatile var pauseCutMinGapMs: Long = DashJoin.PAUSE_CUT_MIN_GAP_MS

    // The log line about waiting for a sighting is said once per wait, not at every retry (the first ones are seconds apart).
    @Volatile private var waitingForSighting = false

    @Volatile private var bikeNetworkListener: (() -> Unit)? = null

    override fun onBikeNetwork(listener: () -> Unit) {
        bikeNetworkListener = listener
    }

    @Volatile private var bikeNetworkLostListener: ((Network) -> Unit)? = null

    override fun onBikeNetworkLost(listener: (Network) -> Unit) {
        bikeNetworkLostListener = listener
    }

    /** The Wi-Fi manager lost the bike's [network]: whoever listens is told. */
    fun bikeNetworkLost(network: Network) {
        bikeNetworkLostListener?.invoke(network)
    }

    @Volatile private var radioListener: ((Boolean) -> Unit)? = null

    override fun onWifiRadio(listener: (Boolean) -> Unit) {
        radioListener = listener
    }

    // The log line about the radio being off is said once per time it is off, not at every retry (the first ones are seconds apart).
    @Volatile private var radioOffSaid = false

    @Volatile private var firstJoinListener: ((Boolean) -> Unit)? = null

    @Volatile override var windowLater = false
        private set

    override fun onFirstJoin(listener: (Boolean) -> Unit) {
        firstJoinListener = listener
    }

    @Volatile private var askSpentListener: ((Boolean) -> Unit)? = null

    override fun onAskSpent(listener: (Boolean) -> Unit) {
        askSpentListener = listener
    }

    /** How the Wi-Fi manager's two notices reach a listener ([DashLinkUp.onWindowMayBeUp], [DashLinkUp.onDashAway]); set before the first [start]. */
    @Volatile var windowNotices: (((Boolean) -> Unit) -> Unit) = {}
    @Volatile var awayNotices: (((String?) -> Unit) -> Unit) = {}

    override fun onWindowMayBeUp(listener: (Boolean) -> Unit) = windowNotices(listener)

    override fun onDashAway(listener: (String?) -> Unit) = awayNotices(listener)

    @Volatile private var nameUnseenListener: ((Boolean) -> Unit)? = null

    override fun onNameUnseen(listener: (Boolean) -> Unit) {
        nameUnseenListener = listener
    }

    /** The first approval of [known] was asked for blind already, and there is still no list to see the dash in: nothing asks again until [stop]. */
    private fun askSpent(known: String?): Boolean = known != null && known == askedBlindFor && !pairing.scanReadable

    /** What the listeners hear of this start: whether Android is about to ask the rider ([seen]), and whether nothing is left to ask. */
    private fun tellWhatIsAsked(known: String?, firstApproval: Boolean, seen: Boolean) {
        spent = firstApproval && !seen && askSpent(known)
        windowLater = firstApproval && !seen && !spent
        firstJoinListener?.invoke(seen)
        askSpentListener?.invoke(spent)
        nameUnseenListener?.invoke(firstApproval && !seen && known == null && !pairing.scanReadable)
    }

    /** The Wi-Fi manager got the bike's network (its state already says so): whoever listens is told. */
    fun bikeNetworkAvailable() {
        bikeNetworkListener?.invoke()
    }

    companion object {
        /** Why a start fails when the dash's full name is nowhere to be had; to the log, so the example is made up. */
        const val FULL_NAME_NEEDED =
            "the dash's full Wi-Fi name is not known: type the full name (e.g. RE_AB12_345678) in Settings"

        /**
         * [text] with every one of [passwords] (the paired one, the panel's default one) replaced by "…": a password never goes to the
         * log, not even the default one a screen text may name. Empty passwords hide nothing.
         */
        internal fun withoutPasswords(text: String, vararg passwords: String): String =
            passwords.filter { it.isNotEmpty() }.fold(text) { said, password -> said.replace(password, "…") }

        /** What the projection is told when [start] fails with [why]. */
        fun linkAfterFailure(why: String): DashLink = if (why == FULL_NAME_NEEDED) DashLink.NAME_NEEDED else DashLink.DROPPED

        /** Why a start fails when the network to approve is not asked for yet: the dash is not in the recent Wi-Fi scan. */
        /** How often, and for how long at most, the scan is looked at while a first approval waits for the dash. */
        const val SIGHTING_POLL_MS = com.reau.app.dash.DashJoin.WATCH_PERIOD_MS
        const val SIGHTING_WATCH_MAX_MS = 60_000L

        /** The pause after a failed request is the controller's wait (2 s up to the minute of a long absence): the watch outlasts it, and the next start ends it. */
        const val PAUSE_WATCH_MAX_MS = 120_000L
        private const val NANOS_PER_MILLI = 1_000_000L

        /** Why a start fails when the phone's Wi-Fi radio is off: nothing is asked of Android, which could not grant it. */
        const val RADIO_OFF = "the phone's Wi-Fi is off: no request for the dash's network until it is on"

        const val DASH_NOT_SEEN_YET = "the dash is not in the Wi-Fi scan yet: waiting for it to show up"

        /** Why a start fails when the reconnection it joined has not come back in time. */
        const val RECONNECT_NOT_BACK_YET = "the dash's Wi-Fi is still trying to come back"

        /** How long a start waits on a reconnection it joined: one request of the manager's and its pause. */
        const val JOIN_WAIT_MS = 20_000L

        /**
         * Whether a start joins the reconnection the Wi-Fi manager has under way instead of asking anew: only
         * with the manager asking (REQUESTING) for the same dash this start wants ([wanted], the exact name or the
         * prefix) and its reconnection recent ([underWay]). A manager asking by the prefix is getting back the very
         * network the exact name was learned on.
         */
        internal fun joinsReconnection(state: WifiState, wanted: String, underWay: Boolean): Boolean =
            underWay && state.status == WifiConnStatus.REQUESTING && state.ssid.isNotBlank() &&
                (state.ssid == wanted || wanted.startsWith(state.ssid))
    }

    @Suppress("ReturnCount") // the radio off, the network already up, and the ask: each ends the start its own way
    override fun start(onReady: (ssid: String, network: Network?) -> Unit, onFailed: (String) -> Unit) {
        // Taken by this start whatever becomes of it: a tap is never kept for a later one, which would open Android's window on a timer.
        val again = tapped
        tapped = false
        watch?.cancel()
        pauseWatch?.cancel()
        val now = wifiState.value
        // The radio off: a request for the dash's network cannot be granted, and each one would wait its 30 s for nothing. The projection is told
        // (the rider is asked to switch it on) and its retries find the radio again; the radio coming on cuts the wait (ProjectionEvent.WifiRadio).
        val radio = radioOn()
        radioListener?.invoke(radio)
        if (!radio) {
            sightingWatch?.cancel()
            sightingWatch = null
            waitingForSighting = false
            windowLater = true
            firstJoinListener?.invoke(false)
            if (!radioOffSaid) joining.log("the phone's Wi-Fi is off: no request for the dash's network until it is on")
            radioOffSaid = true
            onFailed(RADIO_OFF)
            return
        }
        radioOffSaid = false
        if (now.status == WifiConnStatus.CONNECTED) {
            report(now, onReady, onFailed)
            return
        }
        // The dash checks its full name inside the handshake, so an unknown dash is first looked for in
        // the last Wi-Fi scan and then asked for by that exact name; only with no scan
        // answer is it asked for by the prefix.
        val known = savedName() ?: discoveredName()?.also { pairing.remember(it) }
        val wanted = known ?: pairing.ssidPrefix
        // A reconnection of the manager's own, for this dash, is waited for, not replaced.
        if (joinsReconnection(now, wanted, joining.underWay())) {
            joining.log("the bike's Wi-Fi is being got back already: waiting for it instead of asking anew")
            watch = scope.launch { join(wanted, known == null, onReady, onFailed) }
            return
        }
        // A network the rider never approved AND that the scan sees: Android stops to ask them, and the screen says so while
        // the request waits. With the dash out of range (bike off) no dialog ever comes, so the screen must not promise one;
        // each new request looks at the scan again, so the hint shows up once the dash is seen.
        askedBlindFor = askedBlindFor.takeUnless { again }
        val firstApproval = DashJoin.needsApproval(pairing.joinedSsid, wanted, known == null)
        val seen = firstApproval && worthAsking(known, wanted)
        tellWhatIsAsked(known, firstApproval, seen)
        // Worse than no hint: with the dash away, the request of a first approval still opens Android's "Connect to device"
        // dialog over the rider's phone ("no device found"), again at every request. So it is not made until the scan
        // sees the dash; meanwhile this start fails at once and the projection's own retries keep looking (silent, the
        // screen says it waits for the dash). A network already approved opens no dialog and is asked for as always.
        if (firstApproval && !seen) {
            if (!waitingForSighting) joining.log("first approval pending and the dash is not in the recent scan: not asking Android yet, only looking")
            waitingForSighting = true
            watchForSighting(wanted, known == null)
            onFailed(DASH_NOT_SEEN_YET)
        } else {
            waitingForSighting = false
            ask(known, wanted, known == null, approved = !firstApproval, onReady, onFailed)
        }
    }

    /**
     * Waits for what the Wi-Fi manager does by itself, at most [Joining.waitMs] at a time and for as long as it is [Joining.worthWaiting]. A first connection that
     * was left to the rider fails as one of [ask]'s own: with the dash there its window has been answered, so nothing waits for it any more ([windowLater]), and the
     * pause that follows is watched.
     */
    private suspend fun join(wanted: String, isPrefix: Boolean, onReady: (String, Network?) -> Unit, onFailed: (String) -> Unit) {
        var outcome: WifiState?
        do {
            outcome = withTimeoutOrNull(joining.waitMs) {
                wifiState.first { windowComing(it); it.status == WifiConnStatus.CONNECTED || it.status == WifiConnStatus.ERROR }
            }
        } while (outcome == null && joining.worthWaiting())
        if (leftToTheRider && outcome?.status == WifiConnStatus.ERROR) {
            windowLater = !outcome.dashVisible
            firstJoinListener?.invoke(false)
            watchPause(wanted, isPrefix)
        }
        if (outcome != null) return report(outcome, onReady, onFailed)
        // This try ends with the request held again, by another lock: its window is still to come, and what waits for it goes on waiting.
        if (leftToTheRider && !windowLater) {
            windowLater = true
            firstJoinListener?.invoke(false)
        }
        onFailed(RECONNECT_NOT_BACK_YET)
        // A network that came as this start gave up was told too early: the projection still took the dash for one that is connecting, and passed it over.
        if (wifiState.value.status == WifiConnStatus.CONNECTED) bikeNetworkAvailable()
    }

    /**
     * The phone was unlocked and the request that waited for it goes out: its window comes now, and what waits for it waits from here. Only the state of a request going out has no
     * [WifiState.cause]: one held again by another lock has, and a wait begun anew at each of those would never end.
     */
    private fun windowComing(now: WifiState) {
        val asked = now.status == WifiConnStatus.REQUESTING && !now.untilUnlocked && now.cause == null
        if (!leftToTheRider || !windowLater || !asked) return
        windowLater = false
        firstJoinListener?.invoke(true)
    }

    override fun askAgain(): Boolean {
        if (!spent) return false
        spent = false
        tapped = true
        joining.log("Try again was tapped: Android is asked once more")
        return true
    }

    private fun savedName(): String? = pairing.ssid.takeIf { isDashName(it) }

    private fun discoveredName(): String? = pairing.discover(pairing.ssidPrefix)?.takeIf { isFullName(it) }

    override val mayAsk: Boolean get() {
        val known = savedName() ?: discoveredName()
        return DashJoin.needsApproval(pairing.joinedSsid, known ?: pairing.ssidPrefix, known == null)
    }

    /** Whether Android is to be asked now for the network the rider never approved: the dash is in the scan, or there is no list to see it in ([askedWithNoList]). */
    private fun worthAsking(known: String?, wanted: String): Boolean = pairing.seenInScan(wanted, known == null) || askedWithNoList(known)

    /**
     * Whether the first approval is asked for with no sighting of the dash, because there is no list to see it in: the rider refused the location (or switched the phone's off) and typed the dash's
     * whole name ([known]), and a sighting would be waited for for ever. Once for each name and each Ligar, and by the exact name: with the bike off Android's window only says "no device found"
     * over the phone, so the retries go back to the silent wait and the next Ligar asks again. The name is saved at every letter: one typed with the projection on is asked for once the rider is done
     * with it ([Pairing.enteredName]) or, with no such word, when two starts in a row find it the same, not half typed.
     */
    private fun askedWithNoList(known: String?): Boolean {
        val before = nameBefore
        nameBefore = known.orEmpty()
        val settled = known != null && (before == null || before == known || known == pairing.enteredName)
        if (!settled || known == askedBlindFor || pairing.scanReadable) return false
        askedBlindFor = known
        joining.log(
            "first approval pending and there is no Wi-Fi list to see the dash in (location not allowed, or off on the phone): " +
                "asking Android once, by the name the rider typed",
        )
        return true
    }

    /**
     * The pause between the failure of a request for a network already approved and the next one: the scan is looked at every [sightingPollMs]
     * and, if the dash was **not** in it when the request failed and shows up, the pause is cut ([DashJoin.cutsPauseOnSighting]; [DashSighting]
     * is how the controller learns of it). Started when [ask]'s request ends in an error; the next [start] or [stop] ends it.
     */
    private fun watchPause(wanted: String, isPrefix: Boolean) {
        pauseWatch?.cancel()
        val seenWhenFailed = pairing.seenInScan(wanted, isPrefix)
        if (seenWhenFailed) return // there and refusing: the controller's own pace (10 s) and the stuck-dash notice are for that
        pauseWatch = scope.launch {
            var waited = 0L
            while (waited < PAUSE_WATCH_MAX_MS) {
                delay(sightingPollMs)
                waited += sightingPollMs
                val sinceCut = lastPauseCutNs?.let { (System.nanoTime() - it) / NANOS_PER_MILLI }
                if (DashJoin.cutsPauseOnSighting(false, seenWhenFailed, pairing.seenInScan(wanted, isPrefix), waited, sinceCut, pauseCutMinGapMs)) {
                    lastPauseCutNs = System.nanoTime()
                    joining.log("the dash showed up in the scan ${waited / 1_000} s after the last request failed: the pause is cut, asking now")
                    com.reau.app.dash.DashSighting.sighted()
                    return@launch
                }
            }
        }
    }

    /** Looks at the scan until the dash is in it (then [com.reau.app.dash.DashSighting] says so), the wait ends, or a minute passes. */
    private fun watchForSighting(wanted: String, isPrefix: Boolean) {
        sightingWatch?.cancel()
        sightingWatch = scope.launch {
            var waited = 0L
            while (waitingForSighting && waited < SIGHTING_WATCH_MAX_MS) {
                // Nobody else asks: the search on screen ends with the name known, and no request for the network is out.
                pairing.freshenScan()
                delay(sightingPollMs)
                waited += sightingPollMs
                if (waitingForSighting && pairing.seenInScan(wanted, isPrefix)) {
                    com.reau.app.dash.DashSighting.sighted()
                    return@launch
                }
            }
        }
    }

    /**
     * Asks the Wi-Fi manager for the bike's network, by the exact [known] name or, with none, by the prefix. A request for a network
     * already [approved] that ends in an error starts the watch over the pause after it ([watchPause]).
     */
    @Suppress("LongParameterList") // the name asked for, how it is matched, and the two callbacks
    private fun ask(
        known: String?,
        wanted: String,
        isPrefix: Boolean,
        approved: Boolean,
        onReady: (String, Network?) -> Unit,
        onFailed: (String) -> Unit,
    ) {
        // Listening before asking: whatever the Wi-Fi says from here on is about this attempt.
        // Started on the spot (not dispatched): it takes the state as it stands, which `drop(1)` leaves out, before connect() changes
        // it. Dispatched, a Wi-Fi manager that reached its final state first had it dropped and the link waited for ever.
        watch = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            // One held until the rider unlocks the phone is no answer either, but it is waited for as a reconnection is, at the projection's own pace ([Joining]).
            val outcome = wifiState.drop(1).first { it.status == WifiConnStatus.CONNECTED || it.status == WifiConnStatus.ERROR || it.untilUnlocked }
            leftToTheRider = outcome.untilUnlocked
            if (approved && outcome.status == WifiConnStatus.ERROR) watchPause(wanted, isPrefix)
            // The window of a first approval is still to come: what waits for it goes on waiting ([windowLater]).
            if (outcome.untilUnlocked) {
                windowLater = true
                firstJoinListener?.invoke(false)
            }
            report(outcome, onReady, onFailed)
        }
        if (known != null) connect(known, pairing.password, false) else connect(pairing.ssidPrefix, pairing.password, true)
    }

    private fun isDashName(ssid: String): Boolean = DashName.isDashName(ssid)

    private fun isFullName(ssid: String): Boolean = DashName.isFullName(ssid, pairing.ssidPrefix)

    override val bikeNetwork: Network? get() = network()

    override val dashVisible: Boolean get() = wifiState.value.let { it.status == WifiConnStatus.ERROR && it.dashVisible }

    override val tapPending: Boolean get() = joining.tapPending()

    override fun stop() {
        watch?.cancel()
        watch = null
        sightingWatch?.cancel()
        sightingWatch = null
        pauseWatch?.cancel()
        pauseWatch = null
        waitingForSighting = false
        radioOffSaid = false
        askedBlindFor = null
        nameBefore = null
        disconnect()
    }

    private fun report(state: WifiState, onReady: (String, Network?) -> Unit, onFailed: (String) -> Unit) {
        if (state.status != WifiConnStatus.CONNECTED) {
            // The reason goes to the ride log (and nowhere else: the screen reads the Wi-Fi state itself): the words of a stuck dash say the default password. The
            // log's own words when the manager gave them ([WifiState.cause]), else its error text, which in the manager's refusals is the screen's, in the rider's
            // language: one log then wrote English and Portuguese in turns (25/11/2026).
            onFailed(withoutPasswords(state.cause ?: state.error ?: "the dash's Wi-Fi failed", pairing.password, DashPairing.DEFAULT_PASSWORD))
            return
        }
        // Connected by the prefix, the Wi-Fi may report the prefix itself as the name; that is neither
        // remembered nor given to the session (the dash would reject every handshake).
        val reported = state.ssid.takeIf { isFullName(it) }
        val ssid = reported ?: pairing.ssid.takeIf { isDashName(it) }
        if (ssid == null) {
            onFailed(if (state.ssid.isBlank()) "the dash's Wi-Fi name is not known" else FULL_NAME_NEEDED)
            return
        }
        if (reported != null && reported != pairing.ssid) pairing.remember(reported)
        windowLater = false
        leftToTheRider = false
        firstJoinListener?.invoke(false)
        onReady(ssid, network())
    }
}
