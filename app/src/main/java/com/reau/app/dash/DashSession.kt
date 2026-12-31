// [stats] counts what the session and the dash exchange (at the socket, and the heartbeats here), one dash-stats line
// every statsEveryMs. The dash's name goes to the log masked.
package com.reau.app.dash

import android.util.Log
import com.reau.app.aa.NavGuidance
import com.reau.app.dash.nav.AaManeuvers
import com.reau.app.dash.nav.ArrivalSmoother
import com.reau.app.dash.nav.DashDistanceWait
import com.reau.app.dash.nav.DashManeuverGlyphs
import com.reau.app.dash.nav.NextManeuverGate
import com.reau.app.dash.protocol.DashCommands
import com.reau.app.util.Dbg
import com.reau.app.dash.protocol.K1GPacket
import com.reau.app.util.FailureStreak
import com.reau.app.util.MonotonicClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DashState { IDLE, CONNECTING, AUTHENTICATING, READY, STREAMING, ERROR }

/**
 * Dash session, sequenced to match better-dash's app-like navigation sequence:
 *   1. Open sockets (RX :2002 bound first).
 *   2. Send initial burst on :2000 (includes the request for the dash's public key).
 *   3. RX loop ingests 07 00 / 07 03 → sends the session key → waits for 07 01 01.
 *   4. Nav entry: route-card ×4 → projectionFrame → navStart (once) → route-card.
 *   5. Start RTP + 4 Hz projection heartbeat + 1 Hz route-card keep-alive.
 * The RX loop runs the WHOLE time, answering the key exchange, the dash's 09 06 / 09 04 notices (answered as the
 * dash expects; they are no proof of a decoded frame, see [clockNoticeLine]) and 09 00 button events.
 */
