package com.reau.app.pod

import java.time.LocalTime

/** Where [PodSession] is. */
enum class PodState {
    /** Not started, or stopped. */
    IDLE,

    /** Looking for the pod (scans of [PodSession.SCAN_WINDOW_MS] with pauses). */
    SCANNING,

    /** A connection was asked for. */
    CONNECTING,

    /** Connected; the handshake is going. */
    HANDSHAKE,

    /** The pod shows a PIN and waits for [PodSession.submitPin]. */
    PIN_NEEDED,

    /** The handshake is done: screens go to the pod. */
    READY,

    /** The link was lost; another try comes after a pause. */
    RETRY_WAIT,

    /**
     * There is no link and nothing is to be shown: the pod is back on its clock, or gone ([PodSession.rest]). A light scan looks for it all the while ([PodRestSearch]); a new screen starts the search of a lost one,
     * which comes back here when that screen is over before the pod is found.
     */
    STANDBY,

    /** Stopped trying; [PodSession.failure] says why. [PodSession.start] begins again. */
    GAVE_UP,

    /** The phone's Bluetooth is off: nothing is scanned or connected until [PodSession.bluetoothChanged] says it is on (no time limit runs meanwhile). */
    BLUETOOTH_OFF,
}

/** Why a [PodSession] gave up. */
enum class PodFailure { NOT_FOUND, PIN_REFUSED, PIN_TIMEOUT }

/**
 * The session with one pod, as a state machine over a [PodTransport] and a clock, with no thread of its own: whoever drives it calls [tick] when
 * [nextWakeMs] says and after any event it gets, and the transport calls back through [PodTransport.Listener]. All entry points take the one lock, and
 * every write to the pod goes out through the one [PodWriter].
 *
 * Threads: every entry point, and every [PodTransport.Listener] callback, takes the one lock of the session, and the [events] callbacks run inside it:
 * they must not block and must not take other locks (post the work elsewhere). [state], [failure], [paired] and [pairingPresumed] can be read from any
 * thread. [clockMs] has to be monotonic; if it is ever set back, the session counts that step as no time passing and goes on (it does not freeze).
 *
 * The flow, with the times in milliseconds. Seen working on a pod: the scan windows (15 s on, 15 s off), the 200 ms of calm after the link comes up, the
 * 200/350/500 ms of the handshake of a paired pod, and the pod's own watchdog (it drops the link some 5 s after the last frame). Chosen here, not seen: every
 * other time (the 10 s to connect, 3 s for the PIN's answer, 2 minutes for the PIN, the pauses between tries, the 30 minutes of search, the 80 ms between writes, 1 s
 * of keepalive, the 5 s of our own watchdog, the 2 minutes between two looks at a link with nothing to show).
 * 1. [start]: connect straight when a scan found a pod recently ([PodTransport.hasKnownPod]: 30 s or less), else scan: 15 s on, 15 s off, for up to 30 minutes ([PodFailure.NOT_FOUND] then). A connection that
 *    does not come up in 10 s, or a link lost before the handshake ends, is tried again after 1 s (the pod ended it) or 2 s, doubling to 15 s, and then by
 *    scanning (the pod does not answer a direct connection after the phone ended a link).
 * 2. Connected: 200 ms of calm, then the handshake. A paired pod gets `21 00`, the clock (+200), two version pings (+350, +500) and is READY at +800. A
 *    new one gets `21 01` and, 300 ms later, [PodState.PIN_NEEDED]; [submitPin] sends the PIN. The answer `20 01` pairs ([Events.onPaired] with
 *    `confirmed = true`, and [paired] becomes true) and goes on to the same clock and pings; `20 xx` is a refusal (three of them give up). With no answer in
 *    3 s the session goes on anyway, but that is a presumption, not a pairing ([Events.onPaired] with `confirmed = false`, [pairingPresumed] true, [paired]
 *    false): whoever keeps the pairing across runs should keep it only when confirmed, so that the next connection without a confirmation asks for the PIN
 *    again (`21 01`). A `20 01` that comes after those 3 s, on the same link, is that confirmation all the same; a refusal that comes late keeps nothing. The rider has 2 minutes for the PIN. While it waits, a version ping goes out every 2 s.
 *    While no pod is kept ([PodTransport.podKept]) the device connected to is a candidate: only `20 01` makes it the pod kept ([PodTransport.confirmPod]). One whose link ends before that is
 *    connected to again directly, once; at the second link lost, or with no direct try possible, it is forgotten and goes behind the others of this search ([PodTransport.podFailed]);
 *    one the rider switches off at its PIN screen gives way to the others for a while ([PodTransport.podLeft]); one whose PIN fails gives its place to any other device that shows in the next scan window, and the session
 *    gives up only when none does.
 * 3. READY: the screen asked for ([show]) is written at once if it is news and again every second whatever it is (the pod drops the link some 5 s after
 *    the last one). While a call rings ([setCallRinging]) only `40 05` goes, every second, and the screen waits; when the call ends the screen goes again at
 *    once. No screen ([PodScreen.Clock]) means nothing is sent: the pod ends the link by itself and is on its clock again ([PodState.STANDBY]). It is then
 *    looked for lightly and linked to again with nothing sent ([PodRestSearch]), so a pod that is switched off is noticed and one switched on again is not missed; a screen asked for
 *    goes to that link at once, or starts the search of 1. That one ends as it began when its screen is over first: the window that is open is seen to its end, and the light scans go on from there, with no time
 *    limit. Only a pod known to be paired: another would show its PIN at each link, and is left alone until a screen is asked for.
 *    The session never ends a link itself for want of a screen: after a link the phone ended, the pod does not advertise until it is switched off and on.
 * 4. A link the session ends itself ([PodDropCause.LOCAL]): a write that is not over in 5 s (the watchdog), three failed writes in a row, or, with nothing to show and so nothing written, a link the phone's radio knows
 *    nothing of, asked twice ([PodQuietLink]): its end was not told.
 * 5. A reply that starts with 02 ([PodReply.Unexpected02]) is not proven to be a NACK of a screen (02 and 04 to 0A belong to the channel that updates the pod's
 *    software): it is logged as unexpected, never answered, and the last frame is sent again (harmless). The third in a row (one older than 5 s is forgotten)
 *    is not a reason to end the link (that would silence the pod until the ignition): that frame is not sent again, a line goes to the log, the count starts
 *    over and the keepalive and the screens go on. A reply that starts with 04 to 0A is logged and ignored. The other answers are read
 *    ([PodProtocol.parse]) and mostly just logged; the version is kept ([podVersion]), the serial is held in memory ([podSerial]) and told to the listener: never in a log or in a shared record, and on disk only
 *    encrypted in the book of the motorcycles ([com.reau.app.bikes.BikeBook]).
 * 6. Nothing leaves that [PodProtocol.isSendable] refuses (see [PodWriter]): the opcodes 02 and 04 to 0A, which update the pod's software, are never sent.
 *
 * What is chosen where the observations are silent (see the doc of [PodProtocol] too): the call states 1 to 4 are never sent; a reply with a bad CRC
 * is ignored; the clock is set in the format [clockFormat] gives each time (the caller passes the phone's own setting, [PodClockFormat.ofPhone]; 24 hours by default); the PIN is never kept here (the caller keeps whether the pod is paired).
 *
 * To check on a pod (not known yet): a screen A, then B, then A again within a second (only the last one is written when they come faster than the writer
 * goes); a pod that drops every link in the handshake (the pauses grow to 15 s and it goes on for 30 minutes); the version pings while the PIN is awaited
 * (they may be taken as a sign of life that stops the pod showing its PIN).
 */
