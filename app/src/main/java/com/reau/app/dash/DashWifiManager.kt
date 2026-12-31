// The bike network coming and going is written to the `system` line.
package com.reau.app.dash

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.MacAddress
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.PatternMatcher
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import com.reau.app.dash.DashSsid.maskSsid
import com.reau.app.dash.DashSsid.matchesPendingSsid
import com.reau.app.dash.DashSsid.normalizeSsid
import com.reau.app.dash.JoinRules.CONNECT_TIMEOUT
import com.reau.app.dash.JoinRules.Refusal
import com.reau.app.dash.JoinRules.awaitingApproval
import com.reau.app.dash.JoinRules.earlyInARow
import com.reau.app.dash.JoinRules.reconnectDue
import com.reau.app.dash.JoinRules.refusal
import com.reau.app.dash.JoinRules.timeoutForAttempt
import com.reau.app.service.FrontNow
import com.reau.app.service.WifiRadio
import com.reau.app.util.MonotonicClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val MICROS_PER_MILLI = 1_000L
private const val MS_PER_SECOND = 1_000L
private const val LOCAL_ADDRESS_WAIT_MS = 3_000L
private const val LOCAL_ADDRESS_POLL_MS = 100L

/**
 * Programmatically connects to the dash's WiFi hotspot using
 * WifiNetworkSpecifier + ConnectivityManager.requestNetwork().
 *
 * The dash's network is not made the process's default (no bindProcessToNetwork: that took routing, geocoding and
 * link-sharing off the phone's internet). Each dash socket is bound to it on its own (Network.bindSocket), so the packets
 * reach 192.168.1.1 while everything else keeps the phone's other network (cellular).
 *
 * Auto-reconnects on link loss until disconnect() is called.
 */