// the session owns the whole link to the dash; splitting it is a refactor of its own; the parameters are the fields of what it builds (wire format / the data it carries)
@Suppress("LargeClass", "LongParameterList", "TooManyFunctions")
class DashSession(
    private val scope: CoroutineScope,
    // The ONLY way a test substitutes a fake dash for the
    // real one — every real caller never passes this, so `DashSocket(it)`
    // (today's exact call, byte for byte) is what actually runs. A test passes a factory that
    // builds a DashSocket with an injected ctrlDest/rtpDest pointing at the fake dash's own
    // sockets instead.
    private val socketFactory: (android.net.Network?) -> DashSocket = { DashSocket(it) },
    // sendRealPhoneStatus: additive, same shape as
    // socketFactory above — every real caller today never passes this, so
    // the default `{ null }` (today's exact heartbeat bytes, see DashCommands.heartbeat's own
    // `status=null` golden test) is what actually runs. DashSession has no Context/Android
    // dependency of its own (deliberately — see this class's own header doc), so it can't read the
    // phone's real state itself; the caller supplies it here instead, gated on its own
    // dashConfig.sendRealPhoneStatus flag. Called once per 1 Hz heartbeat tick, not cached — a
    // status changing mid-ride (phone starts charging, GPS toggled) is picked up on its own next tick.
    private val phoneStatusProvider: () -> com.reau.app.dash.protocol.DashCommands.PhoneStatus? = { null },
    /** The weather for the heartbeat (behind "Clima no painel"); null says "no data" to the dash. */
    private val weatherProvider: () -> com.reau.app.dash.protocol.DashCommands.Weather? = { null },
    /** How often the dash-stats line is written. */
    private val statsEveryMs: Long = STATS_EVERY_MS,
    /**
     * The phone's Wi-Fi link to the dash at this moment: what the ride log writes next to each watchdog, to
     * tell a weak or slow Wi-Fi from a dash that went quiet. Like [socketFactory], this class has no Context of its own:
     * the service passes [PhoneLinkProbe.read]; the default reads nothing.
     */
    private val linkProbe: (android.net.Network?) -> LinkSample? = { null },
    /** The scan list Android has cached, for the line of the dash's channel in the ride log ([ChannelCrowd]); the default has none. Never asks for a scan. */
    private val channelScan: () -> List<ChannelCrowd.Row>? = { null },
    /** Everything the dash says, for the screen "Dados da moto"; null keeps it to itself, as a test does. */
    private val readings: DashReadingSink? = null,
    /** The session's waits; a test shortens them (27/10/2026 review: the fake-dash tests took 86 s on the real ones). */
    private val timing: Timing = Timing(),
    /** Whether the phone's network to the dash ([linkNetwork], the one this session opened on) is still up: a silent session on it is told ([SilentDash]). */
    private val networkUp: (android.net.Network?) -> Boolean = { false },
    /** The run of silent sessions; the process-wide one in the app, a test's own in a test. */
    private val silentDash: SilentDash = SilentDash.shared,
    /** Told of the dash's silences and of its datagrams; it only watches. */
    private val closer: PictureCloser = PictureCloser.shared,
    /** The speed the navigation gives now (km/h), null with none: written beside the changes of the dash's `09 08`, in the ride log only. */
    private val speedProvider: () -> Double? = { null },
    /** What the phone knows of the network that refused a bind (EPERM), for the one try through the local address ([LocalAddressRetry]); the default knows nothing, so it never tries. */
    private val networkFacts: (android.net.Network?) -> LocalAddressRetry.Facts = { LocalAddressRetry.NONE },
    /** The sockets bound to the phone's own address on the dash's network, for that one try; a test passes one that points at its fake dash. */
    private val localSocketFactory: (java.net.InetAddress, android.net.Network?) -> DashSocket = { ip, _ -> DashSocket(null, localAddress = ip) },
    /** The clock of the wait for a route's first step ([FirstStepWait]) and the default time of [updateNavInfo]; a test passes its own, so it never sleeps. */
    private val clockMs: () -> Long = MonotonicClock::nowMs,
    /** The wall clock the dash is told the time from ([sendClock]); a test passes a fixed one, so a turn of the minute never falls in the middle of it. */
    private val calendarNow: () -> java.util.Calendar = { java.util.Calendar.getInstance() },
) {
    /**
     * The waits of a session: [keyPatienceMs] for the dash's key before the greeting goes again, [rxWatchdogMs] of silence before the
     * dash is taken as lost, and [watchdogTickMs], the pace of the watchdogs' loop (the 1 Hz heartbeat). Every real caller uses the defaults.
     */
    data class Timing(
        val keyPatienceMs: Long = KEY_PATIENCE_MS,
        val rxWatchdogMs: Long = RX_WATCHDOG_MS,
        /** The silence that ends the session when the reaction to a quiet dash is on ([quietReaction]): the dash is given this long to recompose itself. */
        val quietWatchdogMs: Long = QUIET_WATCHDOG_MS,
        /** The silence that holds the video back with the reaction on ([SilenceHold.PAUSE_AFTER_MS]); a test makes it short. */
        val silencePauseMs: Long = SilenceHold.PAUSE_AFTER_MS,
        val watchdogTickMs: Long = WATCHDOG_TICK_MS,
        /** The video failing at every send for longer than this is a loss of the link ([RtpStall]). */
        val rtpStallMs: Long = RtpStall.LIMIT_MS,
        /** How long the dash has to answer through the local address ([LocalAddressRetry.PROOF_MS]) before the refusal stands. */
        val localProofMs: Long = LocalAddressRetry.PROOF_MS,
        /**
         * How long a shown field that did not change is held as sent before it goes again ([SendOnChange.refreshMs]): the dash clears a field
         * it does not receive for about 10 s (measured in the dash's behaviour), so every 2 s (limit 1.5 s). The status, the sign of life of the link, is one of them.
         */
        val reaffirmMs: Long = SendOnChange.REFRESH_MS,
        /** The pace of the loops of the route card and of the nav packet (1 Hz); a test makes it long to see what is sent at once, not by the loop. */
        val routeCardMs: Long = ROUTE_CARD_MS,
        /** The dash's own 0x0B that comes by itself after the rider's exit is ignored up to this long after it ([RouteHold.releaseAfterQuiet]). */
        val dashOwnOpenQuietMs: Long = RouteHold.DASH_OWN_OPEN_QUIET_MS,
    )

    /** What the dash was told in this session and has not forgotten: the commands go only when it changes, and again every 2 s as the reinforcement of a shown field ([SendOnChange]). */
    internal val change = SendOnChange(refreshMs = timing.reaffirmMs)

    /** What this session and the dash exchanged. */
    val stats = DashStats(onFirst = { com.reau.app.data.RideDiagnostics.log("dash", it) })
    private val statsJob = SessionJobSlot()
    @Volatile private var trailLoggedMs = Long.MIN_VALUE / 2
    @Volatile private var statsWindowStartMs = 0L
    private val statsLogLock = Any()

    private val _state = MutableStateFlow(DashState.IDLE)
    val state = _state.asStateFlow()

    // Every 0x0F (decrypted vehicle-secure)/0x0C (dash telemetry)/unrecognized TLV, for the
    // Telemetry Lab (debug-only) — see TelemetryEvent's own doc. Buffered + drop-oldest so a
    // burst never blocks the RX loop reading real protocol traffic; consumers that care about
    // every event should keep up promptly, they're not the source of truth (RideDiagnostics is).
    private val _telemetry = MutableSharedFlow<com.reau.app.dash.protocol.TelemetryEvent>(
        extraBufferCapacity = 200, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )
    val telemetry = _telemetry.asSharedFlow()

    @Volatile private var socket: DashSocket? = null
    private var auth: DashAuth? = null
    @Volatile private var authConfirmed = false
    // The Wi-Fi name inside the last session key the dash accepted, kept from one connection to the next: what proves that name right ([authTimeoutReason]).
    @Volatile private var acceptedName: String? = null
    @Volatile private var authRetries = 0
    // The dash's own 10 s mark (09 06 55) seen while authenticating: when, counted from the first burst (-1 = not yet), and whether it
    // has made the burst go out again (once a session) and is waiting to be sent by the authentication loop.
    @Volatile private var burstStartMs = 0L
    // When the session key last went, for the dash that does not confirm it ([sendKeyAgain]). [KEY_NOT_SENT] until it has: the packet is kept before this is written
    // (another thread), so the wait must not be counted from the time of a key before.
    @Volatile private var keySentAtMs = KEY_NOT_SENT
    private var keyAgain = 0
    @Volatile private var clockNoticeAfterMs = -1L
    @Volatile private var resendOnNotice = false
    // The counter of the dash's first heartbeat (0101) of this session and when it came (-1: none yet): how long the dash has been on ([DashReadiness]).
    @Volatile private var firstHeartbeat = -1
    @Volatile private var firstHeartbeatAtMs = 0L
    // The 10 s mark came before the stream (AUTHENTICATING or READY): the dash was alive then; startStreaming() counts it.
    @Volatile private var clockNoticeBeforeStream = false
    private val linkNotice = LinkNotice()
    // The engine, as the dash's 0C26 says it (ride log and "Dados da moto"); one state per connection ([beginAuthState] resets it).
    private val engine = EngineWatch()

    // The dash's 09 07, which screen it shows (analog or digital, measured in its behaviour): the ride log says when it changes, in every build; per connection.
    private val panelScreen = PanelScreenWatch()

    // The analog screen kept from a session that failed ([AnalogCarry]): kept, until the dash says its screen again; unproven, until the new session's first heartbeat.
    private val analogCarry = AnalogCarry()
    @Volatile private var analogLink: Any? = null
    @Volatile private var analogCarried = false
    @Volatile private var analogUnproven = false

    // Which joystick mode the dash is in, by the codes it sends: the 0x12 is the rider's yes to "Exit navigation?" only in its map mode ([backFromDash]); per connection.
    private val panelMode = PanelModeWatch()

    /**
     * Told at each change of the dash's screen (its `09 07`), with null when a connection begins over or ends (nothing is known of the new one yet), from the thread that reads the dash:
     * the owner decides what to do with the video ([com.reau.app.service.AnalogHold]). The ride log's line is written either way.
     */
    @Volatile internal var onPanelScreen: ((PanelScreen?) -> Unit)? = null

    /**
     * REau makes no video for the dash because it shows its analog screen ([com.reau.app.service.AnalogHold]): no watch counts the missing picture a fault. The first-ack watch is told
     * not to wait for a frame ([aliveWithoutAck]), as it is on a link that comes up with the projection stopped by the rider's exit; it stays so until the next connection, so the stream
     * that starts again afterwards does not wait for a first ack either. Only the start is told: giving the video back ([on] false) changes nothing.
     */
    internal fun videoWithheldByPanel(on: Boolean) {
        if (on) aliveWithoutAck = true
    }

    // The dash's 09 08, as the study of 22/11/2026 guesses it ("in gear?"): the ride log says when it changes, nothing else uses it; per connection.
    private val gearGuess = GearGuessWatch()
    private var resentOnNotice = false
    // Wall-clock of the last packet received from the dash — fed to the RX watchdog.
    @Volatile private var lastRxMs = 0L

    // Packets from the dash since this session opened: what tells a weak link from a dash that did not accept ([authTimeoutReason]).
    @Volatile private var rxPackets = 0
    // One-shot: the dash's 09 06 55 while streaming, taken as "the dash is showing the stream" (the pace and the first-ack watch wait for it). Not a proof of a decoded
    // frame: it is a pair 5 to 10 s into the stream, measured in the dash's behaviour. If it never comes, the dash never took the stream — the likely "Timeout!" cause.
    @Volatile private var loggedFirstAck = false
    // No notice of the dash is the receipt of a decoded frame (09 04 echoes REau's navigation latch 06 05, 09 06 55 comes 5 to 10 s into the stream, both measured in the dash's behaviour),
    // so nothing counts frames the dash decoded: the 5 s line of the stream has no `dash=` and the line of the stats has `acks=0`. It stays here for the day a real receipt is known.
    val decodedFrameCount: Long get() = 0L

    /** True once the dash has sent its 09 06 55 in THIS stream (taken as showing it; see [loggedFirstAck]). The frame loop keeps the
     *  still-map pace until then — see DashLogic.fullRate. */
    val firstFrameConfirmed: Boolean get() = loggedFirstAck || aliveWithoutAck

    // The dash went on answering (heartbeats, buttons) for FIRST_ACK_TIMEOUT_MS without one 09 06 55: taken as showing
    // the video. A ride: after a drop in the middle of a call the dash showed the map and sent no 09 06 55 any more,
    // and the first-ack watchdog ended a working session every 15 s for minutes.
    @Volatile private var aliveWithoutAck = false

    // Wall-clock of entering STREAMING — see firstAckTimedOut's own doc for the real gap this closes.
    @Volatile private var streamingStartMs = 0L

    /** The heartbeats sent since the dash last spoke, for the RX watchdog; one for the session, started again with each stream ([startStreaming]). */
    private val sentSinceRx = HeartbeatsSinceRx()
    // When this session's sockets were opened (0: not yet), for the line of what was sent before the dash went quiet.
    @Volatile private var socketsOpenedMs = 0L
    // The network of this session, and the minute of Wi-Fi link before now (one sample every 5 s): see [linkProbe].
    @Volatile private var linkNetwork: android.net.Network? = null
    /** Where the link's socket takes the dash to be ([DashSocket.dashAddress]): what [probePanel] asks. */
    @Volatile private var linkDash: String = DashSocket.DASH_IP
    private val linkHistory = LinkHistory()
    @Volatile private var linkBaselineLogged = false
    // The one try through the local address after an EPERM ([LocalAddressRetry]): made in this session, the dash answered through it, and the refusal's own description (what fail() says if it ends up standing).
    @Volatile private var localTried = false
    @Volatile private var localProven = false
    @Volatile private var localCause = ""
    // The channel line ([ChannelCrowd]): the name of the dash (to leave it out of the count; never written), whether the line has gone and whether the "nothing cached" one has.
    @Volatile private var linkSsid = ""
    @Volatile private var channelLogged = false
    @Volatile private var channelTeller = ChannelCrowd.Teller()
    // Set at the very start of disconnect(), before sock.close() — closing the socket unblocks
    // rxJob's blocking sock.receive() with an OS-level exception (EBADF), which would otherwise
    // reach fail() and flip _state to ERROR, racing disconnect()'s own unconditional _state = IDLE
    // write on a different coroutine (rxJob?.cancel() is cooperative and does nothing to a call
    // already blocked inside a synchronous receive). fail() itself checks this flag — see its own
    // kdoc for the full story, including the live failure this closes.
    @Volatile private var disconnecting = false

    // The exit sequence of the disconnect going on (or the last), to log what the dash answers to it; see [ExitSequence].
    @Volatile private var exitSequence: ExitSequence? = null

    // Which connect() the running session belongs to. Every coroutine a session launches
    // carries the number it was launched with, and fail()/READY from a session that is not the current one are
    // ignored: before this, a session that failed during authentication (its socket closed by fail()) kept its
    // runSession coroutine waiting for 07 01 01 for up to AUTH_TIMEOUT, and when a new connect() had meanwhile
    // started the next session, that leftover's own fail() closed the new session's socket and put it in ERROR, or
    // its READY went out on a socket already closed.
    @Volatile private var sessionGeneration = 0
    // Which session's failure fail() has already taken (none yet: NO_FAILED_SESSION). Taken in one atomic step: looking at ERROR and writing it
    // at the end of the teardown were two steps, and two threads failing the same session could both pass the look (see fail()).
    private val failedGeneration = java.util.concurrent.atomic.AtomicInteger(NO_FAILED_SESSION)

    var onButton: ((com.reau.app.dash.protocol.DashButtonEvent) -> Unit)? = null

    /** The maneuver ring (with its switch off) was shown or hidden, by a press or by the screen: a line saying which and why, for the debug text. */
    var onRingChange: ((String) -> Unit)? = null
    var onError:  ((String) -> Unit)? = null

    /**
     * Told how binding the session's sockets to the dash's network went: the network and whether Android refused it (EPERM, `true`) or the
     * sockets opened (`false`). A refused network is no good to try again (31/10/2026: ten times in 4.5 minutes), so whoever holds the
     * network drops it and asks for another. Called before the failure of a refusal is reported.
     */
    var onBindResult: ((network: android.net.Network?, refused: Boolean) -> Unit)? = null

    private var notices0906 = 0
    // The dash's 09 04 (and any 09 06 that is not 55) told in the ride log, in every build; per connection.
    private val panelNotices = PanelNoticeWatch()

    // The title of the card with no route: always REau (a card per app was written and never wired; taken out 27/10/2026).
    private val destinationName: String = DEFAULT_DESTINATION

    // Launched on the IO threads and cancelled by disconnect(), which runs on the service's worker or the IO scope. Each slot knows which session its job
    // belongs to ([SessionJobSlot]): one launched late by a session that was replaced neither cancels nor takes the place of the next session's.
    private val sessionJob = SessionJobSlot()
    private val rxJob = SessionJobSlot()
    private val projHbJob = SessionJobSlot()
    private val routeCardJob = SessionJobSlot()
    private val heartbeatJob = SessionJobSlot()
    private val navInfoJob = SessionJobSlot()
    private val keyframeQuiet = KeyframeQuiet()
    private val cardsJob = SessionJobSlot()

    /**
     * The live turn-by-turn figures pushed to the dash at ~1 Hz, as one value: the writer replaces it whole and a reader
     * takes it once, so a card never mixes the distance of one update with the unit of the next (a "10 m" for a second
     * where it was "1 km" turning; audit of 20/10/2026). Null: no guidance (the nav packets stop).
     */
    internal data class NavFigures(
        val maneuver: Int,
        val primaryDist: Int,
        val primaryUnit: Int,
        val totalDist: Int,
        val totalUnit: Int,
        val eta: String?,
        /** The street of the next maneuver, for the dash only; blank when Android Auto does not say it. */
        val road: String,
        /** The real time left and the maneuver after the next (always on). */
        val remaining: Long,
        val next: Int,
        /** Whether the maneuver after the next is to show now, with its hysteresis ([NextManeuverGate]); decided once, where the figures are made. */
        val nextOn: Boolean = false,
        /** The figures that go in the place of these until [keptUntilMs]: the ones before, when these say a new maneuver whose distance has not come ([keeping]). */
        val kept: NavFigures? = null,
        val keptUntilMs: Long = 0L,
        /** The metres to the turn when [primaryDist] is rounded feet; null when the field says them as they are. */
        val meters: Int? = null,
    ) {
        /** The distance to the turn in metres, whatever the unit the dash shows. */
        val turnMeters: Int get() = metersToTurn(meters, primaryDist, primaryUnit)

        /** What the dash is told at [nowMs]: the figures kept while they are, else these. Read at each send, so no wait outlives its time whatever happens to the threads. */
        fun at(nowMs: Long): NavFigures = kept?.takeIf { nowMs < keptUntilMs } ?: this

        /** Whether the figures kept in the place of these at [nowMs] give way to [next], whose card goes at once. Not if it is the card the dash has: a recalculation that comes right after another. */
        fun letsGo(next: NavFigures?, nowMs: Long): Boolean = at(nowMs).let { told -> told !== this && told != next }

        /** These figures, with the maneuver of [before] in their place for [keepMs] more: its arrow, its distance and its street; what is left of the route goes on by these. */
        fun keeping(before: NavFigures?, nowMs: Long, keepMs: Long): NavFigures {
            val shown = before?.at(nowMs)
            if (shown == null || keepMs <= 0L) return this
            val goingOn = shown.copy(totalDist = totalDist, totalUnit = totalUnit, eta = eta, remaining = remaining, kept = null)
            return copy(kept = goingOn, keptUntilMs = nowMs + keepMs)
        }
    }

    @Volatile private var nav: NavFigures? = null

    /** Whether the maneuver after the next showed at the last figures of this route ([NextManeuverGate]); false at the start of each route. */
    @Volatile private var nextOn = false

    /**
     * The projection to the dash stopped after the rider said yes to the dash's own "Exit navigation?" ([exitNavigationConfirmed]), until a new guidance starts
     * ([RouteHold]): while it is held nothing that would bring the dash back to the navigation goes (the projection flag 05 56 = 0x55, the route card and the nav
     * packet with their 06 05 = 0x55, the video). It belongs to THIS link only (the owner's decision of 29/11/2026, after a ride on which it survived 15 links and
     * the dash's power cycle and kept the picture away for 17 minutes): the end of the link ends it ([disconnect]), so the next link, whatever made it (a Wi-Fi drop,
     * the dash off and on), enters the navigation as any link does. Internal so a test reads it.
     */
    internal val routeHold = RouteHold()

    /** Whether the projection to the dash is stopped by the rider's exit from the navigation, waiting for a new guidance. */
    val projectionPaused: Boolean get() = routeHold.isHeld

    /**
     * Told when the projection to the dash stops by the rider's exit (true) and when a new guidance opens it again (false), outside every lock: whoever makes the
     * video stops it and starts it again (a new stream, which begins with a keyframe).
     */
    @Volatile var onProjectionPaused: ((Boolean) -> Unit)? = null

    /** The figures the cards are made from now: the guidance's, or the ones kept in their place for a moment ([NavFigures.at]). */
    internal val navNow: NavFigures? get() = nav?.at(clockMs())
    /** What the route card says with no route (the joystick in the dash's map mode depends on it). */
    @Volatile var idleCard = DashIdleCard.PIN

    /**
     * Rider's choice (Settings, "Anel de manobras"): false keeps the dash's own maneuver circle hidden, while guiding and with no
     * route, except where the joystick shows it ([ringByPress]).
     */
    @Volatile var maneuverCircleEnabled = true
        set(value) {
            field = value
            if (!value) ringByPress.reset()
        }

    /**
     * The wallpaper mode: a still picture is all the dash shows, so its maneuver ring is never put on the glass, whatever the switch, the joystick, a call or the analog screen say (the picture
     * is the rider's; the joystick's press that brings the ring back in map mode moves nothing here, [ringAfterPress]). The route card goes with the bubble hidden. Set when the sides are made.
     */
    @Volatile var wallpaperMode = false

    // With the switch off: the ring shown in the dash's map mode (so its sides keep coming) and hidden in its media mode.
    private val ringByPress = RingByPress()
    // A call, ringing or going on, always shows it: with the ring hidden the dash stops passing the map mode's joystick on, and the joystick is
    // what answers and ends the call ([callerName] is set while Android Auto says there is one). So does the dash's analog screen ([analogDash]).
    private val ringOn: Boolean get() = !wallpaperMode && ringChosen
    private val ringChosen: Boolean
        get() = callerName != null || maneuverCircleEnabled || ringByPress.shown || analogDash

    /**
     * The dash shows its analog screen now (its `09 07`, measured in the dash's behaviour): the instruments and the maneuver ring alone, no video, so the ring is the only guide the rider
     * has and it is always on the glass, in every build, whatever the switch, the joystick and the screen of Android Auto say. ([com.reau.app.service.AnalogHold] does not touch it).
     * With the dash digital again, or its connection begun over or ended ([resetPanelScreen]), the rider's choice rules again as before.
     */
    private val analogDash: Boolean get() = panelScreen.current == PanelScreen.ANALOG

    /**
     * With the info ring on in the settings ([ringCycleOn]), the dash's down button in its map mode ([RingCycle]) shows it and hides it; the
     * maneuver ring is not touched. [ringStep] is the choice (0 shown, 1 hidden; kept by [ringStepMemory] from one projection to the next)
     * and [infoInPlace] says whether the info ring sits in the place of the maneuver ring.
     */
    @Volatile var ringCycleOn = false
    @Volatile var infoInPlace = false
    @Volatile var ringStep = 0
        set(value) { field = RingCycle.valid(value) }
    @Volatile var ringStepMemory: RingStepMemory? = null

    /** Whether the dash's down button in its map mode is the info ring's switch: the rider has not given it another action ([com.reau.app.aa.JoystickBindings.infoRingControl]). */
    @Volatile var infoRingPress = true

    /** Whether the info ring is on the video now: its switch is on, the rider has not hidden it with the joystick and the screen is a navigation one. */
    val infoVisible: Boolean get() = !wallpaperMode && infoChosen
    private val infoChosen: Boolean get() = ringCycleOn && RingCycle.info(ringStep) && !ringsAwayForScreen

    /**
     * The info ring stays off the dash's own app menu and the other apps' screens (the cropped picture of those screens has no room for
     * it): the rider's choice is kept as it is and comes back with the navigation. A screen not known yet hides nothing.
     */
    private val ringsAwayForScreen: Boolean
        get() = aaScreen == com.reau.app.aa.AaScreen.MENU || aaScreen == com.reau.app.aa.AaScreen.APPS

    /**
     * Whether the dash's maneuver ring is on the glass now: the rider's switch, or with it off the joystick's and the screen's choice,
     * or a call, or the dash's analog screen. The info ring on the right shows and hides by this same answer.
     */
    val ringVisible: Boolean get() = ringOn

    /**
     * The screen of Android Auto changed. With the maneuver switch off, Waze and Google Maps show the maneuver ring and any other screen hides
     * it (a screen not known yet changes nothing); the card goes at once. The info ring goes away on the menu and the apps and comes back, as
     * the rider left it, with the navigation ([ringsAwayForScreen]): that is on the video, with no card.
     */
    fun ringFollowsScreen(screen: com.reau.app.aa.AaScreen) {
        if (screenMovedRings(screen)) socket?.let { sock -> sendRouteCard(sock) }
    }

    /** [ringFollowsScreen] without the card: true when the screen put the maneuver ring on or off the glass. */
    internal fun screenMovedRings(screen: com.reau.app.aa.AaScreen): Boolean {
        val awayBefore = ringsAwayForScreen
        aaScreen = screen
        if (ringCycleOn && awayBefore != ringsAwayForScreen) {
            val where = if (ringsAwayForScreen) "away" else "back (${if (RingCycle.info(ringStep)) "shown" else "hidden by the joystick"})"
            com.reau.app.data.RideDiagnostics.log("dash", "info ring $where for the screen of Android Auto ($screen)")
        }
        return ringAfterScreen(screen)
    }

    internal fun ringAfterScreen(screen: com.reau.app.aa.AaScreen): Boolean {
        if (wallpaperMode) return false
        val nav = when (screen) {
            com.reau.app.aa.AaScreen.NAV -> true
            com.reau.app.aa.AaScreen.MENU, com.reau.app.aa.AaScreen.APPS -> false
            com.reau.app.aa.AaScreen.UNKNOWN -> null
        }
        if (maneuverCircleEnabled || !ringByPress.screen(nav)) return false
        com.reau.app.data.RideDiagnostics.log("dash", "ring ${if (ringByPress.shown) "shown" else "hidden"} for the screen of Android Auto ($screen)")
        onRingChange?.invoke(com.reau.app.video.ButtonText.ringNote(ringByPress.shown, "screen $screen"))
        return true
    }

    /**
     * Android Auto's guidance, every one of them, before the card is made from it: a route that starts shows the maneuver ring again when the
     * joystick's middle had hidden it ([RingByPress.route]). The card with it goes with the guidance's own, within a second.
     */
    internal fun ringFollowsRoute(guidance: NavGuidance) {
        if (!ringByPress.route(guidance, clockMs()) || maneuverCircleEnabled) return
        com.reau.app.data.RideDiagnostics.log("dash", "ring shown for a new route")
        onRingChange?.invoke(com.reau.app.video.ButtonText.ringNote(ringByPress.shown, "new route"))
    }

    /** Android Auto's status says there is no route ([RingByPress.noRoute]); it comes apart from the guidance, which does not repeat itself. */
    internal fun onNoRoute() = ringByPress.noRoute(clockMs())

    /** The screen of Android Auto as last told by [ringFollowsScreen]: the rings are away on the menu and the apps. */
    @Volatile private var aaScreen = com.reau.app.aa.AaScreen.UNKNOWN

    /**
     * A press with [code]: the info ring's switch ([RingCycle]) when it is on and the screen is a navigation one (on the menu and the apps the
     * choice stands, so the navigation comes back as the rider left it), and, with the maneuver switch off, the maneuver ring following the mode
     * the code says. True when the maneuver ring changed (the card goes at once); the info ring is on the video and needs no card.
     * With REau's own call card on and the phone ringing or in a call ([callOwnsPress]) the presses are the call's (answer, decline, volume, end) and move no ring: not the
     * maneuver ring (a ride of 23/11/2026 hid it with the press that ended the call and showed it with the one that answered) and not the info ring's switch.
     */
    internal fun ringAfterPress(code: Int): Boolean {
        if (wallpaperMode) return false
        if (callOwnsPress()) return false
        // Under the joystick's volume lock no other command is taken, the info ring's switch included: the joystick says whether the press would be dropped.
        if (infoRingSwitchable && RingCycle.advancesOn(code) && !pressDropped(code)) switchInfoRing(code)
        return !maneuverCircleEnabled && ringByPress.press(code)
    }

    /**
     * Whether the joystick would drop the press of the button [code] (its volume lock, [com.reau.app.aa.JoystickMap.wouldDrop]); the projection sets it. The session's own
     * answer to a press that the joystick drops: nothing, as far as it is its own (the info ring is not switched).
     */
    @Volatile var pressDropped: (code: Int) -> Boolean = { false }

    /** Whether the phone rings or a call goes on with REau's own call card on, so the joystick's presses are the call's and move no ring ([com.reau.app.aa.JoystickMap.callOwnsPress]); the projection sets it. */
    @Volatile var callOwnsPress: () -> Boolean = { false }

    /** Whether a press of the down button may switch the info ring now: it is on, the button is its switch ([infoRingPress]) and the screen is a navigation one. */
    private val infoRingSwitchable: Boolean get() = ringCycleOn && infoRingPress && !ringsAwayForScreen

    /** The down button showed or hid the info ring; the choice is kept for the next projection. */
    private fun switchInfoRing(code: Int) {
        ringStep = RingCycle.next(ringStep)
        runCatching { ringStepMemory?.step = ringStep }
        // Said after the card is on the wire, as the maneuver ring's line is (the log's lock is shared with the video threads).
        infoSwitchLine = "info ring ${onOff(RingCycle.info(ringStep))} by the joystick (0x%02X)".format(java.util.Locale.US, code)
    }

    /** The ride log's line for the info ring's last switch, until the receive loop has said it; only that thread reads and clears it. */
    @Volatile private var infoSwitchLine: String? = null

    /** The ride log's line for a ring changed by a press, with how long after the press came off the socket the card was on the wire. */
    private fun onOff(on: Boolean) = if (on) "on" else "off"

    private fun logRingByPress(code: Int, onTheWireMs: Long) {
        val state = if (ringByPress.shown) "shown" else "hidden"
        com.reau.app.data.RideDiagnostics.log(
            "dash", "ring $state by the joystick (0x%02X), on the wire +%d ms after the press came in".format(java.util.Locale.US, code, onTheWireMs),
        )
        onRingChange?.invoke(com.reau.app.video.ButtonText.ringNote(ringByPress.shown, "joystick 0x%02X".format(java.util.Locale.US, code)))
    }

    // The last maneuver of this guidance the dash could draw, but what a recalculation
    // shows; and whether the ring is keeping it now (said once per stretch in the ride log).
    @Volatile private var lastVisibleManeuver: Int? = null
    @Volatile private var keepingManeuver = false

    /**
     * Push the latest turn-by-turn figures; sent to the dash at 1 Hz. A [maneuver] the dash cannot draw (Waze's
     * `UNKNOWN` on a stretch with no turn ahead, which arrives as the hidden bubble) never reaches the ring: the ring
     * keeps the last maneuver it could draw, or straight on ([ringManeuver]), because with the ring hidden the dash
     * stops passing the map-mode joystick on.
     *
     * [keepMs] ([keepCardMs]): the maneuver is a new one that still says the distance of the one before, so the card before is repeated for that long at most, or until the figures that have it come. Either
     * end sends the card at once.
     */
    @Suppress("LongParameterList") // the parameters are the fields of what it builds (wire format / the data it carries)
    fun updateNavInfo(
        maneuver: Int, primaryDist: Int, primaryUnit: Int,
        totalDist: Int, totalUnit: Int, etaHHMM: String? = null, road: String = "",
        remainingSeconds: Long = DashCommands.REMAINING_OMIT, nextManeuver: Int = DashCommands.NEXT_MANEUVER_NONE,
        nowMs: Long = clockMs(),
        clock: java.time.LocalTime? = null,
        keepMs: Long = 0L,
        primaryMeters: Int? = null,
    ) {
        val shown = ringManeuver(maneuver, lastVisibleManeuver)
        // At the start of a route, with nothing drawable yet, the first card waits up to 300 ms for the first step ([FirstStepWait]); a step that comes in time ends it.
        var stepCame = false
        if (shown != maneuver && lastVisibleManeuver == null) {
            if (firstStep.noStep(nowMs)) scheduleFirstStepDue()
        } else {
            stepCame = firstStep.step(nowMs)
        }
        if (shown != maneuver) {
            if (!keepingManeuver) {
                // Expected at the start of a guidance: Android Auto says "active" a few tens of ms before its first step
                // (22:27:07 on 19/10/2026: active at .143, the right turn at .191), and Waze's UNKNOWN on a stretch with no
                // turn. The ring shows the last turn it could draw, or straight on; the next drawable one replaces it.
                com.reau.app.data.RideDiagnostics.log(
                    "dash",
                    "nav: Android Auto's maneuver 0x%02X cannot be drawn (no step yet, or no turn ahead); the ring keeps 0x%02X"
                        .format(maneuver, shown),
                )
            }
            keepingManeuver = true
        } else {
            keepingManeuver = false
            // A recalculation leaves the turns of the route before behind: with no turn ahead on the new one, the ring says straight on.
            lastVisibleManeuver = if (maneuver in RECALCULATIONS) DashManeuverGlyphs.STRAIGHT else maneuver
        }
        // The arrival time and the time left are rounded to the minute on Android Auto's side and flickered by one minute on the dash
        // (ride of 25/11/2026): a one-minute rise or move shows only after it has lasted ([ArrivalSmoother]).
        val shownEta = arrival.arrival(etaHHMM, nowMs)
        // With no seconds from Android Auto (Waze) the time left is taken from the arrival ALREADY smoothed, never from its raw text: the raw
        // one flickered by a minute (review of 26/11/2026, A1), and the two figures of the card must agree.
        val left = arrival.remaining(remainingSeconds, nowMs).takeIf { it >= 0 }
            ?: clock?.let { AaManeuvers.remainingFromEta(shownEta.orEmpty(), it) } ?: DashCommands.REMAINING_OMIT
        // The maneuver after the next shows from 500 m of the turn and goes only 30 m past it ([NextManeuverGate]): the state is this route's, reset with it.
        nextOn = NextManeuverGate.shown(metersToTurn(primaryMeters, primaryDist, primaryUnit), nextOn)
        val before = nav
        nav = NavFigures(
            shown, primaryDist, primaryUnit, totalDist, totalUnit, shownEta, road, left, nextManeuver, nextOn, meters = primaryMeters,
        ).keeping(before, nowMs, keepMs)
        // After the dash's own exit the projection stays stopped while Android Auto goes on with the same guidance; a new one opens it again, at once.
        if (routeHold.active(nowMs)) reopenProjection()
        // The wait ended by the step: the card and the packet go now, with the maneuver, not at the next second.
        if (stepCame) sendLiveNow()
        // The card that waited for its distance goes now that it came, or when the time is up with no other guidance, not at the next second.
        if (nav?.kept != null || before?.letsGo(nav, nowMs) == true) sendCardIn(keepMs)
    }

    /** When a new maneuver's card waits for its distance; moved only by [keepCardMs], on the thread the guidance comes on. */
    private val distanceWait = DashDistanceWait()

    /** How much longer the card before stays now that Android Auto says [guidance] ([DashDistanceWait]): the keepMs of [updateNavInfo]. To be asked at every guidance, the ones with no route too. */
    internal fun keepCardMs(guidance: NavGuidance): Long = distanceWait.keepMs(guidance, clockMs())

    /**
     * The distance of the last guidance is to be taken as its maneuver's own ([com.reau.app.aa.SettledDistance]): a card that waits for one goes now. On the thread the guidance comes on, after it.
     */
    internal fun onDistanceSettled() {
        if (!distanceWait.settle()) return
        val waiting = nav?.takeIf { it.kept != null && clockMs() < it.keptUntilMs } ?: return
        nav = waiting.copy(kept = null)
        sendCardIn(0L)
    }

    /** The send of a card that waited for its distance; the next one asked for takes its place. */
    @Volatile private var waitedCard: Job? = null

    private fun sendCardIn(ms: Long) {
        waitedCard?.cancel()
        waitedCard = scope.launch(Dispatchers.IO) {
            delay(ms)
            quietBeforeRoutine()
            sendLiveNow()
        }
    }

    /** The wait for the first step of a route: the cards and the nav packet are held back for up to 300 ms at its start. */
    private val firstStep = FirstStepWait()

    /** When the wait is over with no step (Waze, no turn ahead) the straight arrow goes at once, not at the next second. */
    private fun scheduleFirstStepDue() {
        scope.launch(Dispatchers.IO) {
            delay(FirstStepWait.WAIT_MS)
            if (firstStep.due(clockMs())) sendLiveNow()
        }
    }

    /** The route card and the nav packet now, if the dash is streaming and its projection not stopped by the rider ([routeHold]). */
    private fun sendLiveNow() {
        if (_state.value != DashState.STREAMING) return
        socket?.let { sock -> runCatching { routeHold.sendUnlessHeld { sendLiveCard(sock); sendNavPacket(sock) } } }
    }

    /** What the time left and the arrival time of the guidance in course were shown as, so a flicker of one minute does not reach the dash. */
    private val arrival = ArrivalSmoother()

    /** For the tests: what the ring carries now (straight on with no guidance). */
    internal val ringNow: Int get() = navNow?.maneuver ?: DashCommands.NAV_MANEUVER_CONTINUE

    /** No guidance any more: the nav packets stop and the route card goes back to the card with no route (held back, if the dash's exit was confirmed: it counts the time without a guidance). */
    fun clearNavInfo(nowMs: Long = MonotonicClock.nowMs()) {
        nav = null
        routePlaceTitle.forget()
        routeHold.inactive(nowMs)
        arrival.reset()
        forgetLastManeuver()
    }

    /** A guidance's last maneuver never carries over to the next. */
    private fun forgetLastManeuver() {
        lastVisibleManeuver = null
        keepingManeuver = false
        nextOn = false
        firstStep.reset()
        waitedCard?.cancel()
    }

    /**
     * Whether the music card is sent at all: only while the joystick page has a music control in the media mode (or [musicModePlaying])
     * ([com.reau.app.aa.JoystickBindings.mediaControls]). Turned off while the card is up, it is cleared at the next second.
     */
    @Volatile var musicCardAllowed: Boolean = true

    /**
     * Spotify is in front and playing, or paused for less than 5 s ([com.reau.app.aa.MusicMode.cardOn]): the joystick's left, right and centre are the song's keys
     * then, whatever the page says, so the music card goes with its title, artist and buttons even when the page has no music control ([musicCardAllowed]). It stays
     * through the 5 s after a pause (reinforced every 2 s as any shown field) and goes only then. On another screen it is the page's say alone, as before. A change goes out at once: the card comes or is cleared without waiting for the next second.
     */
    @Volatile var musicModePlaying: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (!musicCardAllowed) sendCardsNow()
        }

    /**
     * The pace of the nav mode's entry and the way back to the old one when a quick entry's session fell ([NavEntryPace]): kept here because the one session of the process
     * outlives the link, and the decision is for the next link.
     */
    internal val entryPace = NavEntryPace(clockMs)

    /** How the nav mode's entry waits after each of its four route cards ([navEntryPausesMs]); a test replaces it to read the pauses asked for, with no clock. */
    @Volatile internal var navEntryDelay: suspend (Long) -> Unit = { delay(it) }

    /**
     * Whether the dash is told its zoom state (06 0C), which is what makes its own "ZOOM" with the "-" and "+" show in the map mode.
     * Off, it is never sent: the rider has no zoom on the joystick page, so the dash has no zoom to name. Turned on while streaming
     * it goes out at once.
     */
    var zoomLabel: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            val said = if (value) "on" else "off: the joystick page lacks a zoom control"
            com.reau.app.data.RideDiagnostics.log("dash", "zoom label $said")
            val sock = socket
            if (value && _state.value == DashState.STREAMING && sock != null) {
                scope.launch(Dispatchers.IO) { runCatching { sock.send(DashCommands.zoomIcons()) } }
            }
        }

    // The dash's own music and call cards, at 1 Hz while streaming.
    @Volatile private var nowPlayingPackets: List<ByteArray>? = null


    /** The music card is up on the dash (a test sets it: the cards go through a socket). */
    @Volatile internal var musicShown = false
    // The album's picture: its packets, the picture last sent, and whether the dash still has to get them.
    @Volatile private var coverSlices: List<ByteArray>? = null
    @Volatile private var coverSent: ByteArray? = null
    @Volatile private var coverPending = false
    @Volatile private var callerName: String? = null
    // The call goes on after it is answered: the card says "in call" (05 21 = 0x14) with the same name until the call
    // ends.
    @Volatile private var callerInCall = false
    private var callCardShown = false
    private var lastCardState: DashCommands.CallState? = null

    /**
     * With REau's own call card on ([com.reau.app.dash.CallCards], the "Aviso de chamada no painel" switch) the dash is told nothing of the call: no state (05 21) and no name
     * (05 22) in the cards' round, and "no call" in the 1 Hz status, so it never opens its own call screen. The session still knows the call ([callerName]): the maneuver
     * ring stays shown for it. Turned on in the middle of a call, the one "no call" of the cards' round goes at once, for the dash to close the screen it already opened (only
     * if the round had sent the call before); turned off in the middle of one, the call is sent again at the next round.
     */
    @Volatile var callCardOn = false
        set(value) {
            if (field == value) return
            field = value
            sendCardsNow()
        }

    /**
     * The song on the dash's own music card (title, album, artist), repeated every second, with the card's flags around
     * the text, in this order: music on, the text, no album art, playing or paused.
     */
    fun updateNowPlaying(title: String, album: String, artist: String, playing: Boolean = true, coverJpeg: ByteArray? = null) {
        // A song changed by the rider's tap (next, previous) says its name in the title for a moment, when its metadata comes within the wait ([SongEcho]).
        songEcho.onSong(title)?.let(::echoSong)
        val cardKey = listOf(title, album, artist, playing.toString())
        val cardChanged = cardKey != lastCardKey
        lastCardKey = cardKey
        songNow = title
        val chunks = coverJpeg?.let(DashCommands::albumArtChunks)?.takeIf { it.isNotEmpty() }
        // A new picture goes out once, when the track changes; the same one is not sent again.
        if (chunks == null) {
            coverSlices = null
        } else {
            if (!coverJpeg.contentEquals(coverSent)) {
                coverSent = coverJpeg
                coverPending = true
            }
            coverSlices = chunks
        }
        nowPlayingPackets = listOf(
            DashCommands.musicActive(true),
            DashCommands.nowPlaying(title, album, artist),
            DashCommands.musicCover(chunks != null),
            DashCommands.musicPlaying(playing),
        )
        // The card is repeated every second, so the new song would show up to a second late: a change goes out at once (the cards' own round, with the cover).
        if (cardChanged) sendCardsNow()
    }

    // What the music card says now, to tell a change from Android Auto's repeats; the song alone is what a tap's change is told from.
    @Volatile private var lastCardKey: List<String>? = null
    @Volatile private var songNow: String? = null

    /**
     * The wait for the name of the song a tap changes to ([SongEcho]): the joystick's next-song and previous-song keys open it as they are sent
     * ([songChangeAsked]). Internal so a test puts in a clock of its own.
     */
    @Volatile internal var songEcho = SongEcho()

    /**
     * A key that changes the song was sent to Android Auto: the next song to come in the following [ActionEcho.SONG_WAIT_MS] is the title of the card for
     * [ActionEcho.SONG_SHOW_MS], in the place of the action's name. Not while a call is on the card: the call comes first.
     */
    fun songChangeAsked() {
        if (callerName == null) songEcho.asked(songNow)
        // The music mode's side is sent 250 ms after its tap: its action's name is already in the title, and is held from here to the end of the wait too.
        val label = songLabel
        if (label != null && echo.current() == label && songEcho.waiting()) echo.show(label, songEcho.remainingMs())
    }

    // The text of the song change's action name that is the echo now (null before any): what tells it from another action's, which is not held.
    @Volatile private var songLabel: String? = null

    /**
     * [echoAction] for a tap that changes the song: the action's name ("Next song") stays in the title until the new song's name replaces it or the wait for it
     * ends ([SongEcho.remainingMs]), and not only for [ActionEcho.SHOW_MS], so the title does not go back to the street for a moment before the name comes.
     */
    fun echoSongAction(text: String): Boolean {
        val said = text.trim()
        val taken = said.isNotEmpty() && echo.show(said, maxOf(ActionEcho.SHOW_MS, songEcho.remainingMs()))
        if (taken) songLabel = said
        return taken
    }

    /** [name] (cut and in the dash's letters already) as the title: the echo's own place, longer; the log says it, never the name. */
    private fun echoSong(name: String) {
        if (callerName == null && echo.show(name, ActionEcho.SONG_SHOW_MS)) com.reau.app.data.RideDiagnostics.log("dash", "action echo: the new song's name")
    }

    /** Nothing playing; the last card is no longer repeated, and the dash is told once there is no song. */
    fun clearNowPlaying() {
        nowPlayingPackets = null
        coverSlices = null
        coverSent = null
        lastCardKey = null
        songNow = null
    }

    /** The call as the status packets say it every second: ringing, in a call, or none. */
    private fun callNow(): DashCommands.CallState = when {
        callerName == null || callCardOn -> DashCommands.CallState.NONE
        callerInCall -> DashCommands.CallState.IN_CALL
        else -> DashCommands.CallState.RINGING
    }

    /**
     * A call ringing, or answered and going on ([inCall]); its card goes out at once and every
     * second until [clearCaller].
     */
    fun showCaller(name: String, inCall: Boolean = false) {
        val ringBefore = ringOn
        callerName = name
        callerInCall = inCall
        ringAfterCall(ringBefore)
        sendCardsNow()
    }

    /** The call is over; the card is cleared at once. */
    fun clearCaller() {
        if (callerName == null) return
        val ringBefore = ringOn
        callerName = null
        callerInCall = false
        ringAfterCall(ringBefore)
        sendCardsNow()
    }

    /** The call came or went and the ring changed with it (it was hidden by the switch): the route card goes at once, not at the next second. */
    private fun ringAfterCall(before: Boolean): Boolean {
        if (ringOn == before) return false
        com.reau.app.data.RideDiagnostics.log("dash", "ring ${if (ringOn) "shown" else "hidden again"} for the call")
        socket?.let { sock -> sendRouteCard(sock) }
        return true
    }

    private fun sendCardsNow() {
        if (_state.value == DashState.STREAMING) scope.launch(Dispatchers.IO) { sendCards() }
    }

    /**
     * One round of the cards: the call card (or its clear, once) and the music card. The album's picture goes after, out of the
     * monitor: its slices take up to 0.66 s and a call card must not wait for them (A-14).
     */
    private fun sendCards() {
        val sock = socket ?: return
        val cover = synchronized(this) { sendCardsHeld(sock) }
        cover?.let { sendCover(sock, it) }
    }

    /** [sendCards] under the monitor; the album's slices still to send, if any. */
    private fun sendCardsHeld(sock: DashSocket): List<ByteArray>? {
        val caller = callerName?.takeUnless { callCardOn }
        if (caller != null) {
            // The call card: the state then the name, encrypted under the session key.
            val state = callNow()
            // What says the call is its state and the name; the name's packet is encrypted under a fresh random IV each time, so its bytes never repeat.
            val call = byteArrayOf(state.code.toByte()) + caller.toByteArray()
            change.attempt(SendOnChange.CALL, call) {
                val went = runCatching { sock.send(DashCommands.callState(state)) }.getOrDefault(false)
                runCatching { sock.send(DashCommands.callStateAfter()) }
                auth?.sessionKey?.let { key -> runCatching { sock.send(DashCommands.callNotify(caller, key)) } }
                went
            }
            if (!callCardShown || state != lastCardState) {
                com.reau.app.data.RideDiagnostics.log("dash", "call card shown (${state.name.lowercase()})")
            }
            lastCardState = state
            callCardShown = true
        } else if (callCardShown) {
            runCatching { sock.send(DashCommands.callState(DashCommands.CallState.NONE)) }
            runCatching { sock.send(DashCommands.callStateAfter()) }
            change.forget(SendOnChange.CALL) // the next call is a first one
            com.reau.app.data.RideDiagnostics.log("dash", "call card cleared")
            callCardShown = false
        }
        val music = nowPlayingPackets.takeIf { musicCardAllowed || musicModePlaying }
        if (music != null) {
            // Each of the four (the light, the text, the cover's flag, the play state) by its own first TLV, so a play or a pause sends the 05 19 alone.
            for (packet in music) {
                change.attempt(DashStats.sentKey(packet) ?: SendOnChange.MUSIC, packet) { runCatching { sock.send(packet) }.getOrDefault(false) }
            }
            if (!musicShown) com.reau.app.data.RideDiagnostics.log("dash", "music card shown")
            musicShown = true
            return coverDue()
        } else if (musicShown) {
            val off = DashCommands.musicActive(false)
            change.attempt(DashStats.sentKey(off) ?: SendOnChange.MUSIC, off) { runCatching { sock.send(off) }.getOrDefault(false) }
            // The card that comes back later shows whole, even with the song it had.
            SendOnChange.MUSIC_BODY.forEach(change::forget)
            com.reau.app.data.RideDiagnostics.log("dash", "music card cleared")
            musicShown = false
        }
        return null
    }

    /** The album's picture, once: its slices, taken by the one round that sends them; the card's flag said it comes. */
    private fun coverDue(): List<ByteArray>? {
        val slices = coverSlices ?: return null
        if (!coverPending) return null
        coverPending = false
        return slices
    }

    /** The album's slices with a pause between them. */
    private fun sendCover(sock: DashSocket, slices: List<ByteArray>) {
        for ((i, slice) in slices.withIndex()) {
            if (i > 0) Thread.sleep(DashCommands.COVER_PAUSE_MS)
            runCatching { sock.send(slice) }
        }
        com.reau.app.data.RideDiagnostics.log("dash", "album picture sent in ${slices.size} slices")
    }

    /**
     * Route card with the LIVE nav figures patched in. The template's captured
     * values (7.9 km / glyph 0x3C / ETA 03:03) must never reach the dash once
     * real guidance is running — the card repeats at 1 Hz and would stomp the
     * activeNavPacket numbers every second.
     */
    private fun liveRouteCard(projectionOn: Boolean): ByteArray {
        val n = shownNav()
        // For a moment after a joystick tap the title is the short name of its action ([echo]), guiding or not. After it, with "Informações no
        // título", the info ring's page in its turn ([infoTitle], never near the maneuver); at the street's turn, or with the option off, the rest.
        // The info's clock waits while the echo is the title ([InfoTitle.hold]): the page that was showing is not cut short by it.
        val echoNow = echo.current()
        if (echoNow != null) infoTitle.hold()
        val said = echoNow ?: infoTitle.page(n?.turnMeters, titlePagesShown)
        // Last of all in the title, and never in a call: the route's destination and the road, in the place of the next street for a moment ([RoutePlaceTitle], a trial).
        val echoed = said ?: routePlaceNow(n)
        if (said != null) routePlaceTitle.hold()
        cardTitleOverride = echoed
        // The action's name or the page for a moment, else the street while guiding, else REau.
        return if (n != null) guidingRouteCard(n, echoed ?: n.road.ifBlank { destinationName }, projectionOn)
        else DashCommands.idleRouteCard(if (ringOn) idleCard else DashIdleCard.HIDDEN, echoed ?: destinationName, projectionOn, clockHHMM())
    }

    /** The route card of a guidance in course: its glyph (what [ringGlyph] says), its distances, its times; the one rule of the live card and of the cards of [enterNavMode]. */
    private fun guidingRouteCard(n: NavFigures, title: String, projectionOn: Boolean): ByteArray = DashCommands.routeCard(
        title, projectionOn,
        maneuver = ringGlyph(n),
        primaryUnit = n.primaryUnit,
        totalDist = n.totalDist,
        totalUnit = n.totalUnit,
        etaHHMM = n.eta,
        decimalComma = decimalComma(),
        remainingSeconds = n.remaining,
        nextManeuver = nextShown(n),
        proximity = proximityBar(n),
        etaNone = noTimeText(n),
    )

    /** What [noTimeText] said in the log last. */
    @Volatile private var noTimeSaid = NoTimeTrial.AS_NOW

    /**
     * The trial of the arrival time when the navigation app gives neither a time nor how long is left ([NoTimeTrial]): what goes in the time's place then; null with
     * the trial as now, and whenever either is known, and the card is what it always was.
     */
    private fun noTimeText(n: NavFigures): String? {
        val trial = DashTrials.noTime
        if (trial == NoTimeTrial.AS_NOW || DashCommands.etaDigits(n.eta) != null || n.remaining >= 0) return null
        if (noTimeSaid != trial) {
            noTimeSaid = trial
            com.reau.app.data.RideDiagnostics.log("dash", "no arrival time from the app: the card says trial_no_time=${trial.key} in its place")
        }
        return when (trial) {
            NoTimeTrial.KNOWN -> "1234"
            NoTimeTrial.DASHES -> "----"
            NoTimeTrial.SPACES -> "    "
            NoTimeTrial.AS_NOW -> null
        }
    }

    /**
     * A card of the entry into the navigation ([enterNavMode]) with what the live card would send at that instant, so the dash is never shown the template's
     * arrival pin (0x3C) between a new link and the first live card (measured on the dash's behaviour: ~1.8 s of pin at every reconnection with a guidance in
     * course): the guidance's maneuver while guiding, the hidden bubble with the ring off, else the template as ever. The title stays the destination's.
     */
    private fun entryRouteCard(projectionOn: Boolean): ByteArray {
        val n = shownNav()
        return when {
            n != null -> guidingRouteCard(n, destinationName, projectionOn)
            !ringOn -> DashCommands.standbyRouteCard(destinationName, projectionOn)
            else -> DashCommands.routeCard(destinationName, projectionOn)
        }
    }

    /** The route's destination and the road in the title's turns ([DashTrial.ROUTE_PLACE]); a test puts in one with a clock of its own. */
    @Volatile internal var routePlaceTitle = RoutePlaceTitle(log = { com.reau.app.data.RideDiagnostics.log("dash", it) })

    /** What Android Auto says of the route now, for the trial [DashTrial.ROUTE_PLACE]; both blank with the trial off. Said before [updateNavInfo]. */
    fun routePlace(destination: String, road: String) {
        if (DashTrials.on(DashTrial.ROUTE_PLACE)) routePlaceTitle.said(destination, road)
    }

    private fun routePlaceNow(n: NavFigures?): String? {
        if (!DashTrials.on(DashTrial.ROUTE_PLACE)) return null
        if (callerName != null) {
            routePlaceTitle.hold()
            return null
        }
        return routePlaceTitle.title(n?.turnMeters)
    }

    /**
     * What the last route card said as its title when it was not the street: the echo of a tap or a page of the info, null when it was the street
     * itself. The nav packet's street (05 01) is the same field of the dash as the card's title and both go every second, a few tens of
     * milliseconds apart: if the packet kept saying the street, it would take the page or the name from the dash a moment after each card, and
     * the title would flip between the two (the ride of 23/11/2026). So the packet says what the card said, and the turns of the info are decided
     * in one place only, by the card. Both packets cut the words at [DashCommands.ROAD_MAX], so a long street is the same cut street in the two.
     */
    @Volatile private var cardTitleOverride: String? = null

    /**
     * The info ring's pages in the title of the card ("Informações no título", [InfoTitle]) in the place of the ring on the video. Internal so a test
     * puts in a clock and a log of its own; whoever has the weather sets its source and its switch.
     */
    @Volatile internal var infoTitle = InfoTitle(log = { com.reau.app.data.RideDiagnostics.log("dash", it) })

    /** The pages are in the title unless the rider hid the info with the joystick's button (the same switch as the ring's: [RingCycle]). */
    private val titlePagesShown: Boolean get() = RingCycle.info(ringStep)

    /**
     * The echo of the joystick tap in the title of the card ([ActionEcho]): its name for [ActionEcho.SHOW_MS], and when that runs out the title
     * goes back to what it was. Both moments send the card at once, not at the next second of the card's loop. Internal so a test puts in a
     * clock and a wait of its own.
     */
    @Volatile internal var echo = TimedShow<String>(
        ActionEcho.SHOW_MS,
        schedule = { delayMs, action ->
            val job = scope.launch(Dispatchers.IO) {
                delay(delayMs)
                action()
            }
            ({ job.cancel() })
        },
        changed = ::sendTitleNow,
    )

    /**
     * Whether the name of a tap's action is shown as the card's title (the rider's "Eco da ação" switch); on by default. Switched off while
     * one shows, the title goes back at once.
     */
    var actionEcho: Boolean
        get() = echo.enabled
        set(value) {
            echo.enabled = value
        }

    /**
     * Shows [text] as the title of the card for [ActionEcho.SHOW_MS], in the place of the echo before it. Returns whether it was taken (not
     * when the echo is off or the text is empty); the card is sent only while streaming.
     */
    fun echoAction(text: String): Boolean {
        val said = text.trim()
        return said.isNotEmpty() && echo.show(said)
    }

    /**
     * The status heartbeat (the battery, the volumes, the call) sent now, not at the next second of its loop: after a volume step the dash's bar
     * moves at once. The same packet the loop makes; nothing is sent out of the streaming.
     */
    fun sendStatusNow() {
        if (_state.value != DashState.STREAMING) return
        val sock = socket ?: return
        scope.launch(Dispatchers.IO) {
            runCatching { sendStatus(sock, phoneStatusProvider()) }
        }
    }

    /**
     * The status packet (the battery, the volumes, the call, the weather, the heading) as it is now, sent when it differs from the one the dash has
     * or, as the keep-alive and the reinforcement of a shown field, every second lap of the 1 Hz loop, about 2 s ([SendOnChange.REFRESH_MS]). True when a send was made.
     */
    private fun sendStatus(sock: DashSocket, status: DashCommands.PhoneStatus?): Boolean {
        val packet = DashCommands.heartbeat(weather = weatherProvider(), status = status, call = callNow())
        return change.attempt(SendOnChange.STATUS, packet) { runCatching { sock.send(packet) }.getOrDefault(false) }
    }

    /**
     * The rider said yes to the dash's own "Exit navigation?" (it sends 0x12 only then): the projection to the dash STOPS (the owner's
     * decision of 28/11/2026; measured in the dash's behaviour). After the 06 80 answer go "navigation off" (06 05 = 0xAA, [DashCommands.exitProjectionIdle]) and
     * "projection off" (05 56 = 0xAA, [DashCommands.projectionStop]), and from then on nothing that would bring the dash back: no projection flag, no route card and no
     * nav packet (both carry 06 05 = 0x55; none is sent empty either, they simply stop), and no video ([sendRtp] lets nothing through and [onProjectionPaused] has the
     * stream stopped). The dash, with no flag and no video, shows its own screen; it does not come back by itself while the link lives, but the link's end ends the stop.
     *
     * What goes on: the session with the dash (its telemetry and its buttons come as before, the status, the time, the music and the call cards go), and Android
     * Auto's own session, which is told nothing (the sound, the music and a call are untouched). No watch takes the missing video for a failure: the RX watchdog hears
     * the dash, the video's own watch counts failed sends and none is made, the first-ack watch of a link that comes up stopped is told not to wait for a frame, and
     * the time without the picture is not counted ([ImageGapClock.pausedByRider]).
     *
     * Only a NEW guidance opens it again ([RouteHold], [reopenProjection]): the first guidance after an exit made with none, or one that starts after Android Auto
     * has been without guidance for [RouteHold.NEW_GUIDANCE_AFTER_MS]. The route that was active at the exit goes on in Android Auto (REau tells it nothing), and its
     * updates, and a recalculation (a gap of 1 to 7 s), are the SAME guidance: they open nothing. A change of destination that Android Auto makes without ever being
     * 10 s without guidance reads as a recalculation and opens nothing either (Android Auto does not say the destination to REau). A button of the dash does not open
     * it. A drop and a new link end the stop: the new link enters the navigation ([enterNavMode]) with nothing left of the exit, and the recovery button ends it too ([recoveryReleaseExit]).
     */
    internal fun exitNavigationConfirmed(sock: DashSocket) {
        // The hold knows by itself whether Android Auto's guidance is active, under its own lock (not `nav != null` read before it).
        val sent = routeHold.hold {
            val navOff = sock.send(DashCommands.exitProjectionIdle())
            val projectionOff = sock.send(DashCommands.projectionStop())
            navOff && projectionOff
        }
        // The dash left the projection: the flag, the card and the nav packet that bring it back are new to it, even if they say what they said before.
        change.forget(SendOnChange.PROJECTION)
        change.forget(SendOnChange.ROUTE_CARD)
        change.forget(SendOnChange.NAV)
        ImageGap.clock.pausedByRider(true)
        // The hold is on either way: with the two commands lost the dash stays in the navigation until its own time runs out, but anything sent now would only keep it there.
        com.reau.app.data.RideDiagnostics.log("dash", exitLine(sent))
        runCatching { onProjectionPaused?.invoke(true) }
    }

    /**
     * The dash's 0x0B (09 00): its joystick asks to open the navigation (measured in the dash's behaviour). With the projection stopped by the rider's exit it opens as a new
     * guidance would ([reopenProjection]: 05 56 = 0x55, the route card with 06 05 = 0x55, the nav packet and the video as a new stream, a keyframe first); with nothing stopped it
     * does nothing (the button's own line in the ride log is all there is: after the authentication of every link the dash sends one by itself, and a link starts with nothing stopped).
     *
     * The dash also sends it BY ITSELF, with a constant delay of about 1.8 s (a clock of its own, not a finger), after some events, the rider's yes to "Exit navigation?" among them
     * (the ride of 29/11/2026, with no drop of the link between). One that comes within [Timing.dashOwnOpenQuietMs] of the exit is that one: it is ignored, with a line, and the
     * projection stays stopped; otherwise the exit would be undone at once and the rider could never leave the map. After it, the 0x0B opens as above. [nowMs] is the clock, a test's to
     * make the delay. True when it opened the projection.
     */
    internal fun dashAsksForNavigation(nowMs: Long = MonotonicClock.nowMs()): Boolean =
        when (val release = routeHold.releaseAfterQuiet(nowMs, timing.dashOwnOpenQuietMs)) {
            RouteHold.Release.NotHeld -> false
            is RouteHold.Release.TooSoon -> {
                com.reau.app.data.RideDiagnostics.log("dash", dashOwnOpenIgnoredLine(release.sinceMs))
                false
            }
            RouteHold.Release.Released -> {
                reopenProjection(DASH_OPENED_LINE)
                true
            }
        }

    /**
     * The dash's 0x12 (09 00), which means two things that are the same on the wire: in its map mode with the projection on, the rider's yes to its own "Exit navigation?" box (it
     * sends the 0x12 only on the yes), and, elsewhere, a "back" it may send with no box at all (measured in the dash's behaviour). It is the exit ([exitNavigationConfirmed]) only
     * when REau is in fact projecting the navigation: the session is STREAMING, the projection is not stopped already by the exit nor being recovered, the dash is not on its analog
     * screen (it shows no projection there) and not in its media mode ([panelMode]; a 0x12 there is its back out of the media mode). The guidance of Android Auto is not asked: the
     * box comes in the map mode with the projection on whether Android Auto guides or not, and the exit with none is the owner's decision of 28/11/2026 (the first guidance after it
     * opens the projection again). Anywhere else the 0x12 stops nothing and the ride log says why; Android Auto is told nothing either way. True when it was the exit.
     */
    internal fun backFromDash(sock: DashSocket): Boolean {
        val inMedia = panelMode.current == PanelModeWatch.Mode.MEDIA
        val why = when {
            _state.value != DashState.STREAMING -> "the session is not streaming"
            routeHold.isHeld -> "the projection is already stopped by the exit"
            routeHold.isRecovering -> "the picture is being recovered"
            panelScreen.current == PanelScreen.ANALOG -> "the dash shows its analog screen"
            inMedia -> "the dash is in its media mode"
            else -> null
        }
        if (inMedia) panelMode.leftMedia()
        if (why != null) {
            com.reau.app.data.RideDiagnostics.log("dash", backIgnoredLine(why))
            return false
        }
        exitNavigationConfirmed(sock)
        return true
    }

    // ── The recovery of the dash's picture (a debug build's tool, [PanelRecovery]) ─────────────────────────────────────────────────
    // The same commands "Exit navigation" sends and the entry into the navigation makes ([DashCommands.projectionStop], [DashCommands.exitProjectionIdle],
    // [DashCommands.projectionFrame], [DashCommands.projectionOn], [entryRouteCard]); only the order and the pauses between them are the tool's.

    /** Whether the dash is receiving and the rider's exit does not hold the projection: the recovery has something to act on. */
    internal fun recoveryReady(): Boolean = socket != null && _state.value == DashState.STREAMING

    /**
     * The rider's exit holds the projection on this link and the recovery button was pressed: the hold ends and the projection opens again (05 56 = 0x55, the route
     * card and the nav packet, the video as a new stream, a keyframe first), as a new guidance would make it. False when nothing was held (the normal sequence runs).
     */
    internal fun recoveryReleaseExit(): Boolean {
        if (!routeHold.release()) return false
        reopenProjection(RECOVERY_RELEASED_LINE)
        return true
    }

    /** Whether Android Auto's guidance is on the dash now: the recovery then brings the route card back too (the 06 05 = 0x55 latch it brings back in any case). */
    internal fun recoveryNavigating(): Boolean = nav != null

    /**
     * The navigation latch off (06 05 = 0xAA, the one "Exit navigation" sends, first as there): measured in the dash's behaviour, it makes the dash start its video over, and it
     * takes the latch coming back ([recoveryNavigationOn]) to begin the new one. From here and until [recoveryProjectionOn] no card, nav packet or flag goes. False when it was not
     * sent, and with the rider's exit holding the projection already ([recoveryExitHeld]) nothing is: there is nothing to recover from a projection that is off.
     */
    internal fun recoveryNavigationOff(): Boolean {
        val sock = socket ?: return false
        val sent = routeHold.recoveryBegin { sock.send(DashCommands.exitProjectionIdle()) }
        // The dash left the projection: the flag, the card and the nav packet are new to it, even if they say what they said before.
        change.forget(SendOnChange.PROJECTION)
        change.forget(SendOnChange.ROUTE_CARD)
        change.forget(SendOnChange.NAV)
        return sent
    }

    /** "Projection off" (05 56 = 0xAA, the other one "Exit navigation" sends), right after [recoveryNavigationOff]. False when it was not sent, or the rider's exit holds the projection. */
    internal fun recoveryProjectionOff(): Boolean {
        val sock = socket ?: return false
        return routeHold.sendUnlessExitHeld { sock.send(DashCommands.projectionStop()) }
    }

    /** Whether the rider's exit holds the projection on this link now (the recovery's own hold does not count): the recovery leaves the dash alone. */
    internal fun recoveryExitHeld(): Boolean = routeHold.isHeld

    /** "Projection on" (05 56 = 0x55): the hold ends and the flag goes at once, whatever it said before; not with the rider's exit holding the projection. False when it was not sent. */
    internal fun recoveryProjectionOn(): Boolean {
        routeHold.recoveryEnd()
        val sock = socket ?: return false
        change.forget(SendOnChange.PROJECTION)
        val flag = DashCommands.projectionFrame()
        var wired = false
        routeHold.sendUnlessExitHeld {
            change.attempt(SendOnChange.PROJECTION, flag) { sock.send(flag).also { wired = it } }
            wired
        }
        return wired
    }

    /** The navigation latch (06 05 = 0x55), back after the 06 05 = 0xAA; not with the rider's exit holding the projection. False when it was not sent. */
    internal fun recoveryNavigationOn(): Boolean {
        val sock = socket ?: return false
        return routeHold.sendUnlessExitHeld { sock.send(DashCommands.projectionOn()) }
    }

    /**
     * The route card as it is now, with the live maneuver as the entry into the navigation makes it ([entryRouteCard]); it carries 06 05 = 0x55. Not with the rider's exit
     * holding the projection. False when it was not sent.
     */
    internal fun recoveryRouteCard(): Boolean {
        val sock = socket ?: return false
        change.forget(SendOnChange.ROUTE_CARD)
        val card = entryRouteCard(projectionOn = true)
        var wired = false
        routeHold.sendUnlessExitHeld {
            change.attempt(SendOnChange.ROUTE_CARD, card) { sock.send(card).also { wired = it } }
            wired
        }
        return wired
    }

    /** The recovery is over any way it ended: nothing stays held. */
    internal fun recoveryEnd() = routeHold.recoveryEnd()

    /**
     * A new guidance came with the projection stopped by the rider's exit: the hold is over (the caller's [RouteHold.active] ended it) and the projection opens again.
     * The flag 05 56 = 0x55, the route card (with its 06 05 = 0x55) and the nav packet go at once, whatever they said before, and the video starts again as a new
     * stream, a keyframe first ([onProjectionPaused]). With no link at this moment there is nothing to send: the next one enters the navigation as any link does.
     */
    private fun reopenProjection(line: String = REOPENED_LINE) {
        com.reau.app.data.RideDiagnostics.log("dash", line)
        ImageGap.clock.pausedByRider(false)
        change.forget(SendOnChange.PROJECTION)
        change.forget(SendOnChange.ROUTE_CARD)
        change.forget(SendOnChange.NAV)
        val sock = socket
        if (sock != null && _state.value == DashState.STREAMING) {
            runCatching {
                val flag = DashCommands.projectionFrame()
                change.attempt(SendOnChange.PROJECTION, flag) { sock.send(flag) }
                sendLiveCard(sock)
                sendNavPacket(sock)
            }
        }
        runCatching { onProjectionPaused?.invoke(false) }
    }

    /** The route card sent now with the title it has now (the echo, or what it was). Nothing is sent out of the streaming. */
    private fun sendTitleNow() {
        if (_state.value == DashState.STREAMING) socket?.let { sock -> sendRouteCard(sock) }
    }

    /** The phone's own decimal separator is a comma (pt-BR): the dash writes its distances so (05 0A). */
    private fun decimalComma(): Boolean = java.text.DecimalFormatSymbols.getInstance().decimalSeparator == ','

    /** The route card as it goes to the dash now (internal, for the tests). */
    internal fun routeCardNow(): ByteArray = liveRouteCard(projectionOn = true)

    /** The route card to the dash, unless the dash's exit was confirmed and no new guidance has come ([routeHold]); a failed send is not an error here. */
    private fun sendRouteCard(sock: DashSocket) {
        runCatching { routeHold.sendUnlessHeld { sendLiveCard(sock) } }
    }

    /** The live route card, sent when it differs from the one the dash has (06 05 = 0x55, the "navigating" latch, rides in it). */
    private fun sendLiveCard(sock: DashSocket) {
        if (firstStep.waiting(clockMs())) return // the first step of the route has 300 ms to come ([FirstStepWait])
        val card = liveRouteCard(projectionOn = true)
        change.attempt(SendOnChange.ROUTE_CARD, card) { sock.send(card) }
    }

    /**
     * The maneuver after the next (05 03): shown from 500 m of the turn (the proximity bar below 5) and kept until 30 m past it ([NextManeuverGate], decided in
     * [updateNavInfo]), 0xFF otherwise.
     */
    private fun nextShown(n: NavFigures): Int = if (n.nextOn) n.next else DashCommands.NEXT_MANEUVER_NONE

    /** The proximity bar (05 0C) for the distance to the turn, in metres whatever the unit the dash shows. */
    private fun proximityBar(n: NavFigures): Int {
        val keep = n.maneuver == com.reau.app.dash.nav.DashManeuverGlyphs.FORK_LEFT || n.maneuver == com.reau.app.dash.nav.DashManeuverGlyphs.FORK_RIGHT
        return DashCommands.proximityLevel(n.turnMeters, keep)
    }

    /** The ring's glyph while guiding: the maneuver itself (hiding it never worked). A debug build's arrow test sends its own byte (see [shownNav]). */
    private fun ringGlyph(n: NavFigures): Int = com.reau.app.devtools.ArrowTrial.byte() ?: bubbleManeuver(ringOn, n.maneuver)

    /**
     * The figures the cards and the nav packet are made from: the guidance's, or, while a debug build's arrow test is on
     * ([com.reau.app.devtools.ArrowTrial], which a release does not have: it answers none there), a card with that arrow alone and no distance, even with no
     * guidance. Nothing else reads this: the ring's own logic goes on with [nav].
     */
    private fun shownNav(): NavFigures? = com.reau.app.devtools.ArrowTrial.byte()?.let { trial ->
        nav ?: NavFigures(
            trial, 0, DashCommands.NAV_UNIT_METERS, 0, DashCommands.NAV_UNIT_METERS, null, "", DashCommands.REMAINING_OMIT, DashCommands.NEXT_MANEUVER_NONE,
        )
    } ?: navNow

    /** The phone's clock as 4 digits, the ETA of the idle card's arrival pin. */
    private fun clockHHMM(): String = java.text.SimpleDateFormat("HHmm", java.util.Locale.US).format(java.util.Date())

    // ── Public API ────────────────────────────────────────────────────────

    fun connect(ssid: String, network: android.net.Network? = null) {
        // Flip to CONNECTING synchronously, before launching — otherwise two near-simultaneous
        // callers (the WiFi-reconnect and session-retry paths of the caller both call connect()
        // after an error) can both pass this guard while _state is still IDLE/ERROR, each starting
        // its own runSession() and binding the same fixed UDP ports; the second one's fail() then
        // closes the `socket` field out from under the first, working session.
        // A check and then a write was not one step: two callers could both see IDLE. Now the flip is the check.
        if (!claimConnecting()) return
        // No quick entry is on trial: what an earlier session left (a switch-off ends no trial) is not this one's, not even for a session that fails before its sockets ([NavEntryPace.sessionStarts]).
        entryPace.sessionStarts()
        disconnecting = false
        // Whatever an earlier session still runs (its session coroutine waiting for the dash's answer, its
        // stats line, its cards) is ended before this one starts, and this one gets a number of its own.
        sessionJob.cancel(); statsJob.cancel(); cardsJob.cancel()
        val mine = ++sessionGeneration
        Log.i(TAG, connectLine(ssid, network))
        com.reau.app.data.RideDiagnostics.log("session", connectLine(ssid, network))
        // The session coroutine is stored before it runs (10/12/2026): launched at once, it could fail or end before the store, and a disconnect() in that gap would not
        // find it (and the store would then keep a job the switch-off had already ended). Created not started, stored, then started unless the switch-off came meanwhile.
        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) { runSession(mine, ssid, network) }
        testOnlyBeforeSessionJobStored?.invoke()
        val stored = sessionJob.take(mine, job)
        testOnlyBeforeSessionStart?.invoke()
        // Not started when the slot turned it away, the switch-off came, or this session already failed (a fail() between the claim and the store found no job of this session to
        // end): fail() claims the failure before it cancels the stored job and this look comes after the store, so one of the two always sees the other.
        if (!stored || disconnecting || failedGeneration.get() == mine) sessionJob.release(job) else job.start()
    }

    /**
     * Launches [block] on the IO threads as the job of session [mine] in [slot]: the slot's earlier job is ended, and when a later session already holds the slot the job
     * is turned away, never started ([SessionJobSlot.take]). Stored before it runs, so a disconnect() or a fail() right after finds it. [onStored] runs when the job was
     * taken, before it starts: what a turned-away job must not do (touch what the session that came after it holds) goes there.
     */
    private fun launchFor(mine: Int, slot: SessionJobSlot, onStored: () -> Unit = {}, block: suspend CoroutineScope.() -> Unit): Job {
        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY, block = block)
        if (slot.take(mine, job)) {
            onStored()
            job.start()
        }
        return job
    }

    /** IDLE or ERROR to CONNECTING in one atomic step; false when the session is anything else (or another caller got there first). */
    private fun claimConnecting(): Boolean {
        while (true) {
            val seen = _state.value
            if (seen != DashState.IDLE && seen != DashState.ERROR) return false
            if (_state.compareAndSet(seen, DashState.CONNECTING)) return true
        }
    }

    /**
     * The session's next step, from [from] to [to] in one atomic step; false when the state is no longer [from]: the session failed or was turned off, on another thread, since the last look.
     * Written over that ERROR, the state said the dash was there on a socket already closed and with every watchdog ended, and [connect] refused to begin again: no picture until the rider
     * turned REau off (23/12/2026).
     */
    private fun advance(from: DashState, to: DashState): Boolean {
        testOnlyBeforeAdvance?.invoke(to)
        return _state.compareAndSet(from, to)
    }

    /** Test-only: runs in [advance] right before the state is written, with the state about to come: the gap where another thread can fail the session or turn it off. */
    @Volatile internal var testOnlyBeforeAdvance: ((DashState) -> Unit)? = null

    /** Whether a session numbered [generation] is the one connect() started last, and not being torn down. */
    private fun isCurrent(generation: Int): Boolean = generation == sessionGeneration && !disconnecting

    /** Test-only: the dash is in its media mode as far as the buttons have said (a test waits for it, so a press still on its way is not taken for one that came). */
    internal fun testOnlyPanelInMedia(): Boolean = panelMode.current == PanelModeWatch.Mode.MEDIA

    /** Test-only: which of the session's coroutines are still active, by name. */
    internal fun testOnlyActiveJobs(): Set<String> = buildSet {
        if (sessionJob.isActive) add("session")
        if (statsJob.isActive) add("stats")
        if (cardsJob.isActive) add("cards")
        if (rxJob.isActive) add("rx")
        if (heartbeatJob.isActive) add("heartbeat")
    }

    /** Test-only: the number of the session each loop slot belongs to now, by name, and the session [connect] started last under the name "current". */
    internal fun testOnlySlotOwners(): Map<String, Int> = mapOf(
        "current" to sessionGeneration, "rx" to rxJob.session, "heartbeat" to heartbeatJob.session, "stats" to statsJob.session,
        "projHb" to projHbJob.session, "routeCard" to routeCardJob.session, "navInfo" to navInfoJob.session, "cards" to cardsJob.session,
    )

    /** Test-only: when the dash-stats window started (see [launchStatsLine]). */
    internal fun testOnlyStatsWindowStartMs(): Long = statsWindowStartMs

    /** Test-only: one dash-stats line, as the loop and [disconnect] write it. */
    internal fun testOnlyLogStats(end: Boolean) = logStats(end)

    /** Test-only: runs at the start of [logStats], inside its lock: a test holds a thread here to see whether another one gets in. */
    @Volatile internal var testOnlyInStatsLog: (() -> Unit)? = null

    /** Test-only: whether the session coroutine's job is still stored (ended or not): what a disconnect() finds to end. */
    internal fun testOnlySessionJobHeld(): Boolean = sessionJob.isHeld

    fun startStreaming() {
        if (_state.value != DashState.READY) return
        // Everything the heartbeat loop reads about this stream is in place BEFORE the state says STREAMING (the loop is another thread: reading STREAMING with the old stream's start time, or
        // with the old count of heartbeats, would judge the new stream's silence by the old one's clock).
        streamingStartMs = MonotonicClock.nowMs()
        silenceHold.reset()
        // The "at least 2 heartbeats" before a silence counts against the dash starts again with each stream, so a stream's first turns never inherit the count of the one before.
        sentSinceRx.reset()
        restreamPending = streamsStarted > 0
        streamsStarted++
        // No heartbeat proved that the dash of the kept screen is the same: forgotten before the video is decided.
        if (analogUnproven) forgetCarriedAnalog("no heartbeat of the dash")
        // As a dash that is analog from the start: no first ack is waited for ([videoWithheldByPanel]).
        if (analogCarried) aliveWithoutAck = true
        if (!advance(DashState.READY, DashState.STREAMING)) return
        // The dash's 10 s mark came before the stream: it was alive then, so the stream starts at the pace of one that is (no wait for
        // a mark that does not come again, 12:00:53 to 12:01:08 at 2 fps on 20/10/2026).
        if (clockNoticeBeforeStream) aliveWithoutAck = true
        coverPending = coverSlices != null // a stream is new to the dash: the picture again
        com.reau.app.data.RideDiagnostics.log("session", "→ STREAMING")
        entryPace.streamStarts()
        TimeToPicture.marks.streaming(MonotonicClock.nowMs())
        ImageGap.clock.streaming(MonotonicClock.nowMs())?.let { com.reau.app.data.RideDiagnostics.log("session", it) }
        // Everything is said again to the dash that starts to show (what went while it was authenticating was not for its picture), then the loops go on.
        change.reset()
        // Projection-on route card + faster keep-alive begin now; the loops belong to the session that is current now (see [SessionJobSlot])
        val mine = sessionGeneration
        launchProjectionHeartbeat(mine)
        launchRouteCardKeepAlive(mine)
        launchNavInfo(mine)
        launchCards(mine)
    }

    /**
     * A packet of the video to the dash; nothing while the projection is stopped by the rider's exit or by the recovery (a frame already on its way out of the encoder ends here). The video held
     * while the dash is quiet is held by the output's gate, a whole frame at a time ([onVideoHold]), not here: a packet at a time would leave half a frame.
     */
    fun sendRtp(packet: ByteArray) = sendRtp(packet, 0L)

    /** [sendRtp] for a packet of a big frame, which waits [extraGapNs] more than the pacer's gap before the packet that went before it ([com.reau.app.dash.video.BigFrames]). */
    fun sendRtp(packet: ByteArray, extraGapNs: Long) {
        if (routeHold.isProjectionOff) return
        socket?.sendRtp(packet, extraGapNs)
    }

    /**
     * The Wi-Fi manager has the dash's network up, and it is [now]. When this session's sockets were opened on another one ([opened]; the
     * default is the session's own, a test passes its own) they are bound to a network that is gone ([NetworkSwitch]): the session is lost, as
     * by a loss of the link, and the next one opens on [now]. True then. So it is when the socket was silenced by the loss of its network ([DashSocket.isSilenced]) and the
     * manager hands the same one back. The same network with the socket as it was, or a session with no sockets open, is left alone.
     */
    internal fun networkNow(now: Any?, opened: Any? = linkNetwork): Boolean {
        val sock = socket ?: return false
        val switched = NetworkSwitch.changed(opened, now)
        // The socket told its network is gone sends nothing: if the manager hands the same network again (Android never lost it) the switch is not seen, and the session would sit mute until a watchdog.
        if (!switched && !NetworkSwitch.silencedAndBack(sock.isSilenced(), now)) return false
        val line = if (switched) NetworkSwitch.line(opened, now) else NetworkSwitch.silencedLine(now)
        Log.w(TAG, line)
        com.reau.app.data.RideDiagnostics.warn("session", line)
        fail(if (switched) NetworkSwitch.FAILURE else NetworkSwitch.SILENCED_FAILURE)
        return true
    }

    /**
     * The Wi-Fi manager lost [lost], the dash's network. The socket opened on it ([DashSocket.boundTo], which the socket itself keeps, not this session's field that is set a
     * moment after it) is told ([DashSocket.networkLost]) and sends nothing more: a socket bound to a network that is gone has no network to leave by, and what it sends goes by the
     * next Wi-Fi the phone joins (ride of 05/12/2026). A loss of another network, an old one that comes late for instance, leaves the socket alone. A loss that comes while the
     * sockets are being opened is kept ([lostNetworks]) until told to them when they are in place ([socketOpened]). The session itself is lost by its own watches and by
     * [networkNow], as before. True when the socket was told.
     */
    internal fun networkLost(lost: Any?): Boolean {
        if (lost == null) return false
        lostNetworks.add(lost)
        val sock = socket
        if (sock == null || !sock.boundTo(lost)) return false
        sock.networkLost()
        // Told to its socket: nothing is left to tell a later one, so the same network coming back (a number Android gives again) does not silence the next link for ever.
        lostNetworks.remove(lost)
        return true
    }

    /**
     * The networks the Wi-Fi manager said were lost and no socket has been told of yet, for a loss that came before the sockets of the new link were in place. More than one
     * may wait: the loss of an old network said late must not wipe the loss of the new one that came before it.
     */
    private val lostNetworks = LostNetworks()

    /**
     * The sockets of the new link are [sock], opened on [network]: they are the session's, and told at once when the loss of that network came while they were being opened.
     * (Written before the lost networks are read, and [networkLost] writes its one before it reads the socket: one of the two always sees the other.) Only the loss of this
     * network is let go, and only once told: a network lost once never silences a socket that opens on it later, and another's loss stays for its own sockets. True when the
     * socket was born silenced: the manager handed back a network it had judged dead (Android never lost it), and the link has to be redone ([openSockets] does it).
     */
    internal fun socketOpened(sock: DashSocket, network: Any?): Boolean {
        sock.openedOn = network
        socket = sock
        linkDash = sock.dashAddress.hostAddress.orEmpty()
        // A socket with no network (null) is never taken for a lost one's.
        if (network == null || !lostNetworks.contains(network)) return false
        Log.w(TAG, "the dash's network was lost while the sockets were opened: they send nothing")
        sock.networkLost()
        lostNetworks.remove(network)
        return true
    }

    /** A keyframe went out in [packets] RTP packets: kept for the line written when the dash goes quiet ([SendTail]). */
    fun keyframeSent(bytes: Int, packets: Int) {
        keyframeQuiet.keyframeEnded(MonotonicClock.nowMs())
        stats.sendTail.keyframe(bytes, packets)
        TimeToPicture.marks.keyframeSent(MonotonicClock.nowMs())?.let { com.reau.app.data.RideDiagnostics.log("dash", it) }
    }

    /** A frame went out ([FineTail]): kept for the detail written when the dash goes quiet. */
    fun frameSent(bytes: Int, packets: Int, key: Boolean, maxGapNs: Long) = stats.fine.frame(bytes, packets, key, maxGapNs)

    /** A keyframe starts to go out: the routine sends keep away from it ([KeyframeQuiet]). */
    fun keyframeStarting() = keyframeQuiet.keyframeStarted(MonotonicClock.nowMs())

    /**
     * Before a routine send: waits until it is [KeyframeQuiet.QUIET_MS] from the last keyframe (the dash's link is busiest right after the burst).
     * Returns how long it waited, for the caller to take from its next delay (the pace stays); counts the send as slid in the dash-stats line.
     */
    private suspend fun quietBeforeRoutine(): Long = keyframeQuiet.await().also { if (it > 0L) stats.slid() }

    fun disconnect() {
        // Set FIRST, before anything else — see this flag's own kdoc: closing the socket below
        // unblocks rxJob's blocking receive() with an OS-level exception, and its catch block
        // checks this to know the error is an expected side effect of OUR OWN close(), not a real
        // link failure, so it doesn't call fail() and stomp the IDLE state this function sets below.
        disconnecting = true
        // Only the first of stop and release has anything to end.
        tellDisconnect(socket != null, sessionJob.isHeld, _state.value)
        // Cancel the session coroutine FIRST so it can't race past auth and flip state to
        // READY after we tear down (which would re-trigger streaming on a dead socket).
        sessionJob.end()
        rxJob.cancel(); projHbJob.cancel(); routeCardJob.cancel(); heartbeatJob.cancel(); navInfoJob.cancel()
        cardsJob.cancel()
        statsJob.cancel()
        // A name of a tap still showing is not carried to the next session, and its wait ends here.
        echo.drop(); songEcho.cancel()
        cardTitleOverride = null
        nav = null
        resetPanelScreen()
        // The rider's exit from the navigation belongs to the link it was said on (29/11/2026: it used to outlive the link and kept the dash without a picture for
        // 17 minutes, through 15 new links and the dash's power cycle): the end of the link ends it, and the next link enters the navigation as any link does. What the hold
        // knows of Android Auto's guidance stays as it is when it was held (the same route going on after the dash is back must not read as a new one); with nothing held
        // there is no guidance any more: the next one is new, as for a hold that starts later.
        val wasHeld = routeHold.isHeld
        routeHold.reset()
        if (wasHeld) ImageGap.clock.pausedByRider(false) else routeHold.inactive(MonotonicClock.nowMs())
        // The one session of the process outlives the link: the next link must not start from the figures held back before it (26/11/2026).
        arrival.reset()
        forgetLastManeuver()
        socket?.let { sock ->
            val exit = ExitSequence(MonotonicClock::nowMs).also { exitSequence = it }
            // Each command is told after it: whether it reached the wire and when (ExitSequence), with the timing unchanged.
            fun send(name: String, packet: ByteArray) = exit.step(name, runCatching { sock.send(packet) }.getOrDefault(false))
            val goodbye = Runnable {
                send("projection-stop", DashCommands.projectionStop())
                send("projection-off", DashCommands.projectionOff())
                // Extended exit sequence documented by another open implementation (see
                // DashCommands.exitBack's doc) — best-effort, additive, unverified on real hardware.
                // Meant to give the dash a cleaner exit-to-menu instead of possibly staying "hung"
                // until a power-cycle; each send is independently guarded so one failing never blocks
                // the rest of teardown.
                send("back", DashCommands.exitBack())
                repeat(4) { send("idle", DashCommands.exitProjectionIdle()) }
                repeat(2) { send("boundary", DashCommands.exitSessionBoundary()) }
                sock.close()
                com.reau.app.data.RideDiagnostics.log("session", exit.summary())
            }
            // A guard: today every caller is on the service's worker or the IO scope, but the rider's "disconnect" once called this
            // on the main thread, where Android refuses network: every send above failed with NetworkOnMainThreadException and the
            // dash never heard the session was over (observed in ride logs). On the main thread the goodbye goes out on a thread of
            // its own, waited for briefly so the socket is closed before a next connection opens its own.
            val mainLooper = android.os.Looper.getMainLooper()
            if (mainLooper != null && android.os.Looper.myLooper() == mainLooper) {
                Thread(goodbye, "DashGoodbye").apply { isDaemon = true; start() }.join(GOODBYE_WAIT_MS)
            } else {
                goodbye.run()
            }
            logStats(end = true)
        }
        socket = null
        readings?.flush()
        _state.value = DashState.IDLE
        Log.i(TAG, "Disconnected")
    }

    // ── Internal ──────────────────────────────────────────────────────────

    @Suppress("TooGenericExceptionCaught") // any failure ends this session in ERROR; cancellation is handled above
    private suspend fun runSession(mine: Int, ssid: String, network: android.net.Network? = null) {
        // _state is already CONNECTING — set synchronously by connect() before this coroutine
        // was even launched, so the re-entrancy guard there can't race.
        // A session coroutine that connect() has already replaced opens no socket (it would bind the
        // same ports as the current one).
        if (!isCurrent(mine)) return
        try {
            val sock = openSockets(mine, ssid, network) ?: return
            // Failed, turned off or replaced since its sockets opened: it greets nobody.
            if (!isCurrent(mine) || !advance(DashState.CONNECTING, DashState.AUTHENTICATING)) return
            if (!authenticate(sock, mine, ssid)) return
            enterNavMode(sock)
            // READY is this session's to say only while it is the current one; a replaced session's nav
            // entry went out on a socket already closed and must not move the new session along.
            if (isCurrent(mine) && advance(DashState.AUTHENTICATING, DashState.READY)) {
                Log.i(TAG, "READY ✓")
                com.reau.app.data.RideDiagnostics.log("session", "nav-mode kick sent — READY (waiting for video pipeline)")
            }
        } catch (e: CancellationException) {
            // connect() or disconnect() ended this coroutine on purpose: no failure to report.
            Log.i(TAG, "Session coroutine cancelled (replaced or disconnected)")
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Session error", e)
            // The network that refused the socket is told first, so it is dropped before the projection tries the dash again.
            if (NetworkBlock.isBindRefusal(e) && isCurrent(mine)) onBindResult?.invoke(network, true)
            fail(NetworkBlock.describe(e), mine) // an EPERM says the network was blocked
        }
    }

    /**
     * The session's sockets, with the receive loop, the status heartbeat and the stats line started on them; null
     * after a failure already said through [fail] (the ports in use), or for a session connect() has replaced
     * meanwhile, whose sockets are closed again at once.
     */
    /**
     * A new link's records of what went to the dash and came from it, all started over and handed to the Wi-Fi manager ([DashHeard]): the packet trail, the send tail,
     * the fine detail of 15 s and the flight recorder; and the link's first event writes its own detail ([DashHeard.claimDetail]).
     */
    private fun freshRecorders() {
        stats.trail.clear()
        stats.sendTail.clear()
        stats.fine.clear()
        DashHeard.trail = stats.trail
        DashHeard.tail = stats.sendTail
        DashHeard.fine = stats.fine
        stats.blackBox.clear()
        DashHeard.box = stats.blackBox
        DashHeard.releaseDetail()
        DashHeard.wifiBack()
    }

    @Suppress("TooGenericExceptionCaught") // any failure to open the sockets but a port in use goes to the one try through the local address, or on as it was
    private suspend fun openSockets(mine: Int, ssid: String, network: android.net.Network?): DashSocket? {
        localTried = false
        localProven = false
        val sock = try {
            socketFactory(network)
        } catch (e: java.net.BindException) {
            fail("Port ${DashSocket.RX_PORT}/${DashSocket.CTRL_PORT} in use (${e.message})", mine)
            null
        } catch (e: Exception) {
            // Android refused to bind to the dash's network: the one try through the local address, and if there is none the refusal goes on as it always did.
            openThroughLocalAddress(e, network) ?: throw e
        }
        return when {
            sock == null -> null
            !isCurrent(mine) -> {
                sock.close()
                null
            }
            else -> {
                val bornSilenced = socketOpened(sock, network).also { testOnlyAfterSocketOpened?.invoke() }
                sock.stats = stats; stats.pacer = sock.pacer
                socketsOpenedMs = MonotonicClock.nowMs()
                freshRecorders()
                // The refusal that the local address went around is not a bind that worked: the count of refusals is not started over.
                if (!localTried) onBindResult?.invoke(network, false)
                linkNetwork = network
                linkHistory.clear()
                linkBaselineLogged = false
                linkSsid = ssid
                channelLogged = false
                channelTeller = ChannelCrowd.Teller()
                val statsLine = launchStatsLine(mine)
                // A new link: the dash has been told nothing yet, so every command is the first again.
                change.begin()
                com.reau.app.data.RideDiagnostics.log("dash", "send-on-change on")
                auth = DashAuth(ssid)
                rxFailures.ok()
                authConfirmed = false
                keyExchangeRefusals.clear()
                authRetries = 0
                beginAuthState(network)
                loggedFirstAck = false
                // A new session says again, once, that a text was written in the Latin alphabet for the dash (26/11/2026), and warms ICU up on the IO pool, not on the
                // thread that reads Android Auto (review of 26/11/2026, S1).
                com.reau.app.dash.protocol.DashTransliteration.newSession(scope)
                aliveWithoutAck = false
                streamingStartMs = 0L
                sentSinceRx.reset()
                lastRxMs = 0L
                rxPackets = 0
                notices0906 = 0
                panelNotices.reset()
                // RX loop MUST be running before the burst (early pubkey + no ICMP).
                val receiver = launchReceiveLoop(sock, mine)
                // 1 Hz status heartbeat throughout the session.
                val heartbeat = launchStatusHeartbeat(sock, mine)
                if (endedBeforeJobs(sock, mine, statsLine, receiver, heartbeat)) return null
                if (bornSilenced) {
                    // The sockets came into the world told their network is gone, and nobody asks the session again: lost now, and the next link opens sockets that are not silenced.
                    fail(NetworkSwitch.SILENCED_FAILURE, mine)
                    null
                } else {
                    sock
                }
            }
        }
    }

    /**
     * Whether the session ended after [socketOpened] and before the jobs of [openSockets] were launched: from there on [networkNow] (another thread) can fail it, and so can a
     * switch-off, and [fail] and [disconnect] cancel the jobs that exist when they run, not the ones launched after (10/12/2026: a heartbeat and a stats line left running on a closed
     * socket until the next link). The failure is claimed before the jobs are cancelled and the jobs are written before this look, so one of the two always sees the other.
     * True after ending the jobs this [openSockets] launched ([launched]: not the session's fields, which a later session may already hold) and the socket.
     */
    private fun endedBeforeJobs(sock: DashSocket, mine: Int, vararg launched: Job): Boolean {
        val ended = !isCurrent(mine) || failedGeneration.get() == mine
        if (ended) {
            launched.forEach { it.cancel() }
            sock.close()
            if (socket === sock) socket = null
        }
        testOnlyAfterJobs?.invoke()
        return ended
    }

    /** Not a single packet in the whole wait, from a dash that did speak earlier in this projection: told with the RX watchdog's silences. */
    private fun noteSilentAuthEnd(mine: Int) {
        if (lastRxMs != 0L) return
        val now = MonotonicClock.nowMs()
        noteSilentEnd((now - burstStartMs) / MS_PER_SECOND_SILENT, dashSpoke = DashHeard.agoMs(now) != null, mine)
    }

    /**
     * The sockets on the phone's own address on [network], when [refusal] is Android refusing to bind to it and [LocalAddressRetry.shouldTry] says so; null
     * otherwise (the caller goes on with the refusal). Once per session; the route is proved in [authenticate], never assumed.
     */
    @Suppress("TooGenericExceptionCaught") // a socket that cannot be opened is the refusal standing, said in the log
    private fun openThroughLocalAddress(refusal: Exception, network: android.net.Network?): DashSocket? {
        val facts = runCatching { networkFacts(network) }.getOrDefault(LocalAddressRetry.NONE)
        if (!LocalAddressRetry.shouldTry(NetworkBlock.isBindRefusal(refusal), facts.alive, facts.ipv4 != null, localTried)) return null
        localTried = true
        localCause = NetworkBlock.describe(refusal)
        com.reau.app.data.RideDiagnostics.warn("session", LocalAddressRetry.TRYING_LINE)
        return try {
            localSocketFactory(checkNotNull(facts.ipv4), network)
        } catch (e: Exception) {
            com.reau.app.data.RideDiagnostics.warn("session", LocalAddressRetry.couldNotOpenLine(e.javaClass.simpleName))
            null
        }
    }

    /** The line of the log for a greeting sent again, by what made it go: the dash's 10 s mark, the dash becoming ready, its age while not ready, or the patient pace. */
    private fun resendLine(onNotice: Boolean, greeting: DashReadiness.Greeting, first: Int?, now: Long, resends: Int): String = when {
        onNotice -> "the dash's 10 s mark came with no RSA pubkey — burst sent again now ($resends)"
        greeting.readyMoment -> "the dash is ready now (heartbeat ${DashReadiness.READY_COUNT}): burst sent again ($resends)"
        greeting.notReady(first, firstHeartbeatAtMs, now) -> {
            val age = DashReadiness.counterAt(checkNotNull(first), firstHeartbeatAtMs, now)
            "the dash is only $age s old (ready from ${DashReadiness.READY_COUNT}): burst sent again ($resends)"
        }
        else -> "no RSA pubkey ${timing.keyPatienceMs}ms after the last burst — burst sent again (${greeting.patientSent}/$MAX_BURST_RESENDS)"
    }

    /**
     * The route through the local address is proved (once): a line of the log, and the bind is told as one that worked ([onBindResult] with `false`), which ends
     * the count of refusals and the notice of the rider that the count started (the call that tells it is skipped at the opening of the sockets while the try is
     * still unproved: 25/11/2026).
     */
    private fun noteLocalRouteWorks(mine: Int) {
        if (localProven) return
        localProven = true
        com.reau.app.data.RideDiagnostics.log("session", LocalAddressRetry.WORKED_LINE)
        if (isCurrent(mine)) onBindResult?.invoke(linkNetwork, false)
    }

    /**
     * The wait for the key ended in a session through the local address. Authenticated: the route works (the key can come before the loop's first look).
     * Not: the refusal stands, the network is dropped as if the bind had been refused, before the failure is told.
     */
    private fun endLocalTry(mine: Int) {
        if (authConfirmed) return noteLocalRouteWorks(mine)
        if (!isCurrent(mine)) return
        com.reau.app.data.RideDiagnostics.warn("session", LocalAddressRetry.failedLine(MonotonicClock.nowMs() - burstStartMs))
        onBindResult?.invoke(linkNetwork, true)
    }

    /** One look of the wait at the route through the local address, at [now]: true when it did not answer in time and the refusal stands (already failed through [fail]). */
    private fun localRouteGaveUp(mine: Int, now: Long): Boolean {
        if (localProven) return false
        val from = LocalAddressRetry.proofStartMs(burstStartMs, firstHeartbeat.takeIf { it >= 0 }, firstHeartbeatAtMs)
        when (LocalAddressRetry.proof(auth?.keySeen == true || authConfirmed, now - from, timing.localProofMs)) {
            LocalAddressRetry.Proof.WORKED -> noteLocalRouteWorks(mine)
            LocalAddressRetry.Proof.DID_NOT_ANSWER -> {
                refusalStands(LocalAddressRetry.silentLine(now - from), mine)
                return true
            }
            LocalAddressRetry.Proof.WAIT -> Unit
        }
        return false
    }

    /** The try through the local address ended without a session: the refusal stands, as if the bind had been refused (the network is dropped before the failure is told). */
    private fun refusalStands(line: String, mine: Int, reason: String = localCause) {
        com.reau.app.data.RideDiagnostics.warn("session", line)
        if (isCurrent(mine)) onBindResult?.invoke(linkNetwork, true)
        fail(reason, mine)
    }

    /** The initial burst and the wait for the dash's 07 01 01; false after a timeout, already said through [fail]. */
    private suspend fun authenticate(sock: DashSocket, mine: Int, ssid: String): Boolean {
        Log.i(TAG, "Sending initial burst…")
        sendInitialBurst(sock)
        com.reau.app.data.RideDiagnostics.log(
            "auth", "initial burst sent — waiting for 07 01 01 (${AUTH_TIMEOUT}ms, up to ${DashReadiness.CAP_MS}ms for a dash that is only starting)",
        )

        Log.i(TAG, "Waiting for auth (07 01 01): ${AUTH_TIMEOUT}ms, up to ${DashReadiness.CAP_MS}ms for a dash that is only starting…")
        var lastBurstMs = MonotonicClock.nowMs()
        burstStartMs = lastBurstMs
        var resends = 0
        keyAgain = 0
        val greeting = DashReadiness.Greeting(timing.keyPatienceMs, MAX_BURST_RESENDS)
        while (!authConfirmed && MonotonicClock.nowMs() < authDeadline(burstStartMs)) {
            delay(100)
            val now = MonotonicClock.nowMs()
            // A line of the log must never end the wait: what fails here counts as "not given up".
            if (localTried && runCatching { localRouteGaveUp(mine, now) }.getOrDefault(false)) return false
            // The dash's heartbeat counter says how long it has been on: until it is ready the greeting goes every 2 s ([DashReadiness.WAIT_RESEND_MS], 0.3.x's pace again since 0.4.1), and again when
            // it becomes ready ([DashReadiness.Greeting]).
            val first = firstHeartbeat.takeIf { it >= 0 }
            // Seen at 20:24:02 on 19/10/2026 and 12:00:34 on 20/10/2026: the dash answered with its telemetry but never sent its key,
            // and the key came only with a new attempt (50 ms, 17 s after the first burst). So the burst is sent again every 3 s up to the
            // deadline, and at once when the dash's own 10 s mark comes with no key (the dash has just turned its clock).
            // The request of the 10 s mark is taken (cleared) here; with the key offered meanwhile there is nothing to ask for.
            val onNotice = resendOnNotice.also { if (it) resendOnNotice = false } && auth?.keySeen != true
            val due = greeting.due(first, firstHeartbeatAtMs, now, now - lastBurstMs, auth?.keySeen == true)
            if (!authConfirmed && (onNotice || due)) {
                resends++
                lastBurstMs = now
                com.reau.app.data.RideDiagnostics.log("auth", resendLine(onNotice, greeting, first, now, resends))
                sendInitialBurst(sock)
            }
            sendKeyAgain(sock, now)
        }

        if (localTried) endLocalTry(mine)
        if (!authConfirmed) {
            noteSilentAuthEnd(mine)
            fail(
                authTimeoutReason(
                    heardFromDash = lastRxMs > 0L, ssid = ssid, keySeen = auth?.keySeen ?: true,
                    resends = resends, noticeAfterMs = clockNoticeAfterMs,
                    rssiDbm = linkProbe(linkNetwork)?.rssiDbm, packets = rxPackets,
                    waitedMs = MonotonicClock.nowMs() - burstStartMs,
                    nameAccepted = ssid == acceptedName,
                ),
                mine,
            )
        } else {
            acceptedName = ssid
            sock.dashAnswered()
            Log.i(TAG, "Authenticated ✓")
            com.reau.app.data.RideDiagnostics.log("auth", DashReadiness.keyLine(MonotonicClock.nowMs() - burstStartMs, resends))
            com.reau.app.data.RideDiagnostics.log("auth", "authenticated (07 01 01) — entering nav mode")
            TimeToPicture.marks.authenticated(MonotonicClock.nowMs())
        }
        return authConfirmed
    }

    /**
     * The key went and the dash has not confirmed it: the same packet goes again, at most [MAX_KEY_AGAIN] times a session, for either of two reasons. The dash offered its
     * public key again, [KEY_ANSWER_WAIT_MS] after the last send (ride log: three offers a second after the key, left unanswered until the wait ran out); or it said nothing
     * for [KEY_SILENT_WAIT_MS] (ride log of 22/12/2026: about 30 s without a picture). Both count the wait from the last send, so one never follows the other at once.
     * Only while authenticating; after the dash confirmed, an offer is ignored. A rejection is not silence: it drops the packet ([DashAuth.reset]). The resend for silence is
     * behind [keyInsist]; off, only an offer sends the key again.
     */
    private fun sendKeyAgain(sock: DashSocket, now: Long) {
        val waited = now - keySentAtMs
        val exchange = auth?.takeUnless { authConfirmed }
        if (exchange == null || keyAgain >= MAX_KEY_AGAIN || waited < KEY_ANSWER_WAIT_MS) return
        val offered = exchange.takeKeyAskedAgain()
        val packet = offered ?: exchange.sentKeyPacket()?.takeIf { waited >= KEY_SILENT_WAIT_MS && keyInsist() } ?: return
        keyAgain++
        keySentAtMs = now
        val why = if (offered != null) "public key offered again with no confirmation" else "no answer ${KEY_SILENT_WAIT_MS}ms after the session key"
        com.reau.app.data.RideDiagnostics.log("auth", "$why: session key sent again ($keyAgain/$MAX_KEY_AGAIN)")
        sock.send(packet)
    }

    /** Whether a dash that says nothing about the key is sent it again: always in a release; in the test build, the rider's switch in the group "Avançado". */
    @Volatile var keyInsist: () -> Boolean = { true }

    /**
     * The state of a session's authentication, reset as it opens on [network]. The dash's 10 s mark belongs to the Wi-Fi link, not to the
     * session: after a greeting the dash ignored, the session made again on the same link does not get it again (3 of 3 in the logs of
     * 20/10/2026, which then streamed 15 s at 2 fps), so a mark seen on this link counts as seen for this session too.
     */
    internal fun beginAuthState(network: Any?) {
        clockNoticeAfterMs = -1L
        keySentAtMs = KEY_NOT_SENT
        firstHeartbeat = -1
        engine.reset()
        readings?.onConnectionStart()
        gearGuess.reset()
        analogLink = network
        if (panelScreen.current == PanelScreen.ANALOG && analogCarry.mayCarry(network, MonotonicClock.nowMs())) keepAnalogScreen() else resetPanelScreen()
        clockNoticeBeforeStream = linkNotice.knownOn(network ?: NO_NETWORK)
        resendOnNotice = false
        resentOnNotice = false
    }

    /**
     * The dash's screen changed and with it, perhaps, the ring ([analogDash]): the analog screen puts it on the glass, the digital one gives it back to the rider's choice, so the card and the
     * nav packet go at once, not at the next second, and the ride log and the debug text say it. Nothing when the ring was already as it is now (the switch is on, a call goes on...).
     * True when the ring changed.
     */
    internal fun ringAfterPanelScreen(before: Boolean): Boolean {
        if (ringOn == before) return false
        com.reau.app.data.RideDiagnostics.log("dash", if (ringOn) "ring shown for the analog dash" else "ring back to the rider's choice (digital dash)")
        onRingChange?.invoke(com.reau.app.video.ButtonText.ringNote(ringOn, if (ringOn) "dash analog" else "dash digital"))
        sendLiveNow()
        return true
    }

    /** A connection begins over or ends: nothing is known of the dash's screen, and the owner is told so (it lets go of what it held for an analog dash). */
    private fun resetPanelScreen() {
        analogCarried = false
        analogUnproven = false
        panelScreen.reset()
        panelMode.reset()
        runCatching { onPanelScreen?.invoke(null) }
    }

    /** A session begins over with the dash analog a moment ago: the screen and the owner's hold stay, until the heartbeat proves it or anything says otherwise. */
    private fun keepAnalogScreen() {
        analogCarried = true
        analogUnproven = true
        panelMode.reset()
        com.reau.app.data.RideDiagnostics.log("dash", ANALOG_KEPT_LINE)
    }

    /** The kept analog screen is let go, as when a connection begins over: the video goes to the dash again. Nothing when no screen is being kept. */
    private fun forgetCarriedAnalog(why: String) {
        if (!analogCarried) return
        val ringBefore = ringOn
        analogCarried = false
        analogUnproven = false
        panelScreen.reset()
        com.reau.app.data.RideDiagnostics.log("dash", "the analog screen kept from before is forgotten: $why")
        runCatching { onPanelScreen?.invoke(null) }
        runCatching { ringAfterPanelScreen(ringBefore) }
    }

    /**
     * The dash's own 10 s mark (09 06 55) came in [state]; true for the first of the session. Its time is kept (counted from the
     * first burst) for the log and the failure message; before the stream (authenticating or ready) it also makes startStreaming()
     * count the dash as alive, and while authenticating with no key offered the burst is asked to go out again at once (once a
     * session; the authentication loop sends it).
     */
    private fun noteClockNotice(state: DashState): Boolean {
        linkNotice.seenOn(linkNetwork ?: NO_NETWORK)
        val first = clockNoticeAfterMs < 0
        if (first) clockNoticeAfterMs = (MonotonicClock.nowMs() - burstStartMs).coerceAtLeast(0)
        if (state == DashState.AUTHENTICATING || state == DashState.READY) clockNoticeBeforeStream = true
        if (resendOnClockNotice(state, auth?.keySeen == true, resentOnNotice)) {
            resentOnNotice = true
            resendOnNotice = true
        }
        return first
    }

    /** The dash's first heartbeat of the session: its counter (how long the dash has been on), kept for [DashReadiness]. */
    private fun noteHeartbeat(value: ByteArray) {
        val counter = DashReadiness.counterOf(value) ?: return
        proveKeptAnalog(counter, MonotonicClock.nowMs())
        if (firstHeartbeat >= 0) return
        firstHeartbeatAtMs = MonotonicClock.nowMs()
        firstHeartbeat = counter
        ImageGap.clock.dashAge(firstHeartbeatAtMs, counter)
        com.reau.app.data.RideDiagnostics.log("auth", DashReadiness.ageLine(counter))
    }

    /** The first heartbeat of a session with the analog screen kept proves it or lets it go; every heartbeat is what the next session is proved against. */
    private fun proveKeptAnalog(counter: Int, now: Long) {
        if (analogUnproven) {
            if (analogCarry.sameRun(counter, now)) analogUnproven = false else forgetCarriedAnalog("its heartbeat does not go on from the one before")
        }
        analogCarry.beat(analogLink, counter, now)
    }

    /** When the wait for the key ends: [AUTH_TIMEOUT] from the entry, stretched by a dash that is not ready yet ([DashReadiness.deadlineMs]). */
    private fun authDeadline(burstStart: Long): Long =
        DashReadiness.deadlineMs(burstStart, firstHeartbeat.takeIf { it >= 0 }, firstHeartbeatAtMs)

    /**
     * The burst, and right after it the status as it is now. The burst's last packet is a status too, with the phone's battery and signal but with "no weather"
     * (06 08 = 0xFF) and without what only the status loop knows, and it does not go through [change]: the loop's status, sent a moment before, was held as said
     * while the dash had just lost its weather (ride of 30/11/2026: no weather on the dash for about 3 s after every connection, until the streaming said
     * everything again). So the status is forgotten and said again here.
     */
    private suspend fun sendInitialBurst(sock: DashSocket) {
        for (pkt in DashCommands.initialBurst(HOSTNAME, status = phoneStatusProvider())) {
            sock.send(pkt)
            delay(BURST_PAUSE)
        }
        change.forget(SendOnChange.STATUS)
        runCatching { sendStatus(sock, status = phoneStatusProvider()) }
    }

    /**
     * Nav entry in the exact phone order (the observed nav-open order):
     *   route-card ×4 (establishes destination) → projectionFrame
     *   → navStart once → route-card confirmation.
     */
    private suspend fun enterNavMode(sock: DashSocket) {
        sock.send(DashCommands.navContext()); delay(40)
        sock.send(DashCommands.emptyLists()); delay(40)

        val pace = entryPace.entryStarts()
        com.reau.app.data.RideDiagnostics.log("session", if (pace == NavEntryPace.Pace.QUICK) NAV_ENTRY_LINE else NAV_ENTRY_OLD_LINE)
        for (pause in navEntryPausesMs(pace)) {
            sock.send(entryRouteCard(projectionOn = false))
            navEntryDelay(pause)
        }
        sock.send(DashCommands.projectionFrame()); delay(60)
        sock.send(DashCommands.navPlaceholder()); delay(10)
        sock.send(DashCommands.navStart()); delay(40)                 // start of navigation, ONCE
        sock.send(entryRouteCard(projectionOn = true))
        if (zoomLabel) sock.send(DashCommands.zoomIcons()) // the "-" and "+" by the dash's ZOOM, at a route's start
        Log.i(TAG, "Nav mode kick sent")
    }

    @Suppress("TooGenericExceptionCaught") // a bad packet read ends or skips one turn of the loop, logged
    private fun launchReceiveLoop(sock: DashSocket, mine: Int): Job {
        return launchFor(mine, rxJob) {
            while (isActive) {
                val pkt = try {
                    sock.receiveBlocking() // already on IO: no context switch per packet
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Link dropped (EBADF/ENETUNREACH) — end the loop cleanly instead of crashing the
                    // app. Route through fail() (not just onError) so _state flips to ERROR right
                    // away: without it, a socket death during CONNECTING/AUTHENTICATING/READY (before
                    // the STREAMING-only RX watchdog would ever notice) left the state stuck, and the
                    // only backstop left was the 2-minute give-up timer instead of the retry logic
                    // that's keyed off DashState.ERROR. fail() itself no-ops when this exception is
                    // just our own disconnect() closing the socket to unblock this receive() — see
                    // its kdoc on `disconnecting`.
                    // A loop already ended has no failure of its own: disconnect() and fail() cancel it before they close its socket, and it may wake only after connect()
                    // has begun the next session, between the clearing of [disconnecting] and the new session's number, where fail() would end that one (25/12/2026).
                    if (isActive) {
                        if (disconnecting) Log.i(TAG, "RX loop stopped — our own disconnect closed the socket: ${e.message}")
                        else Log.w(TAG, "RX loop stopped — socket error: ${e.message}")
                        fail("Lost connection to dash — socket error: ${e.message}", mine)
                    }
                    break
                } ?: continue
                receivePacket(pkt, sock, mine)
            }
        }
    }

    /** A packet that reached the receive loop during our own disconnect: the dash answering the exit commands (only its TLV keys are written). */
    private fun noteExitAnswer(pkt: ByteArray) {
        val sequence = exitSequence ?: return
        val keys = runCatching { K1GPacket.parseIncoming(pkt).joinToString(" ") { "%02X%02X".format(it.type, it.sub) } }.getOrDefault("?")
        sequence.reply(keys)?.let { com.reau.app.data.RideDiagnostics.log("session", it) }
    }

    // Packets in a row whose handling threw; a session starts it over.
    private val rxFailures = FailureStreak(RX_EXCEPTIONS_BEFORE_FAIL)

    /**
     * One packet from the dash, handled. An exception from handling it costs that packet and one line in the log (the first of a
     * run, never the bytes): it used to escape the receive coroutine, which had no handler, and take the app down (audit of
     * 20/10/2026). When every packet throws, [RX_EXCEPTIONS_BEFORE_FAIL] in a row, the session fails with a clear reason so that
     * the projection's own retries take over, instead of listening to a dash it cannot make sense of.
     */
    @Suppress("TooGenericExceptionCaught") // whatever a packet makes the handler throw is contained here
    internal fun receivePacket(pkt: ByteArray, sock: DashSocket, mine: Int = sessionGeneration) {
        lastRxMs = MonotonicClock.nowMs()
        if (disconnecting) noteExitAnswer(pkt)
        rxPackets++
        DashHeard.heard(lastRxMs)
        silentDash.heard()
        closer.heard()
        try {
            dispatchIncoming(pkt, sock)
            rxFailures.ok()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val exhausted = rxFailures.failed()
            if (rxFailures.count == 1) {
                com.reau.app.data.RideDiagnostics.warn("dash", "a packet from the dash could not be handled (${e.javaClass.simpleName}); it is dropped")
            }
            if (exhausted) fail("Dash packets keep failing to be handled ($RX_EXCEPTIONS_BEFORE_FAIL in a row, ${e.javaClass.simpleName})", mine)
        }
    }

    /**
     * Whether a key-exchange TLV is taken: no rejection (07 01 not 01) once the dash has confirmed the key, which would start the exchange
     * over and send a new session key to whoever answers first (26/10/2026 review). From any address, as the telemetry (the owner's
     * decision: not every dash is known). Said once per session.
     */
    internal fun keyExchangeAccepted(tlv: com.reau.app.dash.protocol.Tlv): Boolean {
        val lateRejection = authConfirmed && tlv.sub == 0x01 && tlv.value.firstOrNull() != 0x01.toByte()
        if (!lateRejection) return true
        val why = "a rejection after the dash confirmed the key"
        if (keyExchangeRefusals.add(why)) com.reau.app.data.RideDiagnostics.warn("auth", "key exchange packet ignored: $why")
        return false
    }

    // What [keyExchangeAccepted] already said in this session.
    private val keyExchangeRefusals = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** For the tests that drive [dispatchIncoming] through the session's states without a handshake. */
    internal fun stateForTest(state: DashState) {
        _state.value = state
    }

    // Internal (not private) so DashSessionTelemetryTest can feed it a hand-built raw TLV packet
    // directly, without needing a real handshake/dash peer.
    @Suppress("TooGenericExceptionCaught") // the button handler must never end the receive loop
    internal fun dispatchIncoming(pkt: ByteArray, sock: DashSocket) {
        val parsed = K1GPacket.parse(pkt)
        val tlvs = parsed.tlvs
        if (parsed.cutShort) sock.stats?.malformed()
        // Read once, counted from the same list (the socket's stats read the packet a second time).
        sock.stats?.received(tlvs, MonotonicClock.nowMs(), pkt.size)
        // No packet bytes to logcat (the detailed log's DashDump shows them, behind its switch).
        for (tlv in tlvs) {
            if (tlv.type == 0x01 && tlv.sub == 0x01) noteHeartbeat(tlv.value)
            // The screen "Dados da moto" keeps what the dash says, but not the key exchange (07) nor the buttons (09 00).
            val kept = tlv.type != 0x07 && tlv.type != 0x0F && !(tlv.type == 0x09 && tlv.sub == 0x00)
            if (kept) readings?.onValue(tlv.type, tlv.sub, tlv.value)
            // ── Auth (07 xx) ──
            if (tlv.type == 0x07) {
                if (!keyExchangeAccepted(tlv)) continue
                when (val ev = auth?.ingest(tlv)) {
                    is AuthEvent.SendKey -> {
                        Log.i(TAG, "Got RSA pubkey — sending the session key")
                        com.reau.app.data.RideDiagnostics.log("auth", "RSA pubkey received → sending session key")
                        keySentAtMs = MonotonicClock.nowMs()
                        sock.send(ev.packet)
                    }
                    AuthEvent.Confirmed -> { authConfirmed = true }
                    AuthEvent.Rejected -> {
                        authRetries++
                        keySentAtMs = KEY_NOT_SENT
                        // Before the log lines: a copy that falls due at this very moment must find no packet to send.
                        auth?.reset()
                        Log.w(TAG, "Auth rejected — retry #$authRetries")
                        com.reau.app.data.RideDiagnostics.log("auth", "REJECTED — retry #$authRetries")
                        if (authRetries <= 5) sock.send(DashCommands.authRequest())
                    }
                    else -> {}
                }
                continue
            }
            // ── 09 06 55: the dash's pair 5 to 10 s into the stream (measured in its behaviour), answered 06 11. It is not the receipt of a decoded frame: no counter
            // of frames takes it, and the line of the first frame is not written for it. It still stands for "the dash is showing the stream" in the pace and the first-ack watch. ──
            if (tlv.type == 0x09 && tlv.sub == 0x06 &&
                PanelNoticeWatch.isFiftyFive(tlv.value)
            ) {
                if (noteClockNotice(_state.value)) {
                    com.reau.app.data.RideDiagnostics.log("dash", clockNoticeLine(clockNoticeAfterMs))
                }
                if (!loggedFirstAck && confirmsFirstFrame(_state.value)) {
                    loggedFirstAck = true
                    // The picture is taken as up: the resume that waits for it ([com.reau.app.data.ResumeClock]) is told, as before; no line says "first frame" any more.
                    val now = MonotonicClock.nowMs()
                    com.reau.app.data.ResumeClock.shared.confirmed(now)?.let { com.reau.app.data.RideDiagnostics.log("projection", it) }
                }
                noticeLine("09 06 55", ++notices0906, "answered with 06 11")
                sock.send(DashCommands.frameDecodedIdr())
                continue
            }
            // ── 09 06 with another value: a line with the value; the packet goes on with the telemetry as before. ──
            if (tlv.type == 0x09 && tlv.sub == 0x06) {
                com.reau.app.data.RideDiagnostics.log("dash", panelNotices.unknownIdr(tlv.value, MonotonicClock.nowMs(), noticeWhere()))
            }
            // ── 09 04: the dash's echo of the navigation latch REau sends (06 05), measured in the dash's behaviour; it asks for nothing and the video goes on. One line per
            // notice: 55 (latch on) is answered 06 12 as it always was; AA (latch off, at once after REau's 06 05 AA) and any other value are told and go on with the
            // telemetry. It is not the receipt of a decoded frame. ──
            if (tlv.type == 0x09 && tlv.sub == 0x04) {
                com.reau.app.data.RideDiagnostics.log("dash", panelNotices.latchEcho(tlv.value, MonotonicClock.nowMs(), noticeWhere()))
                if (PanelNoticeWatch.isFiftyFive(tlv.value)) {
                    sock.send(DashCommands.frameDecodedP())
                    continue
                }
            }
            // ── 09 00: button / joystick event → echo ack + hand it on ──
            if (tlv.type == 0x09 && tlv.sub == 0x00 && tlv.value.isNotEmpty()) {
                val btn = tlv.value.last()  // 0900 0001 <code>
                val readAtNs = sock.arrivedNs.takeIf { it != 0L } ?: System.nanoTime()
                // The echo, the zoom icons after a zoom and, when the press changes the ring, the card with it: all on the wire before anything
                // is logged (the log's lock is shared with the video and Android Auto threads), so the ring changes as soon as it can.
                val answers = repliesToButton(btn, zoomLabel)
                val ringChanged = ringAfterPress(btn.toInt() and 0xFF)
                val card = if (ringChanged && !routeHold.isProjectionOff) liveRouteCard(projectionOn = true) else null
                val batch = if (card != null && change.offer(SendOnChange.ROUTE_CARD, card)) answers + card else answers
                val allWired = sock.sendBatch(batch)
                if (card != null && change.cardWent(batch.size, answers.size, allWired)) change.sent(SendOnChange.ROUTE_CARD, card)
                val event = com.reau.app.dash.protocol.DashButtonEvent.fromByte(btn)
                if (event is com.reau.app.dash.protocol.DashButtonEvent.JoystickBack) backFromDash(sock) else panelMode.press(btn.toInt() and 0xFF)
                if ((btn.toInt() and 0xFF) == DASH_OPENS_NAVIGATION) dashAsksForNavigation()
                if ((btn.toInt() and 0xFF) in ASKS_FOR_THE_PICTURE) forgetCarriedAnalog("a button of its map mode")
                if (ringChanged) logRingByPress(btn.toInt() and 0xFF, (System.nanoTime() - readAtNs) / NS_PER_MS)
                infoSwitchLine?.let { line ->
                    infoSwitchLine = null
                    com.reau.app.data.RideDiagnostics.log("dash", line)
                }
                Dbg.i(TAG) { "JOYSTICK 09 00 → code 0x${(btn.toInt() and 0xFF).toString(16).uppercase()}" }
                // Handed on right here, on this receive thread: the main thread was
                // one more hop, and it waits whenever the REau screen is busy. The handler only maps the press and
                // queues it to Android Auto's own send thread; a failure in it must not end this loop.
                try {
                    onButton?.invoke(event)
                } catch (e: Exception) {
                    Log.w(TAG, "button handler failed: $e")
                    com.reau.app.data.RideDiagnostics.error("error", "button handler failed: $e")
                }
                continue
            }
            // ── 0F: vehicle-secure telemetry (AES-256-CBC under the session key,
            //    IV = first 16 bytes). This is the dash's instrument-cluster data
            //    (likely trip/odo/fuel/speed/temp). The better-dash reference only
            //    logs these as ciphertext — we actually DECRYPT with our session key
            //    and hand the plaintext on with the telemetry. Not to logcat (the
            //    detailed log has the packet). ──
            if (tlv.type == 0x0F) {
                val key = auth?.sessionKey
                val plain = key?.let { aesDecryptCbc(tlv.value, it) }
                // 0F04 (safe mode) is the one 0F value that is not encrypted; the rest are kept decrypted, or not at all.
                (if (tlv.sub == 0x04) tlv.value else plain)?.let { readings?.onValue(tlv.type, tlv.sub, it) }
                _telemetry.tryEmit(com.reau.app.dash.protocol.TelemetryEvent(System.currentTimeMillis(), tlv.type, tlv.sub, tlv.value, plain))
                continue
            }
            // ── 0C xx: dash → app telemetry (trip/odo/fuel/temp) ──
            if (tlv.type == 0x0C) {
                // 0C26 (about every 5 s): the engine, for the ride log and "Dados da moto" (the state, never the byte).
                if (tlv.sub == 0x26 && tlv.value.size == 1) {
                    engine.onReading(tlv.value[0].toInt() and 0xFF).forEach { com.reau.app.data.RideDiagnostics.log("dash", it) }
                    readings?.onEngine(engine.running)
                }
                _telemetry.tryEmit(com.reau.app.dash.protocol.TelemetryEvent(System.currentTimeMillis(), tlv.type, tlv.sub, tlv.value))
                continue
            }
            // ── 09 08: a guess ("in gear?" or "neutral or clutch?"), for the ride log only; it falls through to the telemetry like the rest of the 09
            // group. A failure of the line never ends the receive loop. ──
            if (tlv.type == 0x09 && tlv.sub == 0x08 && tlv.value.size == 1) {
                runCatching {
                    gearGuess.onReading(tlv.value[0].toInt() and 0xFF, MonotonicClock.nowMs(), speedProvider())
                        ?.let { com.reau.app.data.RideDiagnostics.log("dash", it) }
                }
            }
            // ── 09 07: the dash's screen, analog (55) or digital (AA); the line of the ride log in every build, and the owner told. It falls through to the telemetry. A failure of it never ends
            // the receive loop. ──
            if (tlv.type == 0x09 && tlv.sub == 0x07 && tlv.value.size == 1) {
                runCatching {
                    val ringBefore = ringOn
                    // The dash says its screen: nothing is kept from before any more, and what it says is taken as any change.
                    if (PanelScreen.of(tlv.value[0].toInt() and 0xFF) != null) {
                        analogCarried = false
                        analogUnproven = false
                    }
                    panelScreen.onReading(tlv.value[0].toInt() and 0xFF, MonotonicClock.nowMs())?.let { change ->
                        com.reau.app.data.RideDiagnostics.log("dash", change.line)
                        // The ring first: a failure of the owner of the video below must not leave the dash without it.
                        runCatching { ringAfterPanelScreen(ringBefore) }
                        change.screen?.let { onPanelScreen?.invoke(it) }
                    }
                }
            }
            // Every OTHER incoming event goes on with the telemetry (not in full to logcat; the detailed log's
            // DashDump shows it).
            _telemetry.tryEmit(com.reau.app.dash.protocol.TelemetryEvent(System.currentTimeMillis(), tlv.type, tlv.sub, tlv.value))
        }
    }

    /**
     * One line per 09 06 55 that arrives: how many so far in this session, how long into the stream, in which state, and what REau did about it. They come in pairs,
     * the first 5 to 10 s into the stream. (The 09 04 have their own lines, [PanelNoticeWatch].)
     */
    private fun noticeLine(name: String, n: Int, did: String) {
        com.reau.app.data.RideDiagnostics.log("dash", "notice $name #$n, ${noticeWhere()}: $did")
    }

    /** "7.4 s into the stream, STREAMING": when a notice of the dash came. */
    private fun noticeWhere(): String {
        val into = if (streamingStartMs > 0L) {
            "%.1f s into the stream".format(java.util.Locale.US, (MonotonicClock.nowMs() - streamingStartMs) / 1000.0)
        } else {
            "not streaming"
        }
        return "$into, ${_state.value}"
    }

    /**
     * Keeps the dash clock correct: it only shows what the phone feeds it. Sent when the hour or the minute it shows changes (and at the first turn of the session) and, as
     * every shown field, again every 2 s ([SendOnChange.REFRESH_MS]): the dash has no clock of its own and clears a field it does not receive for about 10 s.
     */
    private fun sendClock(sock: DashSocket) {
        val now = calendarNow()
        change.attempt(SendOnChange.CLOCK, DashCommands.clockShown(now)) {
            runCatching { sock.send(DashCommands.timeSync(now)) }.getOrDefault(false)
        }
    }

    private fun launchStatusHeartbeat(sock: DashSocket, mine: Int): Job {
        return launchFor(mine, heartbeatJob) {
            var n = 0
            while (isActive) {
                val slid = quietBeforeRoutine()
                val status = phoneStatusProvider()
                // The status packet: when it differs from the one the dash has and as the keep-alive, on every second lap (about 2 s; the limit is 1.5 s so that a lap moved by the keyframe wait does not push it to the third).
                if (runCatching { sendStatus(sock, status) }.getOrDefault(true)) stats.heartbeat() // counts the status packets sent
                // The second 1 Hz status packet the dash accepts is the weather's: the heartbeat above already carries both
                // fields (06 08, 06 10), so it is not sent.
                sendClock(sock)
                // The bike's data is asked for once, in the initial burst.
                sampleLink(n)
                runCatching { logChannel(n) } // only a log line: it never stops the heartbeat
                noteSteadyStream()
                n++
                // RX watchdog: once the dash has spoken at all (rxSilenceFails), a long silence means it
                // dropped (out of range / off). UDP gives no error, so detect it here and fail the
                // session instead of streaming into the void while the UI still says "connected".
                val heartbeatsSinceRx = sentSinceRx.tick(lastRxMs)
                noteSilence(heartbeatsSinceRx)
                if (rxSilenceFails(_state.value, lastRxMs, MonotonicClock.nowMs(), rxLimitMs(), heartbeatsSinceRx)) {
                    val silent = (MonotonicClock.nowMs() - lastRxMs) / 1000
                    // The Wi-Fi itself was lost a moment ago (the manager said so): the silence is the Wi-Fi's loss, told as that and not counted as a watchdog.
                    val wifiLostAgoMs = DashHeard.wifiLostAgoMs(MonotonicClock.nowMs())
                    Log.w(TAG, "RX watchdog: no dash packets for ${silent}s — link lost")
                    logSilence(silent, wifiLostAgoMs)
                    // The flight recorder first: a silence's detail is the black box's, and the fine tail then stays out of it ([DashHeard.claimDetail]).
                    logBlackBox("the RX watchdog fired", silent)
                    logLinkAtFailure()
                    probePanel(silent)
                    if (silenceIsTheWatchdogs(wifiLostAgoMs)) com.reau.app.data.ProjectionSummary.current.watchdog("dash-rx")
                    noteSilentEnd(silent, dashSpoke = true, mine)
                    // The wait for a quiet dash to restart itself begins only if this failure is the one that ends the session (fail).
                    val quietLastRx = lastRxMs.takeIf { quietNow() && silenceIsTheWatchdogs(wifiLostAgoMs) }
                    fail("Dash stopped responding — connection lost", mine, quietLastRx)
                    break
                }
                if (rtpStallFails(sock, mine)) break
                // First-ack watchdog: a real gap the RX watchdog above does not catch, because it
                // needs the dash to have spoken at least once — it detects a link that WORKED and
                // then died, not one that never worked in the first place. Confirmed
                // live in a ride log: the dash WiFi cycled through
                // REQUESTING → unavailable → retry for over 6 MINUTES straight (never once reaching
                // CONNECTED again after an initial blip), while this session's socket — still bound
                // to the stale Network from before the blip — kept accepting sendto() calls without
                // throwing (no exception ⇒ no fail() from the RX loop's own catch block either).
                // _state sat in STREAMING the entire time with zero feedback to the rider: the phone
                // showed "transmitting" while the physical dash showed nothing but its own idle
                // compass-ring screen. See firstAckTimedOut's own doc for the pure check.
                val firstAck = firstAckVerdict(
                    loggedFirstAck || aliveWithoutAck, streamingStartMs, MonotonicClock.nowMs(), FIRST_ACK_TIMEOUT_MS,
                    lastRxMs, timing.rxWatchdogMs,
                )
                if (firstAck == FirstAck.ALIVE_WITHOUT_ACK) {
                    aliveWithoutAck = true
                    com.reau.app.data.RideDiagnostics.warn(
                        "dash",
                        "no 09 06 55 after ${FIRST_ACK_TIMEOUT_MS / 1000}s, but the dash answers: the stream goes on (the RX watchdog watches it)",
                    )
                }
                if (firstAck == FirstAck.DEAD) {
                    val waited = (MonotonicClock.nowMs() - streamingStartMs) / 1000
                    Log.w(TAG, "First-ack watchdog: dash never confirmed decoding a frame after ${waited}s — link likely dead")
                    com.reau.app.data.RideDiagnostics.error("error", "first-ack watchdog: no decode ack after ${waited}s → link likely dead")
                    logLinkAtFailure()
                    com.reau.app.data.ProjectionSummary.current.watchdog("dash-first-ack")
                    fail("Dash never showed the video — check the WiFi link", mine)
                    break
                }
                delay((timing.watchdogTickMs - slid).coerceAtLeast(1L))
            }
        }
    }

    /** The line of a silence past the RX watchdog's limit: the watchdog's own, or, with the Wi-Fi lost before it, the Wi-Fi's loss ([silenceIsTheWatchdogs]). */
    private fun logSilence(silent: Long, wifiLostAgoMs: Long?) {
        if (silenceIsTheWatchdogs(wifiLostAgoMs)) {
            com.reau.app.data.RideDiagnostics.error("error", "RX watchdog: dash silent ${silent}s → link lost")
        } else {
            com.reau.app.data.RideDiagnostics.warn("link", wifiLossSilenceLine(silent, wifiLostAgoMs ?: 0L))
        }
    }

    /** The number of the session now: a part built for one session (the video loop) says which it was built for. */
    internal val generation: Int get() = sessionGeneration

    /** The number of the last session that failed, written before its ERROR: which failure an ERROR is (connect() numbers each session); [NO_FAILED_SESSION] before any. */
    internal val failedSession: Int get() = failedGeneration.get()

    /**
     * The video's safety net ([RtpStall]), looked at once a second whatever the silence watch is set to: every video send failing for longer than
     * [Timing.rtpStallMs] ends the session, even with the dash still heard and the control packets going out. True when it did.
     */
    private fun rtpStallFails(sock: DashSocket, mine: Int): Boolean {
        val stalledMs = sock.rtpStall.stalledMs(timing.rtpStallMs)
        if (stalledMs == null || !RtpStall.fails(_state.value, stalledMs)) return false
        val line = RtpStall.line(stalledMs, lastRxMs.takeIf { it > 0L }?.let { MonotonicClock.nowMs() - it })
        Log.w(TAG, line)
        com.reau.app.data.RideDiagnostics.error("error", line)
        logLinkAtFailure()
        com.reau.app.data.ProjectionSummary.current.watchdog("dash-rtp")
        fail(RtpStall.FAILURE, mine)
        return true
    }

    /**
     * One 1 Hz heartbeat tick of the Wi-Fi link: a sample every [LinkReport.SAMPLE_EVERY_TICKS] s into the minute's
     * history, and, every [LinkReport.LOG_EVERY_TICKS] s, a line of the log with the moment and the trend (the ride's
     * baseline, so a drop can be told from a link that was weak all along). Only while streaming: before that the
     * link is the connection's own business.
     */
    private fun sampleLink(tick: Int) {
        if (_state.value != DashState.STREAMING || tick % LinkReport.SAMPLE_EVERY_TICKS != 0) return
        val sample = linkProbe(linkNetwork)
        linkHistory.add(sample)
        if (!linkBaselineLogged || tick % LinkReport.LOG_EVERY_TICKS == 0) {
            linkBaselineLogged = true
            com.reau.app.data.RideDiagnostics.log("link", "${LinkReport.describe(sample)} | ${LinkReport.trend(linkHistory.snapshot())}")
        }
    }

    /**
     * One 1 Hz heartbeat tick of the dash's channel: while streaming, at the first tick and then every [ChannelCrowd.EVERY_TICKS] s, a line of the ride log
     * with how many networks of the cached scan list share the dash's channel ([ChannelCrowd]). The list is only read, never scanned for; with none cached the
     * line says so once and is not repeated until a list shows again. The dash's frequency is the phone's own reading of its link; with none the tick is skipped.
     */
    private fun logChannel(tick: Int) {
        if (_state.value != DashState.STREAMING || (channelLogged && tick % ChannelCrowd.EVERY_TICKS != 0)) return
        val sample = linkProbe(linkNetwork)
        val mhz = sample?.mhz?.takeIf { sample.viaDashNetwork } ?: return
        channelLogged = true
        val nowUs = android.os.SystemClock.elapsedRealtime() * MICROS_PER_MILLI
        channelTeller.look(channelScan(), mhz, linkSsid, nowUs)?.let { com.reau.app.data.RideDiagnostics.log("link", it) }
    }

    /** The state of the reaction to a quiet dash: the video held from 2 s and sent again when the dash speaks ([SilenceHold]). */
    private val silenceHold = SilenceHold(timing.silencePauseMs)

    /** Whether the reaction to a quiet dash is holding the video now; false from the start of every stream (for the tests). */
    internal val holdingVideo: Boolean get() = silenceHold.paused

    /**
     * Whether the reaction to a quiet dash is on (the rider's switch in the group "Avançado" of the test build; a release never has it): the video held from 2 s,
     * the silence watch at 10 s. Off, the dash that goes quiet is lost at 4 s with the video going on, as it was. Read at each beat, so a change counts at once.
     */
    @Volatile var quietReaction: () -> Boolean = { false }

    /** What the ride log last said of [quietReaction], so that it says it when the session begins and when it changes. */
    private var quietSaid: Boolean? = null

    private fun quietNow(): Boolean {
        val on = runCatching { quietReaction() }.getOrDefault(false)
        if (on != quietSaid) {
            quietSaid = on
            com.reau.app.data.RideDiagnostics.log("session", SilenceHold.reactionLine(on))
        }
        return on
    }

    /** The silence that ends the session now: the longer one with the reaction on ([Timing.quietWatchdogMs]), else [Timing.rxWatchdogMs]. */
    private fun rxLimitMs(): Long = if (quietNow()) timing.quietWatchdogMs else timing.rxWatchdogMs

    /**
     * Told, outside every lock, when the dash has been quiet [SilenceHold.PAUSE_AFTER_MS]: whoever makes the video stops it, whole frames, and keeps it stopped
     * ([com.reau.app.stream.VideoLoop.holdVideo]) until [onVideoResume]. Told before anything else of the pause is done, and the heartbeat goes on.
     */
    @Volatile var onVideoHold: (() -> Unit)? = null

    /**
     * Told, outside every lock, when the dash spoke again after the video was held ([SilenceHold.Step.RESUME]): whoever makes the video starts the stream again on its
     * running encoder, with a small keyframe, the output still closed until it comes.
     */
    @Volatile var onVideoResume: (() -> Unit)? = null

    /** How many times a stream has started in this session object, a reconnection being another. */
    @Volatile private var streamsStarted = 0

    /** Set when a stream starts that is not the first of the session (a reconnection after a loss): the first video loop built for it opens with small keyframes ([takeRestream]). */
    @Volatile private var restreamPending = false

    /**
     * Whether the video loop about to be built is the first one of a reconnection (not the first stream of the projection, and not a loop built again for a change of pace, of
     * the navigation or of the analog screen): true once for each reconnection.
     */
    fun takeRestream(): Boolean = restreamPending.also { restreamPending = false }

    /**
     * One look at the dash's silence, in the heartbeat loop: the video is held from [SilenceHold.PAUSE_AFTER_MS] and sent again when the dash speaks (with the reaction on). The
     * silence counts from the dash's last packet or from the start of the stream, the later of the two ([SilenceHold.silentSince]): the entry into the navigation takes about 2 s
     * after the last packet of the authentication, and the video must not be held before its first keyframe has even gone out.
     */
    private fun noteSilence(heartbeatsSinceRx: Int) {
        if (!quietNow()) {
            // The switch went off while the video was held: it goes again.
            if (silenceHold.paused) {
                silenceHold.reset()
                runCatching { onVideoResume?.invoke() }
            }
            return
        }
        val look = silenceHold.look(
            _state.value == DashState.STREAMING, SilenceHold.silentSince(lastRxMs, streamingStartMs), MonotonicClock.nowMs(), heartbeatsSinceRx,
        )
        when (look.step) {
            SilenceHold.Step.PAUSE -> {
                // The gate first, then the line and the failure count: nothing of the video that follows may reach a dash that is not answering.
                runCatching { onVideoHold?.invoke() }
                socket?.rtpStall?.sent()
                com.reau.app.data.RideDiagnostics.warn("session", SilenceHold.pausedLine(look.ms, networkUp(linkNetwork)))
            }
            SilenceHold.Step.RESUME -> {
                // The failures counted before the hold do not count against the first send after it.
                socket?.rtpStall?.sent()
                com.reau.app.data.RideDiagnostics.log("session", SilenceHold.resumedLine(look.ms))
                runCatching { onVideoResume?.invoke() }
            }
            SilenceHold.Step.NONE -> Unit
        }
    }

    /**
     * The quiet watchdog ended the session ([fail] let this failure through: the same session, not torn down) with the dash's Wi-Fi still joined and the reaction on: the app stays out
     * of the dash's way until [QuietGrace.GRACE_MS] after its last datagram, [lastRxMs], so that the dash can restart itself ([QuietGrace]). Whoever steps aside is told ([QuietGrace.onBegan]).
     */
    private fun beginQuietGrace(lastRxMs: Long) {
        when (QuietGrace.shared.begin(lastRxMs)) {
            QuietGrace.Begin.WAIT -> {
                val remaining = QuietGrace.shared.remainingMs()
                com.reau.app.data.RideDiagnostics.warn("session", QuietGrace.beginLine(remaining))
                runCatching { QuietGrace.shared.onBegan?.invoke(remaining) }
            }
            QuietGrace.Begin.IGNITION -> com.reau.app.data.RideDiagnostics.log("session", QuietGrace.IGNITION_LINE)
            QuietGrace.Begin.OVER -> Unit
        }
    }

    /**
     * The session has been STREAMING for a while: from [SilentDash.STEADY_MS] on the dash is talking again, and the run of silent sessions ends ([SilentDash.steady]).
     * Only a dash that is talking now counts (heard in the last [STEADY_HEARD_MS], and the video not held): a stream that is up while the dash is silent is not it. Runs in the
     * heartbeat's coroutine, so it must not throw.
     */
    private fun noteSteadyStream() {
        val since = streamingStartMs
        val now = MonotonicClock.nowMs()
        val heard = lastRxMs > 0L && now - lastRxMs <= STEADY_HEARD_MS
        val talking = heard && !silenceHold.paused
        if (_state.value == DashState.STREAMING && since > 0L && talking) runCatching { silentDash.steady(now - since) }
    }

    /** The session of the last silent end noted ([noteSilentEnd]), so that [fail] does not count it as another kind of end. */
    @Volatile private var silentEndOf = NO_FAILED_SESSION

    /**
     * Session [generation] is about to end with the dash silent for [silentS] s ([dashSpoke]: it had spoken in this projection). With the phone's network to
     * the dash still joined the ride log says so, and the run of such sessions goes on ([SilentDash]: the rider is told at the third).
     */
    internal fun noteSilentEnd(silentS: Long, dashSpoke: Boolean, generation: Int) {
        silentEndOf = generation
        val joined = networkUp(linkNetwork)
        silentDash.silentEnd(joined, dashSpoke)
        if (joined && dashSpoke) closer.silentOnJoinedWifi(silentS * MS_PER_SECOND_SILENT)
        if (joined) com.reau.app.data.RideDiagnostics.warn("session", SilentDash.line(silentS, silentDash.silentRun()))
    }

    /** The Wi-Fi link when a watchdog fires: the moment and the minute before it (the failure's own context). */
    private fun logLinkAtFailure() {
        com.reau.app.data.RideDiagnostics.log("link", LinkReport.atFailure(linkProbe(linkNetwork), linkHistory.snapshot()))
        logTrail("a watchdog fired")
    }

    /** The black box ([PacketTrail]) in the ride log, once for a failure (a watchdog writes it, then [fail] would again). */
    private fun logTrail(why: String) {
        val now = MonotonicClock.nowMs()
        if (now - trailLoggedMs < TRAIL_ONCE_MS) return
        trailLoggedMs = now
        stats.trail.report(why, now).forEach { com.reau.app.data.RideDiagnostics.log("link", it) }
        val open = socketsOpenedMs.takeIf { it > 0L }?.let { "session open for ${(now - it) / MS_PER_SECOND} s" }
        stats.sendTail.reportOnce(why, open)?.let { com.reau.app.data.RideDiagnostics.log("link", it) }
        // The detail of the last 15 s (frames, commands' codes and sizes), unless this event's detail was written already (the black box of a silence); a log never takes the projection down.
        if (DashHeard.claimDetail(now)) runCatching { stats.fine.reportOnce(why).forEach { com.reau.app.data.RideDiagnostics.log("link", it) } }
    }

    /**
     * The flight recorder ([BlackBox]) in the ride log, once for a silence (the watchdog writes it, then [fail] would again): the datagrams of the last seconds with the
     * phone's clock in microseconds, and the summary of their peaks ([BlackBoxReport]). [silentS] is how long the dash has been silent, when known.
     */
    private fun logBlackBox(why: String, silentS: Long?) {
        val now = MonotonicClock.nowMs()
        if (!DashHeard.claimDetail(now)) return
        val box = stats.blackBox
        val lines = BlackBoxReport.lines(why + (silentS?.let { " (dash silent $it s)" } ?: ""), box.snapshot(), box.nowUs())
        lines.forEach { com.reau.app.data.RideDiagnostics.log(BlackBoxReport.TAG, it) }
    }

    /**
     * One probe of the dash's IP stack through the phone's network to it, when the watchdog fires and that network is still up ([PanelProbe]): on a background thread, its
     * answer written to the ride log. It does not hold the reconnection: [fail] goes on at once.
     */
    private fun probePanel(silentS: Long) {
        val network = linkNetwork
        if (network == null || !networkUp(network)) {
            if (network != null) com.reau.app.data.RideDiagnostics.log(BlackBoxReport.TAG, PanelProbe.skippedLine(silentS))
            return
        }
        val dash = linkDash
        scope.launch(Dispatchers.IO) {
            val result = PanelProbe.probe(network, dash)
            com.reau.app.data.RideDiagnostics.log(BlackBoxReport.TAG, PanelProbe.line(result, silentS, dash))
        }
    }

    /** One dash-stats line every [statsEveryMs] while the session lives. */
    private fun launchStatsLine(mine: Int): Job {
        // The window starts only when this job is taken: one turned away (a late launcher of a replaced session) must not start over the window of the session that came after it.
        return launchFor(mine, statsJob, onStored = { synchronized(statsLogLock) { statsWindowStartMs = MonotonicClock.nowMs() } }) {
            while (isActive) {
                delay(statsEveryMs)
                logStats(end = false)
            }
        }
    }

    /**
     * The look at the clock, the window's line, the new start and the log are one step: the line of [launchStatsLine]'s loop and the one of [disconnect] (the cancel of
     * the job is cooperative, so the loop can still be inside) could otherwise go in together, the lines out of order and the window's length wrong. The lock is the
     * innermost one: what runs inside takes only [DashStats]'s own and the log's, which never take this one, and the log hands the line to its writer thread (save the rare roll to a new file, made on the caller's thread).
     */
    private fun logStats(end: Boolean) {
        synchronized(statsLogLock) {
            testOnlyInStatsLog?.invoke()
            val now = MonotonicClock.nowMs()
            val line = stats.windowLine(now - statsWindowStartMs, now)
            statsWindowStartMs = now
            com.reau.app.data.RideDiagnostics.log("dash", if (end) "$line (session end)" else line)
        }
    }

    private fun launchProjectionHeartbeat(mine: Int) {
        launchFor(mine, projHbJob) {
            while (isActive && _state.value == DashState.STREAMING) {
                val slid = quietBeforeRoutine()
                // The projection flag (05 56 = 0x55): when it changes, after each new link and every 2 s as every shown field.
                val flag = DashCommands.projectionFrame()
                // Not while the projection is stopped by the rider's exit: neither the flag nor the reinforcement of every 2 s may say "projecting" then.
                routeHold.sendUnlessHeld { if (change.attempt(SendOnChange.PROJECTION, flag) { socket?.send(flag) == true }) stats.heartbeat() }
                delay((PROJ_HB_MS - slid).coerceAtLeast(1L))
            }
        }
    }

    private fun launchRouteCardKeepAlive(mine: Int) {
        launchFor(mine, routeCardJob) {
            while (isActive && _state.value == DashState.STREAMING) {
                val slid = quietBeforeRoutine()
                socket?.let { sock -> routeHold.sendUnlessHeld { sendLiveCard(sock) } }
                delay((timing.routeCardMs - slid).coerceAtLeast(1L))
            }
        }
    }

    private fun launchNavInfo(mine: Int) {
        launchFor(mine, navInfoJob) {
            while (isActive && _state.value == DashState.STREAMING) {
                val slid = quietBeforeRoutine()
                socket?.let { sock -> routeHold.sendUnlessHeld { sendNavPacket(sock) } }
                delay((timing.routeCardMs - slid).coerceAtLeast(1L))
            }
        }
    }

    /**
     * The nav packet sent when it differs from the one the dash has. With no guidance there is nothing to send, and what the dash holds of the last one is
     * forgotten, so the next guidance's first packet goes whatever it says.
     */
    private fun sendNavPacket(sock: DashSocket) {
        if (firstStep.waiting(clockMs())) return // as the card: the first step of the route has 300 ms to come
        val packet = navPacketNow()
        if (packet == null) {
            change.forget(SendOnChange.NAV)
            return
        }
        change.attempt(SendOnChange.NAV, packet) { sock.send(packet) }
    }

    /** The nav packet (05 02: the maneuver's bubble, the distances) as it goes to the dash now; null with no guidance (and no arrow test). */
    internal fun navPacketNow(): ByteArray? = shownNav()?.let { n ->
        DashCommands.activeNavPacket(
            maneuver = ringGlyph(n),
            primaryDist = n.primaryDist,
            primaryUnit = n.primaryUnit,
            totalDist = n.totalDist,
            totalUnit = n.totalUnit,
            // The street, or what the card's title is now in its place (a tap's name, a page of the info): the same words in both packets.
            road = cardTitleOverride ?: n.road,
            decimalComma = decimalComma(),
            proximity = proximityBar(n),
            nextManeuver = nextShown(n),
        )
    }

    /** The music and call cards, every second while streaming (as the route card). */
    private fun launchCards(mine: Int) {
        launchFor(mine, cardsJob) {
            while (isActive && _state.value == DashState.STREAMING) {
                // The 1 Hz resend is routine and keeps away from the keyframe; a card sent for the rider's own action (sendCards) goes at once.
                val slid = quietBeforeRoutine()
                sendCards()
                delay((ROUTE_CARD_MS - slid).coerceAtLeast(1L))
            }
        }
    }

    /**
     * Internal (not private) so DashSessionTest can drive it directly without a real socket/dash
     * peer — same "not private, tests only" reasoning as [dispatchIncoming].
     *
     * Idempotent per failure episode: a real double-fail sequence was found in a
     * ride log — the RX watchdog (launchStatusHeartbeat) calls this, cancels [rxJob],
     * then closes [socket]. [Job.cancel] is cooperative and does nothing to a coroutine that's
     * currently blocked inside a SYNCHRONOUS call — [rxJob] is blocked in [DashSocket.receive]
     * exactly at that moment, so it doesn't notice the cancellation; closing the socket's
     * underlying fd is what actually unblocks it, with an OS-level error (seen in use: `recvfrom
     * failed: EBADF`) rather than a CancellationException. [launchReceiveLoop]'s catch block then
     * calls THIS function a second time with that confusing low-level message — which, before this
     * guard, overwrote the rider-facing error text with "EBADF (Bad file
     * descriptor)" instead of the real, already-correct "Dash stopped responding" diagnosis, and
     * fired [onError] twice for one underlying event. Guarding on [_state] already being ERROR
     * makes every path into this function safe to call more than once — the first call's diagnosis
     * (and its single [onError] callback) always wins.
     *
     * Also guarded on [disconnecting] — the SAME blocked-in-`receive()`-unblocked-by-`close()` race
     * described above, but racing against a clean [disconnect()] instead of a second real failure:
     * closing the socket to tear down deliberately produces the identical OS-level exception, and
     * without this guard it could reach here and overwrite disconnect()'s own `_state = IDLE` write
     * with ERROR. Found live: `DashSessionFakeDashTest`'s teardown test
     * failed intermittently with "expected IDLE but was ERROR" from disconnect() racing itself, no
     * other test or stale packet involved.
     *
     * [generation] says which session reports the failure (the number connect() gave
     * it; the session's own coroutines pass theirs). A failure of a session that connect() has since replaced is
     * ignored: its socket is already closed, and the current session's is not its to close. The default is the
     * current session, for the watchdogs' tests that drive this directly. Every coroutine of the failed session is
     * cancelled, the session coroutine, the stats line and the cards included: before, those three outlived the
     * failure (the stats line kept writing after ERROR, and the session coroutine could fail or READY a later one).
     */
    internal fun fail(msg: String, generation: Int = sessionGeneration, quietLastRxMs: Long? = null) {
        if (generation != sessionGeneration) {
            Log.i(TAG, "fail() ignored — from a session connect() has since replaced (#$generation, now #$sessionGeneration): $msg")
            com.reau.app.data.RideDiagnostics.log("session", "a failure of an earlier session ignored: $msg")
            return
        }
        if (disconnecting) {
            Log.i(TAG, "fail() ignored — disconnect() already tore this session down cleanly: $msg")
            return
        }
        if (_state.value == DashState.ERROR || !claimFailure(generation)) {
            Log.w(TAG, "fail() called again while already ERROR (ignored, real diagnosis already reported): $msg")
            com.reau.app.data.RideDiagnostics.log("session", "a second cause of the same failure, not told to the rider: $msg")
            return
        }
        Log.e(TAG, "ERROR — $msg")
        silenceHold.reset()
        // Before the state says ERROR: the retry the machine asks for then must find the wait in force.
        quietLastRxMs?.let(::beginQuietGrace)
        ImageGap.clock.lost(MonotonicClock.nowMs(), DashHeard.agoMs(MonotonicClock.nowMs()))
        // A session that ends with the dash silent (noted just before: [noteSilentEnd]) writes the flight recorder, once (the RX watchdog already did), and before the
        // trail, so that the fine tail stays out of a silence ([DashHeard.claimDetail]).
        if (silentEndOf == generation) logBlackBox("the session failed with the dash silent", null)
        logTrail("the session failed")
        com.reau.app.data.RideDiagnostics.error("error", "session fail: $msg")
        // Any end that is not a silent one (noted just before it) is the end of a run of silent sessions.
        if (silentEndOf != generation) silentDash.reset()
        rxJob.cancel(); heartbeatJob.cancel(); projHbJob.cancel(); routeCardJob.cancel(); navInfoJob.cancel()
        // The 5 s stats line and the cards loop have nothing to report once the session is down; left running they
        // wrote a `dash-stats ... tx=0` line every 5 s for as long as the dash stayed away.
        statsJob.cancel(); cardsJob.cancel(); echo.drop(); songEcho.cancel()
        // The session coroutine too (it may be the caller: then it returns right after this, and the
        // cancellation only ends it at its next suspension, which never comes).
        sessionJob.cancel()
        socket?.close(); socket = null
        readings?.flush()
        // The switch-off wins over a failure that gets here after it began, even one that passed the look at [disconnecting] above.
        if (!writeError()) {
            Log.i(TAG, "fail() lost to disconnect() at the last step — ERROR not written: $msg")
            com.reau.app.data.RideDiagnostics.log("session", "a failure after the switch-off, not told to the rider: $msg")
            return
        }
        // A session of a quick entry that falls in its first seconds asks the next link for the old pace ([NavEntryPace]): one line in the ride log says it. After the switch-off's last look, so
        // that a failure that disconnect() won does not count.
        entryPace.fell(msg)?.let { com.reau.app.data.RideDiagnostics.log("session", it) }
        onError?.invoke(msg)
    }

    /**
     * The first failure of session [generation] takes it, in one atomic step; any other gets false. ERROR is only written at the end of fail()'s
     * teardown, after the socket is closed, and closing the socket is what wakes the receive loop with "Socket closed": on a busy phone that loop
     * reached fail() before ERROR was written, passed the look at ERROR, and the rider got two notices for one drop (seen in CI, 11/11/2026).
     * A new session has a new number, so nothing has to be put back.
     */
    private fun claimFailure(generation: Int): Boolean = failedGeneration.getAndSet(generation) != generation

    /** Test-only: runs in [connect] with the session coroutine created and not stored (a disconnect() here finds the earlier session's job, not this one's). */
    @Volatile internal var testOnlyBeforeSessionJobStored: (() -> Unit)? = null

    /** Test-only: runs in [connect] with the session coroutine stored and not started: nothing of the session may have run yet. */
    @Volatile internal var testOnlyBeforeSessionStart: (() -> Unit)? = null

    /** Test-only: runs in [openSockets] right after [socketOpened], the moment [networkNow] on another thread can fail the session before its jobs are launched. */
    @Volatile internal var testOnlyAfterSocketOpened: (() -> Unit)? = null

    /** Test-only: runs at the end of [endedBeforeJobs], when the jobs of [openSockets] are launched and, if the session had ended, cancelled: the exact moment a test can look at them. */
    @Volatile internal var testOnlyAfterJobs: (() -> Unit)? = null

    /** Test-only: runs in [writeError] between the look at [disconnecting] and the write, the gap the atomic step closes. */
    @Volatile internal var testOnlyBeforeErrorWrite: (() -> Unit)? = null

    /**
     * ERROR, written only while [disconnecting] is still false, in one atomic step with the look at the state it replaces: if disconnect() writes IDLE
     * between the look at the flag and the write, the write finds another state and looks again, and sees the flag. False when the switch-off has
     * begun: the state is left to disconnect(). Before, a fail() already past its guards wrote ERROR after disconnect()'s IDLE, and a rider who had
     * turned the projection off was left with an error.
     */
    private fun writeError(): Boolean {
        while (true) {
            val seen = _state.value
            if (disconnecting) return false
            testOnlyBeforeErrorWrite?.invoke()
            if (_state.compareAndSet(seen, DashState.ERROR)) return true
        }
    }

    companion object {
        private const val MS_PER_SECOND_SILENT = 1_000L

        /** No session has failed yet ([failedGeneration]); session numbers start at 0. */
        private const val NO_FAILED_SESSION = -1

        /**
         * Whether the dash's keyframe-decoded notice (09 06 55) confirms the first frame: only while
         * streaming, when a keyframe was really sent. One before (seen on the phone, before any authentication) is
         * still answered and counted, but neither logs "video accepted" nor tells the watchdog the video got through.
         */
        internal fun confirmsFirstFrame(state: DashState): Boolean = state == DashState.STREAMING

        /**
         * The line for the dash's first 09 06 55 of a session, [afterMs] after the first burst. It is the dash's own 10 s clock
         * (it came at +10 s with no video at all in the logs of 20/10/2026), not proof of a decoded frame: the log never says "video accepted".
         */
        internal fun clockNoticeLine(afterMs: Long): String =
            "dash notice 09 06 55 at +%.1f s of the burst (the dash's own 10 s mark; not proof of a decoded frame)"
                .format(java.util.Locale.US, afterMs / 1_000.0)

        /**
         * The RX watchdog: while streaming, a dash that has spoken ([lastRxMs] > 0) and then stays silent past [limitMs] is lost.
         * It used to wait for the 10 s mark or 15 s (the first-ack watchdog) to be armed, so a dash that fell silent right after
         * the stream began took 15 s to be noticed. A dash that never spoke is the first-ack watchdog's.
         */
        /**
         * Whether a silence past the RX watchdog's limit is the watchdog's own event (the dash silent with the phone still on its Wi-Fi), which is counted in the summary
         * (`watchdogs=`, `dash-rx`) and written as `RX watchdog`. With the Wi-Fi of the dash lost before it ([wifiLostAgoMs], from [DashHeard.wifiLostAgoMs]) the silence is
         * only what follows that loss: the session ends the same way, but it is no watchdog (the ride of 27/11/2026 ended at the destination with the ignition off, and the
         * summary said `watchdogs=3` for 2 silences with the Wi-Fi joined).
         */
        internal fun silenceIsTheWatchdogs(wifiLostAgoMs: Long?): Boolean = wifiLostAgoMs == null

        /** The ride log's line for a silence that came after the Wi-Fi was lost: what it is, and that it is not counted. */
        internal fun wifiLossSilenceLine(silentS: Long, wifiLostAgoMs: Long): String =
            String.format(
                java.util.Locale.US,
                "dash silent %ds after the Wi-Fi of the dash was lost %.1f s before: the Wi-Fi's loss, not an RX watchdog (not counted in watchdogs=)",
                silentS, wifiLostAgoMs / 1_000.0,
            )

        /** The ride log's line of the rider's exit from the navigation: what was done, and whether the two commands reached the wire ([sent]). */
        internal fun exitLine(sent: Boolean): String =
            "exit navigation: projection stopped: " +
                (if (sent) "06 05 AA and 05 56 AA sent" else "06 05 AA and 05 56 AA NOT sent (a send failed)") +
                ", no flag, no card and no video until a new guidance"

        /** The ride log's line when a new guidance opens the projection again. */
        internal const val REOPENED_LINE = "projection reopened by new guidance: 05 56 55, the route card and the video (a keyframe first) go again"

        /** The dash's button code that asks to open the navigation (09 00 0x0B). */
        internal const val DASH_OPENS_NAVIGATION = 0x0B

        /** The buttons that speak of a map on the dash: the one that asks for the navigation, and the zoom and down of its map mode ([PanelModeWatch]). */
        private val ASKS_FOR_THE_PICTURE = setOf(DASH_OPENS_NAVIGATION, 0x13, 0x14, 0x15)

        internal const val ANALOG_KEPT_LINE = "the session begins over: the analog screen is kept (same link), until the dash says otherwise"

        /** The ride log's line when the dash's own button asks for the navigation while the rider's exit holds the projection. */
        internal const val DASH_OPENED_LINE =
            "rider's exit released: the dash asked to open the navigation (05 56 55, the route card and the video, a keyframe first, go again)"

        /** The ride log's line of a 0x0B the dash sent by itself [sinceMs] after the rider's exit: ignored, the projection stays stopped. */
        internal fun dashOwnOpenIgnoredLine(sinceMs: Long): String = "dash's own 0B after the exit ignored ($sinceMs ms)"

        /** The ride log's line of a 0x12 that is not the rider's exit from the navigation, with the reason ([why]): the projection goes on as it was. */
        internal fun backIgnoredLine(why: String): String = "dash's 0x12 is not an exit from the navigation ($why): nothing stopped"

        /** The ride log's line when the debug build's recovery button ends the rider's exit and opens the projection again. */
        internal const val RECOVERY_RELEASED_LINE =
            "rider's exit released: recovery button (05 56 55, the route card and the video, a keyframe first, go again)"

        internal fun rxSilenceFails(
            state: DashState,
            lastRxMs: Long,
            nowMs: Long,
            limitMs: Long,
            heartbeatsSinceRx: Int = MIN_HEARTBEATS_BEFORE_SILENT,
        ): Boolean =
            state == DashState.STREAMING && lastRxMs > 0L && nowMs - lastRxMs > limitMs && heartbeatsSinceRx >= MIN_HEARTBEATS_BEFORE_SILENT

        /** The dash counts as silent only after this many heartbeats sent since its last packet (see [HeartbeatsSinceRx]). */
        internal const val MIN_HEARTBEATS_BEFORE_SILENT = 4

        /**
         * Why the authentication ran out. Only a dash that answered and still did not accept points at the SSID (the
         * dash checks it inside the encrypted handshake); not a single packet means the dash is not there (seen with
         * the bike's Wi-Fi already gone, when the log used to send the rider to check the SSID).
         */
        /** The log's line of a [connect]: the dash's name masked (it ties a log to one bike). */
        internal fun connectLine(ssid: String, network: Any?): String =
            "connect() — ssid='${DashSsid.maskSsid(ssid)}' network=$network"

        /** The patient pace of the greeting once the dash is ready, which [DashReadiness.Greeting] applies in the loop; kept as its own rule for the tests. */
        internal fun burstDue(sinceLastBurstMs: Long, keySeen: Boolean, resends: Int): Boolean =
            !keySeen && resends < MAX_BURST_RESENDS && sinceLastBurstMs >= KEY_PATIENCE_MS

        /**
         * Whether the dash's 10 s mark (09 06 55) in [state] makes the burst go out again at once: while authenticating, with no
         * key offered ([keySeen]) and not done already this session ([alreadyDone]).
         */
        internal fun resendOnClockNotice(state: DashState, keySeen: Boolean, alreadyDone: Boolean): Boolean =
            state == DashState.AUTHENTICATING && !keySeen && !alreadyDone

        /**
         * The dash only takes the stream with its screen set to Digital (found by better-dash and kept by EstrelaAustral); on another
         * setting it answers and the authentication never closes. Said when the dash answered, not when it stayed silent (then it is off).
         */
        internal const val DIGITAL_HINT = "If it keeps happening, check that the dash is set to Appearance > Screen type > Digital."

        /**
         * The link was weak while the key exchange ran out: the signal read at [WEAK_SIGNAL_DBM] or under. Only the signal says it (28/11/2026): few packets with a good
         * signal are not a weak link ([quietDash]), and a rider with the phone in his pocket, a metre from the dash, was told to "move the phone closer" at -54 dBm.
         */
        internal fun weakLink(rssiDbm: Int?): Boolean = rssiDbm != null && rssiDbm <= WEAK_SIGNAL_DBM

        /**
         * The dash answered and then nearly stopped: fewer than [FEW_PACKETS] packets in the wait ([packets]; a dash within reach sends its heartbeat every second and
         * its telemetry besides, 14 or more in 5 s in the logs), on a link that is NOT weak ([weakLink]: the signal is good, or was not read). The distance is not blamed.
         */
        internal fun quietDash(rssiDbm: Int?, packets: Int): Boolean = !weakLink(rssiDbm) && packets < FEW_PACKETS

        /**
         * Why the wait for the dash's key (07 01 01) ran out. A dash that answered and still did not accept points at the SSID or the screen type
         * only on a link that was good: ride log of 05/11/2026 07:13:21, -80 dBm and 3 packets in 15 s, told the rider to check the name of a dash that
         * was on and right ([rssiDbm], [packets] and [waitedMs] say how weak the link was; the defaults say nothing, as before). "The link is weak" and "move the phone
         * closer" are said only with a signal that IS weak; a dash that nearly stopped on a good signal is told as that ([quietDash]).
         * The name goes inside the session key (with the AES key, under the dash's public key), so only the dash's 07 01 01 proves it: sending the key proves nothing.
         * Once the dash has accepted this name ([nameAccepted]), the name is not blamed (ride of 22/12/2026: the key went and no answer came).
         */
        @Suppress("LongParameterList") // the facts of one verdict
        internal fun authTimeoutReason(
            heardFromDash: Boolean,
            ssid: String,
            keySeen: Boolean = true,
            resends: Int = MAX_BURST_RESENDS,
            noticeAfterMs: Long = -1L,
            rssiDbm: Int? = null,
            packets: Int = Int.MAX_VALUE,
            waitedMs: Long = AUTH_TIMEOUT,
            nameAccepted: Boolean = false,
        ): String = when {
            heardFromDash && weakLink(rssiDbm) ->
                "Auth timed out — the dash answered but the link is weak (" +
                    listOfNotNull(
                        rssiDbm?.let { "$it dBm" },
                        if (packets < FEW_PACKETS) "$packets packets in ${waitedMs / 1_000} s" else null,
                    ).joinToString(", ") +
                    "): the dash is probably too far from the phone or something is in between, not a wrong name. Move the phone closer to the dash."
            heardFromDash && quietDash(rssiDbm, packets) ->
                "Auth timed out — the dash answered but then sent almost nothing ($packets packets in ${waitedMs / 1_000} s, " +
                    (rssiDbm?.let { "with a good signal, $it dBm" } ?: "signal not read") +
                    "): the dash went quiet on its side, which is not the distance and not a wrong name. REau tries again by itself."
            heardFromDash && !keySeen ->
                "Auth timed out — the dash answered but never sent its key (07 00 / 07 03), " +
                    "even after the burst was sent again $resends times" +
                    (if (noticeAfterMs >= 0) "; its own 10 s mark (09 06 55) came ${noticeAfterMs / 1_000} s after the first burst" else "") +
                    ". $DIGITAL_HINT"
            heardFromDash && nameAccepted ->
                "Auth timed out — the dash answered but did not accept this time (no 07 01 01). " +
                    "It had already accepted this Wi-Fi name, so this is not a wrong name. REau tries again by itself. $DIGITAL_HINT"
            heardFromDash ->
                "Auth timed out — the dash answered but never accepted (no 07 01 01). " +
                    "Check SSID matches '${DashSsid.maskSsid(ssid)}'. $DIGITAL_HINT"
            else -> "Auth timed out — not a single packet from the dash (bike off, or its Wi-Fi gone?)."
        }

        /**
         * The pauses, in ms, after each of the four route cards of the nav mode's entry: 100 each, in every build since 16/12/2026 (the owner's decision: "Entrada rápida no modo mapa" is native, with no switch). They were
         * 100, 500, 500 and 500 before, so the entry is about 1.2 s shorter per connection; the risk it was tested for is the dash not processing the cards in time and showing no map or no route. With no sign of the map from
         * the dash, the way back is the old pace ([NavEntryPace.Pace.OLD]) for the one connection after a quick entry whose session fell in its first 20 s; the default is the quick pace.
         */
        internal fun navEntryPausesMs(pace: NavEntryPace.Pace = NavEntryPace.Pace.QUICK): List<Long> = NavEntryPace.pausesMs(pace)

        /** The ride log's line for the entry sequence, written at each connection (`nav entry: fast (4×100 ms)`; the older builds also wrote `normal (100/500/500/500 ms)`). */
        internal const val NAV_ENTRY_LINE = "nav entry: fast (4×100 ms)"

        /** The line for an entry at the old pace, which only follows a quick entry whose session fell ([NavEntryPace]); `nav entry: normal (...)` is the line of the logs before 16/12/2026, so the readers of the log know it. */
        internal const val NAV_ENTRY_OLD_LINE = "nav entry: normal (100/500/500/500 ms), the old pace, after a quick entry whose session fell"

        /** Glyph for the dash's maneuver circle: the real one, or the code that hides it. */
        internal fun bubbleManeuver(circleEnabled: Boolean, maneuver: Int): Int =
            if (circleEnabled) maneuver else DashCommands.NAV_MANEUVER_NONE

        /** What the ring shows while the route is recalculated, with a network and with none: no maneuver, and the one before it is not to be kept. */
        private val RECALCULATIONS = setOf(DashManeuverGlyphs.RECALCULATING, DashManeuverGlyphs.SIGNAL_LOST)

        /**
         * What the ring shows for [incoming] while guiding: [incoming] when the dash can draw it (arrivals and the
         * rerouting compass included), else the last one it could draw ([lastVisible]), else straight on.
         */
        internal fun ringManeuver(incoming: Int, lastVisible: Int?): Int =
            if (DashManeuverGlyphs.isVisible(incoming)) incoming else lastVisible ?: DashManeuverGlyphs.STRAIGHT

        /**
         * What a joystick press gets back: its echo, and after a zoom or recentre the zoom state with both icons (with the [zoomLabel] on).
         */
        internal fun repliesToButton(code: Byte, zoomLabel: Boolean = true): List<ByteArray> =
            if (zoomLabel && (code.toInt() and 0xFF) in ZOOM_CODES) listOf(DashCommands.buttonAck(code), DashCommands.zoomIcons())
            else listOf(DashCommands.buttonAck(code))

        /** The dash's zoom (0x13, 0x14) and recentre (0x15) codes. */
        private val ZOOM_CODES = setOf(0x13, 0x14, 0x15)

        private const val NS_PER_MS = 1_000_000L

        private const val TAG           = "DashSession"

        /** The link of a session without a Wi-Fi network of its own (a test's, or a socket not bound to a network). */
        private val NO_NETWORK = Any()
        private const val AUTH_TIMEOUT  = 15_000L

        /** A link at this signal or weaker is a dash too far away ([weakLink]). */
        internal const val WEAK_SIGNAL_DBM = -75

        /** Fewer packets than this from the dash in the whole wait for the key is a dash that nearly stopped ([quietDash]); on a weak signal the line says the count too. */
        internal const val FEW_PACKETS = 10
        /** Packets in a row whose handling threw before the session is failed (each one is dropped and the loop goes on). */
        internal const val RX_EXCEPTIONS_BEFORE_FAIL = 20
        /** How long the dash may take to offer its key after a burst before the burst is sent again, and how many times. */
        internal const val KEY_PATIENCE_MS = 3_000L
        private const val MICROS_PER_MILLI = 1_000L
        /** How long the key may stay unconfirmed before an offer of the public key made after it sends it again (a confirmation takes under half a second), and how many times. */
        internal const val KEY_ANSWER_WAIT_MS = 1_500L
        /**
         * How long a dash that says nothing about the key is waited for before the same packet goes again. In the ride logs the answer takes 74 ms in the median and under
         * 1 s in 222 of 224; the slowest dashes take 2.5 to 5.5 s, and one of those gets a copy it did not need, then confirms as before.
         */
        internal const val KEY_SILENT_WAIT_MS = 3_000L
        internal const val MAX_KEY_AGAIN = 2
        private const val KEY_NOT_SENT = Long.MAX_VALUE
        internal const val MAX_BURST_RESENDS = (AUTH_TIMEOUT / KEY_PATIENCE_MS).toInt() - 1
        private const val BURST_PAUSE   = 20L
        // Projection control keep-alive (a TLV, NOT the video). Now that the video cadence is
        // motion-adaptive (250 ms active / 500 ms idle), this is a STEADY keep-alive pinned
        // to the fast video interval — i.e. always sent at least as often as a video frame, never
        // slower. That's the safe direction (the dash's projection state never starves). A protocol trace
        // will tell whether this control packet must follow the
        // video rate; if it can run slower, raise this. Was 42 ms (24 Hz) to match the old fixed loop.
        private const val PROJ_HB_MS     = 250L   // 4 Hz — matches FRAME_MS_ACTIVE (the fastest video rate)
        private const val ROUTE_CARD_MS  = 1_000L // 1 Hz keep-alive
        // While streaming, the dash sends something several times a second (its 1 Hz 0101 heartbeat and the 0C
        // telemetry; frame acks only for the first keyframe). If it all STOPS for this long the dash is gone (out of
        // range / powered off) — but over UDP there's no socket error, so without this watchdog the app streams into
        // the void showing "connected". Checked once a second by the status heartbeat, so it fires 4-5 s in.
        // 4 s, not 6 s: in the ride logs (157 files, 27,192 gaps while
        // streaming) the longest silence with the dash still there was 2.96 s; every one from 3.47 s up was a real
        // loss (blocked network, Android Auto restarting, the bike off).
        // The ride of 04/12/2026 (08:56:44 to 08:57:17) showed what the 4 s cost: the dash went quiet with its Wi-Fi joined, was sent 40 kB/s of video for 4.9 s, was
        // reconnected with the whole burst and a big keyframe, and went quiet again. With the reaction to a quiet dash on (a test build's switch) the video is held from 2 s
        // ([SilenceHold]), the heartbeat goes on, and the dash is given [QUIET_WATCHDOG_MS] to recompose itself; off, and in every release, this limit stands.
        internal const val RX_WATCHDOG_MS = 4_000L

        /** The silence that ends the session with the reaction to a quiet dash on ([quietReaction]); see [SilenceHold]. */
        internal const val QUIET_WATCHDOG_MS = 10_000L

        /** A dash heard in the last 3 s is talking now ([noteSteadyStream]). */
        private const val STEADY_HEARD_MS = 3_000L
        private const val WATCHDOG_TICK_MS = 1_000L
        private const val MS_PER_SECOND = 1_000L
        /** A watchdog's failure and the [fail] that follows it are one event: the packet trail is written once for both. */
        private const val TRAIL_ONCE_MS = 2_000L
        // How long a disconnect on the main thread waits for the goodbye to leave: a handful of UDP sends.
        private const val GOODBYE_WAIT_MS = 400L
        // How long STREAMING can go without the dash EVER confirming it decoded a frame before
        // this is treated as a dead link — see firstAckTimedOut's own doc. Matches AUTH_TIMEOUT's
        // own order of magnitude (a real dash typically acks its first
        // decoded frame within 1-8s of entering STREAMING) with generous headroom for normal
        // startup jitter, while still being short enough to give the rider real feedback (and let
        // the caller's retry/give-up logic actually run) instead of sitting silent for
        // however long the underlying WiFi instability lasts.
        internal const val FIRST_ACK_TIMEOUT_MS = 15_000L
        private const val STATS_EVERY_MS = 5_000L
        /** The device name the dash shows on its "Connected to X" screen. */
        internal const val HOSTNAME       = "REau"
        /** The route-card title while nothing else was set: what the dash is showing. */
        internal const val DEFAULT_DESTINATION = "REau"

        /**
         * Pure decision core of the first-ack watchdog above — separate from the RX watchdog
         * because that one is gated on [loggedFirstAck] already being true (a link that worked and
         * then died). This one is the opposite case: STREAMING started, but the dash has NEVER once
         * confirmed decoding a frame. Kept as a companion function (like [aesDecryptCbc]) so
         * DashSessionFirstAckWatchdogTest can exercise the boundary without a live CoroutineScope.
         */
        internal fun firstAckTimedOut(loggedFirstAck: Boolean, streamingStartMs: Long, nowMs: Long, timeoutMs: Long): Boolean =
            !loggedFirstAck && streamingStartMs > 0L && nowMs - streamingStartMs > timeoutMs

        /** What the first-ack watchdog makes of the moment: wait, a dead link, or a dash that answers but sends no ack. */
        internal enum class FirstAck { WAIT, DEAD, ALIVE_WITHOUT_ACK }

        /**
         * [firstAckTimedOut], and then whether the dash still answers ([lastRxMs] within [rxSilenceMs] of [nowMs]): the
         * stale-socket case the watchdog is for hears nothing from the dash; a dash that answers and only sends no
         * 09 06 55 is showing the video (a ride: the map on the dash while the session was ended every 15 s).
         */
        @Suppress("LongParameterList") // the parameters are the fields of what it builds (wire format / the data it carries)
        internal fun firstAckVerdict(
            confirmed: Boolean,
            streamingStartMs: Long,
            nowMs: Long,
            timeoutMs: Long,
            lastRxMs: Long,
            rxSilenceMs: Long,
        ): FirstAck = when {
            !firstAckTimedOut(confirmed, streamingStartMs, nowMs, timeoutMs) -> FirstAck.WAIT
            lastRxMs > 0L && nowMs - lastRxMs <= rxSilenceMs -> FirstAck.ALIVE_WITHOUT_ACK
            else -> FirstAck.DEAD
        }

        /**
         * AES-256-CBC/PKCS5 decrypt of an [iv(16) ‖ ciphertext] blob under the session key.
         * Doesn't touch instance state — kept in the companion (like [DashCommands]) so
         * DashSessionCryptoTest can exercise it directly without constructing a DashSession
         * (which needs a live CoroutineScope).
         */
        internal fun aesDecryptCbc(ivAndCt: ByteArray, key: ByteArray): ByteArray? = runCatching {
            if (ivAndCt.size <= 16) return null
            val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                javax.crypto.Cipher.DECRYPT_MODE,
                javax.crypto.spec.SecretKeySpec(key, "AES"),
                javax.crypto.spec.IvParameterSpec(ivAndCt.copyOfRange(0, 16)),
            )
            cipher.doFinal(ivAndCt.copyOfRange(16, ivAndCt.size))
        }.getOrNull()
    }
}

/**
 * The projection's stop and its release both end the dash session, and every stop left this line twice.
 * Told only by a disconnect that finds a socket, a session coroutine or a state other than idle to end.
 */
internal fun tellDisconnect(hasSocket: Boolean, hasJob: Boolean, state: DashState) {
    if (hasSocket || hasJob || state != DashState.IDLE) {
        com.reau.app.data.RideDiagnostics.log("session", "disconnect() — explicit, not a link drop")
    }
}

/** The metres to the turn: [meters] when they were given (the field is rounded feet), else the field's own value in its [unit]. */
private fun metersToTurn(meters: Int?, value: Int, unit: Int): Int = meters ?: DashCommands.navMeters(value, unit)