@Suppress("TooManyFunctions") // a state machine: one small function per state and per event; splitting them would only scatter the same thing
class PodSession(
    private val transport: PodTransport,
    private val clockMs: () -> Long,
    private val wallClock: () -> LocalTime = { LocalTime.now() },
    paired: Boolean = false,
    private val clockFormat: () -> PodClockFormat = { PodClockFormat.H24 },
    private val log: (String) -> Unit = {},
) : PodTransport.Listener {

    /** What a caller may want to hear about; every function has an empty default. */
    interface Events {
        fun onState(state: PodState) {}

        /** The pod waits for a PIN; [triesLeft] is how many refusals remain before the session gives up. */
        fun onPinNeeded(triesLeft: Int) {}

        /**
         * The session went on past the PIN. [confirmed] is true when the pod said so (`20 01`): only then should the caller keep that the pod is paired. When it
         * is false the pod said nothing in time and the session presumed it was taken: this connection goes on, but nothing is kept, and the next one asks for the
         * PIN again (`21 01`) because [PodSession.paired] stays false.
         */
        fun onPaired(confirmed: Boolean) {}

        /** The pod said its serial ([text], never empty). It identifies the pod: the listener keeps it for the rider's screen, and it goes nowhere else but, encrypted, to the book of the motorcycles. */
        fun onSerial(text: String) {}

        /** The pod's version ("01.02"). */
        fun onVersion(text: String) {}

        /**
         * A write waits only for the gap after the last one ([PodWriter.MIN_GAP_MS]), which ends in [delayMs]: the caller's next [tick] is due then. No callback comes at the end of the
         * gap, and the loop may be asleep until the next repeat of the screen, a second later. Said once for each gap, and not after a failed write.
         */
        fun onHeld(delayMs: Long) {}

        /**
         * What is known of the pod with nothing to show on it is now [rest]. When the state changes too, [onState] comes first; but a lost pod that no screen waits for any more is told as gone before its
         * [PodState.STANDBY], which alone would be a pod on its clock, and one whose link had nothing to show as on its clock before its [PodState.BLUETOOTH_OFF], which alone would be one that a screen waits for.
         */
        fun onRest(rest: PodRest) {}
    }

    private enum class Kind { SEND, ASK_PIN, READY }
    private class Step(val atMs: Long, val kind: Kind, val frame: ByteArray? = null)

    var events: Events? = null

    /** Whether the pod is known to be paired. */
    @Volatile
    var paired: Boolean = paired
        private set

    /** The pod's PIN was not answered and the session went on as if it had been taken: nothing says this pod is paired ([Events.onPaired] says it as `confirmed = false`). */
    @Volatile
    var pairingPresumed: Boolean = false
        private set

    @Volatile
    var state: PodState = PodState.IDLE
        private set

    @Volatile
    var failure: PodFailure? = null
        private set

    /** The version the pod last said (its three bytes, `07.05.01`), null before it answers a ping. */
    @Volatile
    var podVersion: PodReply.Version? = null
        private set

    /** The pod's serial, once it answered the request made when the link became ready; null before, and with no answer (not an error). Never in a log or in a shared record; on disk only encrypted ([com.reau.app.bikes.BikeBook]). */
    @Volatile
    var podSerial: String? = null
        private set

    private val writer = PodWriter(transport, log)
    private var versionTold: String? = null
    private var wanted: PodScreen = PodScreen.Clock
    private var ringing = false
    private var lastCallMs = NEVER

    /** The end of the last gap [Events.onHeld] was told of. */
    private var heldToldMs = NEVER

    private var searchStartMs = NEVER
    private var scanning = false
    private var scanStartMs = NEVER
    private var scanResumeMs = NEVER
    private var preferScan = false
    private var connectDeadlineMs = NEVER
    private var retryAtMs = NEVER
    private var failures = 0

    /** Why the PIN of a candidate failed, while the scan that follows looks for another device; null at any other time. */
    private var pinFailure: PodFailure? = null

    /** The candidate lost a link once and is to be connected to again directly, or is being: the next link lost sends it behind the others. */
    private var secondTry = false

    /** When [PodState.BLUETOOTH_OFF] looks at the Bluetooth by itself next, and whether it began with no screen wanted, from a ready link or at rest ([bluetoothChanged]). */
    private var bluetoothPollAtMs = NEVER
    private var offToStandby = false

    /** A link was ready since [start]. Until one is, the search is the rider's own Ligar, with its time limit, whatever there is to show. */
    private var linkedOnce = false

    private val room = PodScanRoom { readClock() }

    /** The link of a pod with nothing to show on it. */
    private val rests = PodRestSearch(transport, room, log) { events?.onRest(it) }

    /** The link that is up with nothing to show on it. */
    private val quiet = PodQuietLink(transport, log)

    /** What is known of the pod while nothing is to be shown on it, whatever its link does meanwhile ([state]). Can be read from any thread. */
    val rest: PodRest get() = rests.rest

    private val steps = ArrayDeque<Step>()
    private var pinTries = 0
    private var pinDeadlineMs = NEVER
    private var pinSentMs = NEVER

    /** The PIN went unanswered and the session presumed it: the pod's answer may still come on this link ([onAuth]). */
    private var lateAnswerDue = false
    private var nackStreak = 0
    private var lastNackMs = NEVER

    private val time = PodSessionTime(clockMs)

    init {
        transport.listener = this
    }

    private fun readClock(): Long = time.now()

    /** Begins looking for the pod (and connecting to it). */
    @Synchronized
    fun start() {
        if (state != PodState.IDLE && state != PodState.GAVE_UP) return
        val now = readClock()
        failure = null
        failures = 0
        preferScan = false
        pinFailure = null
        secondTry = false
        linkedOnce = false
        transport.newSearch()
        searchStartMs = now
        beginSearch(now)
    }

    /** Ends everything: the scan, the link, the queue. The pod goes back to its clock by itself. */
    @Synchronized
    fun stop() {
        if (state == PodState.IDLE) return
        // Switched off at the PIN screen: the rider may be leaving a device that is not his, so the next Ligar looks for another one first.
        if (state == PodState.PIN_NEEDED) transport.podLeft()
        transport.stopScan()
        transport.disconnect()
        reset()
        setState(PodState.IDLE)
        rests.end()
    }

    /** What the pod should show from now on; [PodScreen.Clock] stops the screens. */
    @Synchronized
    fun show(screen: PodScreen) {
        val before = wantsLink()
        wanted = screen
        val now = readClock()
        if (screen == PodScreen.Clock) writer.forgetScreen()
        linkWanted(before, now)
        if (state == PodState.READY && !ringing) offerScreen()
        pump(now)
    }

    /** After a change of what is wanted: the rest is over. A link that is down comes back by the search of a lost one, with the whole of its time; one being made at rest goes on. */
    private fun linkWanted(before: Boolean, now: Long) {
        if (before || !wantsLink() || rest == PodRest.NONE) return
        rests.hold()
        failures = 0
        searchStartMs = now
        if (state == PodState.STANDBY) beginSearch(now)
        rests.end()
    }

    /**
     * The phone's Bluetooth went [on] or off (the caller hears Android's broadcast while the session runs). Off: the link and the scan end and the state is [PodState.BLUETOOTH_OFF], with the same clean-up as
     * a link that was lost. On, while it waited for that: the search starts again at once, with a scan (a pod found before the Bluetooth went off is no use) and the count of the failures from zero.
     * Nothing happens when the session is not running ([PodState.IDLE]) or gave up ([start] looks at the Bluetooth itself), nor in a [PodState.STANDBY] in which the pod is not looked for (not known to be
     * paired): there is no link to lose and none is wanted, so the rider is not told of a loss; when a screen is asked for ([show]) the search begins and finds the Bluetooth as it is then
     * ([beginSearch]). With no screen wanted, a link that was ready and a pod at rest ([rest]) come back to STANDBY and its light search, not to the other one, when the Bluetooth is on again; and so does a
     * pod whose screen was over while the Bluetooth was off ([searchOn]). Meanwhile they are told as at rest, the first two as they were, on the clock ([PodRest.CLOCK]) for a link that was ready, and the last as gone
     * from when no screen waits for it ([tickBluetoothOff]).
     */
    @Synchronized
    fun bluetoothChanged(on: Boolean) {
        if (state == PodState.IDLE || state == PodState.GAVE_UP) return
        if (state == PodState.STANDBY && !rests.looking) return
        if (!on) {
            if (state == PodState.BLUETOOTH_OFF) return
            val quietLink = state == PodState.READY && !wantsLink()
            offToStandby = quietLink || rest != PodRest.NONE
            if (quietLink) rests.wait(readClock(), NEVER)
            rests.hold()
            transport.stopScan()
            transport.disconnect()
            reset()
            log("pod: Bluetooth turned off")
            setState(PodState.BLUETOOTH_OFF)
            bluetoothPollAtMs = readClock() + BLUETOOTH_POLL_MS
        } else if (state == PodState.BLUETOOTH_OFF) {
            resumeAfterBluetoothOff(readClock())
        }
    }

    /** The Bluetooth is on again after [PodState.BLUETOOTH_OFF]: back to standby when nothing is wanted of a link that had been ready, else the search at once, by scan, from zero. */
    private fun resumeAfterBluetoothOff(now: Long) {
        val standby = offToStandby && !wantsLink()
        offToStandby = false
        secondTry = false
        // After a PIN that failed the search was to end with that window: this is a new one, in which that device may be asked again.
        if (pinFailure != null) {
            pinFailure = null
            transport.newSearch()
        }
        failures = 0
        preferScan = true
        searchStartMs = now
        if (standby) {
            log("pod: Bluetooth turned on, back on its clock")
            standBy(now, pauseMs = 0L)
        } else {
            log("pod: Bluetooth turned on, scanning again")
            searchOn(now)
        }
    }

    /** While it waits for the Bluetooth, the transport is asked now and then in case the broadcast was lost (a receiver that did not register, or an app frozen when it came). */
    private fun tickBluetoothOff(now: Long) {
        if (nobodyWaits()) rests.lost()
        if (now < bluetoothPollAtMs) return
        if (transport.bluetoothOn) {
            log("pod: Bluetooth found on by the check, not by the broadcast")
            resumeAfterBluetoothOff(now)
        } else {
            bluetoothPollAtMs = now + BLUETOOTH_POLL_MS
        }
    }

    /** At rest with no link: the light search goes on, and is the one to notice a Bluetooth that is off when its broadcast was lost. */
    private fun tickStandby(now: Long) {
        if (rests.looking && now >= rests.dueMs && !transport.bluetoothOn) bluetoothChanged(on = false) else rests.tick(now)
    }

    /** A call is ringing (the pod draws its overlay while `40 05` comes every second) or it is not. */
    @Synchronized
    fun setCallRinging(on: Boolean) {
        if (on == ringing) return
        val before = wantsLink()
        ringing = on
        val now = readClock()
        linkWanted(before, now)
        if (state == PodState.READY) {
            if (on) {
                writer.setScreen(null)
                queueCall(now)
            } else {
                writer.forgetScreen()
                offerScreen()
            }
        }
        pump(now)
    }

    /** The PIN the pod shows; false when it is not 1 to 6 digits or the pod is not asking for one. */
    @Synchronized
    fun submitPin(pin: String): Boolean {
        if (state != PodState.PIN_NEEDED || pinSentMs != NEVER || !PodProtocol.isValidPin(pin)) return false
        writer.queue(PodProtocol.pin(pin))
        pinSentMs = readClock()
        pump(pinSentMs)
        return true
    }

    /** Does what the time asks for now. Call it when [nextWakeMs] says and after anything that happened. */
    @Synchronized
    fun tick() {
        val now = readClock()
        when (state) {
            PodState.SCANNING -> tickScan(now)
            PodState.CONNECTING -> if (now >= connectDeadlineMs) connectFailed(now, PodDropCause.OTHER)
            PodState.HANDSHAKE -> tickHandshake(now)
            PodState.PIN_NEEDED -> tickPin(now)
            PodState.READY -> tickReady(now)
            PodState.RETRY_WAIT -> if (now >= retryAtMs) searchOn(now)
            PodState.BLUETOOTH_OFF -> tickBluetoothOff(now)
            PodState.STANDBY -> tickStandby(now)
            PodState.IDLE, PodState.GAVE_UP -> Unit
        }
        pump(now)
    }

    /**
     * The time the next [tick] is due, or [Long.MAX_VALUE] when only an event can change anything. It is always after now: what is due now (or was) is
     * what the [tick] that is about to run does, and what is held up by a write in flight waits for the callback of that write, not for the clock. It is on
     * the scale of [clockMs] (after a step back of that clock, the session's own count is shifted back to it).
     */
    @Synchronized
    fun nextWakeMs(): Long {
        val now = readClock()
        val due = ArrayList<Long>()
        when (state) {
            PodState.SCANNING -> {
                due += if (scanning) scanStartMs + SCAN_WINDOW_MS else scanResumeMs
                due += searchStartMs + SEARCH_LIMIT_MS
            }
            PodState.CONNECTING -> due += connectDeadlineMs
            PodState.HANDSHAKE -> steps.firstOrNull()?.let { due += it.atMs }
            PodState.PIN_NEEDED -> {
                due += pinDeadlineMs
                if (pinSentMs != NEVER) due += pinSentMs + PIN_REPLY_MS else if (writer.idle) due += maxOf(writer.lastOkMs, 0L) + PING_MS
            }
            PodState.READY -> due += readyDue()
            PodState.RETRY_WAIT -> due += retryAtMs
            PodState.BLUETOOTH_OFF -> due += bluetoothPollAtMs
            PodState.STANDBY -> due += rests.dueMs
            PodState.IDLE, PodState.GAVE_UP -> Unit
        }
        writer.nextStartMs.takeIf { it != NEVER }?.let { due += it }
        if (writer.inFlightSinceMs != NEVER) due += writer.inFlightSinceMs + WATCHDOG_MS
        return due.filter { it > now }.minOrNull()?.let(time::raw) ?: Long.MAX_VALUE
    }

    // ---- Transport events ----

    @Synchronized
    override fun onPodFound() {
        if (state != PodState.SCANNING && (state != PodState.STANDBY || !rests.found())) return
        transport.stopScan()
        scanning = false
        pinFailure = null
        connectDeadlineMs = readClock() + CONNECT_TIMEOUT_MS
        setState(PodState.CONNECTING)
        transport.connect()
    }

    @Synchronized
    override fun onConnected() {
        if (state != PodState.CONNECTING) return
        val now = readClock()
        preferScan = false
        writer.clear()
        writer.forgetScreen()
        writer.lastOkMs = now
        nackStreak = 0
        steps.clear()
        versionTold = null
        val base = now + SETTLE_MS
        if (paired) {
            steps += Step(base, Kind.SEND, PodProtocol.resume())
            addTail(base + RESUME_CLOCK_MS)
        } else {
            steps += Step(base, Kind.SEND, PodProtocol.showPin())
            steps += Step(base + PIN_ASK_MS, Kind.ASK_PIN)
        }
        setState(PodState.HANDSHAKE)
        log("pod: connected, handshake ${if (paired) "resume" else "new"}")
    }

    /** The clock, two pings and READY, from [at]. */
    private fun addTail(at: Long) {
        val now = wallClock()
        steps += Step(at, Kind.SEND, PodProtocol.setTime(now.hour, now.minute, clockFormat()))
        steps += Step(at + PING_FIRST_MS, Kind.SEND, PodProtocol.pingVersion())
        steps += Step(at + PING_SECOND_MS, Kind.SEND, PodProtocol.pingVersion())
        steps += Step(at + READY_MS, Kind.READY)
    }

    @Synchronized
    override fun onDisconnected(cause: PodDropCause) {
        val now = readClock()
        when (state) {
            PodState.CONNECTING -> if (cause != PodDropCause.LOCAL) connectFailed(now, cause)
            PodState.HANDSHAKE, PodState.PIN_NEEDED -> lost(now, cause, wasReady = false)
            PodState.READY -> lost(now, cause, wasReady = true)
            else -> Unit
        }
    }

    @Synchronized
    override fun onWritten(ok: Boolean) {
        val now = readClock()
        if (!writer.onWritten(ok, now)) return
        if (!ok && writer.failures >= MAX_WRITE_FAILURES) {
            dropLink(now, "writes keep failing")
            return
        }
        pump(now)
    }

    @Synchronized
    override fun onReceived(bytes: ByteArray) {
        val now = readClock()
        when (val reply = PodProtocol.parse(bytes)) {
            PodReply.Unexpected02 -> onNack(now)
            is PodReply.UpdateChannel -> log("pod: UNEXPECTED first byte ${reply.opcode} (update channel), not answered")
            is PodReply.Auth -> onAuth(reply.accepted, now)
            is PodReply.Version -> {
                nackStreak = 0
                podVersion = reply
                // Told once a link (and again if it changes): the pings go on every 2 s while the PIN is awaited, and each answer used to be a line.
                if (reply.text != versionTold) {
                    versionTold = reply.text
                    events?.onVersion(reply.text)
                }
            }
            is PodReply.Serial -> {
                nackStreak = 0
                if (reply.text.isNotEmpty()) {
                    podSerial = reply.text
                    events?.onSerial(reply.text)
                }
            }
            PodReply.NavAck, PodReply.TimeAck -> nackStreak = 0
            PodReply.Corrupt -> log("pod: a reply with a bad CRC was ignored")
            else -> Unit
        }
    }

    @Synchronized
    override fun onSignal(signal: PodSignal) {
        val now = readClock()
        if (quiet.answered(signal, now)) dropLink(now, NO_SIGNAL)
    }

    // ---- The parts ----

    /** What the writer has done so far, for the stats line ([PodStats]). */
    @Synchronized
    fun counters(): PodCounters = PodCounters(writer.screensWritten, writer.refused, writer.screensReplaced, writer.failuresTotal)

    /** Whether a call is ringing now (the pod draws its overlay). */
    @get:Synchronized
    val isRinging: Boolean get() = ringing

    private fun wantsLink(): Boolean = ringing || wanted != PodScreen.Clock

    private fun setState(new: PodState) {
        if (state == new) return
        state = new
        events?.onState(new)
    }

    private fun reset() {
        quiet.end()
        writer.clear()
        writer.forgetScreen()
        steps.clear()
        scanning = false
        pinSentMs = NEVER
        lateAnswerDue = false
        pinTries = 0
        nackStreak = 0
    }

    private fun beginSearch(now: Long) {
        steps.clear()
        if (!transport.bluetoothOn) {
            scanning = false
            log("pod: Bluetooth is off, waiting for it")
            offToStandby = false
            bluetoothPollAtMs = now + BLUETOOTH_POLL_MS
            setState(PodState.BLUETOOTH_OFF)
        } else if (transport.hasKnownPod && !preferScan) {
            connectDeadlineMs = now + CONNECT_TIMEOUT_MS
            setState(PodState.CONNECTING)
            transport.connect()
        } else {
            // The candidate that lost a link was found too long ago for the direct try: it goes behind the others now.
            if (secondTry) candidateFailed()
            setState(PodState.SCANNING)
            openWindow(now)
        }
    }

    /** A window of the search opens, or, when Android would refuse one more scan, waits for the moment it takes it ([PodScanRoom]). */
    private fun openWindow(now: Long) {
        val left = room.leftMs(light = false)
        scanning = left == 0L
        if (scanning) {
            scanStartMs = now
            room.taken()
            transport.startScan()
        } else {
            scanResumeMs = now + left
        }
    }

    private fun tickScan(now: Long) {
        val over = scanning && now - scanStartMs >= SCAN_WINDOW_MS
        if (over) {
            transport.stopScan()
            scanning = false
            scanResumeMs = now + SCAN_PAUSE_MS
        }
        if (nobodyWaits()) {
            // The window that is open is seen to its end: the pod may be calling now.
            if (!scanning) backToRest(now, pauseMs = (scanResumeMs - now).coerceAtLeast(0L))
        } else if (now - searchStartMs >= SEARCH_LIMIT_MS) {
            transport.stopScan()
            giveUp(PodFailure.NOT_FOUND)
        } else if (over) {
            // No other device showed in the window after a candidate's PIN failed: the end the search always had.
            pinFailure?.let(::giveUp)
        } else if (!scanning && now >= scanResumeMs) {
            openWindow(now)
        }
    }

    /** Whether the pod can be looked for with nothing to show: one not known to be paired would show its PIN at each link. */
    private fun findable(): Boolean = paired && transport.podKept

    /** Whether a lost pod is being looked for and what was to be shown on it is over: there is no screen to hurry for, nor anything to give up. */
    private fun nobodyWaits(): Boolean = linkedOnce && findable() && !wantsLink()

    /** The next try for a pod with no link: the search goes on, or, with nobody waiting for it any more, gives its place to the light one. */
    private fun searchOn(now: Long) = if (nobodyWaits()) backToRest(now, pauseMs = 0L) else beginSearch(now)

    /** The search of a lost pod ends with no screen waiting for it: it is told as gone, and that first ([Events.onRest]), and looked for lightly from [pauseMs] on. */
    private fun backToRest(now: Long, pauseMs: Long) {
        rests.lost()
        standBy(now, pauseMs)
    }

    private fun giveUp(why: PodFailure) {
        failure = why
        pinFailure = null
        transport.disconnect()
        reset()
        setState(PodState.GAVE_UP)
        log("pod: gave up ($why)")
    }

    /**
     * The PIN was refused three times or never typed. The pod kept: the session gives up. A candidate (no pod is kept) may be another device than the rider's, whose PIN nobody can read: it is forgotten
     * and one scan window looks for another one; with none, the session gives up for the same reason.
     */
    private fun pinFailed(now: Long, why: PodFailure) {
        if (transport.podKept) return giveUp(why)
        log("pod: the PIN of a device not known failed ($why), looking for another one")
        transport.podFailed(atPin = true)
        secondTry = false
        transport.disconnect()
        reset()
        preferScan = true
        pinFailure = why
        beginSearch(now)
    }

    /** A link that came up and ended before the PIN was taken: with a weak signal the pod does that too, so the same device is connected to again directly, once ([beginSearch]). */
    private fun candidateDropped() {
        if (transport.podKept) return
        if (secondTry) candidateFailed() else secondTry = true
    }

    /** A candidate gives its place to the next one, found by a scan. */
    private fun candidateFailed() {
        secondTry = false
        if (transport.podKept) return
        transport.podFailed(atPin = false)
        preferScan = true
    }

    private fun connectFailed(now: Long, cause: PodDropCause) {
        candidateFailed()
        transport.disconnect()
        preferScan = true
        failures++
        scheduleRetry(now, cause)
    }

    private fun lost(now: Long, cause: PodDropCause, wasReady: Boolean) {
        reset()
        if (wasReady) {
            searchStartMs = now
            if (!wantsLink()) {
                standBy(now, rests.overMs(now, cause))
                log(if (cause == PodDropCause.POD) "pod: link ended by the pod, back on its clock" else "pod: link lost with nothing to show")
                return
            }
        } else {
            failures++
            candidateDropped()
        }
        scheduleRetry(now, cause)
    }

    /** Nothing to show and no link: the light search goes on from [pauseMs] on, but for a pod not known to be paired, which would show its PIN at each link. */
    private fun standBy(now: Long, pauseMs: Long) {
        setState(PodState.STANDBY)
        rests.wait(now, if (findable()) now + pauseMs else NEVER)
    }

    /** A try that made no link, or a link ended from this side: another one comes after a pause. At rest that is the light search's, and the pod is told as it was. */
    private fun scheduleRetry(now: Long, cause: PodDropCause) {
        if (rest != PodRest.NONE) return standBy(now, rests.missedMs(cause))
        retryAtMs = now + retryDelayMs(cause, failures)
        setState(PodState.RETRY_WAIT)
        log("pod: link lost, trying again in ${retryAtMs - now} ms")
    }

    /** Ends the link from this side; what comes then is as with one that was lost. The pod does not advertise after this, so the next try is a scan if the direct one fails. */
    private fun dropLink(now: Long, why: String) {
        log("pod: ending the link ($why)")
        transport.disconnect()
        lost(now, PodDropCause.LOCAL, wasReady = state == PodState.READY)
    }

    private fun tickHandshake(now: Long) {
        watchdog(now)
        while (state == PodState.HANDSHAKE && steps.isNotEmpty() && steps.first().atMs <= now) {
            val step = steps.removeFirst()
            when (step.kind) {
                Kind.SEND -> step.frame?.let(writer::queue)
                Kind.ASK_PIN -> askPin(now)
                Kind.READY -> becomeReady(now)
            }
        }
    }

    private fun askPin(now: Long) {
        pinDeadlineMs = now + PIN_WAIT_MS
        pinSentMs = NEVER
        setState(PodState.PIN_NEEDED)
        events?.onPinNeeded(MAX_PIN_TRIES - pinTries)
    }

    private fun tickPin(now: Long) {
        watchdog(now)
        if (state != PodState.PIN_NEEDED) return
        if (now >= pinDeadlineMs) {
            pinFailed(now, PodFailure.PIN_TIMEOUT)
        } else if (pinSentMs != NEVER && now - pinSentMs >= PIN_REPLY_MS) {
            log("pod: no answer to the PIN, going on without a confirmation")
            pinAccepted(now, confirmed = false)
        } else if (pinSentMs == NEVER && writer.idle && now - maxOf(writer.lastOkMs, 0L) >= PING_MS) {
            writer.queue(PodProtocol.pingVersion())
        }
    }

    private fun onAuth(accepted: Boolean, now: Long) {
        if (lateAnswerDue) return onLateAuth(accepted)
        if (state != PodState.PIN_NEEDED || pinSentMs == NEVER) return
        if (accepted) {
            pinAccepted(now, confirmed = true)
            return
        }
        pinTries++
        pinSentMs = NEVER
        if (pinTries >= MAX_PIN_TRIES) {
            pinFailed(now, PodFailure.PIN_REFUSED)
        } else {
            pinDeadlineMs = now + PIN_WAIT_MS
            log("pod: PIN refused")
            events?.onPinNeeded(MAX_PIN_TRIES - pinTries)
        }
    }

    /** The pod's answer to a PIN the session had already gone on from: only a yes keeps the pod, and the link goes on either way. */
    private fun onLateAuth(accepted: Boolean) {
        lateAnswerDue = false
        if (!accepted) {
            log("pod: a late refusal of the PIN, nothing is kept")
            return
        }
        paired = true
        pairingPresumed = false
        transport.confirmPod()
        events?.onPaired(true)
    }

    private fun pinAccepted(now: Long, confirmed: Boolean) {
        paired = confirmed
        pairingPresumed = !confirmed
        lateAnswerDue = !confirmed
        pinTries = 0
        pinSentMs = NEVER
        steps.clear()
        addTail(now)
        setState(PodState.HANDSHAKE)
        // Before the event: whoever hears it keeps the pairing of the pod that is kept.
        if (confirmed) transport.confirmPod()
        events?.onPaired(confirmed)
    }

    private fun becomeReady(now: Long) {
        failures = 0
        secondTry = false
        linkedOnce = true
        searchStartMs = now
        writer.lastOkMs = now
        setState(PodState.READY)
        log("pod: ready")
        rests.linked(now)
        // Once a link (a link is made ready once), after the clock and the two version pings and before the first screen (the control frames go first): the pod may not answer, and
        // then there is no serial.
        writer.queue(PodProtocol.serialRequest())
        if (ringing) queueCall(now) else offerScreen()
    }

    private fun queueCall(now: Long) {
        writer.queue(PodProtocol.call(PodCallState.RINGING))
        lastCallMs = now
    }

    /** Puts the wanted screen up for writing when it is not what was written last (or nothing is). */
    private fun offerScreen() {
        val frame = PodProtocol.screen(wanted)
        if (frame == null) {
            writer.setScreen(null)
        } else if (!frame.contentEquals(writer.lastScreen)) {
            writer.setScreen(frame)
        }
    }

    private fun tickReady(now: Long) {
        watchdog(now)
        if (state != PodState.READY) return
        if (!wantsLink()) {
            if (quiet.isDue(now)) lookAtQuietLink(now)
        } else if (ringing) {
            if (now - lastCallMs >= KEEPALIVE_MS) queueCall(now)
        } else if (!writer.screenWaits) {
            val frame = PodProtocol.screen(wanted)
            if (frame != null && (writer.lastScreenStartMs == NEVER || now - writer.lastScreenStartMs >= KEEPALIVE_MS)) writer.setScreen(frame)
        }
    }

    private fun readyDue(): Long = when {
        ringing -> lastCallMs + KEEPALIVE_MS
        wanted == PodScreen.Clock -> quiet.dueMs
        writer.lastScreenStartMs == NEVER -> NEVER
        else -> writer.lastScreenStartMs + KEEPALIVE_MS
    }

    /** With nothing written on the link, its end and the Bluetooth's are seen only when they are told. One that was not is found here, and the Bluetooth comes first: with it off there is no link to ask about. */
    private fun lookAtQuietLink(now: Long) {
        if (!transport.bluetoothOn) bluetoothChanged(on = false) else if (quiet.tick(now)) dropLink(now, NO_SIGNAL)
    }

    /** A write that is not over after 5 s means the link is dead. */
    private fun watchdog(now: Long) {
        if (writer.inFlightSinceMs != NEVER && now - writer.inFlightSinceMs >= WATCHDOG_MS) dropLink(now, "a write not over in ${WATCHDOG_MS / MS_PER_S} s")
    }

    private fun onNack(now: Long) {
        if (lastNackMs != NEVER && now - lastNackMs > NACK_MEMORY_MS) nackStreak = 0
        lastNackMs = now
        nackStreak++
        log("pod: UNEXPECTED 02 received ($nackStreak in a row), not proven to be a NACK: the last frame is sent again; 02 itself is not answered")
        if (nackStreak >= MAX_NACKS) {
            // Not a reason to end the link (the pod would stay silent until the ignition): that frame is not sent again and the count starts over.
            log("pod: $MAX_NACKS 02s in a row, that frame is not sent again")
            nackStreak = 0
        } else {
            writer.resendLast()
            pump(now)
        }
    }

    private fun pump(now: Long) {
        if (!writer.pump(now) && writer.failures >= MAX_WRITE_FAILURES) dropLink(now, "writes keep failing")
        if (state == PodState.READY && !wantsLink()) quiet.begin(now) else quiet.end()
        tellHeld(now)
    }

    /** After a failed write nothing is said: it is tried again when the loop comes by itself, so three failures in a row do not end the link any sooner. */
    private fun tellHeld(now: Long) {
        val due = writer.nextStartMs
        if (due > now && writer.failures == 0 && due != heldToldMs) {
            heldToldMs = due
            events?.onHeld(due - now)
        }
    }

    companion object {
        /** The calm after the link comes up before the first frame (earlier, the pod was seen to drop the link). */
        const val SETTLE_MS = 200L
        const val RESUME_CLOCK_MS = 200L
        const val PING_FIRST_MS = 150L
        const val PING_SECOND_MS = 300L
        const val READY_MS = 600L
        const val PIN_ASK_MS = 300L

        /** The screen goes again this often whatever happens (the pod drops the link some 5 s after the last frame). */
        const val KEEPALIVE_MS = 1_000L
        const val PING_MS = 2_000L
        const val WATCHDOG_MS = 5_000L
        const val SCAN_WINDOW_MS = 15_000L
        const val SCAN_PAUSE_MS = 15_000L
        const val SEARCH_LIMIT_MS = 30 * 60_000L
        const val CONNECT_TIMEOUT_MS = 10_000L
        const val PIN_WAIT_MS = 120_000L
        const val PIN_REPLY_MS = 3_000L
        const val MAX_PIN_TRIES = 3
        const val MAX_WRITE_FAILURES = 3
        const val MAX_NACKS = 3
        const val NACK_MEMORY_MS = 5_000L
        const val RETRY_POD_MS = 1_000L

        /** How often the session looks at the Bluetooth by itself while it waits for it to be on. */
        const val BLUETOOTH_POLL_MS = 5_000L
        const val RETRY_FIRST_MS = 2_000L
        const val RETRY_CAP_MS = 15_000L
        private const val MS_PER_S = 1_000L
        private const val NEVER = -1L

        /** Why a quiet link is ended, in the log. */
        private const val NO_SIGNAL = "no answer about it, ${PodQuietLink.MISSES} times in a row"

        /** The pause before the next try: 1 s when the pod ended a link (it advertises again at once), else 2 s doubling to 15 s with each failure in a row. */
        fun retryDelayMs(cause: PodDropCause, failures: Int): Long {
            if (cause == PodDropCause.POD && failures <= 1) return RETRY_POD_MS
            val doublings = (failures - 1).coerceIn(0, 4)
            return minOf(RETRY_FIRST_MS shl doublings, RETRY_CAP_MS)
        }
    }
}

/**
 * The time as a [PodSession] counts it: [clockMs] moving forward is time passing; [clockMs] going back (the system clock was set back) is no time passing, and the count goes on from there, so nothing freezes and no timer
 * fires early.
 */
private class PodSessionTime(private val clockMs: () -> Long) {
    /** The raw clock at the last read, and the session's own time, which follows it forward and never goes back. */
    private var lastRawMs = NEVER
    private var lastNowMs = 0L

    fun now(): Long {
        val raw = clockMs()
        if (lastRawMs == NEVER) lastNowMs = raw else if (raw > lastRawMs) lastNowMs += raw - lastRawMs
        lastRawMs = raw
        return lastNowMs
    }

    /** A time of the session's count, on the scale of [clockMs]. */
    fun raw(atMs: Long): Long = atMs - (lastNowMs - lastRawMs)

    private companion object {
        const val NEVER = -1L
    }
}
