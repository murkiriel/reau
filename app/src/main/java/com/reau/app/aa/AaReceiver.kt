// Written for REau after OpenCfMoto (AGPL-3.0): app/src/main/java/dev/zanderp/opencfmoto/aa/AaReceiver.kt,
// commit 0abbe2a (itself glue over code ported from headunit-revived, AGPLv3). Kept: dialling out to Android Auto's
// head unit server on 127.0.0.1:5277 with an 800 ms connect timeout and 2 s between dials, one session at a time, and
// the order of a session (handshake, decoder surface, read loop). Not here: the NSD
// registration (the listening socket for Android Auto 17.3 and older is REau's own, here, and the ask that makes Android Auto dial it is AaCallsIn),
// the 20-dial limit, BikeWifi's process-wide network bind and its workaround (this app binds each dash socket instead), AaVideoBridge, the input sinks and the
// night timer (day and night come from the service through setNight). The microphone came back for Gemini,
// as a voice given in the Options, one AaMicrophone per session.
package com.reau.app.aa

import android.content.Context
import android.os.SystemClock
import android.view.Surface
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Where the link to Android Auto stands. */
enum class AaLinkState {
    /** Not started, or stopped. */
    IDLE,

    /** Nothing answers on the port: the rider has to start the head unit server in Android Auto's developer options. */
    SERVER_OFF,

    /** Dialling for the first time, or connected and in the handshake. */
    CONNECTING,

    /** A session is up: Android Auto's messages are being read and answered. */
    ACTIVE,

    /** The session ended, or its handshake failed. The receiver dials again by itself. */
    DROPPED,

    /** Android Auto's server accepts the connection and has not answered three handshakes in a row. */
    UNRESPONSIVE,

    /**
     * Like [UNRESPONSIVE], but within [PreviousSessionClosing.WINDOW_MS] of REau's own stop, or of where this process
     * began to dial when the session that ended was not REau's to see (the other edition's): Android Auto is still
     * closing the previous session and clears by itself; the receiver keeps dialling.
     */
    CLOSING_PREVIOUS,

    /** Android Auto 17.3 or older was asked to dial in again and again, and never did (see [AaReceiver.CallIn]). */
    NOT_CALLING,
}

/**
 * The link to the phone's own Android Auto. Once started it dials the head unit server Android Auto opens on
 * 127.0.0.1 (the port of its [Options]), runs one session at a time, decoding its video onto [videoSurface], and
 * dials again whenever the server is not there or the session ends, until [stop]. However a session ends (Android
 * Auto leaving, a "bye" from it, a broken socket) the receiver tries again: the app has one job and its own off
 * switch.
 *
 * [onState] gets each change of [state], on the receiver's thread or, for [AaLinkState.IDLE], on the caller of
 * [stop].
 */
