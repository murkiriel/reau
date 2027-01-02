package com.reau.app.service

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.text.format.DateFormat
import com.reau.app.MainActivity
import com.reau.app.aa.AaCallsIn
import com.reau.app.aa.AaCommand
import com.reau.app.aa.AaConfig
import com.reau.app.aa.AaVehicle
import com.reau.app.aa.AaLinkState
import com.reau.app.aa.AaLog
import com.reau.app.aa.AaReceiver
import com.reau.app.aa.AndroidAuto
import com.reau.app.aa.FirstOfProcess
import com.reau.app.aa.PhoneTouch
import com.reau.app.aa.PodFingers
import com.reau.app.aa.PodTouch
import com.reau.app.dash.nav.DrivingSideSource
import com.reau.app.dash.nav.NavUnits
import com.reau.app.data.ExitReasons
import com.reau.app.data.ExitHistory
import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.AndroidPodTransport
import com.reau.app.pod.PodClockFormat
import com.reau.app.pod.PodDrive
import com.reau.app.pod.PodNavAdapter
import com.reau.app.pod.PodOptionsSource
import com.reau.app.pod.PodPreviewStats
import com.reau.app.pod.PodPinDesk
import com.reau.app.pod.PodProtocol
import com.reau.app.pod.PodReadings
import com.reau.app.pod.PodRoute
import com.reau.app.pod.PodRouteNow
import com.reau.app.pod.PodSession
import com.reau.app.pod.PodState
import com.reau.app.pod.PodStats
import com.reau.app.pod.PodStore
import com.reau.app.phone.PhoneVoice
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import com.reau.app.video.PhonePreview
import com.reau.app.video.PodVideo
import com.reau.app.video.PodVideoNow
import com.reau.app.video.PodVideoPlan
import com.reau.app.web.ExecutorDelayer
import com.reau.app.web.PodWebPlan
import com.reau.app.web.PodWebTouch
import com.reau.app.web.WebBridge
import com.reau.app.web.WebPage
import com.reau.app.web.WebPicture
import java.io.File
import java.time.LocalTime
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The sides of the Tripper Pod mode (a debug build's experiment, [REauSettings.tripperPodInUse]): Android Auto's receiver, as always, and the Bluetooth link to the pod in the
 * place of the dash. Nothing of the dash is built (no Wi-Fi, no session, no encoder, no pace of 6 frames a second). Android Auto is asked for an upright picture sized for the phone ([PodVideo]) and its video is
 * decoded onto [PodPicture]'s surface: the screen "Tela do Android Auto" shows it at Android Auto's own pace, and with nobody looking it is only latched. The navigation channel is announced whatever the rider's settings say (it is what the pod lives
 * on), and the guidance goes through the [PodNavAdapter] to the [PodSession], which a periodic tick on the transport's handler drives ([PodDrive]). A ringing call is told to the pod. The assistant's microphone is the dash mode's own ([PhoneVoice], behind the same switch "Gemini"): the sound itself stays on the phone.
 *
 * The network server ("Android Auto na rede") is the dash mode's feature that the pod keeps: a browser on the local network sees the pod's own picture (the usable rectangle of the upright or landscape frame, at the
 * pod's size and density, none of the dash's mask, fit or 800x480) and touches it through the same conversion as the full screen ([PodWebTouch]). Its video is drawn by the picture's compositor, from the
 * picture that is decoded already, into an encoder that runs only while a browser watches ([WebPicture.forPod] says its size and pace). No sound goes to the browser: the pod announces no sound channel to Android Auto, which plays
 * its own on the phone, and that is the pod's way.
 *
 * It is built for one projection and let go with [release]. The pod's address, its serial and the PIN never reach the ride log: the lines say "the pod".
 */