@Suppress("LargeClass") // its split is the DashWifiManager stage C, which waits for the bench proof (F07); until then it grows by its log lines (26/11/2026)
class DashWifiManager(
    private val context: Context,
    private val scope: CoroutineScope,
    /** Which network the rider already let REau join; null (a scan-only manager, a test) assumes nothing about it. */
    private val joinMemory: JoinMemory? = null,
) {
    companion object {
        private const val TAG              = "DashWifiManager"
        /** How many refused networks are remembered (they are few: one per refusal, cleared when the rider switches off). */
        private const val MAX_REFUSED      = 8
        /** A reading of the system for the request's log line that took this long is said in the line (the system was busy; see [logRequestContext]). */
        private const val SLOW_CONTEXT_READ_MS = 250L
        /** How often [handOverNow] looks whether the watcher was answered. */
        private const val KEEPER_POLL_MS = 50L
    }

    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

    // The readers of Android that keep nothing of the request: the Wi-Fi list, and the Wi-Fi the phone joined by itself.
    private val scan = DashScan(context, wifi, cm)
    private val joinedWifi = JoinedWifi(cm, wifi)

    // What the watches know of the phone's own join of the dash's Wi-Fi: a request is not put out again under a join Android is making.
    private val joins = Joins()

    /**
     * Is the phone's Wi‑Fi radio on? WifiNetworkSpecifier can only associate to the dash when
     * Wi‑Fi is enabled, and on Android 10+ the app can't enable it itself — so we check up front
     * and have the UI send the rider to the Wi‑Fi settings panel rather than silently timing out.
     * (Doesn't matter which network Wi‑Fi is currently joined to — the specifier connects the dash
     * as a separate per-app network.)
     */
    fun isWifiEnabled(): Boolean = wifi.isWifiEnabled

    private val _state = MutableStateFlow(WifiState())
    val state = _state.asStateFlow()

    /**
     * The dash WiFi network, exposed so the dash UDP sockets can be bound to it
     * INDIVIDUALLY (Network.bindSocket). We deliberately do NOT bindProcessToNetwork:
     * that routed the WHOLE app through the dash's no-internet WiFi, so routing,
     * geocoding and shared-link resolution all failed while connected ("can't share").
     */
    @Volatile var network: Network? = null
        private set

    @Volatile private var networkCallback: ConnectivityManager.NetworkCallback? = null
    // The callback is still registered with Android: false once the system dropped it itself (onUnavailable), when unregistering
    // it again only makes Android log "NetworkCallback was already unregistered".
    @Volatile private var callbackRegistered = false
    // The current request was answered by the system (the network came, even if it was lost since): what "let go unanswered" means.
    @Volatile private var requestAnswered = false
    @Volatile private var reconnectJob: Job? = null
    // True once we've successfully connected this session. Lets us tell a MID-RIDE drop (keep
    // retrying — the dash AP may have hung and will return after a power-cycle) apart from a failed
    // INITIAL connect / user-declined dialog (give up, don't spam).
    private var everConnected = false
    // Read by the system's callback threads and the coroutines, written by the rider's connect() and disconnect().
    @Volatile private var wantConnected = false
    // Held by disconnect() and by every request: a request that was due when the rider switched off cannot go out after the
    // switch-off and be left asking for the bike's Wi-Fi until the process dies (audit of 20/10/2026).
    private val requestLock = Any()
    private var pendingSsid = ""
    private var pendingPassword = ""
    private var pendingPrefix = false
    private var resolvedSsid: String? = null
    private var requestStartMs = 0L
    // What the request would wait without the stretch of a first approval: the yardstick of a "quick" refusal.
    private var requestTimeoutMs = CONNECT_TIMEOUT
    // What Android was actually given to answer the request out ([DashWindow.end] tells a window closed from one left to the end of it).
    private var requestWaitMs = CONNECT_TIMEOUT
    // The last request asked for a network the rider had not approved yet (the system's dialog is expected).
    private var requestFirstApproval = false
    // When this manager last acted on getting a lost network back (the loss, the refusal, its own request).
    @Volatile private var reconnectActedMs = 0L
    // Requests made so far; a scheduled reconnect remembers the count it was scheduled at (reconnectDue).
    private var requests = 0
    // The joins of the phone's Wi-Fi that had begun when the request out was made ([JoinTries.totalStarted]).
    private var joinsAtRequest = 0L
    // The same on Android 10 to 12, but for those of another network.
    @Volatile private var requestJoins = RequestJoins(JoinTries.shared::totalStarted)
    // The dash's network worked at least once since this manager was made (one projection), and the quick refusals
    // in a row since it last worked (refusal, earlyInARow).
    private var joinedOnce = false
    private var quickRefusals = 0
    // When the first request of this manager went out, and when the last one was let go without the system answering it:
    // only for the log, to see a request that the system leaves "searching" while REau re-issues it.
    private var firstRequestMs = 0L
    private var releasedUnansweredMs = 0L
    // What the phone knew of the network that is up (the line of its loss), and the channel of the connection that was lost,
    // to say on which channel the dash came back (LinkLoss).
    private val notes = NetNotes()
    // How many times a first connection's request was put out again because the dash was in the scan and had not joined (DashJoin.refileSightedAndSlow).
    @Volatile private var sightedRefiles = 0
    // When the bike network was lost and has not come back since (0: it is there), for the pause between requests (ReconnectPace); said once.
    private val absence = AbsenceClock()
    // The network in use is one the phone had joined by itself (a suggestion, a saved one), not the answer to REau's own request.
    @Volatile private var joinedByPhone = false
    // The tries that found the dash's network unavailable since it was last there (for the line that is not written at every try).
    private var unavailableInARow = 0
    // The loss being got back (microseconds since boot, as the scan's stamps; 0 = none), the watch over it and its last refiling.
    @Volatile private var lostAtUs = 0L
    @Volatile private var lossWatch: Job? = null
    private var lastRefileMs = 0L
    // Sockets refused by Android (EPERM) in a row, and the networks it was refused on: they are not used again as "already connected".
    private val bindRefusals = BindRefusals()
    // Which refusal the projection's "try now" after [RefusalRetry.AFTER_MS] belongs to; another refusal or a switch-off makes it stale.
    private var refusalSerial = 0
    private val refusedNetworks = RefusedNetworks<Network>(MAX_REFUSED)
    // The pause after a refusal that is not asked again at once (BindRefusals), added to the pace of the requests; 0 when there is none.
    @Volatile private var holdOffMs = 0L
    // The dash that is in the scan and refuses every join (its Wi-Fi hung), told to the rider once for an absence (DashStuck).
    private val stuck = StuckDashWatch(onAway = { JoinTries.shared.clear() })

    // Android 10 to 12 ([DashWindow]): the address the request names, the waits that keep Android's window off the screen, and what the screen is told.
    private val windowRules = DashWindow.applies(Build.VERSION.SDK_INT)
    private val pin = AccessPointPin(Build.VERSION.SDK_INT)
    private val gate = WindowGate(LeftWindow.shared, SystemClock::elapsedRealtime)
    private val turn = WindowTurn(pin, gate) { scan.askForScan(it) }
    private val windowUp = Told(false)
    private val dashAway = Told<String?>(null)
    // The hold said last (for one line per hold), and the phone's own join of the dash that a request is held for.
    @Volatile private var heldFor: WindowHold? = null
    private val ownJoin = HoldWhileJoining()
    // The request out: when it was made, on the clock of the joins, and whether the screen was on and unlocked then.
    @Volatile private var requestBegunAt = 0L
    @Volatile private var requestTappable = false
    // A first connection waited for the rider to unlock the phone: from there on it is one that the projection joins, as a reconnection ([reconnectUnderWay]).
    @Volatile private var heldAtFirst = false
    // When the rider unlocked the phone with a window held for that; 0: he has not in this absence of the dash ([riderUnlocked]).
    @Volatile private var unlockedAt = 0L
    // When the last pause between two requests began; before the first of them, the loss or the rider's start ([lookInThePause]).
    @Volatile private var pausedAt = 0L
    // How many times REau had got to the front by then ([FrontNow]): once more, and Android's window is not over it any longer.
    @Volatile private var frontAtRequest = 0
    // The last request whose window was judged once it was over ([windowOver]).
    @Volatile private var windowJudged = 0
    // The last request that the system itself answered with a network ([startAndroid11SsidPolling] may take one that it did not bring).
    @Volatile private var answeredRequest = 0

    /** Told `true` when Android's window may be waiting for the rider's tap (Android 10 to 12), `false` when that is over. */
    var onWindowMayBeUp: ((Boolean) -> Unit)? by windowUp::listener

    /** Told the dash's masked name when its network had worked and it is no longer in the scan (Android 10 to 12), null when it is back. */
    var onDashAway: ((String?) -> Unit)? by dashAway::listener

    /** The pause between requests for a dash that is in sight and refuses again and again: it grows ([RefusalLadder]). */
    private val ladder = RefusalLadder()
    // For the log of a re-join by the system ([SystemRejoin]): the network that went, when, and the request that was out then.
    @Volatile private var rejoinLoss: SystemRejoin.Loss? = null
    // The network whose Wi-Fi settings entry was judged already (once for each network), and the watcher being set up to keep it ([handOver]).
    @Volatile private var judgedNetwork: Network? = null
    @Volatile private var pendingKeeper: ConnectivityManager.NetworkCallback? = null

    /**
     * When we connect by prefix (any RE_* dash), the exact SSID is only known once the
     * link is up. This callback reports it so the caller can persist it for direct
     * reconnects next time. Null/blank if it can't be resolved.
     */
    var onSsidResolved: ((String) -> Unit)? = null

    /** Told each time the bike's network is got (after [state] says CONNECTED); the projection tries a waiting dash at once. */
    @Volatile var onNetworkAvailable: (() -> Unit)? = null

    /** Told with the bike's network at the moment it is lost, before anything else is done about it: the sockets bound to it must send nothing from here on. */
    @Volatile var onNetworkLost: ((Network) -> Unit)? = null

    /**
     * Told `true` when the dash is judged hung (it is in the scan with a good signal and refuses every join, [DashStuck]) and `false` when
     * that is over (the dash is back, or the rider switched off): the service shows or takes away the rider's notice.
     */
    @Volatile var onDashStuck: ((Boolean) -> Unit)? = null

    /**
     * Told `true` when Android refused the sockets of the dash's network [BindRefusals.TELL_AT] times in a row (EPERM) and `false` when that is
     * over (a bind worked, or the rider switched off): the service shows or takes away the rider's notice.
     */
    var onBindRefused: ((Boolean) -> Unit)? by bindRefusals::onTold

    // ── Public API ────────────────────────────────────────────────────────

    /**
     * Request a WiFi network. Shows a one-time system confirmation dialog.
     *
     * @param prefixMatch when true, [ssid] is treated as a PREFIX and Android offers any
     *   matching network (e.g. every `RE_*` dash) — this is what makes the app work on
     *   any rider's dash without hardcoding their SSID. When false, exact-match.
     */
    fun connect(ssid: String, password: String = "", prefixMatch: Boolean = false) {
        wantConnected    = true
        everConnected    = false   // fresh user-initiated attempt
        heldAtFirst      = false
        com.reau.app.data.RideDiagnostics.log("wifi", NetworkBlock.defaultLine(context))
        notes.forget()
        unavailableInARow = 0
        sightedRefiles = 0
        holdOffMs = 0L
        absence.back()
        ladder.reset()
        DashHeard.forget()
        SilentDash.shared.reset() // a fresh attempt: the run of silent sessions starts over
        pendingSsid      = ssid
        pendingPassword  = password
        pendingPrefix    = prefixMatch
        resolvedSsid     = null
        pausedAt         = SystemClock.elapsedRealtime()
        recallApprovals()
        // The address asked for last goes out again at once, and its join would cut a scan: with a list that has no dash one is taken first, as the dash may have moved.
        if (windowRules && scan.presence(ssid, prefixMatch, lostAtUs) == false) scan.askForScan(DashWindow.scanEveryMs(awayMs = 0L))
        requestNetwork()
    }

    /** Android 10 to 12: which addresses the rider let REau join, and whether a window was left, also before this process ([ApprovedAddresses], [LeftWindow]). */
    private fun recallApprovals() {
        if (windowRules) runCatching { joinMemory?.let { ApprovedAddresses.shared.recall(it.joinedPoints) } }
        if (windowRules) runCatching { joinMemory?.let { LeftWindow.shared.recall(it.windowLeft) } }
    }

    /** The dash connected, so Android lets REau join it at that address from now on: kept for the next process (a keystore failure costs an unlock then). */
    private fun keepApprovals() {
        val memory = joinMemory
        if (!windowRules || memory == null) return
        val points = ApprovedAddresses.shared.points()
        runCatching { if (memory.joinedPoints != points) memory.joinedPoints = points }
    }

    /** Whether a window may be left, should this process end now, kept for the next one: written only when it changes, and never before a request goes out. */
    private fun keepWindowLeft(left: Boolean) {
        val memory = joinMemory
        if (!windowRules || memory == null) return
        runCatching { if (memory.windowLeft != left) memory.windowLeft = left }
    }

    /**
     * Find a dash SSID from the latest WiFi scan results (any network whose name starts
     * with [prefix], e.g. "RE_"). We need the EXACT SSID string up front because the dash
     * validates it inside the encrypted auth handshake — and Android 13+ redacts the SSID
     * of the connected network, so we can't read it back after connecting.
     */
    fun findDashSsid(prefix: String): String? = scan.find(prefix)

    /**
     * Whether the last Wi-Fi scan has [ssid] (or, with [prefix], a network starting with it) seen recently
     * ([DashJoin.SIGHTING_FRESH_MS]: the scan list keeps a dash that was switched off for minutes). False when it does not or
     * when the scan cannot be read or is empty: the caller only acts on a sighting.
     */
    fun seenInLastScan(ssid: String, prefix: Boolean): Boolean = scan.seenRecently(ssid, prefix)

    /**
     * True while this manager is getting a lost bike network back by itself, or has a first connection held for the rider or asked for once he came, recently
     * enough to be trusted (the rule is the top-level [reconnectUnderWay]). [WifiDashLinkUp] then waits for that instead of asking anew.
     */
    fun reconnectUnderWay(nowMs: Long = MonotonicClock.nowMs()): Boolean =
        reconnectUnderWay(
            wantConnected, asReconnection(), _state.value.status, nowMs - reconnectActedMs, currentPauseMs(nowMs),
            // On Android 10 to 12 a request may be left longer for the rider's tap ([chooseTimeout]): it is not to be taken as stale and cancelled.
            if (windowRules) maxOf(requestWaitMs, RECONNECT_TIMEOUT) else RECONNECT_TIMEOUT,
        )

    /** The dash had connected, or a first connection has waited for the rider to unlock the phone: from there on the manager goes on by itself, whatever holds the request. */
    private fun asReconnection(): Boolean = everConnected || heldAtFirst

    /** The rider has just unlocked the phone to a window that was held for that: he is given the time to tap before the projection says that the dash is not back. */
    fun riderJustUnlocked(): Boolean = unlockedAt != 0L && SystemClock.elapsedRealtime() - unlockedAt < DashJoin.FIRST_APPROVAL_TIMEOUT_MS

    /** Whether whoever joined what this manager does by itself is to wait on: the first connection that was held has its request out, or the rider has just come ([riderJustUnlocked]). */
    fun worthWaiting(): Boolean = (heldAtFirst && !everConnected && networkCallback != null) || riderJustUnlocked()

    /**
     * On Android 10 to 12: a request that may need the rider's tap is out for a dash that is in the list, or is to be in a moment ([WindowHold.WORD]), with the phone in
     * his hand. That dash is back, however long it was away, and the projection does not stop by itself under its window.
     */
    fun tapPending(): Boolean {
        val out = callbackRegistered && !requestAnswered && !pin.outSilent
        return windowRules && (out || heldFor == WindowHold.WORD) && screenUsable() && scan.presence(pendingSsid, pendingPrefix, lostAtUs) == true
    }

    /** The pause between requests now: the short one, or the long one once the dash has been away for 3 minutes ([ReconnectPace]). */
    private fun currentPauseMs(nowMs: Long): Long = maxOf(absence.pauseMs(nowMs), holdOffMs, ladder.pauseMs(), QuietGrace.shared.remainingMs())

    fun disconnect() {
        Log.i(TAG, "Disconnect requested")
        // Asked twice by the projection's stop and release; only a request with something to let go is told.
        if (disconnectHasSomethingToLetGo(wantConnected, networkCallback != null, _state.value.status)) {
            com.reau.app.data.RideDiagnostics.log("wifi", "disconnect requested")
        }
        synchronized(requestLock) {
            wantConnected = false
            refusalSerial++
            reconnectJob?.cancel()
            lossWatch?.cancel()
            lostAtUs = 0L
            holdOffMs = 0L
            release()
            pin.forget()
            gate.reset()
            turn.over()
            heldFor = null
            refusedNetworks.clear()
            _state.value = WifiState()
        }
        bindRefusals.bound()
        windowUp.tell(false)
        dashAway.tell(null)
        // The notice goes with the service, but the verdict is kept: only the ignition clears a hung dash (StuckMemory, ride of 21/11/2026).
        clearStuck(forgetVerdict = false)
    }

    // ── Internal ──────────────────────────────────────────────────────────

    /** Asks for the bike's network, unless the rider has switched off since this was due (the check and the request are one step). */
    private fun requestNetwork() = synchronized(requestLock) {
        if (wantConnected && !heldForQuietDash() && !heldForTheWindow()) {
            if (wifi.isWifiEnabled) askForTheNetwork() else radioOffNoRequest()
        }
    }

    /**
     * Android 10 to 12: no request while it would only open Android's window over the rider's screen, or cut the phone's own join of the dash
     * ([windowHold]). A network the phone has already joined is taken whatever the scan says, and a first approval is asked for as it always was but behind the
     * lock ([asksFreely]).
     * A reconnection waits here; a first connection only for the scan or the rider ([waitsHere]), or it ends and the projection's own retries come back to
     * it. True when nothing is to be asked now.
     */
    private fun heldForTheWindow(): Boolean {
        if (!windowRules || asksFreely()) return false
        if (callbackRegistered && !requestAnswered) {
            noteTap()
            windowOver()
            // The request that is about to be let go leaves Android's word in the place of its window.
            if (windowOpened()) gate.leftUp(seen = screenUsable())
        }
        val why = if (findAlreadyConnectedDashNetwork() == null) windowHold() else null
        if (why == null) {
            heldFor = null
            return false
        }
        release()
        isHeld(why)
        if (waitsHere()) waitForTheDash() else endNotAsked(why)
        return true
    }

    /**
     * A first approval asks at once, but not with the dash in sight and the phone locked: its window would open where nobody sees it. With one left there already it does:
     * the unlock then finds that window with the dash in it, in place of Android's word that REau gave up. One already held is looked at as any other request.
     */
    private fun asksFreely(): Boolean = firstApprovalDue() && heldFor == null &&
        (screenUsable() || gate.unanswered() || scan.presence(pendingSsid, pendingPrefix, lostAtUs) != true)

    /**
     * The last look before a request goes out, whatever led to it: a network that was refused ([bindResult]) and one that went since [heldForTheWindow] saw it
     * do not wait there. With the screen off or locked, none that needs the tap goes out.
     */
    private fun heldBehindTheLock(address: String?): Boolean = !requestTappable && !pin.approved(address) && heldForTheWindow()

    /**
     * Whether the hold in force is waited out by the manager: any at all where it goes on by itself ([asReconnection]), and of a first connection's the few seconds
     * of the scan just asked for or of Android's word, and the rider's unlocking the phone with the dash there.
     */
    private fun waitsHere(): Boolean =
        asReconnection() || heldFor == WindowHold.SCANNING || heldFor == WindowHold.WORD || heldFor == WindowHold.LOCKED

    /** The wait of [waitForTheDash] goes on: the phone is not on the dash's Wi-Fi already and there is still a hold to wait out here. */
    private fun stillHeld(): Boolean = findAlreadyConnectedDashNetwork() == null && isHeld(windowHold()) && waitsHere() && !lockedAtFirst()

    /** A first connection has just come to wait for the rider to unlock the phone, and whoever waits for its answer has not been told ([WifiState.untilUnlocked]). */
    private fun lockedAtFirst(): Boolean = heldFor == WindowHold.LOCKED && !asReconnection()

    /**
     * Whether there is a hold ([why]), kept as the one in force and told to the ride log when it is another. Under [WindowHold.LOCKED] the rider is told to
     * tap Connect already, on the lock screen: the window opens as soon as the phone is unlocked ([worthTelling]).
     */
    private fun isHeld(why: WindowHold?): Boolean {
        if (why == null) return false
        if (why != heldFor) com.reau.app.data.RideDiagnostics.log("wifi", DashWindowLines.held(why))
        heldFor = why
        windowUp.tell(why == WindowHold.LOCKED && worthTelling())
        return true
    }

    /**
     * The window waits for the rider's tap, and he is to be told. One who was told on the lock screen ([isHeld]) goes on being told until a join begins or the request is over,
     * also on a phone whose joins have not been heard yet.
     */
    private fun tapWaited(): Boolean = (windowWaits() || (heldAtFirst && !everConnected && joinsBegun() == 0L && windowOpened())) && worthTelling()

    /**
     * Whether the rider is to be told to tap Connect. With no Wi-Fi list (the phone's location is off) nothing tells a dash that waits for him from one that was switched
     * off: he is told in the first minutes of its absence alone. The window opens all the same as he unlocks the phone.
     */
    private fun worthTelling(): Boolean = !scan.read().isNullOrEmpty() || absence.pauseMs(MonotonicClock.nowMs()) == RECONNECT_DELAY

    /** What a request made now would run into ([WindowTurn]); null when it may go out, and with the radio off, which is for [radioOffNoRequest] to say. */
    private fun windowHold(): WindowHold? {
        if (!wifi.isWifiEnabled) return null
        if (gate.unanswered() && backInFront()) gate.gone()
        val facts = askFacts()
        dashAway.tell(maskSsid(pendingSsid).takeIf { facts.present == false && joinedOnce })
        val why = turn.hold(
            facts, byName = pendingPrefix || firstApprovalDue(), reconnection = everConnected, joining = joiningByItself(), watched = asReconnection(),
        )
        if (heldFor == WindowHold.LOCKED && facts.tappable) riderUnlocked(seen = facts.present == true)
        if (facts.present == false && gate.awayMs() >= DashStuck.GONE_AFTER_MS) forgetRefusals()
        return why
    }

    /**
     * The rider is there at last, and his window is on its way: the projection, if it is in the pause before its next look, takes that look now. With the dash not [seen]
     * only the first unlocking of its absence counts: he may be far from the bike by the next ones, and each would put off the projection's stopping by itself.
     */
    private fun riderUnlocked(seen: Boolean) {
        heldFor = null
        if (!seen && unlockedAt != 0L) return
        unlockedAt = SystemClock.elapsedRealtime()
        DashSighting.sighted()
    }

    /** A dash waited for as away this long was switched off: what it refused before says nothing of it when it is back, as after a request that ended with it gone. */
    private fun forgetRefusals() {
        stuck.failedTry(MonotonicClock.nowMs(), DashStuck.Sighting.GONE)
        PictureCloser.shared.failedTry(DashStuck.Sighting.GONE)
        ladder.reset()
    }

    /** What the phone shows now, for the request about to be decided on Android 10 to 12. */
    private fun askFacts(): AskFacts {
        val present = scan.presence(pendingSsid, pendingPrefix, lostAtUs)
        val tappable = screenUsable()
        val elsewhere = joins.probe.onAnotherWifi(pendingSsid, pendingPrefix)
        return AskFacts(
            seen = if (present == false) emptyList() else scan.accessPoints(pendingSsid),
            present = present,
            tappable = tappable,
            windowOk = tappable && !gate.waiting() && !scan.scanOnItsWay(),
            elsewhere = elsewhere,
            joinBegun = joinsBegun() != 0L,
            nowUs = SystemClock.elapsedRealtime() * MICROS_PER_MILLI,
            scanAwaited = present != true && !elsewhere && scan.scanAwaited(),
            windowCame = joinsHeard() && joinsBegun() == 0L && scan.cameByItself(requestBegunAt),
        )
    }

    /**
     * A reconnection with no request out, and the phone in the middle of joining the dash's Wi-Fi by itself: left alone for as long as under a request
     * ([HoldWhileJoining]), whose own guards are the watches'.
     */
    private fun joiningByItself(): Boolean {
        if (!everConnected || (callbackRegistered && !requestAnswered)) return false
        val now = SystemClock.elapsedRealtime()
        joins.probe.look(pendingSsid, pendingPrefix, now)
        return ownJoin.holds(joins.probe.joining(joined = false, now), now, PhoneLeftNetwork.shared.sinceMs()).holds
    }

    /**
     * The request held: a reconnection stays "under way" ([reconnectUnderWay]) and asks as soon as nothing holds it, a first connection as soon as the scan is in. One
     * that waits for the rider says so ([WifiState.untilUnlocked]), and is from there on as a reconnection.
     */
    private fun waitForTheDash() {
        val untilUnlocked = lockedAtFirst()
        if (untilUnlocked) {
            heldAtFirst = true
            absence.lost(MonotonicClock.nowMs())
        }
        _state.value = WifiState(
            status = WifiConnStatus.REQUESTING,
            ssid   = pendingSsid,
            error  = if (everConnected) context.getString(com.reau.app.R.string.dash_err_wifi_lost) else null,
            cause  = "no request for the dash's network for now: ${heldFor?.words}",
            untilUnlocked = untilUnlocked,
        )
        reconnectJob?.cancel()
        val scheduledAt = requests
        reconnectActedMs = MonotonicClock.nowMs()
        reconnectJob = scope.launch {
            do {
                delay(DashJoin.WATCH_PERIOD_MS)
                reconnectActedMs = MonotonicClock.nowMs()
            } while (reconnectDue(wantConnected, scheduledAt, requests) && stillHeld())
            holdOffMs = 0L
            if (reconnectDue(wantConnected, scheduledAt, requests)) requestNetwork()
        }
    }

    /**
     * A first connection held: it ends in an ERROR, counted as a request of its own ([endUnasked]). With the dash there and only the window waited
     * for ([WindowGate]) it says so, and the projection comes back in seconds rather than at the pace of a dash that is away.
     */
    private fun endNotAsked(why: WindowHold) {
        requests++
        val there = why != WindowHold.DASH_AWAY
        val refusal = when {
            there -> Refusal.SEEN_NOT_JOINED
            joinedOnce -> Refusal.GONE_AFTER_JOIN
            else -> Refusal.NOT_FOUND
        }
        _state.value = WifiState(
            status = WifiConnStatus.ERROR,
            ssid   = pendingSsid,
            error  = refusal.message(pendingSsid).let { (text, name) -> context.getString(text, name) },
            dashVisible = there,
            cause  = "request #$requests is not made, only counted: ${why.words}",
            request = requests,
        )
        wantConnected = false
    }

    /**
     * A dash that went quiet is given time to restart itself ([QuietGrace]): no request for its Wi-Fi, so no association, until the wait is over. Held, the request is made when
     * it ends; the first one after it says so in the ride log. True when this request is held.
     */
    private fun heldForQuietDash(): Boolean {
        val remaining = QuietGrace.shared.remainingMs()
        if (remaining <= 0L) return false
        com.reau.app.data.RideDiagnostics.log("wifi", QuietGrace.heldLine("the request for the dash's network", remaining))
        holdUntilTheWaitEnds()
        return true
    }

    /**
     * The request for the dash's network is made when the wait ends, by this job and by no other: it looks at the wait every [QuietGrace.POLL_MS] (so that a wait that ends early is
     * noticed within that), and keeps the reconnection "under way" ([reconnectUnderWay]) all the while, which is what makes the projection's own retry join it when it falls due instead
     * of connecting anew on top of it (two requests, and [everConnected] back to false).
     */
    private fun holdUntilTheWaitEnds() {
        reconnectJob?.cancel()
        val scheduledAt = requests
        reconnectActedMs = MonotonicClock.nowMs()
        reconnectJob = scope.launch {
            while (QuietGrace.shared.remainingMs() > 0L) {
                delay(minOf(QuietGrace.shared.remainingMs(), QuietGrace.POLL_MS))
                reconnectActedMs = MonotonicClock.nowMs()
            }
            holdOffMs = 0L
            if (reconnectDue(wantConnected, scheduledAt, requests)) requestNetwork()
        }
    }

    /**
     * The dash went quiet and the app is to stay out of its way ([QuietGrace]): the request for its network that Android may still be answering is let go (Android has nothing of the
     * app's to join the dash with), the state says the reconnection is under way, and the request is made when the wait ends ([holdUntilTheWaitEnds]). The phone's own auto-join suggestion
     * is taken away for the wait by the caller ([DashWifiSuggestions.hold]).
     */
    fun stepAsideForQuietDash() {
        synchronized(requestLock) {
            if (!wantConnected) return
            com.reau.app.data.RideDiagnostics.log("wifi", "dash quiet: the request for the dash's network is let go for the wait, and made again when it ends")
            release()
            requestAnswered = false
            _state.value = WifiState(
                status = WifiConnStatus.REQUESTING,
                ssid = pendingSsid,
                error = context.getString(com.reau.app.R.string.dash_err_wifi_lost),
                cause  = "dash quiet: the app stays out of the dash's way, the request is made again when the wait ends",
            )
            holdUntilTheWaitEnds()
        }
    }

    /**
     * The phone's Wi-Fi radio is off: Android cannot grant the request, which would only wait out its timeout, and the reconnection loop would repeat it. Nothing
     * is asked, and the loop ends here; the projection asks anew (a fresh [connect]) when the radio is on, which is why [everConnected] goes back to false: the
     * reconnection is not "under way" any more for [reconnectUnderWay].
     *
     * Whoever waits here, for a first connection or for the dash to come back, waits for an answer to this request, and none would ever come ([endUnasked]). Nor is
     * there a window to unlock the phone for: the rider who was told of one ([heldForTheWindow]) is told no more.
     */
    private fun radioOffNoRequest() {
        endUnasked()
        everConnected = false
        windowUp.tell(false)
        com.reau.app.data.RideDiagnostics.log("wifi", "the phone's Wi-Fi is off: no request for the dash's network, it is asked for again when the radio is on")
    }

    /**
     * The radio went off between the projection's own check and the manager's: unsaid, the screen stayed on "Connecting" until Desligar and Ligar. The
     * attempt ends in an ERROR, counted as a request of its own: in the same words as the one before, the state would be no change and nobody would hear.
     */
    private fun endUnasked() {
        requests++
        _state.value = WifiState(
            status = WifiConnStatus.ERROR,
            ssid   = pendingSsid,
            error  = context.getString(com.reau.app.R.string.notif_text_wifi_off),
            cause  = "the phone's Wi-Fi is off: no request for the dash's network",
            request = requests,
        )
    }

    /**
     * Some OEM builds (seen on Android 11) suppress the WifiNetworkSpecifier system dialog
     * entirely when the phone is ALREADY joined to the exact network being requested —
     * requestNetwork() then just times out instead of returning it. Reusing an already-
     * connected match sidesteps that: no new dialog, no request, straight to CONNECTED. False when there is none.
     */
    private fun useAlreadyConnectedNetwork(): Boolean {
        val (activeNetwork, activeSsid) = findAlreadyConnectedDashNetwork() ?: return false
        if (!joinedWifi.usable(activeNetwork)) {
            com.reau.app.data.RideDiagnostics.warn("wifi", JoinedNetwork.deadLine(activeNetwork, "when it was found"))
            return false
        }
        network = activeNetwork
        // The watcher first: it hears of the network's loss from here on. A network that went before it was registered is told by the check
        // right after, and one that goes in the next moments by [verifyJoinedLater] (31/10/2026: a network of 47 ms of life was taken as
        // connected for good, and no loss was ever heard of).
        watchJoined(activeNetwork)
        if (!joinedWifi.usable(activeNetwork)) {
            dropWatcher()
            network = null
            com.reau.app.data.RideDiagnostics.warn("wifi", JoinedNetwork.deadLine(activeNetwork, "while it was being taken"))
            return false
        }
        resolvedSsid = activeSsid
        requestAnswered = true
        TimeToPicture.marks.networkUp(MonotonicClock.nowMs())
        joinedByPhone = true
        tellTheDashIsUp(asked = false)
        lostAtUs = 0L
        absence.back()
        holdOffMs = 0L
        clearStuck()
        everConnected = true
        joinedOnce = true
        quickRefusals = 0
        // Not remembered as approved: a network the phone joined by itself (a suggestion, a saved one) says nothing
        // about the dialog of a request for it.
        Log.i(TAG, "Using already-connected matching WiFi '${maskSsid(activeSsid)}'")
        val caps = cm.getNetworkCapabilities(activeNetwork)
        entryIdOf(caps)?.let { JoinedConfigIds.shared.note(it) } // the entry the phone's own join used, for the judgement of the next ones
        com.reau.app.data.RideDiagnostics.log(
            "wifi", "using already-connected WiFi '${maskSsid(activeSsid)}' (network $activeNetwork, ${networkOwner(caps)})",
        )
        noteNetwork(caps)
        onSsidResolved?.invoke(activeSsid)
        _state.value = WifiState(status = WifiConnStatus.CONNECTED, ssid = activeSsid)
        // As for a network the request got: a dash dropped and waiting out its retry is tried now (ride of 24/11/2026, 21:01: the network the
        // phone joined by itself was taken and the projection, never told, sat out its minute; the image came back 102.9 s after the dash was on).
        com.reau.app.service.SystemEvents.log(com.reau.app.service.SystemEvents.bikeNetwork(true))
        onNetworkAvailable?.invoke()
        verifyJoinedLater(activeNetwork)
        return true
    }

    /** The dash's network is here, by REau's request ([asked]) or the phone's own join: nothing of Android 10 to 12's waits or notices is left. */
    private fun tellTheDashIsUp(asked: Boolean) {
        if (windowRules) pin.connected(asked, SystemClock.elapsedRealtime() * MICROS_PER_MILLI) { scan.accessPoints(pendingSsid) }
        gate.up()
        heldFor = null
        PictureCloser.shared.joined()
        unlockedAt = 0L
        windowUp.tell(false)
        dashAway.tell(null)
    }

    /** A moment after [joined] was taken, sees that Android still has it; if not, it is a loss like any other ([bikeLost]). */
    private fun verifyJoinedLater(joined: Network) {
        scope.launch {
            delay(JoinedNetwork.CHECK_AFTER_MS)
            if (wantConnected && network == joined && !joinedWifi.usable(joined)) {
                com.reau.app.data.RideDiagnostics.warn("wifi", JoinedNetwork.deadLine(joined, "${JoinedNetwork.CHECK_AFTER_MS} ms after it was taken"))
                bikeLost(joined)
            }
        }
    }

    /**
     * The request [dead] ended "unavailable" in a first connection while the phone already has the dash's network up (it joined by itself: a
     * suggestion or a saved network): that network is taken, by [useAlreadyConnectedNetwork] as any other the phone joined by itself, instead of
     * declaring a refusal (ride of 19/11/2026, 01:26: "the dash is stuck" 1.8 s into a join that had worked). One step under [requestLock]:
     * nothing is taken for a manager switched off, or whose request is no longer [dead] (a newer one is out). The request that ended is let
     * go for good, so none is left open (Android has already dropped it; the call only makes sure) and the only callback left is the watcher
     * of the network taken. The answer is [JoinRules.Adoption]: ADOPTED; STALE (switched off, or a newer request is out: nothing is touched, one line is logged
     * and the caller does nothing more); GONE (the network went in between): the caller gives the refusal it always gave.
     * A socket that Android then refuses (EPERM) goes the way it always went: [bindResult].
     */
    private fun adoptTheNetworkThePhoneJoined(dead: ConnectivityManager.NetworkCallback, tookMs: Long, quickInARow: Int): JoinRules.Adoption {
        synchronized(requestLock) {
            val outcome = JoinRules.adoption(wantConnected, requestIsCurrent = networkCallback === dead) {
                runCatching { cm.unregisterNetworkCallback(dead) }
                callbackRegistered = false
                networkCallback = null
                val line = "unavailable after ${tookMs}ms (initial connect) — " +
                    "dash network already up (joined by the phone itself): adopting it instead of a refusal; " +
                    "quick=$quickInARow joined=$joinedOnce firstApproval=$requestFirstApproval approvedBefore=${approvedBefore()}; ${lastScanEvidence()}"
                Log.i(TAG, "WiFi unavailable (${tookMs}ms) — the dash's network is already up: adopting it")
                com.reau.app.data.RideDiagnostics.log("wifi", line)
                useAlreadyConnectedNetwork()
            }
            when (outcome) {
                JoinRules.Adoption.ADOPTED -> Unit
                JoinRules.Adoption.STALE -> com.reau.app.data.RideDiagnostics.log(
                    "wifi", "unavailable of a request that is no longer the one in force (switched off or a newer one is out): nothing adopted or given up",
                )
                JoinRules.Adoption.GONE -> com.reau.app.data.RideDiagnostics.warn(
                    "wifi", "the dash network that was up went before it could be adopted: the refusal stands as it always did",
                )
            }
            return outcome
        }
    }

    @Suppress("TooGenericExceptionCaught") // a failed request is logged and shown as the ERROR state
    private fun askForTheNetwork() {
        // Read before the request out is let go: right after that the system's Wi-Fi is slow to answer ([logRequestContext]).
        val address = if (windowRules) chooseAddress() else null
        release()
        requestAnswered = false
        requests++
        joinsAtRequest = JoinTries.shared.totalStarted()
        requestJoins = RequestJoins(JoinTries.shared::totalStarted)
        frontAtRequest = FrontNow.resumes
        requestBegunAt = SystemClock.elapsedRealtime()
        requestStartMs = MonotonicClock.nowMs()
        TimeToPicture.marks.requested(requestStartMs)
        reconnectActedMs = requestStartMs
        val timeout = chooseTimeout()
        requestWaitMs = timeout
        Log.i(TAG, "Requesting WiFi: '${maskSsid(pendingSsid)}' " +
            "(${if (pendingPrefix) "prefix" else "exact"}, password=${if (pendingPassword.isBlank()) "none" else "set"}, timeout=${timeout}ms" +
            "${if (requestFirstApproval) ", first approval" else ""})")
        logRequestContext(timeout)
        _state.value = WifiState(status = WifiConnStatus.REQUESTING, ssid = pendingSsid)

        if (useAlreadyConnectedNetwork() || heldBehindTheLock(address)) return

        val request = dashNetworkRequest(address) ?: return
        if (windowRules) {
            com.reau.app.data.RideDiagnostics.log("wifi", DashWindowLines.request(requests, address != null, pin.outSilent, timeout))
        }

        // Android 12+: FLAG_INCLUDE_LOCATION_INFO, so the joined network's name is not redacted.
        val cb = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) BikeCallback(DashName.callbackFlags()) else BikeCallback()

        networkCallback = cb
        // Set before the request: its callback can end (onUnavailable) before this thread gets to write it after.
        callbackRegistered = true
        try {
            cm.requestNetwork(request, cb, timeout)
            startAndroid11SsidPolling()
            watchForTheDash(requests)
            watchTheWindow(requests)
            if (!pin.approved(pin.out)) keepWindowLeft(true)
        } catch (e: Exception) {
            callbackRegistered = false
            Log.e(TAG, "requestNetwork threw: ${e.message}", e)
            com.reau.app.data.RideDiagnostics.error("wifi", "requestNetwork threw: ${e.javaClass.simpleName}: ${e.message}")
            _state.value = WifiState(
                status = WifiConnStatus.ERROR,
                ssid   = pendingSsid,
                error  = "${e.javaClass.simpleName}: ${e.message}",
                request = requests,
            )
        }
    }

    /** The address the request about to go out names on Android 10 to 12; null for the name alone. */
    private fun chooseAddress(): String? {
        val facts = askFacts()
        requestTappable = facts.tappable
        heldFor = null
        return turn.goes(facts, byName = pendingPrefix || firstApprovalDue())
    }

    /**
     * While request [request] is out on Android 10 to 12, and from [DashWindow.NOTICE_AFTER_MS] on: the rider is told when to tap Connect
     * ([windowWaits]), a dash that the phone has joined by itself meanwhile is taken, however long the request may still wait for the tap, a window that
     * is gone with nobody's answer ([windowGone]) is asked for anew, and one whose dash was switched off is let go.
     */
    private fun watchTheWindow(request: Int) {
        if (!windowRules) return
        if (pin.outSilent) return windowUp.tell(false)
        val joined = HoldWhileJoining()
        // The watch goes on through the pause and the hold that may follow the request: the state stays "requesting" and its number does not change.
        val out = { callbackRegistered && !requestAnswered }
        scope.launch {
            delay(if (pin.outScans) DashWindow.NOTICE_AFTER_SCAN_MS else DashWindow.NOTICE_AFTER_MS)
            while (stillRequesting(request)) {
                if (heldFor != null && !out()) return@launch // a hold tells the rider by itself, and looks at the phone's own join ([isHeld], [stillHeld])
                if (windowGone()) {
                    delay(DashWindow.BACK_FOR_MS)
                    if (askForTheWindowAgain(request)) return@launch
                }
                val inVain = windowInVain(request, joined)
                if (inVain != null) {
                    com.reau.app.data.RideDiagnostics.log("wifi", inVain)
                    return@launch requestNetwork()
                }
                val waits = out() && tapWaited()
                windowUp.tell(waits)
                // Android may have ended it meanwhile, on its own thread, after that end said there is no window.
                if (waits && !out()) windowUp.tell(false)
                lookUnderTheWindow()
                delay(DashWindow.NOTICE_AFTER_MS)
            }
        }
    }

    /**
     * The window of the request out was tapped for a dash that had just gone: the rider is there, no join has begun and Android looks for it no more. It tries that address
     * for two minutes; REau looks meanwhile, to ask for the dash where it is by then ([WindowTurn.outdated]).
     */
    private fun lookUnderTheWindow() {
        if (!windowIsUp() || !screenUsable()) return
        val old = SystemClock.elapsedRealtime() - requestBegunAt > DashWindow.SCANS_STOP_MS
        if (old && !androidLooks()) scan.askForScan(DashWindow.scanEveryMs(awayMs = 0L))
    }

    /** Android has looked for the dash by itself of late, as it does under a window that waits for the tap ([DashWindow.SCANS_STOP_MS]). */
    private fun androidLooks(): Boolean = scan.cameByItself(SystemClock.elapsedRealtime() - DashWindow.SCANS_STOP_MS)

    /** A request is out under Android's window, with nobody's answer yet ([windowWaits]). */
    private fun windowIsUp(): Boolean = callbackRegistered && !requestAnswered && windowWaits()

    /** The same, but REau is in front: the window was left, or closed as Android's word that REau gave up is, and Android shows it again only to a new request. */
    private fun windowGone(): Boolean = windowIsUp() && backInFront()

    /** Why there is nothing more to wait for under the window of request [request], in the log's words; null when there is. A first approval is waited for as it always was. */
    private fun windowInVain(request: Int, joined: HoldWhileJoining): String? = when {
        joinedByItself(joined) -> DashWindowLines.joinedByItself(request)
        !requestFirstApproval && windowIsUp() && turn.deserted(askFacts()) -> DashWindowLines.deserted(request)
        else -> null
    }

    /** REau has got to the front since the last request was made, and the rider is there. */
    private fun backInFront(): Boolean = FrontNow.cameBack(frontAtRequest) && screenUsable()

    /** Asks anew for the window of request [request] if it is still gone, and says whether it did. Let go with no window up, that request leaves nothing behind. */
    private fun askForTheWindowAgain(request: Int): Boolean = synchronized(requestLock) {
        val due = stillRequesting(request) && windowGone()
        if (due) {
            com.reau.app.data.RideDiagnostics.log("wifi", DashWindowLines.askedAgain(request))
            release()
            gate.gone()
            requestNetwork()
        }
        due
    }

    /** The dash's Wi-Fi has been up, with an address of its own, for longer than a request that it answers takes to say so ([hold]): the phone joined it by itself. */
    private fun joinedByItself(hold: HoldWhileJoining): Boolean {
        val up = findAlreadyConnectedDashNetwork()?.let { (joined, _) -> hasLocalAddress(joined) } == true
        return !hold.holds(up, SystemClock.elapsedRealtime()).holds && up
    }

    /** On Android 10 to 12: the window of the request out is up and nobody has tapped it, on a phone whose joins are heard. */
    private fun windowWaits(): Boolean {
        val untapped = joinsHeard() && joinsBegun() == 0L
        return untapped && windowOpened()
    }

    /** The request out has had Android's window up, tapped or not: once it is over, or let go, Android's word may be in the window's place. */
    private fun windowOpened(): Boolean = !pin.outSilent && windowShown()

    /** The joins that began under the request out, as the rider's tap makes one begin ([RequestJoins]). */
    private fun joinsBegun(): Long = requestJoins.begun { joins.probe.whose(pendingSsid, pendingPrefix) }

    private fun joinsHeard(): Boolean = runCatching { joinMemory?.joinsHeard == true }.getOrDefault(false)

    /**
     * Android's window is up for the request out: always on Android 10 and by the name alone; by an address on 11 and 12, once Android scans for it
     * (one it had approved is joined with no scan and no window).
     */
    private fun windowShown(): Boolean = Build.VERSION.SDK_INT == DashWindow.ALWAYS_SHOWN_SDK || pin.out == null ||
        newestStamp(scan.read().orEmpty()) > requestBegunAt * MICROS_PER_MILLI

    /**
     * While request [request] goes unanswered with the dash not in the scan, looks at the scan every [DashJoin.WATCH_PERIOD_MS] and puts
     * the request out again once the dash shows up (the rule is [DashJoin.refileOnSighting]). The loop ends by itself when
     * another request goes out, the request is answered, or the rider switches off.
     */
    private fun watchForTheDash(request: Int) {
        if (everConnected || requestFirstApproval) return
        // Already in the scan when the request went out: the system should join in a few seconds, and if it has not in
        // [DashJoin.REFILE_SIGHTED_MS] the request is put out again (a request left 30 s was followed by one that joined in 5.4 s).
        val seenAtRequest = seenInLastScan(pendingSsid, pendingPrefix)
        val begun = SystemClock.elapsedRealtime()
        val hold = joins.hold()
        scope.launch {
            while (stillRequesting(request)) {
                joins.tick()
                val waited = SystemClock.elapsedRealtime() - begun
                if (!stillRequesting(request)) return@launch
                val seenNow = seenInLastScan(pendingSsid, pendingPrefix)
                val sighted = !seenAtRequest && DashJoin.refileOnSighting(requestFirstApproval, everConnected, false, seenNow, waited)
                val slow = DashJoin.refileSightedAndSlow(requestFirstApproval, everConnected, seenAtRequest, waited, sightedRefiles)
                if (sighted || slow) {
                    if (hold.holds(request)) continue
                    // The watch ends here for good: a join that begins after this is the rider's tap, and must not be cut short.
                    if (leftForTheWindow()) return@launch leaveForTheRider(waited, request)
                    if (slow) sightedRefiles++
                    com.reau.app.data.RideDiagnostics.log("wifi", "the dash ${refileWhy(slow)} $waited ms into request #$request: asking again")
                    requestNetwork()
                    return@launch
                }
            }
        }
    }

    /** [DashStuck.windowMayBeUp] for the request out; what cannot be read says no window, and the request is put out again as before. */
    private fun windowMayBeUp(): Boolean {
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return DashStuck.windowMayBeUp(
            joinsHeard = runCatching { joinMemory?.joinsHeard == true }.getOrDefault(false),
            joinsBegun = joinsBegun(),
            screenOn = power?.isInteractive == true,
            locked = keyguard?.isKeyguardLocked != false,
        )
    }

    /**
     * From here on the request is the rider's to answer, for as long as [DashWindow.TAP_WAIT_MS]. It is put out again only for a dash that is at another
     * address by now, which its window does not show, and only while nobody has tapped Connect. After a loss that is for the watch over it ([watchAfterLoss]).
     */
    private suspend fun leaveForTheRider(waitedMs: Long, request: Int) {
        com.reau.app.data.RideDiagnostics.log(
            "wifi", "no join begun $waitedMs ms into request #$request: Android's window may be up, leaving it to be answered",
        )
        while (stillRequesting(request)) {
            // Looked at like any other join, or a tap whose join fails with nobody looking is not known for one by the end of the request ([noteTap]).
            repeat((DashWindow.NOTICE_AFTER_MS / DashJoin.WATCH_PERIOD_MS).toInt()) { joins.tick() }
            if (windowIsUp() && turn.outdated(askFacts(), byName = pendingPrefix)) return askElsewhere(request)
        }
    }

    private fun askElsewhere(request: Int): Unit = synchronized(requestLock) {
        if (stillRequesting(request) && windowIsUp()) {
            com.reau.app.data.RideDiagnostics.log("wifi", DashWindowLines.elsewhere(request))
            requestNetwork()
        }
    }

    /** The request numbered [request] is the one out, the rider still wants the dash and the system has not answered it. */
    private fun stillRequesting(request: Int) = requests == request && wantConnected && _state.value.status == WifiConnStatus.REQUESTING

    private fun refileWhy(slow: Boolean) = if (slow) "was in the scan when it went out and has not joined" else "showed up in the scan"

    /**
     * The watches' look at the phone's own join of the dash's Wi-Fi ([AssociationProbe]), one for the manager: [tick] is the wait between two
     * looks at the scan, ending in a look at the join, and [hold] the guard of a watch over a request ([JoinHold]), which leaves the request
     * alone when the dash's network is up already or being joined.
     */
    private inner class Joins {
        val probe = AssociationProbe(wifi, scan)

        suspend fun tick() {
            delay(DashJoin.WATCH_PERIOD_MS)
            probe.look(pendingSsid, pendingPrefix, SystemClock.elapsedRealtime())
        }

        fun hold() = JoinHold(
            joined = { findAlreadyConnectedDashNetwork() != null }, probe = probe,
            say = { com.reau.app.data.RideDiagnostics.log("wifi", it) }, maskedSsid = { maskSsid(pendingSsid) },
        )
    }

    private fun scheduleReconnect() {
        reconnectJob?.cancel()
        val scheduledAt = requests
        val pause = currentPauseMs(MonotonicClock.nowMs())
        if (absence.backoffStarted(MonotonicClock.nowMs())) {
            val minutes = ReconnectPace.BACKOFF_AFTER_MS / 60_000
            val cycle = (RECONNECT_TIMEOUT + pause) / 1_000
            com.reau.app.data.RideDiagnostics.log(
                "wifi", "the dash has been away for $minutes min: a request every $cycle s from now; a sighting in the scan brings it back at once",
            )
        }
        reconnectJob = scope.launch {
            // Cut short by the phone's Wi-Fi coming on again: the radio, not the dash, ended the last request, and there is nothing to wait for.
            WifiRadio.pause(pause)
            // The back off of a refused network is one pause (BindRefusals): the next one, if the request ends unanswered, is the usual one.
            holdOffMs = 0L
            if (reconnectDue(wantConnected, scheduledAt, requests)) requestNetwork()
        }
    }

    /**
     * Log only, for a request the system's dialog leaves "searching": which request this is and how long REau has been at
     * it, how long since the last one was let go unanswered, whether the screen is on and unlocked (the system's dialog
     * needs it) and what the scan says of the dash, with the age of that sighting.
     *
     * What the line needs from the system (the power and keyguard managers, the Wi-Fi list, the keystore of the join memory) is read on the
     * scope, not here: this runs under [requestLock] before the request goes out, and those calls wait for the system service. The Wi-Fi list
     * did, 3.3 s, while the system's Wi-Fi was busy dropping the request let go a moment before (ride of 25/11/2026, 10:46:07 to 10:46:10: "5 ms
     * after the last was let go" for a request that went out 3.3 s after it was decided; 1.1 s at 10:18:32 and 0.95 s at 20:11:43). A line that is only read
     * by the rider's reader must never hold the request (changed 26/11/2026). The line says when its reading was slow.
     */
    private fun logRequestContext(timeout: Int) {
        if (firstRequestMs == 0L) firstRequestMs = requestStartMs
        val now = SystemClock.elapsedRealtime()
        val sinceFirst = (MonotonicClock.nowMs() - firstRequestMs) / 1_000
        val gap = if (releasedUnansweredMs == 0L) "first" else "${now - releasedUnansweredMs} ms after the last was let go unanswered"
        val head = "requestNetwork '${maskSsid(pendingSsid)}' everConnected=$everConnected timeout=${timeout}ms; " +
            "request #$requests (${sinceFirst}s since the first, $gap), "
        scope.launch { runCatching { logRequestContextLine(head) } }
    }

    /** The second half of [logRequestContext]'s line, read from the system (see there), and the line. */
    @SuppressLint("MissingPermission")
    private fun logRequestContextLine(head: String) {
        val readAt = SystemClock.elapsedRealtime()
        val tail = "screen ${screenWords()}, ${lastScanEvidence()}, approvedBefore=${approvedBefore()}"
        val tookMs = SystemClock.elapsedRealtime() - readAt
        val line = head + tail + if (tookMs >= SLOW_CONTEXT_READ_MS) "; reading this took $tookMs ms" else ""
        Log.i(TAG, line)
        com.reau.app.data.RideDiagnostics.log("wifi", line)
    }

    /** Log only: `interactive=true locked=false`, the screen's state as the system's join dialog needs it (on and unlocked). */
    private fun screenWords(): String = screenWordsOf(context)

    /** Log only: what the last Wi-Fi scan says of the dash, and how old that sighting is. */
    private fun lastScanEvidence(): String = scan.evidence(pendingSsid, pendingPrefix, network).also { DashHeard.box?.event(it) }

    /** How long the request about to go out waits: more for a network the rider has not approved yet (DashJoin) and, on Android 10 to 12, for a window ([WindowTurn.waitMs]). */
    private fun chooseTimeout(): Int {
        requestFirstApproval = firstApprovalDue()
        requestTimeoutMs = timeoutForAttempt(everConnected)
        if (requestFirstApproval || !windowRules) return timeoutForAttempt(everConnected, requestFirstApproval)
        return turn.waitMs(requestTimeoutMs, heard = joinsHeard()).also { requestTimeoutMs = minOf(it, CONNECT_TIMEOUT) }
    }

    private fun screenOn(): Boolean = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive == true

    /** What cannot be read counts as locked. */
    private fun locked(): Boolean = (context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked != false

    private fun screenUsable(): Boolean = screenOn() && !locked()

    /**
     * Android 10 to 12: a request that ended with its window closed or unanswered before the rider starts a wait ([WindowGate]); not one that opens no
     * window, one that the radio going off ended, nor a first approval, which is asked for as it always was. One that ended with nobody there, or in
     * the middle of the join that a late tap began, is only kept as a window left behind. Whether the request ended under its window with no tap, seen or
     * not: the dash was not even tried, so it is no refusal of the dash's.
     */
    private fun noteWindowEnd(tookMs: Long): Boolean {
        if (!windowRules) return false
        val waited = windowWaits()
        windowUp.tell(false)
        val mayTell = !pin.outSilent && !requestFirstApproval && wifi.isWifiEnabled
        val end = if (mayTell) windowEnd(tookMs) else null
        if (end != null) {
            com.reau.app.data.RideDiagnostics.log("wifi", DashWindowLines.ended(requests, end, tookMs, gate.ended(end)))
        } else if (windowOpened()) {
            gate.leftUp()
        }
        return waited || end != null
    }

    /** The request out is over with no answer, and a join began under it: what that says of a tap on Connect ([AccessPointPin.noteTap]). */
    private fun noteTap() {
        if (!windowRules || joinsBegun() == 0L) return
        requestJoins.over()
        pin.noteTap(joins.probe.joiningAt(SystemClock.elapsedRealtime()))
    }

    /**
     * The request out is over: what that leaves of its window ([LeftWindow.over]). The window is in front with the phone in use and REau's screen not over it;
     * REau's may be there only from this very moment, with the window closed by that end. [byAndroid]: it was not REau that let it go. Once for a request, before
     * the address of the next one is chosen.
     */
    private fun windowOver(byAndroid: Boolean = false) {
        if (!windowRules || windowJudged == requests) return
        windowJudged = requests // also with no window: let go once the next address is chosen, it would be taken for a request of that one
        if (!windowOpened()) return
        val usable = screenUsable()
        val covered = usable && FrontNow.frontMs >= DashWindow.BACK_FOR_MS
        gate.left.over(tapped(gaveUp = byAndroid && !usable && endedEarly()), seen = usable && !covered, covered = covered)
    }

    /**
     * Whether the rider tapped Connect in the window of the request that is over; null when nothing says: on a phone whose joins are not heard, or with Android looking for
     * the dash no more, as after a tap for one that has gone, which begins no join. A join under it was that tap, and so was one that Android [gaveUp]: with the phone
     * locked nobody was there to close the window, and nothing else ends such a request early.
     */
    private fun tapped(gaveUp: Boolean): Boolean? = when {
        pin.outScans && pin.approved(pin.out) -> false // Android 10 closes that one with nobody's help
        gaveUp || joinsBegun() > 0L -> true
        else -> if (joinsHeard() && androidLooks()) false else null
    }

    /** Android ended the request out before its time, with the radio on, and its address is not one that is joined with no window. */
    private fun endedEarly(): Boolean =
        DashWindow.cutShort(MonotonicClock.nowMs() - requestStartMs, requestWaitMs) && wifi.isWifiEnabled && !pin.approved(pin.out)

    private fun windowEnd(tookMs: Long): WindowEnd? {
        val shown = windowShown()
        return DashWindow.end(
            tookMs, requestWaitMs, joinsHeard = joinsHeard(),
            joinsBegun = joinsBegun(), tappable = requestTappable && screenUsable(), surelyShown = shown,
            noneCame = !shown && !scan.read().isNullOrEmpty(),
        )
    }

    /** A request made now is the first for a network the rider has not approved: the system's dialog is expected, and the rider is there for it. */
    private fun firstApprovalDue(): Boolean = !everConnected && needsApproval()

    /** The network asked for is not one the rider let REau join before. */
    private fun needsApproval(): Boolean = runCatching {
        DashJoin.needsApproval(joinMemory?.joinedSsid, pendingSsid, pendingPrefix)
    }.getOrDefault(false)

    /** Log only: whether the system had already been told to let REau join this network ("unknown" without a memory). */
    private fun approvedBefore(): String = if (joinMemory == null) "unknown" else (!needsApproval()).toString()

    /**
     * The request out ended for the rider's side, not the dash's: the phone's Wi-Fi is off, the phone never tried to join ([neverBeganToJoin]), or
     * [JoinRules.awaitingApproval] (a memory that cannot be read has no network joined). Such an end is no refusal of the dash's.
     */
    private fun awaitsRider(): Boolean {
        if (!wifi.isWifiEnabled || neverBeganToJoin()) return true
        val approved = runCatching { JoinRules.amongJoined(joinMemory?.joinedSsids, pendingSsid, pendingPrefix) }.getOrDefault(false)
        return awaitingApproval(requestFirstApproval, joinedOnce, approved)
    }

    /** [DashStuck.neverBeganToJoin] for the request out; a memory or a Wi-Fi that cannot be read says the dash was tried. */
    @Suppress("DEPRECATION") // connectionInfo: the only way to ask the supplicant's state without a callback
    private fun neverBeganToJoin(): Boolean = DashStuck.neverBeganToJoin(
        heard = runCatching { joinMemory?.joinsHeard == true }.getOrDefault(false),
        began = JoinTries.shared.totalStarted() - joinsAtRequest,
        onAnotherWifi = runCatching { wifi.connectionInfo.supplicantState.name == "COMPLETED" }.getOrDefault(true),
    )

    /** A request connected and a join of the phone's Wi-Fi was heard under it: kept ([JoinMemory.joinsHeard]). */
    private fun noteJoinsAreHeard() {
        if (JoinTries.shared.totalStarted() == joinsAtRequest) return
        runCatching { if (joinMemory?.joinsHeard == false) joinMemory.joinsHeard = true }
    }

    /** The network was joined: remembered, so that the next request for it waits as usual (a keystore failure costs nothing). */
    private fun rememberJoined(name: String) {
        val memory = joinMemory ?: return
        if (!DashJoin.worthKeeping(name, pendingSsid, pendingPrefix)) return
        runCatching { if (memory.joinedSsid != name) memory.joinedSsid = name }
            .onFailure { com.reau.app.data.RideDiagnostics.warn("wifi", "could not remember the joined network: ${it.javaClass.simpleName}") }
    }

    private fun release() {
        if (callbackRegistered && !requestAnswered) windowOver()
        if (networkCallback != null) {
            val status = _state.value.status
            com.reau.app.data.RideDiagnostics.log(
                "wifi", releaseLine(requests, MonotonicClock.nowMs() - requestStartMs, status, requestAnswered),
            )
            // A request let go while the system had not answered it: the next one starts the system's dialog over.
            if (!requestAnswered) releasedUnansweredMs = SystemClock.elapsedRealtime()
        }
        if (callbackRegistered) networkCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callbackRegistered = false
        networkCallback = null
        pendingKeeper?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        pendingKeeper = null
        if (network != null) pin.lost(SystemClock.elapsedRealtime() * MICROS_PER_MILLI)
        network = null
    }

    // ── Android <12 SSID-redaction fallback ─────────────────────────────────
    // On some Android 11 / early-12 OEM builds, NetworkCallback.onCapabilitiesChanged never
    // delivers a readable WifiInfo.transportInfo for a WifiNetworkSpecifier-requested network —
    // the connection itself succeeds (onAvailable fires) but the SSID we need for the K1G
    // handshake never resolves (seen on real Android 11
    // hardware). Below API 31 (S), poll the legacy WifiManager.connectionInfo (deprecated but
    // still populated) a few times as a fallback; API 31+ already gets the SSID reliably via
    // onCapabilitiesChanged and doesn't need this.

    private fun startAndroid11SsidPolling() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) return
        val request = requests
        scope.launch {
            delay(5_000)
            repeat(6) {
                // Not for a request that was let go, nor after the rider switched off: it would put CONNECTED back on a disconnected manager.
                if (!wantConnected || requests != request) return@launch
                if (_state.value.status == WifiConnStatus.CONNECTED && resolvedSsid != null) return@launch
                findAlreadyConnectedDashNetwork()?.let { (activeNetwork, activeSsid) ->
                    waitForLocalAddress(activeNetwork)
                    // Everything may have changed during the wait: switched off, another request, or the callback answered.
                    if (!wantConnected || requests != request) return@launch
                    if (_state.value.status == WifiConnStatus.CONNECTED && resolvedSsid != null) return@launch
                    network = activeNetwork
                    resolvedSsid = activeSsid
                    requestAnswered = true
                    Log.i(TAG, "Android 11 SSID fallback resolved '${maskSsid(activeSsid)}'")
                    com.reau.app.data.RideDiagnostics.log("wifi", "Android 11 SSID fallback resolved '${maskSsid(activeSsid)}'")
                    onSsidResolved?.invoke(activeSsid)
                    tellTheDashIsUp(asked = false)
                    _state.value = WifiState(status = WifiConnStatus.CONNECTED, ssid = activeSsid)
                    return@launch takeWhatNobodyAnswered(request)
                }
                delay(2_000)
            }
        }
    }

    /**
     * The network just taken either answers request [request], which then says so moments after it has its address, or was joined by the phone itself while Android's
     * window waits for the rider ([joinedByItself]). That one is taken anew as any the phone joined ([useAlreadyConnectedNetwork]): the request let go, the network's
     * loss watched for, the projection told. One still being given its address is left alone: letting the request go would take it down.
     */
    private suspend fun takeWhatNobodyAnswered(request: Int) {
        val out = networkCallback
        val joined = HoldWhileJoining()
        while (wantConnected && requests == request && answeredRequest != request) {
            // The request ended first, and its end took the network the phone joined ([adoptTheNetworkThePhoneJoined]).
            if (networkCallback !== out) return
            if (joinedByItself(joined)) return requestNetwork()
            delay(DashJoin.WATCH_PERIOD_MS)
        }
    }

    /**
     * The phone says it is joined before the network has an address, and a session opened then cannot send. Waits for the address at most
     * [LOCAL_ADDRESS_WAIT_MS]; past that the network is taken as before, for phones that never tell.
     */
    private suspend fun waitForLocalAddress(joined: Network) {
        var waited = 0L
        while (!hasLocalAddress(joined) && waited < LOCAL_ADDRESS_WAIT_MS) {
            delay(LOCAL_ADDRESS_POLL_MS)
            waited += LOCAL_ADDRESS_POLL_MS
        }
        val said = if (hasLocalAddress(joined)) "has its local address after $waited ms" else "shows no local address in $waited ms: taken anyway"
        com.reau.app.data.RideDiagnostics.log("wifi", "the dash's network $said")
    }

    private fun hasLocalAddress(joined: Network): Boolean = runCatching {
        DashWindow.hasLocalAddress(cm.getLinkProperties(joined)?.linkAddresses.orEmpty().map { it.address })
    }.getOrDefault(false)

    /** The currently-associated WiFi network, IF its SSID matches [pendingSsid]/[pendingPrefix] —
     * lets [requestNetwork] reuse a connection the system already made instead of opening a new,
     * possibly-redundant request. */
    private fun findAlreadyConnectedDashNetwork(): Pair<Network, String>? = joinedWifi.find(pendingSsid, pendingPrefix, refusedNetworks::has)

    /** The bike Wi-Fi request's callback; on Android 12+ built with [DashName.callbackFlags] (see the call site). */
    private inner class BikeCallback : ConnectivityManager.NetworkCallback {
        constructor() : super()

        @RequiresApi(Build.VERSION_CODES.S)
        constructor(flags: Int) : super(flags)

        override fun onAvailable(network: Network) {
            // A late callback of a request that was let go (the rider switched off) must not bring the manager back.
            if (!wantConnected) return
            this@DashWifiManager.network = network
            requestAnswered = true
            answeredRequest = requests
            TimeToPicture.marks.networkUp(MonotonicClock.nowMs())
            joinedByPhone = false
            if (windowRules) {
                val after = JoinTries.shared.beganAfter(requestBegunAt)
                com.reau.app.data.RideDiagnostics.log(
                    "wifi", DashWindowLines.joined(requests, pin.out != null, MonotonicClock.nowMs() - requestStartMs, after),
                )
            }
            windowOver()
            tellTheDashIsUp(asked = true)
            lostAtUs = 0L
            absence.back()
            holdOffMs = 0L
            clearStuck()
            unavailableInARow = 0
            val tookMs = MonotonicClock.nowMs() - requestStartMs
            everConnected = true
            joinedOnce = true
            quickRefusals = 0
            reconnectJob?.cancel()
            noteNetwork(cm.getNetworkCapabilities(network))
            // SSID is read in onCapabilitiesChanged (transportInfo isn't populated here
            // yet on Android 13+). Try once anyway, else fall back to the pending value.
            val resolved = joinedWifi.ssidOf(network).takeIf { it.isNotBlank() } ?: pendingSsid
            rememberJoined(resolved)
            noteJoinsAreHeard()
            Log.i(TAG, "WiFi connected ✓  ssid='${maskSsid(resolved)}' network=$network (${tookMs}ms)")
            com.reau.app.data.RideDiagnostics.log(
                "wifi", "connected '${maskSsid(resolved)}' in ${tookMs}ms (network $network, ${networkOwner(cm.getNetworkCapabilities(network))})",
            )
            val nowMs = MonotonicClock.nowMs()
            rejoinLoss?.let { loss ->
                if (SystemRejoin.detected(loss, nowMs, requests, network)) {
                    com.reau.app.data.RideDiagnostics.warn("wifi", SystemRejoin.detectedLine(loss, nowMs, network))
                }
            }
            rejoinLoss = null
            com.reau.app.service.SystemEvents.log(com.reau.app.service.SystemEvents.bikeNetwork(true))
            if (resolved.isNotBlank() && resolved != pendingSsid) onSsidResolved?.invoke(resolved)
            _state.value = WifiState(status = WifiConnStatus.CONNECTED, ssid = resolved)
            onNetworkAvailable?.invoke()
            keepApprovals() // last: the image waits for no keystore
            keepWindowLeft(gate.unanswered())
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (!wantConnected) return
            noteNetwork(caps)
            resolveSsidFrom(network, caps)
            judgeEntry(this, network, caps)
        }

        override fun onUnavailable() {
            // Android has dropped the callback itself, wanted or not. Told late, with another request out or none, it says nothing of what is there now.
            synchronized(requestLock) {
                if (networkCallback !== this) return
                callbackRegistered = false
                if (!wantConnected) return
                // In this step: a request made in between would have its own window and address judged by the end of this one.
                windowOver(byAndroid = true)
                noteTap()
            }
            this@DashWifiManager.network = null
            val tookMs = MonotonicClock.nowMs() - requestStartMs
            val byTheWindow = noteWindowEnd(tookMs)
            var seenNow: Boolean? = null
            val early = earlyInARow(quickRefusals, tookMs, requestTimeoutMs, awaitsRider())
            val outcome = JoinRules.onUnavailable(
                everConnected, wantConnected,
                dashNetworkUp = { findAlreadyConnectedDashNetwork() != null },
                seenInScan = { scan.verdict(pendingSsid, pendingPrefix).also { seenNow = it } },
                JoinRules.Attempt(tookMs, requestTimeoutMs, joinedOnce && !awaitsRider(), early, everJoined = joinedOnce),
            )
            when {
                outcome == JoinRules.Unavailable.RetryMidSession -> retryAfterUnavailable(tookMs, byTheWindow)
                // The phone already has the dash's network up (it joined by itself): that is the answer to the request, not a refusal.
                outcome == JoinRules.Unavailable.AdoptExisting &&
                    adoptTheNetworkThePhoneJoined(this, tookMs, early) != JoinRules.Adoption.GONE -> Unit
                else -> giveUpAfterUnavailable(outcome, seenNow, tookMs, early)
            }
        }

        override fun onLosing(network: Network, maxMsToLive: Int) {
            if (wantConnected) com.reau.app.data.RideDiagnostics.warn("wifi", LinkLoss.losingLine(maxMsToLive))
        }

        override fun onLost(network: Network) = bikeLost(network)
    }

    /**
     * Mid-ride drop where the dash AP went missing (we HAD connected): keep retrying so a dash that's hung — and revived by a bike power-cycle — auto-rejoins with no manual
     * step. The ViewModel's reconnect-giveup timer still bounds this if it never returns. [byTheWindow]: what ended the request was Android's window
     * ([noteWindowEnd]), so it is no try of the dash's.
     */
    private fun retryAfterUnavailable(tookMs: Long, byTheWindow: Boolean) {
        Log.w(TAG, "WiFi unavailable mid-session (${tookMs}ms) — dash AP missing, retrying in ${RECONNECT_DELAY}ms")
        // The first of an absence, then every fifth with the count: a long absence wrote a trio of lines at each try.
        if (unavailableLogDue(++unavailableInARow)) {
            com.reau.app.data.RideDiagnostics.warn(
                "wifi", "unavailable after ${tookMs}ms (mid-session, #$unavailableInARow of this absence) — retrying in " +
                    "${RECONNECT_DELAY}ms; ${lastScanEvidence()}, approvedBefore=${approvedBefore()}",
            )
        }
        _state.value = WifiState(
            status = WifiConnStatus.REQUESTING,
            ssid   = pendingSsid,
            error  = context.getString(com.reau.app.R.string.dash_err_wifi_lost),
            // The log's words, in fixed English ([WifiState.cause]): the screen's text above is in the rider's language (26/11/2026).
            cause  = "dash network unavailable mid-session: the dash's AP is missing, retrying",
        )
        reconnectActedMs = MonotonicClock.nowMs()
        if (!byTheWindow) noteFailedTry() else noteDashGone()
        lookInThePause()
        scheduleReconnect()
    }

    /**
     * Android 11 and 12, as the pause after a request begins. Under a request for an address it approved, Android looks for that address alone, so a dash
     * that came back at another is found by a scan or not at all: the phone joins by itself from it, if it is to, and the next request names the new
     * address. REau asks for one when Android's own would not come: with the screen off, in the first minutes of a loss, whose pauses of a few seconds are
     * too short for its search; and whatever the screen and the pause, when it has made none since the last one ([DashWindow.looksByItself]).
     */
    private fun lookInThePause() {
        if (!windowRules) return
        val since = pausedAt
        pausedAt = SystemClock.elapsedRealtime()
        if (windowShown()) return
        val short = absence.pauseMs(MonotonicClock.nowMs()) == RECONNECT_DELAY
        if ((short && !screenOn()) || !scan.cameByItself(since)) scan.askForScan(DashWindow.scanEveryMs(awayMs = 0L))
    }

    /** The first connection's request ended without the network: the refusal that [outcome] gives (or the one from the scan, after an adoption that did not hold), and the end of the attempt. */
    private fun giveUpAfterUnavailable(outcome: JoinRules.Unavailable, seenNow: Boolean?, tookMs: Long, early: Int) {
        // Failed INITIAL connect / user declined the dialog → give up. onUnavailable()
        // alone can't tell WHY (Android collapses "SSID not in range" and "auth/password
        // rejected" into the same callback) — but findDashSsid() already proved a fresh
        // scan can see the dash's SSID, so reuse that same lookup here to disambiguate the
        // message instead of leaving the rider guessing (a real gap seen in a log:
        // several consecutive failures with no way to tell if the dash was just
        // out of range or the saved password had gone stale).
        // A quick refusal after the network worked, or several in a row, is a stuck dash (DashStuckTest).
        val seenInScan = seenNow ?: scan.verdict(pendingSsid, pendingPrefix)
        quickRefusals = early
        // After an adoption that did not hold (the network went in between), the verdict is the one it always was.
        val ruled = (outcome as? JoinRules.Unavailable.Refused)?.refusal
            ?: refusal(seenInScan, tookMs, requestTimeoutMs, joinedFor(seenInScan, joinedOnce && !awaitsRider(), joinedOnce), quickRefusals)
        // Android's window may be up: a Cancel there is no try of the dash's, so the memory and the watch of a hung dash are not asked (nor renewed).
        val refusal = if (awaitsRider()) ruled else stuckAtFirstTry(ruled)
        if (awaitsRider()) noteDashGone()
        val message = refusal.message(pendingSsid).let { (text, name) -> context.getString(text, name) }
        Log.w(TAG, "WiFi unavailable (${tookMs}ms) — seenInScan=$seenInScan refusal=$refusal")
        com.reau.app.data.RideDiagnostics.warn(
            "wifi", "unavailable after ${tookMs}ms (initial connect) — giving up, seenInScan=$seenInScan " +
                "quick=$quickRefusals joined=$joinedOnce refusal=$refusal firstApproval=$requestFirstApproval " +
                "approvedBefore=${approvedBefore()}; ${lastScanEvidence()}",
        )
        _state.value = WifiState(
            status = WifiConnStatus.ERROR,
            ssid   = pendingSsid,
            error  = message,
            dashVisible = refusal == Refusal.DASH_STUCK || refusal == Refusal.SEEN_NOT_JOINED,
            // The log's words for the failure ([WifiState.cause]): the refusal's name, not the screen's text in the rider's language.
            cause  = "initial connect refused: $refusal",
            request = requests,
        )
        wantConnected = false
        lookInThePause()
    }

    /**
     * Canonical place to read the connected SSID — REQUIRED for auth, since the dash validates the SSID inside the encrypted
     * handshake (DashAuth). Without the real SSID (prefix-discovery), every auth is rejected.
     */
    private fun resolveSsidFrom(network: Network, caps: NetworkCapabilities) {
        val info = caps.transportInfo as? WifiInfo ?: return
        val ssid = normalizeSsid(info.ssid)
        if (ssid.isBlank() || ssid == resolvedSsid) return
        resolvedSsid = ssid
        rememberJoined(ssid)
        this.network = network
        Log.i(TAG, "Resolved dash SSID: '${maskSsid(ssid)}'")
        com.reau.app.data.RideDiagnostics.log("wifi", "resolved SSID via onCapabilitiesChanged: '${maskSsid(ssid)}'")
        onSsidResolved?.invoke(ssid)
        _state.value = WifiState(status = WifiConnStatus.CONNECTED, ssid = ssid)
    }

    /**
     * Whether the network came from a request with a specifier. A non-null specifier says yes; a null one is not "no" (Android may
     * leave it out of a callback that has no privilege to see it), so it says no only for a network the phone joined by itself
     * ([joinedByPhone]) and is unknown otherwise, and below API 30, which does not say.
     */
    private fun hasSpecifier(caps: NetworkCapabilities): Boolean? = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> null
        caps.networkSpecifier != null -> true
        joinedByPhone -> false
        else -> null
    }

    /**
     * Keeps what Android says of the network that is up ([NetNotes]); the first time the channel is known after a loss, says whether
     * the dash came back on it. [caps] null (Android has no snapshot yet) changes nothing.
     */
    private fun noteNetwork(caps: NetworkCapabilities?) {
        notes.note(caps?.let(::capsRead), MonotonicClock.nowMs())?.let { com.reau.app.data.RideDiagnostics.log("wifi", it) }
    }

    /** What Android says of the network in [caps], as it is given to [NetNotes]. */
    private fun capsRead(caps: NetworkCapabilities): CapsRead {
        val info = caps.transportInfo as? WifiInfo
        return CapsRead(
            mhz = info?.frequency,
            rssiDbm = info?.rssi,
            specifier = hasSpecifier(caps),
            validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            notRestricted = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED),
            apFingerprint = NetNotes.apFingerprint(info?.bssid), // compared in memory only: the address is never logged
        )
    }

    /**
     * The request for the dash's network (its name or prefix, its password, no internet asked), or null when it cannot be built: a
     * password or a name Android refuses, or a blank name, is logged and shown as the ERROR state, never a crash.
     */
    private fun dashNetworkRequest(address: String? = null): NetworkRequest? {
        val specBuilder = WifiNetworkSpecifier.Builder()
        if (pendingPassword.isNotBlank()) {
            // The builder throws for a passphrase it cannot take (not ASCII, as a pasted non-breaking space is);
            // uncaught, that killed the worker thread and the app. Reported like any other failed request.
            try {
                specBuilder.setWpa2Passphrase(pendingPassword)
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "the dash password was refused: ${e.message}", e)
                com.reau.app.data.RideDiagnostics.error("wifi", passphraseRefusedLine(e))
                _state.value = WifiState(
                    status = WifiConnStatus.ERROR,
                    ssid   = pendingSsid,
                    error  = "${e.javaClass.simpleName}: ${e.message}",
                    request = requests,
                )
                return null
            }
        }

        // The name (or its prefix) and both builds go through the guard: a blank or refused name is an ERROR state, not a crash.
        return JoinRules.requestOrRefusal(pendingSsid.isBlank()) {
            if (pendingPrefix) specBuilder.setSsidPattern(PatternMatcher(pendingSsid, PatternMatcher.PATTERN_PREFIX))
            else specBuilder.setSsid(pendingSsid)
            // Android 10 to 12 ([DashWindow]); an address Android cannot parse is left out.
            address?.let { named -> runCatching { MacAddress.fromString(named) }.getOrNull()?.let(specBuilder::setBssid) }
            NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                // The dash hotspot has no WAN — it never gets NET_CAPABILITY_INTERNET. Requesting
                // it anyway (the default) leaves this network's UID exemption from Restricted
                // Networking Mode / per-app firewall rules improperly registered by netd, since the
                // request and the actual network never agree on capabilities — that's what produced
                // "Binding socket to network N failed: EPERM" on a device with Restricted Networking
                // Mode on, even with no VPN routing involved. Local-only WifiNetworkSpecifier
                // requests are documented to need this removed for exactly this reason.
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(specBuilder.build())
                .build()
        }.getOrElse { e ->
            Log.e(TAG, "the dash network request could not be built: ${e.javaClass.simpleName}")
            com.reau.app.data.RideDiagnostics.error("wifi", "the dash network request could not be built: ${e.javaClass.simpleName}")
            // Only the exception's class: Android's message can carry the network's name, which the log never holds.
            _state.value = WifiState(status = WifiConnStatus.ERROR, ssid = pendingSsid, error = e.javaClass.simpleName, request = requests)
            null
        }
    }

    /** The log line for a passphrase Android refused: whatever Android says, the password itself is not in it. */
    private fun passphraseRefusedLine(e: IllegalArgumentException): String =
        "the dash password was refused by Android: ${e.javaClass.simpleName}: ${e.message?.replace(pendingPassword, "…")}"

    /**
     * The bike network went. The sockets opened on it are told first, current network or not ([NetworkLoss.ofRequest]): the loss of an old network said late, or of one this
     * manager let go by another way (a refusal, a bind Android would not give), is still the loss of what a socket may be bound to. Only the current one is the link's loss.
     */
    private fun bikeLost(lost: Network) {
        react(lost, NetworkLoss.ofRequest(lost, network))
    }

    /** Does what [NetworkLoss] decided for the loss of [lost]: the sockets are told first, then the link is lost. */
    private fun react(lost: Network, reaction: NetworkLoss.Reaction) {
        if (reaction.tellSockets) socketsLost(lost)
        if (reaction.linkLost) linkLost(lost)
    }

    /** The sockets bound to [lost] must send nothing more, even when nobody wants the dash any more: they must not send by the Wi-Fi the phone joins next. */
    private fun socketsLost(lost: Network) {
        runCatching { onNetworkLost?.invoke(lost) }
    }

    /** The loss of [lost], the network the link holds: forgotten, and asked for again while the rider still wants the dash. */
    private fun linkLost(lost: Network) {
        if (!wantConnected) return
        Log.w(TAG, "WiFi link lost — reconnecting in ${RECONNECT_DELAY}ms")
        val now = MonotonicClock.nowMs()
        rejoinLoss = SystemRejoin.Loss(now, requests, network)
        absence.lost(now)
        // The session is told through what the two share: a silence of the dash after this is the Wi-Fi's loss, not an RX watchdog.
        DashHeard.wifiLost(now)
        ImageGap.clock.lost(now, DashHeard.agoMs(now))
        stuck.lost(now, dashSpoke = DashHeard.agoMs(now) != null)
        SilentDash.shared.lost() // the network fell: a dash that is gone is not a silent one
        val screenOn = OwnScreen.on(context)
        com.reau.app.data.RideDiagnostics.warn(
            "wifi", LinkLoss.lostLine(notes.facts, now, DashHeard.agoMs(now), screenOn, RECONNECT_DELAY),
        )
        // What the phone itself says of its Wi-Fi and networks at this moment (the system's own lines are collected by adb, not by the app).
        com.reau.app.data.RideDiagnostics.log("wifi", PhoneSide.now(context))
        DashHeard.trail?.report("the Wi-Fi was lost", now)?.forEach { com.reau.app.data.RideDiagnostics.log("wifi", it) }
        // What was going out in the seconds before the silence: RTP per second, the biggest burst, the last keyframe and command.
        DashHeard.tail?.reportOnce("the Wi-Fi was lost", notes.facts?.let { "on this network for ${(now - it.upAtMs).coerceAtLeast(0) / MS_PER_SECOND} s" })
            ?.let { com.reau.app.data.RideDiagnostics.log("wifi", it) }
        // And the detail of the event, once ([DashHeard.claimDetail]): the Wi-Fi's loss is a silence of the dash, so it is the flight recorder's (each datagram in
        // microseconds, the Wi-Fi's own events among them; never what a packet said), and the watchdog and the failure that follow do not write it again. A log never takes the projection down.
        runCatching {
            val box = DashHeard.box
            if (box != null && DashHeard.claimDetail(now)) {
                val lines = BlackBoxReport.lines("the Wi-Fi was lost", box.snapshot(), box.nowUs())
                lines.forEach { com.reau.app.data.RideDiagnostics.log(BlackBoxReport.TAG, it) }
            }
        }
        // The next connection of this projection is compared with the channel this one had (kept if it is not known now).
        notes.lost()
        com.reau.app.service.SystemEvents.log(com.reau.app.service.SystemEvents.bikeNetwork(false))
        pin.lost(SystemClock.elapsedRealtime() * MICROS_PER_MILLI)
        requestWaitMs = RECONNECT_TIMEOUT // no request is out: what [reconnectUnderWay] trusts is the next one's
        network = null
        _state.value = WifiState(
            status = WifiConnStatus.REQUESTING,
            ssid   = pendingSsid,
            error  = context.getString(com.reau.app.R.string.dash_err_link_lost),
            // The log's words, in fixed English ([WifiState.cause]): the screen's text above is in the rider's language (26/11/2026).
            cause  = "dash network lost, retrying",
        )
        reconnectActedMs = MonotonicClock.nowMs()
        pausedAt = SystemClock.elapsedRealtime()
        if (wantConnected) {
            scheduleReconnect()
            watchAfterLoss()
        }
    }

    /**
     * While the dash's network stays lost, looks at the scan every [DashJoin.WATCH_PERIOD_MS] and asks for the network at once when the
     * dash shows up newer than the loss, cutting the 4 s pause or a request already out ([DashJoin.refileAfterLoss]). One watch
     * for a loss; it ends when the network is back or the rider switches off.
     */
    private fun watchAfterLoss() {
        lostAtUs = SystemClock.elapsedRealtime() * MICROS_PER_MILLI
        lastRefileMs = 0L
        if (lossWatch?.isActive == true) return
        lossWatch = scope.launch {
            // The join of the dash's Wi-Fi is held for its own few seconds in each loss (the watch lasts as long as the loss does).
            val hold = HoldWhileJoining()
            while (stillLost()) {
                joins.tick()
                if (stillLost() && !leftForTheWindow() && refileForSighting(hold)) requestNetwork()
            }
        }
    }

    /** The rider still wants the dash and the network lost has not come back. */
    private fun stillLost() = wantConnected && lostAtUs != 0L && network == null

    /**
     * The decision of [watchAfterLoss] for this moment, with the line that tells it. A request is not put out again while the dash's Wi-Fi
     * is already joined and waiting to be answered, or the phone is in the middle of joining it ([DashJoin.refileAfterLossHeld]): letting the
     * request go takes that network down, or drops the join Android is making.
     */
    private fun refileForSighting(hold: HoldWhileJoining): Boolean {
        val nowUs = SystemClock.elapsedRealtime() * MICROS_PER_MILLI
        val nowMs = MonotonicClock.nowMs()
        val pause = reconnectJob?.isActive == true
        val sinceLostMs = (nowUs - lostAtUs) / MICROS_PER_MILLI
        val sightingUs = scan.newestSightingUs(pendingSsid, pendingPrefix)
        // A dash that went quiet is not asked for at its sightings while it is given time to restart itself (QuietGrace), and one that refuses again and again is not asked
        // again at each of its sightings: only one that was away from the list first (RefusalLadder).
        if (QuietGrace.shared.remainingMs() > 0L || !ladder.allowsRefile(sightingUs)) return false
        // How long ago the phone left another network (SystemEvents): a join of the dash's Wi-Fi is about to begin, so the request is not let go yet.
        val leftMs = PhoneLeftNetwork.shared.sinceMs()
        val decision = DashJoin.refileAfterLossHeld(
            requestFirstApproval, lostAtUs, sightingUs, nowUs,
            requestAgeMs = nowMs - requestStartMs, inPause = pause,
            sinceLastRefileMs = if (lastRefileMs == 0L) null else nowMs - lastRefileMs,
            hold = hold, nowMs = SystemClock.elapsedRealtime(), phoneLeftMs = { leftMs },
            joiningNow = { joins.probe.holdsNow(findAlreadyConnectedDashNetwork() != null, SystemClock.elapsedRealtime()) },
        )
        when (decision) {
            DashJoin.LossRefile.NO, DashJoin.LossRefile.HELD -> Unit
            DashJoin.LossRefile.HELD_FIRST_LEAVING -> com.reau.app.data.RideDiagnostics.log("wifi", PhoneLeftNetwork.line(leftMs ?: 0L))
            DashJoin.LossRefile.HELD_FIRST -> com.reau.app.data.RideDiagnostics.log("wifi", joins.probe.lossLine(sinceLostMs, requests, maskSsid(pendingSsid)))
            DashJoin.LossRefile.REFILE -> {
                // A refiling the ladder let through (the dash was away and is back) starts the count over; the ones of a dash that refuses are what it counts.
                if (ladder.active()) {
                    ladder.reset()
                    JoinTries.shared.clear()
                }
                lastRefileMs = nowMs
                reconnectJob?.cancel()
                // Log only: what the scan and the phone said at the look that asks again (the dash's result age, the loss and the screen).
                com.reau.app.data.RideDiagnostics.log("wifi", ScanLookLog.refileLine(sightingUs, nowUs, sinceLostMs, requests, screenWords()))
                val cut = if (pause) " (the pause is cut short)" else ""
                com.reau.app.data.RideDiagnostics.log("wifi", "the dash showed up in the scan $sinceLostMs ms after the Wi-Fi was lost: asking again$cut")
                // A request let go before its time, with the dash in the scan, is a try that did not get it (a request that ended already counted).
                // None is out when the one due was not made (the radio was off), nor when the last one was answered.
                if (!pause) noteFailedTry(requestOut = callbackRegistered && !requestAnswered)
            }
        }
        return decision == DashJoin.LossRefile.REFILE
    }

    /**
     * Android 10 to 12: a held reconnection asks by itself, and a request whose window may be up is not let go under the rider's finger, nor one whose own
     * scans show the dash to REau and to the request alike ([AccessPointPin.outScans]). Unless it asks for the wrong address ([WindowTurn.outdated]).
     * On a phone whose joins are not heard nothing tells a tap, so an open window always counts as waiting for one.
     */
    private fun leftForTheWindow(): Boolean {
        if (heldFor != null) return true
        if (!windowRules) return false
        val requestOut = reconnectJob?.isActive != true && callbackRegistered && !requestAnswered
        val byTheWindow = requestOut && (pin.outScans || windowWaits() || (!joinsHeard() && windowOpened()) || (!pin.outSilent && windowMayBeUp()))
        return byTheWindow && !turn.outdated(askFacts(), byName = pendingPrefix)
    }

    // ── The request that the system keeps open after the phone joined by itself ─────────────────────────────

    /** The id of the Wi-Fi settings entry the network was joined with (null when Android does not say: no location permission). */
    private fun entryIdOf(caps: NetworkCapabilities?): Int? = (caps?.transportInfo as? WifiInfo)?.networkId?.takeIf { it >= 0 }

    /**
     * The first look at the network that answered [callback]'s request, which has the Wi-Fi settings entry in its capabilities (the id is read
     * once for each network). An entry older than the joins already seen shows the phone joined the dash by itself (its auto-join suggestion), so the
     * system's request handler never connected it and keeps the request open, scanning ([SystemRejoin]): it is handed to a watcher ([handOver]).
     */
    private fun judgeEntry(callback: BikeCallback, joined: Network, caps: NetworkCapabilities) {
        if (joined != network || joined == judgedNetwork) return
        val id = entryIdOf(caps) ?: return
        judgedNetwork = joined
        val age = JoinedConfigIds.shared.note(id)
        if (SystemRejoin.keepByWatcher(age) && networkCallback === callback && requestAnswered) handOver(callback, joined, id)
    }

    /**
     * Keeps the network the phone joined by itself with a watcher and lets the request go, so the system's request handler stops scanning for it and
     * does not join the dash again 20 s later (ride of 28/11/2026). The order is the safe one: the watcher is a plain request (no specifier, so the
     * handler is not asked for anything; the network, which the handler marked as the request's, needs a request to stay up) and it must be
     * answered by this very network before the specifier request is let go; if anything differs by then (the network went, a newer request is out,
     * the watcher was not answered in [SystemRejoin.KEEPER_WAIT_MS], Android refused it) the request stays exactly as it was. Nothing here asks for
     * the network again, which is what the guards of the watches keep from happening under a join in course.
     */
    private fun handOver(callback: BikeCallback, joined: Network, configId: Int) {
        val request = requests
        scope.launch { runCatching { handOverNow(callback, joined, configId, request) }.onFailure { handOverFailed(request, it) } }
    }

    private fun handOverFailed(request: Int, e: Throwable) {
        com.reau.app.data.RideDiagnostics.warn("wifi", SystemRejoin.leftLine(request, "${e.javaClass.simpleName}"))
    }

    /** Whether [callback]'s request #[request] is still the one out and [joined] is still the network it got. */
    private fun stillTheOne(callback: BikeCallback, joined: Network, request: Int) =
        wantConnected && requests == request && networkCallback === callback && network == joined

    private suspend fun handOverNow(callback: BikeCallback, joined: Network, configId: Int, request: Int) {
        val keeper = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Keeper(joined, DashName.callbackFlags()) else Keeper(joined)
        if (!askForTheKeeper(callback, joined, request, keeper)) return
        val until = SystemClock.elapsedRealtime() + SystemRejoin.KEEPER_WAIT_MS
        while (!keeper.up && SystemClock.elapsedRealtime() < until && stillTheOne(callback, joined, request)) delay(KEEPER_POLL_MS)
        synchronized(requestLock) {
            val why = when {
                !stillTheOne(callback, joined, request) -> "the network or the request changed meanwhile"
                !keeper.up -> "the watcher was not answered in ${SystemRejoin.KEEPER_WAIT_MS} ms"
                else -> null
            }
            if (why != null) {
                runCatching { cm.unregisterNetworkCallback(keeper) }
                if (pendingKeeper === keeper) pendingKeeper = null
                com.reau.app.data.RideDiagnostics.log("wifi", SystemRejoin.leftLine(request, why))
            } else {
                // The watcher holds the network: the request is let go (a request whose network is the phone's own, so the system's handler only keeps it open).
                runCatching { cm.unregisterNetworkCallback(callback) }
                networkCallback = keeper
                callbackRegistered = true
                pendingKeeper = null
                joinedByPhone = true
                com.reau.app.data.RideDiagnostics.log("wifi", SystemRejoin.keptLine(request, configId))
            }
        }
    }

    /** Puts the watcher's request out, if the request it is for is still the one out; false (and the line) when Android refuses it. */
    // requestNetwork throws a TooManyRequestsException (a RuntimeException hidden from the SDK) past the app's limit.
    @Suppress("TooGenericExceptionCaught")
    private fun askForTheKeeper(callback: BikeCallback, joined: Network, request: Int, keeper: Keeper): Boolean = synchronized(requestLock) {
        val watch = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        try {
            stillTheOne(callback, joined, request).also { current ->
                if (current) {
                    cm.requestNetwork(watch, keeper)
                    pendingKeeper = keeper
                }
            }
        } catch (e: RuntimeException) {
            com.reau.app.data.RideDiagnostics.warn("wifi", SystemRejoin.leftLine(request, "Android refused the watcher: ${e.javaClass.simpleName}"))
            false
        }
    }

    /**
     * The plain request that keeps the dash's network [joined] up once the request with the specifier is let go ([handOver]), and its loss, which is
     * the manager's loss like any other. It is answered for [joined] only: any other Wi-Fi network is none of its business.
     */
    private inner class Keeper : ConnectivityManager.NetworkCallback {
        private val joined: Network

        /** The network was answered to this watcher: it is held by it. */
        @Volatile var up = false
            private set

        constructor(joined: Network) : super() {
            this.joined = joined
        }

        @RequiresApi(Build.VERSION_CODES.S)
        constructor(joined: Network, flags: Int) : super(flags) {
            this.joined = joined
        }

        override fun onAvailable(network: Network) {
            if (network == joined) up = true
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (!wantConnected || network != joined) return
            noteNetwork(caps)
            resolveSsidFrom(network, caps)
        }

        override fun onLost(network: Network) {
            react(network, NetworkLoss.ofWatcher(network, joined, this@DashWifiManager.network, inForce = networkCallback === this))
        }
    }

    // ── A hung dash, and a network Android refuses ─────────────────────────

    /**
     * A try for the dash's network ended without it (the request ran out, or was let go before its time). With the dash in the scan at a good
     * signal, enough of them in a row mean its Wi-Fi hung ([StuckDashWatch]): the ride log says so once, and the rider is told to switch the
     * ignition off and on. Not a try: no request out ([requestOut]), or the phone's Wi-Fi off ([DashStuck.refusalCounts]).
     */
    private fun noteFailedTry(requestOut: Boolean = true) {
        if (!DashStuck.refusalCounts(wifi.isWifiEnabled, requestOut)) return
        val look = scan.stuckLook(pendingSsid, pendingPrefix)
        judgeStuck(look.seen, look.sighting)
        noteRefusal(look.sighting)
        // A request the phone never tried to join under (Android's window) is no try of the dash's.
        sightingForCloser(look.sighting, riderSide = neverBeganToJoin())?.let(PictureCloser.shared::failedTry)
    }

    /** A request that was no try of the dash's: the watch of the packet after each picture is still told of a dash gone from the scan. Only a look at the list. */
    private fun noteDashGone() {
        if (!wifi.isWifiEnabled) return
        val nowUs = SystemClock.elapsedRealtime() * MICROS_PER_MILLI
        sightingForCloser(DashStuck.sighting(scan.read(), pendingSsid, pendingPrefix, nowUs), riderSide = true)?.let(PictureCloser.shared::failedTry)
    }

    /** A request ended with the dash in sight: one more refusal for [ladder]; the ride log says it once, when the pause starts to grow. */
    private fun noteRefusal(sighting: DashStuck.Sighting) {
        if (sighting != DashStuck.Sighting.GOOD) return
        val wasActive = ladder.active()
        ladder.refused(scan.newestSightingUs(pendingSsid, pendingPrefix))
        if (!wasActive && ladder.active()) com.reau.app.data.RideDiagnostics.log("wifi", RefusalLadder.line(ladder.count(), ladder.pauseMs()))
    }

    /**
     * The verdict of a failed try ([sighting] of the dash in [seen]), from [StuckDashWatch] or, at the first try of a start, from [StuckMemory]
     * (ride of 21/11/2026: the rider switched the projection off and on three times after the notice, and each start needed the whole count
     * again). Said to the ride log and to the rider once, and remembered for the starts that follow. Null when there is none.
     */
    private fun judgeStuck(seen: List<ScanSeen>?, sighting: DashStuck.Sighting): DashStuck.Verdict? {
        val nowMs = MonotonicClock.nowMs()
        val since = StuckMemory.sinceVerdictMs(pendingSsid, pendingPrefix, sighting, nowMs)
        val unfinishedJoins = JoinTries.shared.unfinished(DashStuck.JOINS_WINDOW_MS)
        val verdict = stuck.failedTry(nowMs, sighting, remembered = since != null, unfinishedJoins = unfinishedJoins) ?: return null
        val rssi = seen.orEmpty().filter { matchesPendingSsid(it.ssid, pendingSsid, pendingPrefix) }.maxOfOrNull { it.level }
        if (!verdict.remembered && verdict.joins > 0) PictureCloser.shared.judgedHung()
        com.reau.app.data.RideDiagnostics.warn(
            "wifi",
            if (verdict.remembered) DashStuck.rememberedLine(since ?: 0L, rssi)
            else DashStuck.line(verdict.visibleMs, verdict.absentMs, verdict.tries, rssi, verdict.joins),
        )
        StuckMemory.remember(pendingSsid, pendingPrefix, nowMs)
        onDashStuck?.invoke(true)
        return verdict
    }

    /**
     * The initial connect's [ruled] refusal with the memory of a hung dash applied: a first try that failed with the dash in the scan at a good
     * signal, while [StuckMemory] holds a verdict of it, is [Refusal.DASH_STUCK] at once and tells the rider (the quick-refusal rule alone raises
     * no notification and needs three refusals). A [Refusal.DASH_STUCK] ruled by that count is remembered, so the next start is at once. A try
     * with the dash gone from the scan makes [StuckMemory] forget (the ignition was cycled).
     */
    private fun stuckAtFirstTry(ruled: Refusal): Refusal {
        val (seen, sighting) = scan.stuckLook(pendingSsid, pendingPrefix)
        val verdict = judgeStuck(seen, sighting)
        PictureCloser.shared.failedTry(sighting)
        // The later tries of the same start (the rider already told) keep the words of a hung dash on the screen while the memory holds.
        val held = verdict?.remembered == true ||
            StuckMemory.sinceVerdictMs(pendingSsid, pendingPrefix, sighting, MonotonicClock.nowMs()) != null
        if (held && ruled != Refusal.NOT_FOUND && ruled != Refusal.GONE_AFTER_JOIN) return Refusal.DASH_STUCK
        if (ruled == Refusal.DASH_STUCK) StuckMemory.remember(pendingSsid, pendingPrefix, MonotonicClock.nowMs())
        return ruled
    }

    /**
     * The absence is over (the dash is back, or the rider switched off): the rider's notice goes if it was shown. [forgetVerdict]: the dash is
     * really back, so [StuckMemory] lets go too; the manual disconnect keeps it.
     */
    private fun clearStuck(forgetVerdict: Boolean = true) {
        ladder.reset()
        if (forgetVerdict) StuckMemory.forget()
        if (stuck.back()) {
            com.reau.app.data.RideDiagnostics.log("wifi", "the dash is back (or REau was switched off): the notice of the hung dash is taken away")
            onDashStuck?.invoke(false)
        }
    }

    /**
     * How binding the session's sockets to [bound] went ([DashSession.onBindResult]). A refusal ([refused], EPERM) means that network is no
     * good: it is remembered so it is not taken as "already connected" again, its request and watcher are let go, and the network is asked for
     * again at once the first time; if the next one is refused too, after [BindRefusals.BACKOFF_BASE_MS] and more at each one in a row (the
     * session's own retry in between finds the manager asking, [reconnectUnderWay]). Ride log of 31/10/2026: the same dead network was handed
     * to the session every 30 s for 4.5 minutes. A bind that worked starts the count over.
     */
    fun bindResult(bound: Network?, refused: Boolean) {
        if (!refused) {
            bindRefusals.bound()
            return
        }
        synchronized(requestLock) {
            if (!wantConnected) return
            val current = network
            if (bound != null && current != null && bound != current) {
                com.reau.app.data.RideDiagnostics.log("wifi", "a socket was refused on network $bound, but the network in use is $current: left as it is")
                return
            }
            val dead = bound ?: current
            // Whose it was, said before the network is let go (the phone's own join is not REau's request going wrong).
            val phoneJoined = current != null && joinedByPhone
            val owner = networkOwner()
            val verdict = bindRefusals.refused(dead, phoneJoined)
            com.reau.app.data.RideDiagnostics.warn("wifi", verdict.line(dead, owner))
            NetworkBlock.vpnRefusalNote(NetworkBlock.vpnHolds(context))?.let { com.reau.app.data.RideDiagnostics.log("wifi", it) }
            val serial = ++refusalSerial
            dead?.let(refusedNetworks::remember)
            release()
            holdOffMs = if (verdict.step == BindRefusals.Step.BACK_OFF) verdict.backoffMs else 0L
            _state.value = WifiState(
                status = WifiConnStatus.REQUESTING,
                ssid   = pendingSsid,
                error  = context.getString(com.reau.app.R.string.dash_err_link_lost),
                // The log's words, in fixed English ([WifiState.cause]): the screen's text above is in the rider's language (26/11/2026).
                cause  = "dash network refused the bind, retrying",
            )
            reconnectActedMs = MonotonicClock.nowMs()
            if (verdict.step == BindRefusals.Step.ASK_AGAIN) {
                askForTheNetwork()
                tellTheProjectionSoon(serial)
            } else {
                scheduleReconnect()
            }
        }
    }

    /** Whose the network in use is, for the ride log ([NetworkOwner]). */
    private fun networkOwner(caps: NetworkCapabilities? = null): String = notes.owner(
        joinedByPhone, requests,
        caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED),
        caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
    )

    /**
     * The failed session has told the projection to wait for its own retry (30 s after many tries) by the time the network asked for again after
     * a refusal is up. [RefusalRetry.AFTER_MS] later, with that network up, the projection is told to try the dash now (ride log of 06/11/2026,
     * 17:47:21: another network was up 20 ms after the refusal and the dash was tried 30 s later). With the request still unanswered, its answer does it.
     */
    private fun tellTheProjectionSoon(serial: Int) {
        scope.launch {
            delay(RefusalRetry.AFTER_MS)
            val up = synchronized(requestLock) {
                val now = network
                val due = RefusalRetry.due(
                    wantConnected, serial != refusalSerial, _state.value.status == WifiConnStatus.CONNECTED && now != null,
                    now != null && refusedNetworks.has(now),
                )
                now.takeIf { due }
            } ?: return@launch
            com.reau.app.data.RideDiagnostics.log("wifi", RefusalRetry.line(up, RefusalRetry.AFTER_MS))
            onNetworkAvailable?.invoke()
        }
    }

    /** Lets go of the watcher of a network the phone joined by itself (the request, if there is one, stays). */
    private fun dropWatcher() {
        if (callbackRegistered) networkCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callbackRegistered = false
        networkCallback = null
    }

    /**
     * A dash network the phone had joined by itself is used without a request of REau's own, so no
     * request callback says when it goes; without this, every try bound to the same dead network (EPERM) for minutes.
     * A listener for Wi-Fi networks tells its loss; any other network it hears of is none of its business.
     */
    // registerNetworkCallback throws a TooManyRequestsException, hidden from the SDK (a RuntimeException), when the
    // app holds too many callbacks; a watcher that could not be set must never cost the connection.
    @Suppress("TooGenericExceptionCaught")
    private fun watchJoined(joined: Network) {
        val watcher = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(lost: Network) {
                react(lost, NetworkLoss.ofWatcher(lost, joined, network, inForce = true))
            }
        }
        val anyWifi = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        try {
            cm.registerNetworkCallback(anyWifi, watcher)
            networkCallback = watcher // release() lets it go with the rest
            callbackRegistered = true
        } catch (e: RuntimeException) {
            com.reau.app.data.RideDiagnostics.warn("wifi", "could not watch the joined WiFi: ${e.javaClass.simpleName}: ${e.message}")
        }
    }
}

/** Log only: `interactive=true locked=false`, the screen's state as the system's join dialog needs it (on and unlocked). */
private fun screenWordsOf(context: Context): String {
    val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
    return "interactive=${power?.isInteractive} locked=${keyguard?.isKeyguardLocked}"
}