// One link's life: start, stop, the dialling loop, one session, and what a running session is told (night, input,
// a new configuration); split further, they would only pass the same session and lock around.
@Suppress("TooManyFunctions")
internal class AaReceiver(
    private val context: Context,
    config: AaConfig,
    private val videoSurface: Surface,
    private val onState: (AaLinkState) -> Unit,
    options: Options = Options(),
) {
    /** [redialMs] between dials while nothing answers; [afterDropMs] before the first dial after a session. */
    data class Timing(
        val redialMs: Long = 2_000,
        val afterDropMs: Long = 1_000,
        /** Between tries while Android Auto accepts and does not answer, so the tries are spaced. */
        val unresponsiveRedialMs: Long = 5_000,
        val dialTimeoutMs: Int = 800,
        /** The longest wait between dials while Android Auto accepts and does not answer ([DialPace]: 5 s, 10 s, 20 s, then this). */
        val unresponsiveCapMs: Long = DialPace.CAP_MS,
        /** How often a session writes its `aa-stats` line. */
        val statsEveryMs: Long = STATS_EVERY_MS,
        /** How long a dial waits after Android Auto was woken ([AaWake]). */
        val wakeWaitMs: Long = AaWake.WAIT_MS,
        /** The longest a request for a new session waits for the session in use to finish negotiating ([SessionNegotiation]); 0: none, the session is ended at once. */
        val negotiationCeilingMs: Long = SessionNegotiation.CEILING_MS,
    )

    /**
     * Android Auto 17.3 and older: instead of dialling the server, the receiver listens on [port] (127.0.0.1) and Android Auto
     * dials it. [poke] asks Android Auto to do so, before each wait of [waitMs]; it is not called while a session runs.
     */
    data class CallIn(val port: Int = AaCallsIn.PORT, val waitMs: Int = CALL_IN_WAIT_MS, val poke: () -> Unit)

    /** The optional recording of [SessionRecorder]: each session's messages go to a file in [dir], up to [maxBytes]. */
    data class Recording(val dir: File, val maxBytes: Long = DEFAULT_RECORDING_BYTES)

    /**
     * What a test, or a setting, changes. [recording] null: nothing is recorded. [onNavigation] gets Android Auto's
     * turn-by-turn guidance (only sent if [AaConfig.navigation] announced the channel), and
     * [NavGuidance.INACTIVE] when a session ends; null: the channel is not read. [voice] makes the rider's voice for
     * Gemini (behind its switch), one per session; null: a request to open the
     * microphone is refused, as before. [onNowPlaying] and [onCaller] get the song and the ringing call (only
     * sent if [AaConfig.media] and [AaConfig.phone] announced their channels), and null when there is none
     * or a session ends; null: that channel is not read. [onMediaApp] gets the music app Android Auto's playback status
     * names, once per change (only with the music channel read; nothing passes it yet).
     */
    data class Options(
        val port: Int = HEAD_UNIT_SERVER_PORT,
        val timing: Timing = Timing(),
        val recording: Recording? = null,
        val onNavigation: ((NavGuidance) -> Unit)? = null,
        val voice: (() -> VoiceSource)? = null,
        val onNowPlaying: ((AaNowPlaying?) -> Unit)? = null,
        val onCaller: ((AaCaller?) -> Unit)? = null,
        val onMediaApp: ((String) -> Unit)? = null,
        /** The sound of the media and guidance sinks, when announced ([AaConfig.audio]); null, it is thrown away. */
        val onAudio: ((AaAudioFeed.Pcm) -> Unit)? = null,
        /** REau's last process was ended in the middle: the first unanswered handshake says so ([HandshakeStreak]). */
        val quickUnresponsive: Boolean = false,
        /** A session open with no picture from Android Auto for a while (true), and the picture come or the session over (false). */
        val onVideoSilent: ((Boolean) -> Unit)? = null,
        /** Non-null: Android Auto 17.3 and older, where it dials in ([CallIn]); null: the receiver dials the head unit server. */
        val callIn: CallIn? = null,
        /** How long the compositor that [videoSurface] belongs to has been stuck inside one frame, 0 when it is not: the decoder's stall watch asks. */
        val downstreamBusyMs: () -> Long = { 0L },
        /** The changes of the phone's USB, to tell a session that Android Auto closed because of one ([UsbSessionEnd]). */
        val usb: UsbSessionEnd = UsbSessionEnd.shared,
        /** What waking Android Auto does ([AaWake]); null: its settings are opened, as when the head unit server is off. */
        val wake: (() -> Unit)? = null,
        /**
         * Whether the wake of Android Auto may open its settings screen ([AaWake.byScreen]): true for the dash mode, and for the Tripper Pod while [wakeAround] brings REau back; the pod's
         * other way, false, does not open it.
         */
        val wakeByScreen: Boolean = true,
        /** What the pod does around the wake ([WakeAround]): looks whether REau is in front and, after the wait, asks it back. Null: nothing (the dash mode). */
        val wakeAround: WakeAround? = null,
        /**
         * The rider is asked to stop and start Android Auto's head unit server by hand (true), or no longer (false): two negotiations in a row that Android Auto
         * never answered after a change of the USB ([GuidedRepair]). null: nobody is told.
         */
        val onRepair: ((Boolean) -> Unit)? = null,
        /** The size of the picture the decoder really has, each time it is known or changes (the SPS, the codec's format): the Tripper Pod's picture follows it. Null: nobody is told. */
        val onVideoSize: ((Int, Int) -> Unit)? = null,
        /** The distance of the last guidance given to [onNavigation] is to be taken as its maneuver's own ([SettledDistance]): on the same thread, after it. Null: nobody asks. */
        val onDistanceSettled: (() -> Unit)? = null,
        /** Android Auto's status said there is no route, at every time it says it, a repeated one too: on the thread of [onNavigation]. Null: nobody asks. */
        val onNoRoute: (() -> Unit)? = null,
        /** Whether the sessions ask for the high resolution ([AaHighRes]), looked at when each begins; null: never (the Tripper Pod's receiver). */
        val highRes: (() -> Boolean)? = null,
    )

    private val port = options.port
    private val timing = options.timing
    private val recording = options.recording
    private val onNavigation = options.onNavigation
    private val voice = options.voice
    private val onNowPlaying = options.onNowPlaying
    private val onCaller = options.onCaller
    private val onMediaApp = options.onMediaApp
    private val onAudio = options.onAudio
    private val quickUnresponsive = options.quickUnresponsive
    private val onVideoSilent = options.onVideoSilent
    private val callIn = options.callIn
    private val downstreamBusyMs = options.downstreamBusyMs
    private val usb = options.usb
    private val musicResume = MusicResume({ SystemClock.elapsedRealtime() })
    private val onRepair = options.onRepair
    private val wakeOptions = options
    private val onVideoSize = options.onVideoSize
    private val onDistanceSettled = options.onDistanceSettled ?: {}
    private val onNoRoute = options.onNoRoute ?: {}

    // The high resolution of this projection's sessions, with its way back to 800x480; and whether the session in use asked for it (its touches are scaled).
    private val highRes = options.highRes?.let { AaHighResChoice(it, { SystemClock.elapsedRealtime() }) { line -> AaLog.i("AaReceiver: $line") } }
    @Volatile private var sessionHighRes = false

    // The dialling thread's own: where the last mutes came from (the USB or not), how far apart the next dials are, and whether the rider is asked for a repair.
    private val mutes = MuteTracker(usb, timing.unresponsiveRedialMs, timing.unresponsiveCapMs)
    private var dials = 0
    private var lastSocketClosedAtMs: Long? = null
    private var waitedForUsbMs = 0L

    @Volatile var state: AaLinkState = AaLinkState.IDLE
        private set

    // What the last round of unanswered handshakes said (the dialling thread's only), to tell the window running out.
    private var lastUnansweredState: AaLinkState? = null

    // What the next session is told; each session reads it once, when it begins.
    @Volatile private var config: AaConfig = config

    private val lock = Any()

    // Counts the starts: a loop left over from before a stop sees it is no longer the current one.
    private var generation = 0
    private var running = false
    private var worker: Thread? = null

    // A poke cuts short the wait between dials (the server was just switched on).
    private val poke = Semaphore(0)

    @Volatile private var night = false
    @Volatile private var connection: SocketAccessoryConnection? = null
    private val taps = TapWatch()

    // The socket just dialled, from the dial until the session has it ([connection]): a stop() in between closes it too. Under [lock].
    private var dialled: Socket? = null
    @Volatile private var listener: ServerSocket? = null
    @Volatile private var session: AapTransport? = null

    // Whether the music played when the last session ended (read before the media watch is cleared), for [MusicResume].
    private var playingAtEnd = false

    // The recording of the session in use, to keep what REau sent to Android Auto (keys, wheel, touch) along with what it got.
    @Volatile private var sentRecorder: SessionRecorder? = null

    fun start() {
        synchronized(lock) {
            if (running) {
                AaLog.i("AaReceiver: already running")
                return
            }
            running = true
            val mine = ++generation
            ConscryptInitializer.initialize()
            AaLog.i("AaReceiver: " + AndroidAuto.describe(AndroidAuto.installedVersion(context)))
            runCatching { AndroidAutoPermissions.lineOf(context) }.getOrNull()?.let { AaLog.i("AaReceiver: $it") }
            worker = thread(name = THREAD_NAME, isDaemon = true) { loop(mine) }
        }
    }

    /**
     * Day or night for Android Auto's night sensor. Kept across sessions: each new session's sensor starts
     * with it, and a change goes out at once to the session there is. A value equal to the last one sends nothing.
     */
    fun setNight(isNight: Boolean) {
        synchronized(lock) {
            if (night == isNight) return
            night = isNight
        }
        session?.sendNightMode(isNight)
    }

    /**
     * [config] for the sessions from now on (the density and margins apply without switching off). Android Auto
     * reads them only when a session begins, so the session going on is ended with a bye, as switching off does, and
     * the next one, dialled at once as after any drop, is told them. A session that is still negotiating gets no bye: the end waits
     * for its first picture, or for the ceiling ([SessionNegotiation]), and many changes meanwhile are one, with the latest values.
     */
    fun reconfigure(config: AaConfig) {
        this.config = config
        negotiation.request()
    }

    /** The session in use ends with a bye for the latest configuration ([reconfigure]); with no session open, the next one is told it. */
    private fun endSessionForNewConfig() {
        val current = session ?: return AaLog.i("AaReceiver: new configuration with no session open: the next one is told it")
        val config = this.config
        highRes?.stopAsked()
        AaLog.i("AaReceiver: new configuration (density ${config.density}, ${config.margins}): a new session")
        current.stop()
    }

    // Whether the session being made is still negotiating, and the request for a new one that waits for it.
    private val negotiation = SessionNegotiation(
        ceilingMs = timing.negotiationCeilingMs, now = { SystemClock.elapsedRealtime() }, later = ::runLater, say = { AaLog.i("AaReceiver: $it") },
        end = ::endSessionForNewConfig,
    )

    // The ceiling's timer: one thread, started at the first wait and gone a second after the last.
    private val timer by lazy {
        ScheduledThreadPoolExecutor(1) { Thread(it, "aa-negotiation").apply { isDaemon = true } }.apply {
            setKeepAliveTime(1, TimeUnit.SECONDS)
            allowCoreThreadTimeOut(true)
        }
    }

    private fun runLater(delayMs: Long, action: () -> Unit): () -> Unit {
        val job = timer.schedule(action, delayMs, TimeUnit.MILLISECONDS)
        return { job.cancel(false) }
    }

    // The rider's mark keeps a copy of the session recording (MarkFreezer); the copy runs on a thread of its own, never the read thread's.
    private val freezer = recording?.let { option ->
        MarkFreezer(option.dir, { com.reau.app.data.RideDiagnostics.log("mark", it) }, limits = MarkFreezer.Limits.forBuild())
    }
    private val freezeIo by lazy { Executors.newSingleThreadExecutor { Thread(it, "mark-freeze").apply { isDaemon = true } } }

    /**
     * The rider's mark number [mark]: the session recording as it is now is copied to a name the ring does not overwrite ([MarkFreezer]).
     * It returns at once (the files are opened here, the bytes copied on another thread). False when there is nothing to keep: the option
     * is off, or no session is open.
     */
    fun freezeRecording(mark: Int): Boolean = MarkFreezer.keep(freezer, sentRecorder, freezeIo, mark)

    /**
     * The debug build's nudge for a frozen map ([AaNudge]): Android Auto's video focus is taken away and given back and a keyframe is asked for, through the transport's own
     * gate ([AapTransport.triggerFocusCycleRecovery]). Nothing without a session.
     */
    fun nudgeVideoFocus() {
        val transport = session ?: return AaLog.i("no Android Auto session: nudge not sent")
        transport.triggerFocusCycleRecovery()
    }

    /**
     * The video focus is held away from Android Auto on purpose ([held] true: the dash shows its analog screen, [com.reau.app.service.AnalogHold]) or given back.
     * Kept for the sessions that begin while it is held (Android Auto came back with the dash still analog): they get no gain. Nothing is sent without a session.
     */
    fun holdVideoFocus(held: Boolean) {
        focusHeld = held
        val transport = session ?: return AaLog.i("no Android Auto session: video focus ${if (held) "held" else "given back"} for the next one")
        if (held) transport.holdVideoFocus() else transport.releaseVideoFocus()
    }

    /** Makes the transport's focus what the receiver says it is now: held away or given back. */
    private fun followFocusHold(transport: AapTransport) {
        if (transport.videoFocusHeld == focusHeld) return
        if (focusHeld) transport.holdVideoFocus() else transport.releaseVideoFocus()
    }

    /** One look, about once a second, at whether the open session has sent no picture at all ([VideoSilence]); [tell] gets each change. */
    private fun lookForSilence(transport: AapTransport, silence: VideoSilence, stats: AaStats, tell: (Boolean) -> Unit) {
        if (silenceOnPurpose(transport, silence, tell)) return
        silence.check(SystemClock.elapsedRealtime(), stats.totals().units)?.let { silent ->
            if (silent) {
                AaLog.w("AaReceiver: the session is open and Android Auto has sent no picture for ${VideoSilence.SILENT_AFTER_MS / 1000} s")
            } else {
                AaLog.i("AaReceiver: Android Auto's picture came")
            }
            tell(silent)
        }
    }

    /**
     * Android Auto told on purpose to draw nothing (the dash is analog) is no silent Android Auto: with the focus held away the 10 s of [silence] start over, and a silence that was told ends ([tell]
     * false). True when the focus is held, and the look is over.
     */
    private fun silenceOnPurpose(transport: AapTransport, silence: VideoSilence, tell: (Boolean) -> Unit): Boolean {
        if (!transport.videoFocusHeld) return false
        if (silence.restart(SystemClock.elapsedRealtime())) tell(false)
        return true
    }

    /** Whether the video focus is held away from Android Auto now. */
    @Volatile private var focusHeld = false

    /** Told with the reason each time the video focus comes back to Android Auto (see [AapTransport.onFocusBack]); null: nobody listens. */
    @Volatile var onVideoFocusBack: ((String) -> Unit)? = null

    /** A key or a wheel step for Android Auto (the dash's joystick); nothing without a session. */
    fun sendInput(command: AaCommand) {
        val transport = session ?: return AaLog.i("no Android Auto session: $command not sent")
        val input = AaInput({ message -> sentRecorder?.writeSent(message); transport.send(message) }, log = { AaLog.i(it) }, highRes = sessionHighRes)
        when (command) {
            is AaCommand.Key -> input.sendKey(command.keycode)
            is AaCommand.Scroll -> input.sendScroll(command.delta)
            is AaCommand.Steps -> command.commands.forEach(::sendInput)
            is AaCommand.Touch -> input.sendTouch(command.action, command.x, command.y)
            is AaCommand.Fingers -> input.sendFingers(command.action, command.actionIndex, command.fingers)
            // The phone's own business (LiveSides hands them to PhoneCalls); nothing goes to Android Auto.
            AaCommand.AnswerCall, AaCommand.EndCall, is AaCommand.CallVolume, is AaCommand.Volume, is AaCommand.PanelZoom, AaCommand.PanelZoomUndo ->
                return AaLog.i("$command is not an Android Auto input")
            // Not one input yet: LiveSides turns it into the media key or the navigation key by the screen shown ([SwapMapMusic]).
            AaCommand.SwapMapMusic -> return AaLog.i("$command is resolved by the screen before it is sent, not an input")
        }
        // An input may change Android Auto's screen with no window event after it: read the screen again.
        // The select leaves the menu; the Home key opens the app menu, which the displays do not always say ([AaScreenWatch.homeSent]); the
        // Navigation key opens the map ([AaScreenWatch.navSent]).
        if (command is AaCommand.Key) AaScreens.keySent(command.keycode)
        // A tap on the phone's screen picks something in the menu, as the select does: it leaves the menu ([TapWatch]).
        if (command is AaCommand.Touch && taps.feed(command.action, command.x, command.y, SystemClock.elapsedRealtime())) {
            AaScreens.tapSent(command.x, command.y)
        }
        AaScreens.inputSent()
    }

    /**
     * Dial now instead of at the end of the wait (Android Auto's server was just switched on). Nothing while
     * a session runs.
     */
    fun dialSoon() {
        poke.release()
    }

    /** Ends the session, if there is one, with a "bye", and stops dialling. */
    fun stop() {
        val thread: Thread?
        val held: Socket?
        synchronized(lock) {
            if (!running) return
            running = false
            thread = worker
            worker = null
            held = dialled
            dialled = null
        }
        // A Desligar right after a dial, before the session took the socket, left it open and a session started on it (audit of 20/10/2026).
        runCatching { held?.close() }
        // The stop's parts in the log, to see where the time of a slow Desligar goes.
        val begun = SystemClock.elapsedRealtime()
        session?.stop()
        val sessionDone = SystemClock.elapsedRealtime()
        connection?.disconnect()
        closeListener()
        thread?.interrupt()
        if (thread !== Thread.currentThread()) thread?.join(STOP_JOIN_MS)
        val now = SystemClock.elapsedRealtime()
        AaLog.i("AaReceiver: stop took ${now - begun} ms (the bye and the session's end ${sessionDone - begun} ms, the link's thread ${now - sessionDone} ms)")
        AaRestartGap.stopped(context, android.os.SystemClock.elapsedRealtime(), System.currentTimeMillis())
        AaLog.i("AaReceiver: stopped")
        synchronized(deliverLock) {
            synchronized(lock) { state = AaLinkState.IDLE }
            onState(AaLinkState.IDLE)
        }
    }

    private fun isCurrent(mine: Int): Boolean = synchronized(lock) { sameRun(running, generation, mine) }

    /** The session has [socket] (or ended with it): [stop] no longer closes it by itself. */
    private fun forgetDialled(socket: Socket) {
        synchronized(lock) { if (dialled === socket) dialled = null }
    }

    /** Keeps the freshly dialled [socket] where [stop] can close it, unless [stop] (or a newer start) already came. */
    private fun hold(mine: Int, socket: Socket): Boolean = synchronized(lock) {
        if (sameRun(running, generation, mine)) {
            dialled = socket
            true
        } else {
            false
        }
    }

    // Held while a state is changed and delivered, so what a stop says (IDLE) is always the last word: a report that had
    // already passed the check could otherwise deliver its ACTIVE after the stop's IDLE.
    private val deliverLock = Any()

    private fun report(mine: Int, next: AaLinkState) {
        synchronized(deliverLock) {
            synchronized(lock) {
                if (!deliverable(running, generation, mine, state, next)) return
                state = next
            }
            onState(next)
        }
    }

    private fun logReceiver(line: String) = AaLog.i("AaReceiver: $line")

    /** Before the first dial: takes the previous process's stop if it is inside the window, and does not dial on top of a stop. */
    private fun waitAfterTheLastStop() {
        // A process that came back inside the window of the previous one's stop still counts it (see AaRestartGap).
        AaRestartGap.restore(context, android.os.SystemClock.elapsedRealtime(), System.currentTimeMillis())?.let(::logReceiver)
        // Not on top of a stop that just happened (Android Auto fell over with "Already connected").
        val wait = AaRestartGap.delayMs(android.os.SystemClock.elapsedRealtime(), AaRestartGap.lastStoppedAtMs)
        if (wait > 0) {
            logReceiver("waiting $wait ms after the stop before dialling")
            Thread.sleep(wait)
        }
    }

    private fun loop(mine: Int) {
        report(mine, AaLinkState.CONNECTING)
        val refused = RefusedDials(callIn != null)
        val unanswered = HandshakeStreak(quickUnresponsive)
        lastUnansweredState = null
        if (quickUnresponsive) AaLog.i("AaReceiver: REau was ended mid-session a moment ago; the first unanswered handshake restarts Android Auto's server")
        // A session may have just ended that this REau did not see (the other edition's, on the same server): the doubt
        // is counted from here. Not for a REau ended mid-session (quick: its server is known to hold the old session
        // and does not clear by itself) nor for the old Android Auto, which dials in and has no such server.
        if (callIn == null && !quickUnresponsive) AaRestartGap.dialBegun(android.os.SystemClock.elapsedRealtime())
        // The wake of Android Auto before a dial that may find it frozen by Android; the Android Auto of 17.3 and older is not dialled.
        val waking = AaWake.forReceiver(
            wakeOptions, openSettings = ::openAndroidAutoSettings, enabled = { callIn == null }, pause = { Thread.sleep(it) }, say = ::logReceiver,
            // Not for what a change of the USB explains: opening Android Auto's settings cured none of the two mutes of 28/11/2026 that it was tried on.
            usbExplains = mutes::usbExplains,
        )
        // A change of the USB cuts the wait between dials short: the next dial is a clean one, after the port has settled.
        val onUsbChange: () -> Unit = { poke.release() }
        usb.listen(onUsbChange)
        try {
            waitAfterTheLastStop()
            while (isCurrent(mine) && settledForDial(mine)) {
                val socket = waking.dialing({ SystemClock.elapsedRealtime() }, { AaRestartGap.lastEndedAtMs }) { nextSocket(mine, tries = refused.count) }
                if (socket == null) {
                    refused.refused(android.os.SystemClock.elapsedRealtime())
                    refused.progress(android.os.SystemClock.elapsedRealtime())?.let(::logReceiver)
                    continue
                }
                // Switched off while the dial was being answered: the socket is nobody's, and the loop ends with the next check.
                if (hold(mine, socket)) serve(mine, socket, refused, unanswered, waking) else runCatching { socket.close() }
            }
        } catch (_: InterruptedException) {
            // stop() woke the loop
        } finally {
            usb.unlisten(onUsbChange)
            closeListener()
        }
    }

    /**
     * No dial before the USB has been quiet for [UsbSessionEnd.SETTLE_MS] (the dial at 150 ms of 0.4.0 met Android Auto tearing the old session down); only a
     * receiver that dials. Whether this loop is still the current one after the wait.
     */
    private fun settledForDial(mine: Int): Boolean {
        if (callIn == null) waitedForUsbMs = usb.awaitSettled({ Thread.sleep(it) }, ::logReceiver)
        return isCurrent(mine)
    }

    /** One dialled connection: its state report, and the session on it. */
    private fun serve(mine: Int, socket: Socket, refused: RefusedDials, unanswered: HandshakeStreak, waking: AaWake) {
        refused.connected(android.os.SystemClock.elapsedRealtime())?.let(::logReceiver)
        // A connection accepted says the server is on: the update time of Android Auto is kept, to tell later whether an update turned it off (AaUpdatedServerOff).
        runCatching { AaUpdatedServerOff.markSeenOn(context) }
        // A "still closing the previous session" or a "not responding" already said is not taken back by the next
        // dial being accepted: only an answer (or the port refusing) takes it back.
        val held = synchronized(lock) { state }
        report(
            mine,
            PreviousSessionClosing.stateOnAccept(
                held, android.os.SystemClock.elapsedRealtime(), AaRestartGap.lastStoppedAtMs, unanswered.everAnswered,
                AaRestartGap.maybeClosingSinceMs,
            ),
        )
        val acceptedAt = SystemClock.elapsedRealtime()
        dials++
        dialAcceptedAtMs = acceptedAt
        AaLog.i(DialLog.accepted(dials, usb.sinceLastChangeMs(), waitedForUsbMs, lastSocketClosedAtMs?.let { acceptedAt - it }))
        val result = runSession(mine, socket, waking)
        val closedAt = SystemClock.elapsedRealtime()
        lastSocketClosedAtMs = closedAt
        // A negotiation Android Auto never answered: the next dial is preceded by one wake, once in a projection (it may be frozen by Android).
        if (result == Handshake.MUTE) waking.muteNegotiation()
        // And what REau can read of Android Auto at that moment goes to the log, one line for each (not for a stop that cut the handshake short).
        if (result == Handshake.MUTE && isCurrent(mine)) reportMute(unanswered.inARow + 1, acceptedAt)
        // Two mutes in a row after a USB change: the rider is asked to stop and start the server by hand (GuidedRepair).
        if (result == Handshake.MUTE && isCurrent(mine)) repairChanged(mutes.muted())
        afterSession(mine, unanswered, handshook = result == Handshake.DONE, mute = result == Handshake.MUTE, heldMs = closedAt - acceptedAt)
    }

    /** When the dial of the session now running was accepted (the dialling thread's own), for the line of the answer. */
    private var dialAcceptedAtMs = 0L

    /** The rider is asked for the repair ([changed] true) or no longer (false): said in the log and to the service. */
    private fun repairChanged(changed: Boolean?) {
        if (changed == null) return
        logReceiver(
            if (changed) {
                "Android Auto stays mute after the USB changed (${GuidedRepair.THRESHOLD} negotiations in a row): " +
                    "the rider is asked to stop and start its head unit server by hand"
            } else {
                "the request to repair Android Auto by hand is over"
            },
        )
        onRepair?.invoke(changed)
    }

    /** The [AaProcessState] line for the [inARow]-th handshake in a row that Android Auto left unanswered; its connection was accepted at [acceptedAt]. */
    private fun reportMute(inARow: Int, acceptedAt: Long) {
        val now = SystemClock.elapsedRealtime()
        val sinceGoodEnd = AaRestartGap.lastEndedAtMs?.let { now - it }?.takeIf { it >= 0 }
        AaProcessState.report(
            AaProcessState.Mute(inARow, now - acceptedAt, sinceGoodEnd, port, context.packageName),
            read = { AaProcessState.read(context) }, say = ::logReceiver,
        )
    }

    /** How a session's handshake went: done, failed after Android Auto answered the version request, or never answered at all. */
    private enum class Handshake {
        DONE, FAILED, MUTE;

        companion object {
            /** A handshake that did not complete: mute when Android Auto never answered the version request. */
            fun failed(androidAutoAnswered: Boolean) = if (androidAutoAnswered) FAILED else MUTE
        }
    }

    /** The default wake: what the app does when the head unit server is off, Android Auto's settings screen. */
    private fun openAndroidAutoSettings(): Boolean {
        val installed = AndroidAuto.installedVersion(context) != null
        if (!installed) logReceiver("Android Auto is not installed: nothing to wake")
        // Whether a screen of Android Auto was left in front: what the wake tells the gate ([AaWake]).
        return AaWake.leftAScreen(installed) {
            AndroidAuto.openSettings(context, say = ::logReceiver).also { logReceiver("Android Auto's settings: $it") }
        }
    }

    /**
     * The next connection, or null after a try that found none (and its wait): Android Auto 17.3 and older is asked to dial in
     * ([callIn]); any other is dialled at its developer server, and nothing answering there says the server is off.
     */
    private fun nextSocket(mine: Int, tries: Int): Socket? {
        callIn?.let { calls ->
            val called = acceptCall(calls, logFailure = firstTry(tries))
            // Asked again and again and never called: said once, and it goes on asking.
            if (called == null && notCalling(tries)) report(mine, AaLinkState.NOT_CALLING)
            return called
        }
        val socket = dial(logFailure = firstTry(tries))
        if (socket == null) {
            report(mine, AaLinkState.SERVER_OFF)
            // The server is off, not stuck: that is another notice, and nothing is left to repair by hand.
            repairChanged(mutes.refused())
            // The server that was closing a session is gone: no doubt about a session left to count.
            AaRestartGap.portRefused()
            pause(timing.redialMs)
        }
        return socket
    }

    /**
     * Asks Android Auto to dial in and waits [CallIn.waitMs] for it: the connection, or null (nothing came, or the port
     * could not be opened, or [stop] closed it). The port is opened once and kept between tries, so a dial that lands
     * just after a wait is still taken by the next one.
     */
    private fun acceptCall(calls: CallIn, logFailure: Boolean): Socket? {
        val server = listener ?: try {
            ServerSocket(calls.port, 1, InetAddress.getByAddress(IPV4_LOOPBACK)).also { listener = it }
        } catch (e: IOException) {
            AaLog.w("AaReceiver: the port ${calls.port} cannot be opened for Android Auto (${e.message})")
            Thread.sleep(calls.waitMs.toLong())
            return null
        }
        if (logFailure) AaLog.i("AaReceiver: listening on 127.0.0.1:${calls.port}; asking Android Auto to dial in")
        server.soTimeout = calls.waitMs
        calls.poke()
        return try {
            server.accept()
        } catch (_: SocketTimeoutException) {
            null
        } catch (_: IOException) {
            // closed by stop()
            null
        }
    }

    private fun closeListener() {
        val server = listener ?: return
        listener = null
        try {
            server.close()
        } catch (_: IOException) {
            // already closed
        }
    }

    /** After a session: dropped and dialled again soon, or, from the third unanswered handshake, unresponsive. */
    private fun afterSession(mine: Int, unanswered: HandshakeStreak, handshook: Boolean, mute: Boolean, heldMs: Long) {
        // Stopped: no dial again, so no wait for it (the second before dialling again used to hold the Desligar,
        // the stop's interrupt swallowed by the video decoder waiting on its own thread).
        if (!isCurrent(mine)) return
        // Android Auto closes its sessions at every change of the USB: said, and (when the handshake had been answered) dialled again at once.
        val drop = SessionEnd.settle(usb, unanswered, handshook, say = { AaLog.i(it) }, musicEnded = { musicResume.sessionEnded(it, playingAtEnd) })
        if (drop != null) {
            report(mine, AaLinkState.DROPPED)
            // After a USB end the first dial waits for the port to settle; the line says how long, to measure it on the bike.
            drop.sinceMs?.let {
                logReceiver("waiting ${drop.waitAfterDropMs(timing.afterDropMs)} ms before the first dial after the USB end (the USB changed $it ms before it)")
            }
            if (mute) logReceiver(DialLog.mute(dials, heldMs, unanswered.inARow, mutes.fromUsb, drop.waitAfterDropMs(timing.afterDropMs)))
            drop.pauseAfterDrop(timing.afterDropMs) { Thread.sleep(it) }
            return
        }
        // Right after REau's own stop, or from where this process began to dial when a session it did not see may have just
        // ended, it is Android Auto still closing the previous session (~70 s), not a stuck one.
        val now = android.os.SystemClock.elapsedRealtime()
        val kind = PreviousSessionClosing.unansweredState(
            now, AaRestartGap.lastStoppedAtMs, unanswered.everAnswered, AaRestartGap.maybeClosingSinceMs,
        )
        // The wait for a "closing" that did not clear is said once, when it runs out: the server is stuck (seen 18/10: mute for
        // 185 s and 204 s in two runs), and from here the one restart is due.
        if (PreviousSessionClosing.windowEnded(lastUnansweredState, kind)) {
            AaLog.w(
                "AaReceiver: the wait for the previous session to close ran out (${PreviousSessionClosing.WINDOW_MS / 1_000} s) and " +
                    "Android Auto is still mute: it is stuck or frozen by Android (restricted battery), not closing",
            )
        }
        lastUnansweredState = kind
        // Said once when it begins; the state stays until a handshake is answered.
        if (unanswered.inARow == unanswered.threshold) {
            AaLog.w(
                "AaReceiver: Android Auto accepts the connection and does not answer (${unanswered.threshold} handshakes in a row);" +
                    when {
                        kind != AaLinkState.CLOSING_PREVIOUS -> " force-stopping Android Auto clears it"
                        PreviousSessionClosing.within(now, AaRestartGap.lastStoppedAtMs) ->
                            CLOSING_NOTE
                        else -> FROZEN_NOTE
                    },
            )
        }
        report(mine, kind)
        // Android Auto stuck (not the wait for the previous session to close, which clears by itself): the dials are spaced, 5, 10, 20, then 30 s, each with no socket open.
        val wait = mutes.slowWaitMs(kind, timing.unresponsiveRedialMs)
        if (mute) logReceiver(DialLog.mute(dials, heldMs, unanswered.inARow, mutes.fromUsb, wait))
        // The rider back from Android Auto's settings, or the USB changed: the pace starts again.
        if (pause(wait)) {
            mutes.hurry()
            logReceiver(DialLog.hurried("the rider is back from Android Auto's settings or the USB changed"))
        }
    }

    /** Waits [ms] between dials, or less if [dialSoon] pokes; a poke from before the wait does not count. True when a poke cut it short. */
    private fun pause(ms: Long): Boolean {
        poke.drainPermits()
        return poke.tryAcquire(ms, TimeUnit.MILLISECONDS)
    }

    private fun dial(logFailure: Boolean): Socket? {
        // 127.0.0.1 as a number: Android's "loopback address" is ::1, where Android Auto does not listen.
        val server = InetSocketAddress(InetAddress.getByAddress(IPV4_LOOPBACK), port)
        val socket = Socket()
        return try {
            socket.connect(server, timing.dialTimeoutMs)
            socket
        } catch (e: IOException) {
            socket.close()
            if (logFailure) {
                AaLog.w("AaReceiver: no answer from the head unit server on $server (${e.javaClass.simpleName}: ${e.message}); will keep dialling")
            }
            null
        }
    }

    /** Runs one session on [socket] and returns when it has ended: how its handshake went. */
    @Suppress("LongMethod") // one straight run of setup/serialization; cutting it adds indirection and no clarity
    private fun runSession(mine: Int, socket: Socket, waking: AaWake): Handshake {
        // Negotiating from here, before the configuration is read: a change made after this waits for the first picture, one made before is read just below.
        negotiation.begin()
        val config = this.config
        // The same settings, in high resolution when the switch asks and Android Auto has not refused it: what Android Auto is told.
        val told = config.copy(highRes = highRes?.begin(config) == true)
        val link = SocketAccessoryConnection(socket)
        val transport = AapTransport(context, protocolMinor = config.protocolMinor, versionRequests = config.versionRequests)
        val ended = CountDownLatch(1)
        val clean = AtomicBoolean()
        transport.onQuit = { wasClean ->
            clean.set(wasClean)
            ended.countDown()
        }
        // The session counted before the decoder, one aa-stats line every statsEveryMs.
        val stats = AaStats()
        transport.stats = stats
        stats.onKeyframe = transport::keyframeArrived
        // No keyframe cycle while the compositor is stuck inside a frame (the cycle waits and goes out when it is free).
        transport.keyframeBlocked = { downstreamBusyMs() >= DecoderStallWatch.DOWNSTREAM_BUSY_MS }
        transport.onFocusBack = { why -> onVideoFocusBack?.invoke(why) }
        // A session that begins while the focus is held away gets none (the dash is analog): its video channel's setup grants nothing.
        followFocusHold(transport)
        val sink = AaVideoSink(stats, AaHighRes.wire(told).video, compositorBusyMs = downstreamBusyMs) { transport.triggerFocusCycleRecovery() }
        sink.setSizeListener(sizeListener(transport, told.highRes))
        val statsLine = Executors.newSingleThreadScheduledExecutor { Thread(it, "aa-stats").apply { isDaemon = true } }
        val recorder = recording?.let { option ->
            SessionRecorder(option.dir, SessionRecorder.nameFor(System.currentTimeMillis()), option.maxBytes, { AaLog.i(it) }, ring = true)
        }
        connection = link
        // The session has the socket now: a stop() from here on says the bye through it and then lets the link go, instead of closing it
        // first (the bye fell on a closed socket, the Desligar waited the whole second for an answer, and Android Auto never heard it).
        forgetDialled(socket)
        val microphone = voice?.let { AaMicrophone(it(), transport::send, log = { line -> AaLog.i(line) }) }
        var handler: AapMessageHandlerType? = null
        val silence = VideoSilence()
        var answered = false
        try {
            AaLog.i("AaReceiver: connected to the head unit server on :$port, starting the handshake")
            // Past the window, a first negotiation still silent after a moment is woken without waiting for it to give up ([AaWake.negotiating]).
            val shook = waking.negotiating(
                SystemClock.elapsedRealtime(), AaRestartGap.lastEndedAtMs, silent = { isCurrent(mine) && !transport.versionAnswered }, later = ::runLater,
            ) { transport.startHandshake(link) }
            if (!shook) {
                AaLog.w("AaReceiver: the handshake failed")
                return Handshake.failed(transport.versionAnswered)
            }
            // Answered: a later process (this one killed mid-session) has no old stop to count a window from.
            AaRestartGap.answered(context)
            answered = true
            // The time to the answer, for the ride's proof of which wait works; nothing is left to repair, the pace and the origin of mutes start again.
            AaLog.i(DialLog.answered(dials, SystemClock.elapsedRealtime() - dialAcceptedAtMs, usb.sinceLastChangeMs()))
            repairChanged(mutes.answered())
            sink.setSurface(videoSurface)
            // The music and phone status channels, read when announced and asked for.
            val cards = if (onNowPlaying != null || onCaller != null) AapCards(onNowPlaying, onCaller, onMediaApp, AaMedia.watch::playback) else null
            val reading =
                AapMessageHandlerType(transport, told, endingNegotiation(transport, sink), onNavigation, microphone, cards,
                    onAudio, onDistanceSettled, onNoRoute)
            handler = reading
            val counted = AaStatsHandler(stats, reading)
            transport.startReading(if (recorder == null) counted else RecordingHandler(recorder, counted))
            statsLine.scheduleWithFixedDelay({ AaLog.i(stats.windowLine()) }, timing.statsEveryMs, timing.statsEveryMs, TimeUnit.MILLISECONDS)
            // A keyframe request that had to wait (the storm guard, the compositor) goes out from here.
            statsLine.scheduleWithFixedDelay(transport::keyframeTick, KEYFRAME_TICK_MS, KEYFRAME_TICK_MS, TimeUnit.MILLISECONDS)
            session = transport
            sessionHighRes = told.highRes
            highRes?.opened()
            sentRecorder = recorder
            // A change that came during the handshake (a session's values are read when it begins): it asks for a new session now, which waits for the picture.
            if (this.config != config) negotiation.request()
            // The focus was held or given back between the transport's making and here: the last word is the receiver's.
            followFocusHold(transport)
            // The session's day/night: if Android Auto has already started the night sensor (with the transport's
            // default, day) the value goes out now; if not, it is what the sensor will start with. Either way a
            // change made meanwhile is not missed.
            if (transport.nightMode != night) transport.sendNightMode(night)
            report(mine, AaLinkState.ACTIVE)
            // After a USB end, the music that played goes on once the new session is settled.
            if (musicResume.waiting()) statsLine.schedule({ resumeMusic() }, MusicResume.AFTER_OPEN_MS, TimeUnit.MILLISECONDS)
            silenceTeller(transport, told.highRes)?.let { tell ->
                statsLine.scheduleWithFixedDelay(
                    { lookForSilence(transport, silence, stats, tell) }, SILENCE_CHECK_MS, SILENCE_CHECK_MS, TimeUnit.MILLISECONDS,
                )
            }
            ended.await()
            AaLog.i("AaReceiver: session ended (clean=${clean.get()}, userExit=${transport.wasUserExit})")
        } finally {
            session = null
            sentRecorder = null
            highRes?.ended()
            negotiation.over()
            microphone?.stop("session ended")
            awaitReadLoopGone(transport)
            statsLine.shutdownNow()
            if (silence.isSilent) onVideoSilent?.invoke(false)
            AaLog.i(stats.windowLine() + " (session end)")
            // A turn must never outlive its session (as MOTO-HUB's AaNavigationGuidance.clear).
            onNavigation?.invoke(NavGuidance.INACTIVE)
            // Nor a song or a call card.
            onNowPlaying?.invoke(null)
            onCaller?.invoke(null)
            playingAtEnd = AaMedia.watch.now.value.playing
            AaMedia.watch.reset()
            recorder?.close()
            // The socket first: a decoder that hangs in its release (the codec's driver, not REau) must not leave it open, with Android Auto
            // serving a session nobody reads and answering the next dial into silence.
            link.disconnect()
            AaLog.i("AaReceiver: the link is closed, the video path is released")
            sink.release()
            connection = null
            forgetDialled(socket)
            // The end of a session that was answered, with REau's stop or without it (Android Auto leaving): where the wake of AaWake counts from.
            keepEnd(answered)
        }
        return Handshake.DONE
    }

    /** Who is told the decoder's picture size: the listener of the options and, in a session of high resolution, the check that Android Auto took it. */
    private fun sizeListener(transport: AapTransport, asked: Boolean): ((Int, Int) -> Unit)? {
        val choice = highRes?.takeIf { asked } ?: return onVideoSize
        return { width, height ->
            onVideoSize?.invoke(width, height)
            if (choice.picture(width, height)) endForNormalSize(transport)
        }
    }

    /** Who is told of a session with no picture: the listener of the options and, in a session of high resolution, the way back to 800x480. */
    private fun silenceTeller(transport: AapTransport, asked: Boolean): ((Boolean) -> Unit)? {
        val choice = highRes?.takeIf { asked } ?: return onVideoSilent
        return { silent ->
            onVideoSilent?.invoke(silent)
            if (silent && choice.silent()) endForNormalSize(transport)
        }
    }

    /** Ends the session of [transport] with a bye, off the thread that asks (the decoder's, the watch's); the next one is dialled as after any drop. */
    private fun endForNormalSize(transport: AapTransport) {
        runLater(0) { if (session === transport) transport.stop() }
    }

    /**
     * The video path of [transport], told apart for what ends the negotiation: the first picture, once the session is the receiver's ([session]); a picture that comes before
     * that ends it with the next one. A new session asked for meanwhile goes now ([SessionNegotiation]).
     */
    private fun endingNegotiation(transport: AapTransport, sink: AaVideoSink): (AapMessage) -> Boolean {
        var pictureSeen = false
        return { message ->
            sink.process(message).also { isVideo ->
                if (isVideo && !pictureSeen && session === transport) {
                    pictureSeen = true
                    negotiation.settled("the first picture")
                }
            }
        }
    }

    /** The new session after a USB end is settled: the music is resumed (PLAY once) or the reason it is not is said. */
    private fun resumeMusic() {
        val verdict = musicResume.decide(MusicKey.inCall(context), AaMedia.watch.now.value.playing) ?: return
        AaLog.i("AaReceiver: " + verdict.line)
        if (verdict == MusicResume.Verdict.RESUME && !MusicKey.play(context)) AaLog.w("AaReceiver: the phone refused the PLAY key")
    }

    /** The end of a session that was answered is kept ([AaRestartGap.sessionEnded]); a session that was never answered ended nothing Android Auto had to close. */
    private fun keepEnd(answered: Boolean) {
        if (answered) AaRestartGap.sessionEnded(context, SystemClock.elapsedRealtime(), System.currentTimeMillis())
    }

    /** The video sink must not be released under a read loop that may still hand it a message. */
    private fun awaitReadLoopGone(transport: AapTransport) {
        val deadline = SystemClock.elapsedRealtime() + READ_LOOP_EXIT_MS
        while (transport.isAlive && SystemClock.elapsedRealtime() < deadline) {
            try {
                Thread.sleep(READ_LOOP_POLL_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    companion object {
        /** This loop is the one now running: started, not stopped, and no newer start came after it ([generation] counts the starts). */
        internal fun sameRun(running: Boolean, generation: Int, mine: Int): Boolean = running && generation == mine

        /** A state report of loop [mine] goes out only while it is the current run and the state really changes: a stop's IDLE is the last word. */
        internal fun deliverable(running: Boolean, generation: Int, mine: Int, state: AaLinkState, next: AaLinkState): Boolean =
            sameRun(running, generation, mine) && state != next

        /** After [failedBefore] tries of the call-in that nobody answered, whether this failed one makes it "Android Auto is not calling". */
        internal fun notCalling(failedBefore: Int): Boolean = failedBefore + 1 >= CALL_IN_TRIES_BEFORE_SAYING

        /** Only the first try of a round of refused dials is written to the log in full (the others would repeat it every 2 s). */
        internal fun firstTry(refusedBefore: Int): Boolean = refusedBefore == 0

        /** What the log says of an Android Auto that accepts the connection and answers nothing, right after REau's own stop. */
        private const val CLOSING_NOTE =
            " it is still closing the previous session, or Android froze it (restricted battery); it clears by itself or when Android Auto is opened"

        /** What the log says of an Android Auto that accepts the connection and answers nothing, outside the window of REau's own stop. */
        private const val FROZEN_NOTE = " Android Auto may be frozen by Android (restricted battery), which usually clears when it is opened"

        /** The port of Android Auto's head unit server: the one Google's Desktop Head Unit talks to. */
        const val HEAD_UNIT_SERVER_PORT = 5277

        /** How long a try waits for Android Auto 17.3 to dial in after it was asked. */
        const val CALL_IN_WAIT_MS = 8_000

        /** Failed tries in a row after which the rider is told Android Auto is not calling. */
        const val CALL_IN_TRIES_BEFORE_SAYING = 5

        /** A few minutes of an 800×480 session (the ring of a release; a debug build's is [com.reau.app.data.RecordingsSpace.ringBytes]). */
        const val DEFAULT_RECORDING_BYTES = com.reau.app.data.RecordingsSpace.RING_BYTES
        private val IPV4_LOOPBACK = byteArrayOf(127, 0, 0, 1)
        private const val SILENCE_CHECK_MS = 1_000L

        /** How often a keyframe request that had to wait is looked at. */
        private const val KEYFRAME_TICK_MS = 1_000L
        private const val THREAD_NAME = "aa-link"
        private const val STOP_JOIN_MS = 3_000L
        private const val READ_LOOP_EXIT_MS = 1_500L
        private const val READ_LOOP_POLL_MS = 10L
        private const val STATS_EVERY_MS = 5_000L
    }
}