@Suppress("TooManyFunctions") // the sides' own interface plus the few readers of the phone this mode needs
internal class PodSides(
    context: Context,
    private val report: (ProjectionEvent) -> Unit,
    settings: REauSettings = startSettings(context),
    private val store: PodStore = PodStore.open(context),
    private val desk: PodPinDesk = PodPinDesk.shared,
) : ProjectionSides {
    private val appContext = context.applicationContext

    /** The rider's settings: as they were at the start, and the new ones when [retune] hears them. */
    @Volatile private var tuned: REauSettings = settings

    /** The identity the head unit announced when the run began ([AaConfig.googleHeadUnit]): the sessions the video fallback asks for keep it, whatever the switch says by then (as [LiveTuning.sessionConfig] does in the dash's mode). */
    private val identityAtStart: Boolean = settings.googleHeadUnit
    /** The kind of vehicle announced when the run began, kept by those sessions as the identity is. */
    private val vehicleAtStart: AaVehicle = settings.aaVehicle

    private val clockMs: () -> Long = SystemClock::elapsedRealtime
    private val region by lazy { NavUnits.phoneRegion(appContext) }
    private var nightAtMs = NEVER
    private var nightNow = false

    /** Day or night to Android Auto's night sensor while its session is up, as the dash's mode tells it ([PodNightWatch]); on the handler's thread. */
    private val nightSaid = NightSaid { RideDiagnostics.log("projection", it) }
    private val nightWatch = PodNightWatch(
        night = { nightAfresh() },
        tell = { isNight ->
            runCatching {
                receiver.setNight(isNight)
                nightSaid.told(isNight, tuned.mapTheme)
            }.onFailure { note("day/night not known: $it") }
        },
        schedule = { delayMs, action ->
            val run = Runnable(action)
            handler.postDelayed(run, delayMs)
            ({ handler.removeCallbacks(run) })
        },
        everyMs = NIGHT_EVERY_MS,
    )

    private val noNetwork = NoNetworkWatch(clockMs, online = { phoneOnline() })
    private val drivingSide = DrivingSideSource(
        clockMs = clockMs,
        networkCountry = { appContext.getSystemService(android.telephony.TelephonyManager::class.java)?.networkCountryIso },
        simCountry = { appContext.getSystemService(android.telephony.TelephonyManager::class.java)?.simCountryIso },
        log = { RideDiagnostics.log("dash", it) },
        mode = { tuned.drivingSideMode },
    )
    /** What the projection's battery watch said last ([batteryFallingOnCable]); written by its worker, read on the handler. */
    @Volatile private var fallingOnCable = false

    override fun batteryFallingOnCable(falling: Boolean) {
        fallingOnCable = falling
    }

    private val options = PodOptionsSource(
        drivingSide = drivingSide::side,
        night = ::isNight,
        is24Hour = { DateFormat.is24HourFormat(appContext) },
        imperial = { NavUnits.podImperial(tuned.podDistanceUnit, region) },
        noNetwork = noNetwork::without,
        battery = ::batteryNow,
    )

    /** The one thread the pod works on: the transport's handler. The session, the adapter and the transport are called from it and from nowhere else. */
    private val handler = Handler(Looper.getMainLooper())

    private val transport = AndroidPodTransport(appContext, store, handler, clockMs, ::note)
    private val session = PodSession(
        transport, clockMs, { LocalTime.now() }, paired = store.paired,
        clockFormat = { PodClockFormat.ofPhone(DateFormat.is24HourFormat(appContext)) }, log = ::note,
    )
    /** The phone's Bluetooth going on or off during a run: the session stops waiting, or starts waiting, at once. Heard on the handler's thread, from [startPod] to the end of the link. */
    private val bluetoothWatch = com.reau.app.pod.PodBluetoothWatch(appContext, handler) { on -> if (linkOpen) session.bluetoothChanged(on) }
    private val drive = PodDrive(
        session, PodNavAdapter(clockMs, { LocalTime.now() }, options::now), clockMs,
        // A new maneuver waits a moment for its distance: the loop's next tick comes at the end of that moment, not at its own pause.
        wakeIn = { delayMs -> if (podOn) scheduleTick(delayMs) },
        onRoute = PodRouteNow::set,
    )
    private val events = PodSideEvents(report, desk, ::submitPin, store::markPaired, ::wakeTick, ::note, clockMs, { session.failure }, PodReadings.shared)
        // A write held by the gap after the last one: the next tick comes at its end, not with the next repeat. Not [wakeTick]: a tick runs the writer too.
        .apply { wakeWhenHeld = { delayMs -> if (podOn) scheduleTick(delayMs) } }

    /** What Android Auto is asked for in this run: the upright size for this phone's screen, its margins, anchor and density. Worked out once, as the session needs it before it begins. */
    @Volatile private var video: PodVideo = PodVideoPlan.plan(
        PodScreenProbe.read(appContext), settings.podResolution, settings.podDensity,
        orientation = settings.podOrientation, measured = PodAreaStore.open(appContext).get(settings.podOrientation.landscape),
        decoder = PodDecoderProbe.read(), landscapeSize = settings.podLandscapeSize,
    )

    /**
     * The steps that wait for another thread (the GL thread's new size and rectangle, the end of a session for the plan B) run here, one at a time and in the order they were asked, never on the main
     * thread that the handler is: they may take a second or two.
     */
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "pod-video").apply { isDaemon = true } }
    private val picture = PodPicture(video, ::note) { step -> runCatching { worker.execute(step) } }

    /** The plan B: after three sessions in a row with no picture the pod asks for the dash's landscape size ([PodVideoFallback]). Decided on the handler's thread. */
    private val fallback = PodVideoFallback(upright = !video.size.dash)
    private val dashDensity = settings.density

    /** When the silence of an open session is no passing thing and the rider is told ([PodSilenceGrace]). Decided on the handler's thread. */
    private val silence = PodSilenceGrace(
        landscape = { fallback.landscape },
        schedule = { delayMs, action ->
            val run = Runnable(action)
            handler.postDelayed(run, delayMs)
            ({ handler.removeCallbacks(run) })
        },
        report = { report(ProjectionEvent.PodVideoSure(it)) },
    )

    /** What the machine was last told of someone looking at the picture ([ProjectionEvent.PodWatched]). */
    private var watchedTold = false

    /**
     * The network server: the switch and the touch switch of the rider's settings bring it up and down ([retune]), and it serves [webPicture]. None when the picture has no compositor to draw its video from.
     * Its delayer is one thread of the server's own, ended with the run.
     */
    private val webDelayer = ExecutorDelayer()
    private val webPage by lazy { WebPage.load(appContext) }

    /**
     * The plan of the picture the network server serves ([PodWebPlan]): the same as [video] at the start and again after the plan B's restart of the server, never in between, so what the browsers are told, the
     * strokes they send and the encoder's shape agree.
     */
    private val webPlan = PodWebPlan(video)

    /** The token of this run's picture in [PodVideoNow] (a later session's own is not taken away by the end of this one). */
    private var videoToken = PodVideoNow.NONE
    private val stats = PodStats()
    private val previewStats = PodPreviewStats()
    private val ticker = object : Runnable {
        override fun run() {
            handler.removeCallbacks(this)
            if (!podOn) return
            // A debug build's "Simulate failures": a pod case taken from the row is told to the machine, and the real state is told again after its time. A release's answers none.
            com.reau.app.devtools.PodFaultInjection.take()?.let(::simulate)
            NavMotion.shared.look()
            stats.line(clockMs(), session.counters(), session.state, drive.lastNav, session.isRinging)?.let(::note)
            previewStats.line(clockMs(), picture.previewFrames, picture.previewActive, picture.frameWidth, picture.frameHeight)?.let(::note)
            handler.postDelayed(this, drive.tick())
        }
    }

    /**
     * A tick of [ticker] is also asked for in [delayMs] (a new maneuver is held for its distance, or a write for the writer's gap). Nothing pending is removed here: a nearer tick is not put off,
     * and the periodic one is not lost when maneuvers change fast; [ticker] starts by taking every other post of itself away, so only the last one that runs goes on.
     */
    private fun scheduleTick(delayMs: Long) {
        handler.postDelayed(ticker, delayMs)
    }

    @Volatile private var podOn = false

    /** A debug build's simulated case ([com.reau.app.devtools.PodFaultInjection]): the machine is told the fake state, and the session's real one after [com.reau.app.devtools.PodFaultInjection.HOLD_MS]. */
    private val caseHold = PodCaseHold(
        report = report,
        real = { PodLinks.change(session.state, session.failure, session.rest) },
        schedule = { delayMs, action ->
            val run = Runnable(action)
            handler.postDelayed(run, delayMs)
            ({ handler.removeCallbacks(run) })
        },
        alive = { podOn },
        holdMs = com.reau.app.devtools.PodFaultInjection.HOLD_MS,
    )

    /** On the handler: a simulated case taken from the row, told to the machine and held. */
    private fun simulate(fake: ProjectionEvent.PodChanged) {
        val why = fake.failure?.let { " ($it)" }.orEmpty()
        note("debug: simulating the pod's link as ${fake.link}$why for ${com.reau.app.devtools.PodFaultInjection.HOLD_MS / MS_PER_S} s (debug build only)")
        caseHold.serve(fake)
    }

    /** Whether a session of Android Auto is up: a finger is for it only then. */
    @Volatile private var sessionUp = false

    /** The fingers of the full screen, converted and sent; only the screen's thread (the main one) uses them. */
    private val fingers = PodFingers()
    private val fingerTarget: (PodTouch, PhonePreview.Shown?) -> Unit = ::fingerTouched

    /** The browser's finger, converted as the full screen's is ([PodWebTouch]) with a [PodFingers] and an offset reader of its own. */
    private val webTouch = PodWebTouch(
        plan = { webPlan.plan }, picture = ::webPicture,
        send = { sent -> receiver.sendInput(AaCommand.Fingers(sent.action, sent.actionIndex, sent.fingers)) },
    )

    private val web: WebBridge? = if (picture.canServeWeb) makeWeb() else null

    /** Whether the session was started and not yet ended; only the handler's thread reads and writes it. */
    private var linkOpen = false
    private var dialNumber = 0

    /** The screen frames written before this run began (the session outlives a run): the summary counts from here. */
    private var runFramesBase = 0

    /** The Bluetooth sound's lines for the ride log ([AudioDeviceWatch]), while Android Auto runs: started with it and given back when it stops. Only observes. */
    private val audioDeviceWatch = AudioDeviceWatch(appContext)

    /** REau asked back to the front after the wake of Android Auto, and where it is [PodComeBack.CHECK_MS] later: the ride log. */
    private val comeBack = PodComeBack(
        ask = { appContext.startActivity(Intent(appContext, MainActivity::class.java).addFlags(PodComeBack.FLAGS)) },
        inFront = { FrontNow.resumed },
        later = { ms, step -> Runnable(step).let { run -> handler.postDelayed(run, ms); { handler.removeCallbacks(run) } } },
        say = ::note,
        association = { runCatching { com.reau.app.pod.PodCompanionCheck.associated(appContext) }.getOrNull() },
    )

    private val receiver = receiverOrFreeThePicture(settings)

    /** The receiver, or, when it cannot be made, the picture's compositor and thread let go before the failure goes on (the service says it to the rider). */
    @Suppress("TooGenericExceptionCaught") // whatever the constructor throws, the picture is let go and it is thrown again
    private fun receiverOrFreeThePicture(settings: REauSettings): AaReceiver = try {
        makeReceiver(settings)
    } catch (e: Exception) {
        picture.release()
        throw e
    }

    private fun makeReceiver(settings: REauSettings) = AaReceiver(
        appContext, aaConfigOf(settings, video), picture.surface,
        { state: AaLinkState ->
            report(ProjectionEvent.AndroidAutoChanged(state))
            sessionUp = state == AaLinkState.ACTIVE
            // The fingers of a session are not the next one's: no move or lift of an old finger goes to a new session.
            handler.post { fingers.reset() }
            // The browser's finger is not either; and the browsers are told whether Android Auto is up.
            webTouch.reset()
            web?.androidAutoChanged(state == AaLinkState.ACTIVE)
            handler.post { failed(fallback.link(state == AaLinkState.ACTIVE, clockMs()), "ended with no picture") }
        },
        // The wake opens Android Auto's settings, and REau is asked back to the front right after its wait ([PodComeBack]); WAKE_BY_SCREEN false is the way without the settings.
        AaReceiver.Options(
            callIn = if (AndroidAuto.dialsIn(AndroidAuto.installedVersion(appContext))) {
                AaReceiver.CallIn { AaCallsIn.poke(appContext) { RideDiagnostics.log("aa", it) } }
            } else {
                null
            },
            quickUnresponsive = FirstOfProcess.projection.take() &&
                ExitReasons.leftAndroidAutoHanging(ExitHistory.newest(appContext), System.currentTimeMillis()),
            onNavigation = { guidance ->
                // The route's speed says whether the bike moves, for the "Pod lost" phrase ([NavMotion]).
                NavMotion.shared.onGuidance(guidance)
                // A route that moves says the rider is there, whatever the Pod says ([PodAway]).
                PodRiderSigns.shared.guidance(guidance)
                handler.post { drive.onGuidance(guidance) }
            },
            onDistanceSettled = { handler.post { drive.onDistanceSettled() } },
            onCaller = { caller ->
                // Marked here and now: a whole call can pass between two looks at the Pod ([PodAway]).
                PodRiderSigns.shared.caller(caller != null)
                handler.post { drive.onCaller(caller) }
            },
            onRepair = { needed -> report(ProjectionEvent.AndroidAutoRepair(needed)) },
            onVideoSize = { width, height -> handler.post { sizeSeen(width, height) } },
            onVideoSilent = { silent ->
                // The machine first (the card of the pod's own "no picture" waits for the plan B or the grace, [PodSilenceGrace], and for someone looking), then the plan B's count: the grace asks
                // whether the plan B was already in force, so the failure that brings it in is counted after.
                report(ProjectionEvent.AndroidAutoVideo(silent))
                handler.post {
                    silence.silent(silent)
                    if (silent) failed(fallback.silent(), "sent no picture for 10 s")
                }
            },
            // The assistant's voice (behind its switch, as in the dash's mode: [REauSettings.gemini], read at the start of the run): the helmet's headset or the phone's own microphone. Without
            // it Android Auto's request to open the microphone is answered with an error. What is announced to Android Auto is the same either way (the microphone is always announced).
            voice = { PhoneVoice(appContext, windNotice = true) { RideDiagnostics.log("aa", it) } }.takeIf { settings.gemini },
            // The rider's recording of the session, as in the dash's mode (LiveSides.forPhone): the same folder, ring and switch.
            recording = recordingOf(settings, appContext.filesDir) { runCatching { StatFs(appContext.filesDir.path).availableBytes }.getOrDefault(0L) },
        ).let { PodComeBack.optionsOf(it, comeBack) },
    )

    /** The network server, with the pod's picture and touch. */
    private fun makeWeb(): WebBridge = WebBridge(
        WebBridge.Env(
            page = { webPage },
            video = { out -> checkNotNull(picture.webVideo(out, { RideDiagnostics.log("web", it) }, ::webPicture)) },
            sendTouch = ::webTouched,
            delayer = webDelayer,
            log = { RideDiagnostics.log("web", it) },
            picture = ::webPicture,
        ),
    )

    init {
        session.events = events
        AaLog.sink = { RideDiagnostics.log("aa", it) }
        AaLog.phoneNow = { com.reau.app.data.PhoneNow.text() }
        drivingSide.refresh()
        PhonePreview.attachFingers(fingerTarget)
        // The rider's switches of the start count at once (a stored one was put off before the settings were read, [startSettings]); with no compositor there is no server, and the log says why.
        picture.onPreviewShown = { handler.post { watchedChanged() } }
        web?.apply(settings.webView, settings.webTouch)
        if (web == null && settings.webView) note("web: the network server is not on, the picture has no compositor to draw its video from")
    }

    override fun startAndroidAuto() {
        note(video.logLine())
        videoToken = PodVideoNow.set(video)
        handler.post { watchedChanged(force = true) }
        dialNumber = AaDialNow.started { receiver.dialSoon() }
        // Posted before the start, so a session has day or night when its night sensor begins.
        handler.post { nightWatch.start() }
        // The Bluetooth sound for the ride log (where the music and the voice go, a helmet's link coming and going): it only observes, kinds and numbers, never a device's name or address.
        audioDeviceWatch.start()
        receiver.start()
    }

    /** The rider's mark keeps a copy of the session's recording, as in the dash's mode. */
    override fun freezeRecording(mark: Int): Boolean = receiver.freezeRecording(mark)

    override fun stopAndroidAuto() {
        // Before the stop: the end of the session that follows is the pod's own, no failure of the size ([PodVideoFallback.stopAsked]).
        handler.post { fallback.stopAsked() }
        try {
            receiver.stop()
            AaDialNow.stopped(dialNumber)
        } finally {
            audioDeviceWatch.stop()
        }
        // No wait of the grace outlives the session ([PodSilenceGrace]).
        handler.post { silence.cancel() }
        handler.post { nightWatch.stop() }
    }

    // The dash and its video are not part of this mode: the machine never asks for them, and if it did there is nothing to start.
    override fun startDash() = Unit
    override fun stopDash() = Unit
    override fun startVideo() = Unit
    override fun stopVideo() = Unit

    override fun startPod() {
        if (podOn) return
        podOn = true
        com.reau.app.devtools.PodFaultInjection.reset()
        NavMotion.shared.reset()
        note("the pod mode is on: the pod takes the dash's place, and Android Auto's picture goes nowhere (${store.describe()})")
        note(NavUnits.podLine(tuned.podDistanceUnit, region))
        // A missing Bluetooth permission is said once by the first scan ([PodGatt.ScanBlockNote]), with the cause apart from a Bluetooth that is off.
        handler.post {
            // Sides are used for run after run: nothing of the last one (a ringing call, a route, its counts) is in this one.
            bluetoothWatch.start()
            drive.reset()
            events.reset()
            linkOpen = true
            session.start()
            runFramesBase = session.counters().frames
            stats.restart(clockMs(), session.counters())
            ticker.run()
        }
    }

    override fun stopPod() {
        if (!podOn) return
        podOn = false
        desk.close()
        handler.post { endPodLink() }
    }

    /** On the handler: the loop stops, the session ends its link and the line of the end is written. */
    private fun endPodLink() {
        // The line that says where REau is after the ask back is not written once the run is over.
        comeBack.cancel()
        if (!linkOpen) return
        linkOpen = false
        handler.removeCallbacks(ticker)
        caseHold.cancel()
        session.stop()
        bluetoothWatch.stop()
        PodRouteNow.set(PodRoute.NONE)
        note(events.summary(session.counters().frames - runFramesBase))
    }

    override fun retune(settings: REauSettings) {
        val before = tuned
        tuned = settings
        // The network server's switches count at once, as in the dash's mode; its sound switch is not the pod's (no sound goes to the browser).
        if (before.webView != settings.webView || before.webTouch != settings.webTouch) web?.apply(settings.webView, settings.webTouch)
        if (before.webView != settings.webView) handler.post { watchedChanged() }
        // The unit of the pod's distances is read at each screen: the next tick has it.
        if (before.podDistanceUnit != settings.podDistanceUnit) {
            note(NavUnits.podLine(tuned.podDistanceUnit, region))
            wakeTick()
        }
        // The map theme or the location switch counts at once, as in the dash's mode: the pod's screens and Android Auto.
        if (LiveTuning.Step.NIGHT_NOW in LiveTuning.steps(before, settings)) {
            handler.post {
                nightAtMs = NEVER
                nightWatch.now()
            }
        }
    }

    /** Someone looks at the picture: the full screen is open, or the network server is on. */
    private fun watchedNow(): Boolean = picture.previewShown || web != null && tuned.webView

    /** On the handler: the machine is told when [watchedNow] changed since it was last told, or always with [force] (a run starting: the screen may have been open before the machine was listening). */
    private fun watchedChanged(force: Boolean = false) {
        val now = watchedNow()
        if (now == watchedTold && !force) return
        watchedTold = now
        report(ProjectionEvent.PodWatched(now))
    }

    /** Set by [release] and never cleared: a step the worker had queued (the plan B's) does not bring the server up again after it. */
    @Volatile private var released = false

    override fun release() {
        podOn = false
        released = true
        // A debug build's arrow test does not outlive the run.
        com.reau.app.devtools.PodArrowTrial.stop()
        // Each step on its own (PodRelease): the link ends on the handler, after what it was asked before, whatever an earlier step did.
        PodRelease(
            closeDesk = desk::close, stopAndroidAuto = ::stopAndroidAuto, releaseVideo = ::releasePicture, endLink = ::endPodLink,
            clearTransport = { transport.listener = null; transport.observer = null }, post = { handler.post(it) },
            report = { step, e -> note("releasing $step failed: ${com.reau.app.util.FailureText.of(e)}") },
        ).run()
    }

    /**
     * The rider's PIN, for the session: on the handler's thread (the screen's own, the main one) the session's answer is the answer, so a PIN it did not take stays in the field; from
     * another thread it is posted and the answer is only whether it is 1 to 6 digits.
     */
    private fun submitPin(pin: String): Boolean = when {
        !PodProtocol.isValidPin(pin) -> false
        Looper.myLooper() === handler.looper -> session.submitPin(pin)
        else -> true.also { handler.post { session.submitPin(pin) } }
    }

    /** On the handler: the decoder says the real size of the picture. The compositor takes it, the line says it, and a size that is not the one asked is a warning. */
    private fun sizeSeen(width: Int, height: Int) {
        // What the full screen cuts out and what a finger is measured by is the frame that really arrives: the plan the screens find follows it.
        video = video.withSeen(width, height)
        PodVideoNow.replace(videoToken, video)
        webPlan.seen(width, height)
        picture.sizeSeen(width, height, video.content, webPlan.plan.content)
        fallback.picture()
        PodVideoSize.warning(video.size, width, height)?.let(::note)
    }

    /** On the handler: a session of the upright size ended with no picture (or sent none for [why]); at the last of three the next sessions ask for the landscape size. */
    private fun failed(failure: PodVideoFallback.Failure?, why: String) {
        failure ?: return
        val said = "pod video: a session of Android Auto $why for the ${video.size.label} asked"
        note("$said (failure ${failure.count} of ${PodVideoFallback.LIMIT} in a row)")
        if (!failure.fallBack) return
        val plan = PodVideoPlan.landscapeFallback(video, dashDensity)
        video = plan
        PodVideoNow.replace(videoToken, plan)
        picture.setContent(plan.content)
        val ask = "asking for ${plan.size.label} landscape from the next session on, density ${plan.density}"
        note("pod video: ${PodVideoFallback.LIMIT} sessions in a row with no picture: $ask")
        val config = reconfiguredOf(tuned, plan, identityAtStart, vehicleAtStart)
        // Off the main thread: ending the session in use waits for it to answer ([AaReceiver.reconfigure]), after the picture's own steps.
        runCatching { worker.execute { receiver.reconfigure(config); restartWeb() } }
    }

    /**
     * The picture the browsers see: the usable rectangle of the frame that was ANNOUNCED to Android Auto ([PodVideo.touchContent]) of the server's own plan ([webPlan]), fitted ([WebPicture.forPod]). It is the same for the
     * whole run (the real size of the frame, when it differs, only changes what is cut from the picture), until the plan B, when [restartWeb] makes the server again.
     */
    private fun webPicture(): WebPicture = webPlan.picture

    /**
     * The plan B changed the frame's shape: a server that is on is brought down and up again as one step ([WebBridge.restart]: a new PIN, the browsers out), since its encoder was made for the old size, and only in
     * that step does the server's plan, the picture the browsers are told and the rectangle the compositor cuts for it become the plan B's. It is never brought up here when it was off, so a switch the rider turned
     * off in the meantime stays off, and a release that came first is not undone.
     */
    private fun restartWeb() {
        val bridge = web ?: return
        if (released) return
        val restarted = bridge.restart {
            webPlan.adopt(video)
            picture.setWebContent(webPlan.plan.content)
        }
        if (restarted) note("web: the picture changed shape (the plan B), the server was started again, with a new PIN")
    }

    /** On a thread of the server: a stroke of a browser, in the pixels of [webPicture], to Android Auto like a finger of the full screen; one line of the log for each that goes down. */
    private fun webTouched(touch: PhoneTouch.Sent) {
        if (!sessionUp) return
        val shown = webPicture()
        val plan = webPlan.plan
        val sent = webTouch.touched(touch) ?: return
        val down = sent.pressed
        val at = sent.fingers.firstOrNull { it.id == down?.id }
        if (at != null) {
            val content = plan.touchContent
            note(
                "web touch ${sent.action.name.lowercase()}: browser ${touch.x},${touch.y} of ${shown.width}x${shown.height}, sent ${at.x},${at.y} " +
                    "(usable ${content.w}x${content.h} at ${content.x},${content.y} of ${plan.size.label} announced)",
            )
        }
    }

    /** On the screen's thread: a touch of the full screen, to Android Auto's frame ([PodFingers]); one line of the log for each finger that goes down. */
    private fun fingerTouched(touch: PodTouch, shown: PhonePreview.Shown?) {
        if (!sessionUp) return
        val plan = video
        // Shown where the real frame's usable rectangle is; measured in the announced frame's (the touch screen Android Auto was told), so a frame that arrives in another size changes nothing of what it gets.
        val viewport = PodFingers.viewport(plan.content, shown?.width ?: 0, shown?.height ?: 0)
        val content = plan.touchContent
        val sent = fingers.next(touch, viewport, content) ?: return
        receiver.sendInput(AaCommand.Fingers(sent.action, sent.actionIndex, sent.fingers))
        sent.pressed?.let { noteDown(sent, it, shown, plan) }
    }

    /** The line of the log for a finger that went down: where on the screen, and what was sent for it. */
    private fun noteDown(sent: PodFingers.Sent, down: PodTouch.Pointer, shown: PhonePreview.Shown?, plan: PodVideo) {
        val at = sent.fingers.firstOrNull { it.id == down.id } ?: return
        val content = plan.touchContent
        note(
            "touch ${sent.action.name.lowercase()}: screen ${down.x.toInt()},${down.y.toInt()} of ${shown?.width}x${shown?.height}, sent ${at.x},${at.y} " +
                "(finger ${down.id}, usable ${content.w}x${content.h} at ${content.x},${content.y} of ${plan.size.label} announced, " +
                "frame ${plan.frameW}x${plan.frameH})",
        )
    }

    /** The picture's compositor goes after Android Auto stopped, and what the screens were told of the picture ([PodVideoNow]) is taken back. */
    private fun releasePicture() {
        PhonePreview.detachFingers(fingerTarget)
        PodVideoNow.clear(videoToken)
        // The server first: its encoder is drawn by the compositor, which goes next.
        runCatching { web?.release() }.onFailure { note("releasing the network server failed: ${com.reau.app.util.FailureText.of(it)}") }
        webDelayer.shutdown()
        picture.release()
        worker.shutdown()
    }

    /** Something changed that the session waits for: the tick comes now (the handler's own loop is moved up). */
    private fun wakeTick() {
        if (podOn) {
            handler.removeCallbacks(ticker)
            handler.post(ticker)
        }
    }

    /** A line for the ride log under the tag "pod"; the session's lines already start with "pod: ", which is not said twice. */
    private fun note(text: String) = RideDiagnostics.log("pod", text.removePrefix("pod: "))

    /** Day or night as the rider's map theme says, looked at again once a minute (the sun moves slowly). */
    private fun isNight(): Boolean {
        val now = clockMs()
        if (nightAtMs == NEVER || now - nightAtMs >= NIGHT_EVERY_MS) {
            val s = tuned
            nightNow = DayNight.isNightNow(s.mapTheme, SunPlace.saved(appContext, s.useLocation))
            nightAtMs = now
        }
        return nightNow
    }

    /** [isNight] looked at again now, whatever the age of the last look. */
    private fun nightAfresh(): Boolean {
        nightAtMs = NEVER
        return isNight()
    }

    private fun phoneOnline(): Boolean = runCatching {
        val cm = appContext.getSystemService(android.net.ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(true)

    private fun batteryNow(): PodOptionsSource.BatteryReading? = runCatching {
        val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        PhoneStatusReader.statusOf(
            intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1),
            intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1),
            intent.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, android.os.BatteryManager.BATTERY_STATUS_UNKNOWN),
            gpsOn = null, signalLevel = null,
        )?.let { PodOptionsSource.BatteryReading(it.batteryPercent, it.charging, fallingOnCable) }
    }.getOrNull()

    companion object {
        /**
         * The rider's settings at the start of a run: the browser switch is always off at the start whatever the last run left (as in the dash's mode, [com.reau.app.web.WebSwitch.atStart]), written to the store
         * before it is read.
         */
        fun startSettings(context: Context): REauSettings {
            val store = SettingsStore.open(context)
            com.reau.app.web.WebSwitch.atStart(store) { RideDiagnostics.log("projection", it) }
            return store.load()
        }

        /**
         * The recording of Android Auto's session for a run: none unless the rider's switch is on ([REauSettings.recordSessions]) and there is a [folder]; else the `sessions` folder of the app's
         * own internal storage with the ring the build allows ([com.reau.app.data.RecordingsSpace.ringBytes], less when the phone has little room). The same as the dash's mode ([LiveSides.Setup.forPhone]).
         */
        internal fun recordingOf(settings: REauSettings, folder: File?, freeBytes: () -> Long): AaReceiver.Recording? =
            folder?.takeIf { settings.recordSessions }?.let {
                AaReceiver.Recording(File(it, "sessions"), com.reau.app.data.RecordingsSpace.ringBytes(freeBytes()))
            }

        private const val NEVER = -1L
        private const val MS_PER_S = 1_000L
        private const val NIGHT_EVERY_MS = 60_000L

        /** [aaConfigOf] for the sessions the video fallback asks for: the live settings, with the head unit's identity ([AaConfig.googleHeadUnit]) and kind of vehicle ([AaConfig.vehicle]) frozen at the ones the run began with ([googleHeadUnit], [vehicle]). */
        fun reconfiguredOf(settings: REauSettings, video: PodVideo, googleHeadUnit: Boolean, vehicle: AaVehicle): AaConfig =
            aaConfigOf(settings, video).copy(googleHeadUnit = googleHeadUnit, vehicle = vehicle)

        /**
         * What Android Auto is told in this mode: the rider's own configuration, with the navigation channel announced whatever the setting says (the pod lives on it) and a touch
         * screen the size of the frame (the full screen's fingers, [PodFingers]), no sound and no music announced (no sound is played). The calls stay as the rider chose ("the caller on the dash's card"), for the pod's call overlay.
         * The picture is the upright one of [video]: its size, margins, anchor and density, not the dash's (the rider's margins and density are the dash's alone).
         */
        fun aaConfigOf(
            settings: REauSettings,
            video: PodVideo = PodVideoPlan.plan(
                PodVideoPlan.REFERENCE_SCREEN, settings.podResolution, settings.podDensity, orientation = settings.podOrientation,
                landscapeSize = settings.podLandscapeSize,
            ),
        ): AaConfig {
            val upright = settings.aaConfig.copy(video = video.size, margins = video.margins, anchor = video.anchor, density = video.density)
            return upright.copy(navigation = true, touch = true, audio = false, media = false)
        }
    }
}
