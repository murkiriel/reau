// A foreground service of the "connected device" type holding a wake lock and a Wi-Fi lock (ProjectionLocks),
// startForeground() on every start request (Android kills the app when one goes unanswered), the low-importance
// notification channel (ProjectionNotification), and the clean fall: a refused foreground start costs the projection,
// never the app. The ladder of types is there for Gemini's microphone (ForegroundTypes).
package com.reau.app.service

import android.app.KeyguardManager
import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.data.AppStandbyLog
import com.reau.app.data.CrashHandler
import com.reau.app.data.DeviceStateLog
import com.reau.app.data.ProjectionSummary
import com.reau.app.data.RideSummary
import com.reau.app.data.ExitHistory
import com.reau.app.data.RideDiagnostics
import com.reau.app.phone.PhoneCalls
import com.reau.app.settings.PhoneAsk
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsInUse
import com.reau.app.util.DiagnosticsExport
import com.reau.app.settings.SettingsStore
import com.reau.app.video.FrameFit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** The two sides and the video, as the service drives them. The real ones are [LiveSides]. */
@Suppress("TooManyFunctions") // the six sides plus the optional ones with defaults; splitting them would scatter what LiveSides answers (26/11/2026)
interface ProjectionSides {
    fun startAndroidAuto()
    fun stopAndroidAuto()
    fun startDash()
    fun stopDash()
    fun startVideo()
    fun stopVideo()

    /** The Tripper Pod mode only: the link to the pod begins and ends. The other sides never get the call. */
    fun startPod() = Unit
    fun stopPod() = Unit

    /** Whether switching on may have Android ask the rider about the dash's Wi-Fi: Android Auto waits for it ([AndroidAutoHold]). */
    fun dashMayAsk(): Boolean = false

    /** The service is going: everything the sides hold is let go. */
    fun release() = Unit

    /** A new fit for the picture while running (adjusted in the settings, looking at the dash). */
    fun remap(mapping: FrameFit.Mapping) = Unit

    /**
     * The wallpaper's picture was changed (the editor's "Salvar", a picture chosen, "Voltar ao padrão") while the card mode runs: the kept frame is drawn again on the compositor's input, which
     * repeats it; the session is not touched. False: not the card mode, or not started, or the new picture could not be drawn (the one on the dash stays).
     */
    fun redrawCard(): Boolean = false

    /**
     * The rider's settings changed while running (every video setting applies at once,
     * [LiveTuning]). Without more to do, the new fit.
     */
    fun retune(settings: REauSettings) = remap(settings.mapping)

    /**
     * The rider's mark [mark]: the session recording of Android Auto, if one is being made, is copied to a name its ring does not
     * overwrite (`MarkFreezer`). Returns at once. False: nothing to keep.
     */
    fun freezeRecording(mark: Int): Boolean = false

    /**
     * "Recover the dash's picture" ([com.reau.app.dash.PanelRecovery]), a debug build's tool: the sequence starts and this returns at once (it runs for about 2 s on its own
     * thread). False: it did not start (a release, or sides with no dash to act on).
     */
    fun recoverPanelPicture(): Boolean = false

    /** The rider's answer to "did the picture come back?" of that tool; the end of the projection with no answer is [release]'s. */
    fun answerPanelPicture(returned: Boolean) = Unit

    /**
     * The battery is at [pct] percent and falling, with no charger or with one that does not keep up ([plugged]; [BatteryLowWatch]): the dash's video alternates the pill of the low battery, a minute on and a minute out, after a call
     * or the volume card if one shows (the owner's decision of 26/11/2026; it was 5 s once). Asked at each look while it holds: the first starts the alternation, the next ones
     * only change the level in its words. True when the pill was taken; false when these sides have no video to show it on.
     */
    fun showBatteryLow(pct: Int, plugged: Boolean): Boolean = false

    /** The alternation of [showBatteryLow] ends (the charger came in, the battery went up, the dash went, the projection ended): the pill is taken off the video at once. */
    fun stopBatteryLow() = Unit

    /** At each look: whether the battery is falling with the cable in ([BatteryLowWatch.fallingOnCable]). Only the Pod's screens use it. */
    fun batteryFallingOnCable(falling: Boolean) = Unit

    /**
     * A look at who sees the dash's notice of the phone's own lock ([com.reau.app.dash.LockPill]): [ineligible] gives null when the rider does, else why not ([LockPillRule]).
     * It may be called again, off this thread, before the notice shows.
     */
    fun lockPill(ineligible: () -> String?) = Unit

    /** The projection ended: the notice of the phone's lock and its period are forgotten. */
    fun endLockPill() = Unit

    /** How the sides read the machine's state, for what stops while the dash is away (the info ring and its GPS). Given once, when the sides are built. */
    fun watchProjection(state: () -> Projection) = Unit

    /** The bike's Wi-Fi while the sides hold it, for the `device` line; null when none. */
    val bikeNetwork: Network? get() = null

    /** The last try for the dash found its Wi-Fi in the scan but was refused: it is there, stuck or busy. */
    val dashVisible: Boolean get() = false

    /** Android asks the rider now, on a phone in use, for the Wi-Fi of a dash that is there (Android 10 to 12). */
    val dashTapPending: Boolean get() = false

    /**
     * Whether these sides can make video for the dash at all. False when the compositor
     * (OpenGL) did not start: then the projection is refused at its preparation, with `problem_compositor` as
     * the problem (the log says [COMPOSITOR_NOT_STARTED]), instead of running on to a dash session that would read as streaming with nothing to stream.
     */
    val videoReady: Boolean get() = true

    companion object {
        /** Why the sides have no compositor, for the log (the rider reads it in the rider's language: `problem_compositor`). */
        const val COMPOSITOR_NOT_STARTED = "the video compositor (OpenGL) did not start: no picture for the dash"
    }

    /** Nothing is started: the service, its locks and its machine run on their own. For tests. */
    object None : ProjectionSides {
        override fun startAndroidAuto() = Unit
        override fun stopAndroidAuto() = Unit
        override fun startDash() = Unit
        override fun stopDash() = Unit
        override fun startVideo() = Unit
        override fun stopVideo() = Unit
    }
}

/**
 * The projection, while the rider has it on: a foreground service that keeps the process, the CPU and the Wi-Fi
 * awake with the screen off, and runs [ProjectionMachine] through a [ProjectionController] on a thread of its own
 * (never the main thread: stopping Android Auto's receiver may wait a few seconds).
 *
 * [start] and [stop] are all the screen needs; [projection] is where things stand, for the screen and the
 * notification. Nothing starts by itself after a reboot. One thing comes back by itself: the projection the rider had on when the system ended the
 * process (not a force stop) is resumed once, as if Ligar had been tapped, within the limits of [ProjectionResume]; the service answers START_STICKY only
 * while the projection is the rider's and running, and every way the rider (or the dash's absence) turns it off erases the mark that lets it come back.
 */
@Suppress("TooManyFunctions") // one small function per case; splitting them would only scatter the same thing
class ProjectionService : Service() {
    companion object {
        const val ACTION_START = "com.reau.app.PROJECTION_START"
        const val ACTION_STOP = "com.reau.app.PROJECTION_STOP"
        const val ACTION_START_CARD = "com.reau.app.PROJECTION_START_CARD"
        const val ACTION_REFIT = "com.reau.app.PROJECTION_REFIT"
        const val ACTION_REDRAW_CARD = "com.reau.app.PROJECTION_REDRAW_CARD"
        const val ACTION_MARK = "com.reau.app.PROJECTION_MARK"
        const val ACTION_RELABEL = "com.reau.app.PROJECTION_RELABEL"

        /** The debug build's "Recover the dash's picture" and the two answers to its question ([PanelRecoveryUi]). */
        const val ACTION_RECOVER = "com.reau.app.PROJECTION_RECOVER"
        const val ACTION_RECOVER_YES = "com.reau.app.PROJECTION_RECOVER_YES"
        const val ACTION_RECOVER_NO = "com.reau.app.PROJECTION_RECOVER_NO"
        private val START_ACTIONS = setOf(ACTION_START, ACTION_START_CARD)

        /** The tag of both locks, as `dumpsys power` and `dumpsys wifi` show it. */
        const val LOCK_TAG = "reau:projection"

        /** What a command found, for the log: a Desligar that begins, or a Ligar that comes while that stop is still carried out. */
        internal enum class TapNote { NONE, STOP_TAPPED, LIGAR_DURING_STOP }

        internal fun tapNote(action: String?, phase: Phase, stopTappedAtMs: Long): TapNote = when {
            action == ACTION_STOP && phase != Phase.STOPPED -> TapNote.STOP_TAPPED
            action == ACTION_START && stopTappedAtMs != 0L -> TapNote.LIGAR_DURING_STOP
            else -> TapNote.NONE
        }

        /**
         * The foreground types the projection asks for beyond the connected device: [microphone] for Gemini, [location] for the dash's Wi-Fi
         * list (Android gives an app no list while it is behind another one, unless its foreground service carries the location type).
         * [gps]: the info ring's GPS card would use that type too (only for the log's reason).
         */
        internal class ForegroundNeeds(val microphone: Boolean, val location: Boolean, val gps: Boolean = false)

        /**
         * Gemini on and the permission to record. The location type is asked for whenever the precise location permission is given, whatever the
         * ring, its GPS card or the rider's "Usar a localização": it is what lets REau read the dash's network in the Wi-Fi list with the app
         * behind another one, and it makes REau read no position (the GPS and the weather have their own switches).
         */
        internal fun foregroundNeeds(settings: REauSettings, recordAudioGranted: Boolean, fineLocationGranted: Boolean) = ForegroundNeeds(
            microphone = settings.gemini && recordAudioGranted,
            location = fineLocationGranted,
            // The title says no GPS card (the dash shows its own), so the ring in words listens to no GPS.
            gps = settings.infoRing && settings.useLocation &&
                com.reau.app.weather.RingData.shown(settings.infoRingData, com.reau.app.weather.RingData.GPS) && fineLocationGranted && !settings.infoTitle,
        )

        /**
         * The log lines of a foreground start that Android accepted, once per start: the types it accepted, why each extra was asked for, and the
         * warning when the location type was wanted and is not there (the Wi-Fi list will be empty behind another app). No network names.
         */
        internal fun foregroundNotes(accepted: Int, needs: ForegroundNeeds, fineLocationGranted: Boolean): List<String> = buildList {
            add("projection: foreground types accepted: ${ForegroundTypes.names(accepted)} (0x${Integer.toHexString(accepted)})")
            if (accepted and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0) add("projection: foreground with the microphone, for Gemini")
            val location = accepted and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION != 0
            if (location) {
                add("projection: foreground with the location, for the dash's Wi-Fi list" + if (needs.gps) " and the info ring's GPS" else "")
            } else if (!fineLocationGranted) {
                add("${RideDiagnostics.WARN}projection: no precise location permission: the Wi-Fi list will be empty while REau is behind another app")
            } else {
                add("${RideDiagnostics.WARN}projection: the location type was not accepted: the Wi-Fi list will be empty while REau is behind another app")
            }
        }

        /** A start builds its sides when the projection is stopped (a start on a running one keeps what it has). */
        internal fun buildsSides(sidesFor: Boolean?, phase: Phase): Boolean = sidesFor != null && phase == Phase.STOPPED

        /** A mark of the rider's goes in a projection that is on; a refit applies only to one that is running. */
        internal fun markApplies(phase: Phase): Boolean = phase != Phase.STOPPED

        /**
         * The rider's mark: its line in the ride log first, then the ask to the sides to keep a copy of the session recording (the ring of it
         * overwrites itself, about 11 min of a long ride). A failure of the copy costs the copy only: [log] says it.
         */
        internal fun keepMark(
            sides: ProjectionSides?, marks: RiderMarks, nowMs: Long, log: (String) -> Unit,
            note: (String) -> Unit = { RideDiagnostics.log("mark", it) },
        ) {
            note(marks.mark(nowMs))
            runCatching { sides?.freezeRecording(marks.count) }
                .onFailure { log("${RideDiagnostics.WARN}mark ${marks.count}: keeping the session recording failed: $it") }
        }

        internal fun refitApplies(phase: Phase): Boolean = phase == Phase.RUNNING

        /** The wallpaper's new picture goes to the dash at once only in the card mode and while it runs; anywhere else it is read when the card mode next starts. */
        internal fun redrawCardApplies(phase: Phase, card: Boolean): Boolean = phase == Phase.RUNNING && card

        /** The log's line for a report of the sides that comes when the service's worker is gone: dropped, with no word of the executor. */
        internal fun lateReportLine(event: ProjectionEvent): String = "projection: a report after the service went, dropped: $event"

        /** A drop of Android Auto's side, for the summary. */
        internal fun isAaDrop(event: ProjectionEvent): Boolean = event is ProjectionEvent.AndroidAutoChanged && event.state == AaLinkState.DROPPED

        private const val STOP_WAIT_MS = 5_000L

        /** How long a start waits for the release of the instance before it: its own stop may take [STOP_WAIT_MS], and the rest of the release is quick. */
        internal const val RELEASE_WAIT_MS = 7_000L

        /** The log's line for a start that had to wait for the earlier release ([waited]); null when it did not wait. */
        internal fun releaseWaitLine(waited: ReleaseGate.Waited): String? = when {
            !waited.idle -> "${RideDiagnostics.WARN}projection: the earlier release is still going after ${waited.ms} ms: the start goes on without it"
            waited.ms >= RELEASE_NOTE_MS -> "projection: the start waited ${waited.ms} ms for the earlier release to end"
            else -> null
        }

        private const val RELEASE_NOTE_MS = 20L
        private const val MS_PER_MINUTE = 60_000L
        private const val NOTIFICATION_PACE_MS = 250L

        /** How often the phone's state is looked at, and how often a line is written with no relevant change. */
        private const val DEVICE_LOOK_MS = 5_000L
        private const val DEVICE_PERIOD_MS = 30_000L

        /** Test-only: the locks and the earlier runs' reports take this much longer, as they once did on the phone. */
        @Volatile internal var testOnlyHousekeepingMs = 0L

        private val current = MutableStateFlow(Projection())

        /** Which service instance may write [current] and [started]: an old one still releasing does not overwrite the new one's (A-20, [StateOwner]). */
        private val owner = StateOwner()

        /** Where the projection stands. */
        val projection: StateFlow<Projection> = current.asStateFlow()

        private val started = MutableStateFlow<Long?>(null)

        /**
         * When the projection now on started (SystemClock.elapsedRealtime), for the time on the main screen's Desligar;
         * null while it is off.
         */
        val startedAt: StateFlow<Long?> = started.asStateFlow()

        /** Whether the service holds the foreground now (the `app background` line says it). */
        @Volatile var inForeground = false
            private set

        /** The foreground types Android accepted for the service now in the foreground (`Service.foregroundServiceType`); 0 when it is not. */
        @Volatile var acceptedTypes = 0
            private set

        /** Builds the sides for a service; it gets the channel back to the machine. Tests replace it. */
        @Volatile internal var sidesFactory: (Context, (ProjectionEvent) -> Unit) -> ProjectionSides =
            { context, report -> LiveSides(context, report, LiveSides.Setup.forPhone(context)) }

        /** Builds the sides of the card mode: the card in place of Android Auto. Tests replace it. */
        @Volatile internal var cardSidesFactory: (Context, (ProjectionEvent) -> Unit) -> ProjectionSides =
            { context, report -> LiveSides(context, report, LiveSides.Setup.forCard(context)) }

        /** Builds the sides of the Tripper Pod mode (a debug build's switch): Android Auto and the pod, no dash. Tests replace it. */
        @Volatile internal var podSidesFactory: (Context, (ProjectionEvent) -> Unit) -> ProjectionSides =
            { context, report -> PodSides(context, report) }

        fun start(context: Context) {
            if (com.reau.app.ui.LigarHold.now()) return
            context.startForegroundService(Intent(context, ProjectionService::class.java).setAction(ACTION_START))
        }

        /** Switches on the card mode: a still picture to the dash, no Android Auto. */
        fun startCard(context: Context) {
            if (com.reau.app.ui.LigarHold.now()) return
            context.startForegroundService(Intent(context, ProjectionService::class.java).setAction(ACTION_START_CARD))
        }

        /**
         * Always sent, even when [projection] still says stopped: a start asked for a moment ago may not have reached
         * the service yet, and this stop must come after it. A service that was not running stops again at once.
         */
        /**
         * The fit in the settings changed: a running projection takes it at once. Sent only while running,
         * so it never starts the service; a projection started later reads the settings anyway.
         */
        fun refit(context: Context) {
            if (current.value.phase != Phase.RUNNING) return
            try {
                context.startService(Intent(context, ProjectionService::class.java).setAction(ACTION_REFIT))
            } catch (e: IllegalStateException) {
                RideDiagnostics.log("projection", "refit not sent: ${e.message}")
            }
        }

        /**
         * The rider chose another language in the app: before Android 13 a projection that is on writes its notification again in it, with nothing else touched. From 13 the system
         * holds the language, and nothing is sent; nor with the projection off (it never starts the service).
         */
        fun relabel(context: Context) {
            if (!relabelApplies(current.value.phase, Build.VERSION.SDK_INT)) return
            try {
                context.startService(Intent(context, ProjectionService::class.java).setAction(ACTION_RELABEL))
            } catch (e: IllegalStateException) {
                RideDiagnostics.log("projection", "the new language was not sent: ${e.message}")
            }
        }

        /** Whether a change of language has to be told to the service ([relabel]): the projection on (preparing too: its notification is up), before Android 13. */
        internal fun relabelApplies(phase: Phase, sdk: Int): Boolean = phase != Phase.STOPPED && sdk < Build.VERSION_CODES.TIRAMISU

        /**
         * The wallpaper's picture changed: a running card mode draws it at once. Sent only then (true), so it never starts the service; with the card mode off, false, and the new picture
         * is the one the next "Mandar o wallpaper" sends.
         */
        fun redrawCard(context: Context): Boolean {
            if (!redrawCardApplies(current.value.phase, current.value.card)) return false
            return try {
                context.startService(Intent(context, ProjectionService::class.java).setAction(ACTION_REDRAW_CARD))
                true
            } catch (e: IllegalStateException) {
                RideDiagnostics.log("projection", "the wallpaper's new picture was not sent: ${e.message}")
                false
            }
        }

        fun stop(context: Context) {
            try {
                context.startService(Intent(context, ProjectionService::class.java).setAction(ACTION_STOP))
            } catch (e: IllegalStateException) {
                // Android refuses to start a service from the background: then there is none to stop.
                RideDiagnostics.log("projection", "stop not sent: ${e.message}")
            }
        }
    }

    // This instance's number for [owner]; the writes of the process-wide state go through it.
    private val instance = owner.newInstance()
    private fun publish(write: () -> Unit) = owner.publish(instance, write)

    private lateinit var worker: ScheduledExecutorService
    private lateinit var controller: ProjectionController

    // The callback this instance gave to the process-wide [com.reau.app.dash.SilentDash]; its release takes it away only if it is still the one there.
    private var silentNoticeMine: ((Boolean) -> Unit)? = null

    // The voice in the rider's headset (RiderVoice: off unless the rider asked for it); made with the service, its engine only at the first phrase.
    private lateinit var voice: RiderVoice

    // The Tripper Pod mode's "Pod lost" phrase, said when the link stays gone past the session's own tries (PodLostWatch); it only counts in the pod mode.
    private lateinit var podLost: PodLostWatch

    // The state the machine was in before the one it reports now, to tell what changed (StateAlerts); only the thread that reports reads and writes it.
    private var lastReported = Projection()

    // Whether the rider has been told, for this episode, that another app holds the dash's port (TakenNotice); the worker reads and writes it.
    private val taken = com.reau.app.dash.TakenNotice()

    // The sides of the kind last switched on, built at that start, and the count of the changes of pairing at it ([com.reau.app.bikes.BikeLinks.changes]); only the worker reads and writes these.
    private var sides: ProjectionSides? = null
    private var sidesForCard = false
    private var sidesForPod = false
    private var sidesForSwap = 0
    @Volatile private var sidesBuilt = 0

    /** Why the sides of this start could not be built, until [Ports.prepare] tells it; the worker only. */
    private var sidesFailure: String? = null
    private val locks = ProjectionLocks(this)

    /** This instance's token for the one-projection lock ([ProjectionLock]): only the instance that took it lets it go, so this one's late release never closes a next instance's. */
    private val lockOwner = Any()

    // "Tela acesa com o celular bloqueado (teste)": made in onCreate (it needs the context); it runs on the main thread and is told from the worker.
    private lateinit var screenKeeper: ScreenKeeper

    // The start id of the command the worker is carrying out; only the worker reads and writes it.
    private var command = 0

    // The start id of the last start that took the foreground; written on the main thread, read by the worker.
    @Volatile private var lastStart = 0

    // The start id of the latest command of any kind (Ligar, Desligar, mark, refit, a restart), for the release's stopSelf (ForegroundHandover.stopId); main thread writes, worker reads.
    @Volatile private var latestCommand = 0

    // The mark that lets the projection come back after the system ended the process (ProjectionResume); read on the main thread at a restart, written on the worker.
    private val resumeBook by lazy { ProjectionResumeBook.open(this) }

    // Whether the projection is the rider's and running with the resume switched on: the service then answers START_STICKY; written on the main thread, read by the worker.
    @Volatile private var resumable = false

    /** The rider's Desligar came after the last Ligar: from then on no setting makes the service sticky again (the main thread only). */
    private var stopAsked = false

    // Which resume of the window this projection is (1 to 3), 0 when the rider tapped Ligar: for the log line and the notification's sub text; main thread and worker.
    @Volatile private var resumedAttempt = 0

    /** The keeper of this projection's process-state summary ([com.reau.app.data.ProcessStateSummaryKeeper]); null while no projection looks at the phone. */
    @Volatile private var stateSummary: com.reau.app.data.ProcessStateSummaryKeeper? = null

    // When the rider's Desligar reached the service, until its effects are done (0: none going on). The stop is carried
    // out on the one worker and may take seconds (the receiver's bye); a Ligar tapped meanwhile waits behind it, with
    // the screen already saying "parado". Only for the log, to see that wait.
    @Volatile private var stopTappedAtMs = 0L

    // Used from the worker only.
    private lateinit var pacer: HeadlinePacer

    // The rider's marks of this projection, from the notification's button.
    private val marks = RiderMarks()

    /** What the notification says after a mark (the service's context: the language the rider chose); null before the first. */
    /**
     * A command of the debug build's tool "Recover the dash's picture" (a button of the screen or of the notification, or an answer to its question). A release ignores all
     * three, with one line in the log; a debug build takes them while the projection runs. The service stops itself only when the projection is stopped and so there is nothing to act on.
     */
    private fun recoverCommand(action: String, startId: Int) {
        val stopped = controller.state.phase == Phase.STOPPED
        when {
            !PanelRecoveryUi.enabled() -> {
                log("recover: $action ignored, this build has no such tool")
                if (stopped) stopSelf(startId)
            }
            action == ACTION_RECOVER ->
                if (PanelRecoveryUi.commandApplies(controller.state.phase)) sides?.recoverPanelPicture() else if (stopped) stopSelf(startId)
            else -> {
                sides?.answerPanelPicture(action == ACTION_RECOVER_YES)
                ProjectionNotification.cancelPictureQuestion(this)
                if (stopped) stopSelf(startId)
            }
        }
    }

    private fun markNote(): String? = marks.markedAt?.let { getString(R.string.notif_mark_done, marks.count, it) }
        ?: resumedAttempt.takeIf { it > 0 }?.let { getString(R.string.notif_resumed) }

    // The phone's state looked at while the projection is on; only the worker reads and writes it.
    private var deviceLook: ScheduledFuture<*>? = null

    // The watch of the low battery of the projection being looked at, kept for its end ([endBatteryPill]); only the worker reads and writes it.
    private var batteryLow: BatteryLowWatch? = null

    // What the system's memory signs call ([com.reau.app.data.PressureSignals]): a look at the phone on the worker, with the reason it is written for.
    private var pressureLook: ((String) -> Unit)? = null

    override fun onBind(intent: Intent?): IBinder? = null

    // Before Android 13 the chosen language is put on the context here (from 13 the system holds it).
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.reau.app.settings.AppLanguages.wrap(newBase))
        languageSeen.changed(newBase.resources.configuration.locales.toLanguageTags())
    }

    private val languageSeen = LanguageSeen()

    // From Android 13 the system changes the service's resources by itself, but rewrites no notification already up; the phone's own language comes here on every version
    // (before 13 the one chosen in the app stays: takeLanguage).
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (languageSeen.changed(newConfig.locales.toLanguageTags())) worker.execute { relabel() }
    }

    // Before Android 13, the resources in the language as it is now, once the context of attachBaseContext may be behind it ([takeLanguage]); null until then. Read from any thread.
    @Volatile private var languageNow: android.content.res.Resources? = null

    // Every text the service writes (the notifications, the channels, the voice, the ring's words) comes through here.
    override fun getResources(): android.content.res.Resources = languageNow ?: super.getResources()

    /** Before Android 13: takes the language chosen now, from the application's context (the service's own keeps the one it started with). */
    private fun takeLanguage() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) languageNow = com.reau.app.settings.AppLanguages.wrap(applicationContext).resources
    }

    /**
     * The ongoing notification and the channels written again in the language of now; silent (the ongoing one's channel is low importance). False, and nothing written, with
     * the projection stopped. On the worker.
     */
    private fun relabel(): Boolean {
        if (controller.state.phase == Phase.STOPPED) return false
        takeLanguage()
        ProjectionNotification.createChannel(this)
        ProjectionNotification.refreshAlertChannel(this)
        val state = controller.state
        ProjectionNotification.show(this, state.headline, markNote(), started.value, state.card, state.podMode)
        return true
    }

    override fun onCreate() {
        super.onCreate()
        RideDiagnostics.init(this)
        screenKeeper = ScreenKeeper(
            this, { SettingsStore.open(this).load() },
            panelAbsentMs = ::panelAbsentMs,
            podOnClock = { controller.state.podOnClock },
        )
        worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "projection") }
        pacer = HeadlinePacer(
            NOTIFICATION_PACE_MS,
            { delayMs, action ->
                val pending = worker.schedule(action, delayMs, TimeUnit.MILLISECONDS)
                ({ pending.cancel(false) })
            },
            { headline -> ProjectionNotification.show(this, headline, markNote(), started.value, controller.state.card, controller.state.podMode) },
        )
        voice = RiderVoice(
            enabled = { SettingsStore.open(this).load().spokenAlerts },
            words = { cue -> getString(VoiceWords.of(cue)) },
            englishWords = { cue -> englishString(this, VoiceWords.of(cue)) },
            // The language of the app: the service's resources follow the rider's choice (attachBaseContext, and the system itself from Android 13).
            locale = { resources.configuration.locales[0] },
            engineFactory = { AndroidSpeech(this) },
            focus = AndroidFocus(this),
            log = { RideDiagnostics.log("audio", it) },
        )
        RiderVoice.install(voice)
        podLost = PodLostWatch(::scheduleOnWorker, { RiderVoice.speak(VoiceCue.POD_LOST) }, NavMotion.shared::movingRecently) { log(it) }
        watchTheQuietDash()
        // The settings are decoded once (the Keystore, the file) and kept; read here, on the worker, the tap on Ligar finds
        // them warm when goForeground() reads them on the main thread.
        worker.execute { runCatching { SettingsStore.open(this).load() } }
        controller = ProjectionController(
            Ports(), ::log,
            onNoDashStop = { minutes -> ProjectionNotification.showStoppedNoDash(this, minutes) },
            onNoPodStop = { minutes -> ProjectionNotification.showStoppedNoDash(this, minutes, pod = true) },
            noDashStopMs = { SettingsStore.open(this).load().noDashStopMinutes * MS_PER_MINUTE },
            quietGraceMs = { com.reau.app.dash.QuietGrace.shared.remainingMs() },
            riderSignMs = { PodAway.stopSignMs(controller.state, PodRiderSigns.shared.look(this), com.reau.app.trips.TripWatch.movedMs()) },
            onChange = { state ->
                publish {
                    countDash(current.value.dash, state.dash)
                    current.value = state
                }
                tellTheRider(lastReported, state)
                // The switch changed in "Preparando" never reached the screen kept lit (the refit counts only while running): it takes the setting as the projection runs.
                if (lastReported.phase != Phase.RUNNING && state.phase == Phase.RUNNING) screenKeeper.sync()
                lastReported = state
                // "Desligando" goes up at once: the stop blocks this worker, which the pacer's wait runs on. Not when a newer start
                // already holds the foreground (its notification is the one to keep).
                if (state.headline == Headline.STOPPING && ForegroundHandover.dropsForeground(command, lastStart)) {
                    pacer.showNow(Headline.STOPPING)
                } else {
                    pacer.offer(state.headline)
                }
            },
        )
    }

    private fun watchTheQuietDash() {
        // A dash that keeps going quiet with its Wi-Fi up (SilentDash): the rider is told, in the alert channel, and the notice goes when it is talking again.
        val silentNotice: (Boolean) -> Unit = { tell ->
            if (tell) {
                log("projection: the dash has gone quiet in session after session with its Wi-Fi up: the rider is told")
                ProjectionNotification.showDashSilent(this)
            } else {
                ProjectionNotification.clearDashSilent(this)
            }
        }
        silentNoticeMine = silentNotice
        com.reau.app.dash.SilentDash.shared.notice = silentNotice
    }

    /** How long the dash (the Pod) has been away, for the screen kept lit ([ScreenKeepPanel.absentMs]). */
    private fun panelAbsentMs(sinceStart: Long): Long? {
        val state = controller.state
        // The signs of the rider are read in the pod mode only: the dash's absence does not ask for them.
        return ScreenKeepPanel.absentNowMs(state, sinceStart, riderSignMs = if (state.podMode) PodRiderSigns.shared.look(this) else null)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        com.reau.app.util.StartupTiming.timed("ProjectionService.onStartCommand") { startCommand(intent, startId) }

    private fun startCommand(intent: Intent?, startId: Int): Int {
        val action = intent?.action
        // Only a command that does not take the foreground (a Ligar or a restart with no intent does): with a Ligar's id, a Desligar released on the worker
        // while that Ligar is still taking the foreground would end the new projection (25/11/2026; stopSelf with an older id does nothing, which protected it).
        latestCommand = ForegroundHandover.latestForStop(latestCommand, startId, takesForeground = intent == null || action in START_ACTIONS)
        noteTapDuringStop(action)
        // The switch for resuming counts at once too: this command's own answer says whether the service is sticky.
        if (action == ACTION_REFIT) resumable = ProjectionResume.switched(running = refitApplies(controller.state.phase), stopAsked, ::resumeSwitchOn)
        when (action) {
            ACTION_START, ACTION_START_CARD -> if (goForeground()) {
                lastStart = startId
                resumedAttempt = 0
                // The rider's own Ligar: a frame from now on is not the resume's.
                com.reau.app.data.ResumeClock.shared.disarm()
                stopAsked = false
                resumable = resumeSwitchOn()
                val card = intent.action == ACTION_START_CARD
                val pod = podModeNow(card)
                handle(startId, SidesChoice.startEvent(card, pod), sidesFor = card, pod = pod)
            } else {
                stopSelf(startId)
            }
            ACTION_STOP -> {
                // Not sticky from the moment the rider's Desligar arrives: a process killed during the stop is not brought back.
                stopAsked = true
                resumable = false
                handle(startId, ProjectionEvent.Stop)
            }
            ACTION_MARK -> worker.execute {
                if (!markApplies(controller.state.phase)) {
                    stopSelf(startId)
                } else {
                    keepMark(sides, marks, System.currentTimeMillis(), ::log)
                    ProjectionNotification.show(this, controller.state.headline, markNote(), started.value, controller.state.card, controller.state.podMode)
                }
            }
            ACTION_RECOVER, ACTION_RECOVER_YES, ACTION_RECOVER_NO -> worker.execute {
                recoverCommand(action, startId)
            }
            ACTION_REFIT -> worker.execute {
                if (refitApplies(controller.state.phase)) {
                    // The switches of the screen kept lit count at once.
                    screenKeeper.sync()
                    tryLookAtPhoneLock()
                    val settings = SettingsStore.open(this).load()
                    log("projection: refit from the settings: ${settings.mapping}")
                    runCatching { sides?.retune(settings) }.onFailure { log("${RideDiagnostics.WARN}projection: refit failed: $it") }
                } else {
                    stopSelf(startId)
                }
            }
            ACTION_RELABEL -> worker.execute { if (!relabel()) stopSelf(startId) }
            ACTION_REDRAW_CARD -> worker.execute {
                if (redrawCardApplies(controller.state.phase, controller.state.card)) {
                    val drawn = runCatching { sides?.redrawCard() }
                        .onFailure { log("${RideDiagnostics.WARN}projection: the wallpaper's new picture failed: $it") }.getOrNull()
                    log("projection: the wallpaper's new picture " + if (drawn == true) "is on the dash" else "was not drawn, the one on the dash stays")
                } else {
                    stopSelf(startId)
                }
            }
            // A restart by the system (no intent): the projection comes back only when ProjectionResume says so; any other command stays stopped.
            else -> if (intent != null || !resumeAfterRestart(startId)) stopSelf(startId)
        }
        return ProjectionResume.returnFor(resumable)
    }

    /** Whether this start is in the Tripper Pod mode: the debug build's switch is on and it is not the card mode ([SidesChoice.podMode]); a release never reads the settings for it. */
    private fun podModeNow(card: Boolean): Boolean = runCatching {
        com.reau.app.bikes.BikeLinks.ligarAsked(this) // And right after a Desligar it takes the panel of the motorcycle chosen meanwhile.
        if (controller.state.phase == Phase.STOPPED) runCatching { com.reau.app.bikes.PanelWait.atLigar(this) }
        SidesChoice.podMode(card) { SettingsStore.open(this).load() }
    }.getOrDefault(false)

    /** Whether the rider's switch for resuming is on (read at each Ligar; a failure reads as off). A release never resumes by itself ([REauSettings.resumeAfterKillInUse]). */
    private fun resumeSwitchOn(): Boolean = runCatching { SettingsStore.open(this).load().resumeAfterKillInUse() }.getOrDefault(false)

    /**
     * A restart by the system, with no intent: the process was ended with the projection on. If [ProjectionResume.decide] says yes, the projection starts
     * as Ligar would start it, the foreground with the connected device type alone; if not, or if anything goes wrong, the mark is erased and the service stops.
     * True when it was resumed.
     */
    @Suppress("TooGenericExceptionCaught") // whatever a resume throws ends here: a restart that crashes the process would be started again by the system
    private fun resumeAfterRestart(startId: Int): Boolean {
        val resumed = try {
            val enabled = SettingsStore.open(this).load().resumeAfterKillInUse()
            when (val verdict = ProjectionResume.decide(resumeBook.read(), enabled, System.currentTimeMillis())) {
                is ProjectionResume.Verdict.Drop -> false.also { logResume(ProjectionResume.notResumedLine(verdict.why)) }
                is ProjectionResume.Verdict.Resume -> resumeNow(verdict, startId)
            }
        } catch (e: Exception) {
            logResume(ProjectionResume.notResumedLine("${e.javaClass.simpleName} while resuming"))
            false
        }
        if (!resumed) forgetResume()
        return resumed
    }

    /** The resume of [verdict], counted before anything else is tried, so a process that dies again at once is stopped by the limit. */
    private fun resumeNow(verdict: ProjectionResume.Verdict.Resume, startId: Int): Boolean {
        resumeBook.recordResume(System.currentTimeMillis(), verdict.resumedAtMs)
        if (!goForeground(restart = true)) {
            val battery = ProjectionResume.exemptionNote(batteryExemption())
            logResume(ProjectionResume.notResumedLine("the foreground start was refused (the lines above say how; $battery)"))
            return false
        }
        lastStart = startId
        resumable = true
        resumedAttempt = verdict.attempt
        val pod = podModeNow(verdict.card)
        handle(startId, SidesChoice.startEvent(verdict.card, pod), sidesFor = verdict.card, fresh = false, pod = pod)
        return true
    }

    /**
     * Whether REau is exempt from the battery optimization (what the rider granted with "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"); null when Android does not say.
     * It is the one exemption Android lists for a foreground start from the background that REau can have, so the resume's log line says it (25/11/2026): the next
     * log tells whether a refused or a late resume had it.
     */
    private fun batteryExemption(): Boolean? =
        runCatching { getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) }.getOrNull()

    /** The rider's projection is over (turned off, stopped for the dash's absence, or refused to start), or cannot be resumed: nothing is left to bring back. */
    private fun forgetResume() {
        resumable = false
        resumedAttempt = 0
        com.reau.app.data.ResumeClock.shared.disarm()
        runCatching { resumeBook.erase() }.onFailure { logResume("the resume mark could not be erased: ${it.javaClass.simpleName}") }
    }

    /**
     * A resume began: the dash session says, when the dash confirms the first frame, how long that took since the system ended the process and since this one started
     * ([com.reau.app.data.ResumeClock], plan 35, 25/11/2026). The exit is the newest one Android kept; on the worker (a binder call), once the session's log has begun.
     */
    private fun armResumeClock() {
        runCatching {
            val exit = ExitHistory.newest(this)
            com.reau.app.data.ResumeClock.shared.arm(
                nowMs = com.reau.app.util.MonotonicClock.nowMs(),
                processAgeMs = SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime(),
                exitAgeMs = exit?.let { System.currentTimeMillis() - it.timestampMs },
                exitName = exit?.let { com.reau.app.data.ExitReasons.reasonName(it.reason) },
            )
        }
    }

    private fun logResume(line: String) {
        runCatching { RideDiagnostics.log("projection", line) }
    }

    /**
     * The rider took the app off the recent apps. Android keeps the service going, and the projection with it; but a maker's manager may end the process
     * right then, and the restart that follows is not to bring the projection back against what the rider just did: the mark says so until the rider's next
     * Ligar ([ProjectionResume.decide]). Nothing else changes: the projection goes on, and it still stops where it always did.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        runCatching { resumeBook.taskRemoved(System.currentTimeMillis()) }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        // The system stopping the service is a switch-off too. The stop, and what follows it, run off the main thread: waiting here for the
        // worker (up to 5 s) froze the screen whenever the system destroyed the service during a slow stop (audit of 26/10/2026).
        val stopping = runCatching { worker.submit { controller.submit(ProjectionEvent.Stop) } }
        val begun = SystemClock.elapsedRealtime()
        // Here, on the main thread, before the release is handed to its own: the next instance (a Ligar right after this Desligar) waits for it before it builds (ReleaseGate).
        // Of this instance: its own worker, if it is waiting for an earlier release just now, does not wait for this one (ReleaseGate.await).
        ReleaseGate.shared.begin(this)
        // A thread that could not be created (no memory) runs nothing, so nothing would end this release: it ends here, or every next start waits for the limit.
        runCatching {
            val failed = { e: Throwable ->
                log("${RideDiagnostics.WARN}projection: releasing in onDestroy failed: ${com.reau.app.util.FailureText.of(e)}")
                // An Error that ended the release half-way does not keep the other REau app out: the lock goes (it is idempotent).
                releaseProjectionLock()
            }
            BackgroundRelease.run("projection-release", failed) {
                try {
                    releaseAll(stopping, begun)
                } finally {
                    ReleaseGate.shared.end(this)
                }
            }
        }.onFailure {
            ReleaseGate.shared.end(this)
            releaseProjectionLock()
            log("${RideDiagnostics.ERROR}projection: the release thread could not be started: ${com.reau.app.util.FailureText.of(it)}")
        }
        inForeground = false
        acceptedTypes = 0
        super.onDestroy()
    }

    /** What [onDestroy] lets go of, off the main thread: the stop, the voice, the worker, the sides, the locks, the screen kept lit and the state. */
    private fun releaseAll(stopping: Result<java.util.concurrent.Future<*>>, begun: Long) {
        ReleaseSteps.runAll(
            listOf<Pair<String, () -> Unit>>(
                "stop" to { stopping.getOrThrow().get(STOP_WAIT_MS, TimeUnit.MILLISECONDS) },
                // The sides (compositor, codecs, Wi-Fi) are let go here too, off the main thread (BackgroundRelease): once the worker is
                // gone nothing else touches them; a next start builds its own.
                "voice" to {
                    // Only this instance's own: a service going away late does not take the next one's (as with the voice).
                    if (com.reau.app.dash.SilentDash.shared.notice === silentNoticeMine) com.reau.app.dash.SilentDash.shared.notice = null
                    RiderVoice.uninstall(voice)
                    podLost.release()
                    voice.release()
                },
                "worker" to { worker.shutdownNow() },
                "sides" to {
                    val leaving = sides
                    sides = null
                    leaving?.release()
                    log("projection: the sides were let go in ${SystemClock.elapsedRealtime() - begun} ms, off the main thread")
                },
                "locks" to { locks.release() },
                // The lock that keeps the other REau app out while this one projects: after the sides (the dash's Wi-Fi and the ports are free by now), never before.
                "projection-lock" to { releaseProjectionLock() },
                "screen-keep" to { screenKeeper.stop() },
                // Also a stop left half-way ("Desligando"): the screen never stays on it once the service is gone. What went wrong with a
                // start that was refused (no compositor, no sides) stays to be read: the service leaves at once, and the reason would go with it.
                "state" to {
                    val reason = current.value.problem
                    publish { if (current.value != Projection(problem = reason)) current.value = Projection(problem = reason) }
                },
            ),
        ) { name, e -> log("${RideDiagnostics.WARN}projection: in onDestroy, $name failed: ${com.reau.app.util.FailureText.of(e)}") }
        log("projection: service gone, locks released")
    }

    /** For the log: a Ligar that finds the last Desligar still being carried out (it waits for it), and when that Desligar began. */
    private fun noteTapDuringStop(action: String?) {
        val now = SystemClock.elapsedRealtime()
        when (tapNote(action, current.value.phase, stopTappedAtMs)) {
            TapNote.STOP_TAPPED -> stopTappedAtMs = now
            TapNote.LIGAR_DURING_STOP ->
                log("projection: Ligar tapped ${now - stopTappedAtMs} ms after Desligar, while that stop is still being carried out: the start waits behind it")
            TapNote.NONE -> Unit
        }
    }

    /**
     * The machine takes [event] on the worker. [commandId] is the start id of the command that brought it: the
     * service is stopped with it, so a stop never ends a service that has meanwhile been asked to start again.
     */
    private fun handle(commandId: Int, event: ProjectionEvent, sidesFor: Boolean? = null, fresh: Boolean = true, pod: Boolean = false) = worker.execute {
        command = commandId
        // The rider's Ligar always leaves the mark, release included: it is the plan B of [com.reau.app.data.SystemClosedRide.projectionWasOn] for the notice that the system closed REau
        // when the process left no state summary. Whether the service is sticky and resumes is [resumable]'s business, and a release never is ([resumeSwitchOn]).
        val marks = fresh && sidesFor != null
        val builds = sidesFor != null && buildsSides(sidesFor, controller.state.phase)
        // The earlier instance's release first: it forgets the resume mark (forgetResume), so a mark left before it ended would be erased by it.
        if (marks || builds) awaitEarlierRelease()
        // The rider's Ligar leaves its mark here, on the worker, after any stop still being carried out (whose release erases the mark): a resume keeps the one it has.
        if (marks) sidesFor?.let { card -> runCatching { resumeBook.begin(System.currentTimeMillis(), card = card) } }
        // A motorcycle chosen with the projection on has its turn now, and from here the pairing in use stays as it is until this projection stops.
        com.reau.app.bikes.BikeLinks.of(this).ligar(builds, goesOn = !fresh) {
            if (builds) sidesFor?.let { card -> buildSides(card, pod) }
            controller.submit(event)
        }
        if (event == ProjectionEvent.Stop && stopTappedAtMs != 0L) {
            log("projection: the stop was carried out ${SystemClock.elapsedRealtime() - stopTappedAtMs} ms after Desligar was tapped")
            stopTappedAtMs = 0L
        }
        if (controller.state.phase == Phase.STOPPED) stopSelf(commandId)
    }

    /**
     * A start does not build over what the instance before it is still letting go of (the sides, the sockets, the worker: [ReleaseGate]; a Ligar 0.1 to 0.2 s after
     * a Desligar met its ports, its compositor and its executor half released, report of 02/12/2026). Waits for that release, up to [RELEASE_WAIT_MS]; says so
     * when it had to wait, and when the wait ran out.
     */
    private fun awaitEarlierRelease() {
        val waited = ReleaseGate.shared.await(RELEASE_WAIT_MS, ignoring = this)
        releaseWaitLine(waited)?.let(::log)
    }

    /**
     * [sidesOfKind], with a failure kept to be told: the worker swallows what a task throws, and the service would stay in the
     * foreground on "Preparando" with no sides and no word. [Ports.prepare] refuses the start with this text instead.
     */
    @Suppress("TooGenericExceptionCaught") // whatever a factory throws is the start's problem, said to the rider and the log
    private fun buildSides(card: Boolean, pod: Boolean) {
        sidesFailure = try {
            sidesOfKind(card, pod)
            null
        } catch (e: Exception) {
            log("${RideDiagnostics.ERROR}projection: the sides could not be built: ${com.reau.app.util.FailureText.of(e)}")
            "${e.javaClass.simpleName}: ${e.message}"
        }
    }

    /**
     * Makes sure the sides are of the kind about to be switched on: the card's or Android Auto's. Sides of the other
     * kind are let go first; whatever they report afterwards no longer reaches the machine.
     */
    private fun sidesOfKind(card: Boolean, pod: Boolean) {
        // Sides that were another motorcycle's know its access point, or whether its Pod took the PIN: they are made again.
        val swaps = com.reau.app.bikes.BikeLinks.changes.value
        if (sides?.takeIf { sidesForSwap == swaps } != null && sidesForCard == card && sidesForPod == pod) return
        sides?.let { old -> runCatching { old.release() }.onFailure { log("projection: releasing the sides failed: ${com.reau.app.util.FailureText.of(it)}") } }
        sides = null // a factory that throws must not leave the sides just released in place
        val built = ++sidesBuilt
        val report: (ProjectionEvent) -> Unit = { event ->
            // Sides may still speak after the service is gone (a receiver thread finishing): then nobody listens, and it is not the next projection's to count either.
            if (!worker.isShutdown) {
                if (built == sidesBuilt) countDrop(event) // for the summary
                try {
                    worker.execute { if (built == sidesBuilt) controller.submit(event) }
                } catch (ignored: RejectedExecutionException) {
                    log(lateReportLine(event))
                }
            } else {
                log(lateReportLine(event))
            }
        }
        sides = SidesChoice.factory(card, pod, sidesFactory, cardSidesFactory, podSidesFactory)(this, report)
        sides?.watchProjection { controller.state }
        sidesForSwap = swaps
        sidesForCard = card
        sidesForPod = pod
    }

    /**
     * Android expects startForeground() after every startForegroundService(). The types are tried richest first
     * ([ForegroundTypes]: the microphone too with Gemini); false if every one was refused. With [restart] (the system started the service again
     * with no intent) the connected device type alone is asked for ([ProjectionResume.typesFor]).
     */
    private fun goForeground(restart: Boolean = false): Boolean {
        // Before the foreground's notification: this service may have outlived a change of language.
        takeLanguage()
        var why = ""
        // Gemini switched on and the permission to record given: the microphone type. The precise location permission given: the location type,
        // for the dash's Wi-Fi list with the app behind another one (and the info ring's GPS), whatever the ring or "Usar a localização".
        val fineLocationGranted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val needs = foregroundNeeds(
            SettingsStore.open(this).load(),
            recordAudioGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
            fineLocationGranted = fineLocationGranted,
        )
        for (types in ProjectionResume.typesFor(restart, microphone = needs.microphone, location = needs.location)) {
            val refusal = try {
                ProjectionNotification.createChannel(this)
                ProjectionNotification.refreshAlertChannel(this)
                startForeground(ProjectionNotification.ID, ProjectionNotification.build(this, Headline.PREPARING), types)
                inForeground = true
                worker.execute { pacer.alreadyShown(Headline.PREPARING) }
                // What Android really accepted, not what was asked for (minSdk 29 has foregroundServiceType).
                acceptedTypes = foregroundServiceType
                (if (restart) ProjectionResume.foregroundNotes(acceptedTypes) else foregroundNotes(acceptedTypes, needs, fineLocationGranted)).forEach(::log)
                return true
            } catch (e: IllegalStateException) {
                e
            } catch (e: SecurityException) {
                e
            }
            why = "${refusal.javaClass.simpleName}: ${refusal.message}"
            // `why` is what the rider reads on the screen ([Projection.problem]); the log gets it with nothing personal in it, as every failure text does.
            log("${RideDiagnostics.ERROR}projection: foreground start refused for types $types — ${com.reau.app.util.FailureText.clean(why)}")
        }
        publish { current.value = Projection(problem = why) }
        return false
    }

    @Suppress("TooManyFunctions") // one small function per case; splitting them would only scatter the same thing
    private inner class Ports : ProjectionController.Ports {
        override fun prepare(): String? {
            // One ride log per projection, in <external files>/diag, where `adb pull` reaches it.
            RideDiagnostics.start("projection")
            // After the session's own start, so the reader finds it inside the projection it belongs to.
            resumedAttempt.takeIf { it > 0 }?.let {
                logResume(ProjectionResume.resumedLine(it, ProjectionResume.exemptionNote(batteryExemption())))
                armResumeClock()
            }
            val inUse = SettingsStore.open(this@ProjectionService).load().sanitized()
            RideDiagnostics.log("settings", SettingsInUse.line(inUse))
            // Only the dash mode reads calls (the Tripper Pod has no joystick, the card mode no Android Auto), so only it says whether the phone permissions are there.
            val dashMode = !controller.state.podMode && !controller.state.card
            if (dashMode) RideDiagnostics.log("settings", PhoneAsk.line(inUse.answerCalls, PhoneCalls(this@ProjectionService).permitted()))
            // What the rider says he did on phones of the two makers with their own steps (26/11/2026): his word, not a reading; nothing on any other phone.
            runCatching {
                val brand = com.reau.app.ui.KeepAliveGuide.current()
                com.reau.app.data.KeepAliveChecklist.logAtStart(this@ProjectionService, com.reau.app.ui.KeepAliveGuide.hasSteps(brand))
            }
            marks.reset()
            // A new summary for this projection, written when it is switched off.
            ProjectionSummary.current = RideSummary().apply { start(SystemClock.elapsedRealtime(), batteryPct = null) }
            publish { started.value = SystemClock.elapsedRealtime() }
            // Sides that could not be built, or with no compositor, cannot project; the start fails here, with the reason, and the
            // machine gives the service back (Release) instead of connecting a dash that would never get video.
            refusal()?.let { return it }
            // The projection is back by itself and not refused: said in the headset, if the rider has the voice on (26/11/2026; the voice writes its own line when it speaks).
            ProjectionResume.voiceCueFor(resumedAttempt)?.let { RiderVoice.speak(it) }
            // The earlier runs' reports and the locks (together once 0.4 to 0.8 s on a phone) follow Android Auto's side, so
            // the start is not slow. On this same worker, so they come before any stop asked for after this start.
            worker.execute { housekeeping() }
            return null
        }

        /**
         * Why this start cannot go on because the other REau app on the phone (the published one and the Dev build beside it) is projecting, said to the rider; null
         * when it can. Taken here, before the sides touch the dash's Wi-Fi or Android Auto, and let go only when the service is destroyed, after the sides ([releaseAll]): not in
         * [release], which comes while the sides still hold the dash's Wi-Fi and the ports, and the other app would start taking them. A start that comes before the destroy
         * (a Ligar right after a Desligar, in the same instance) finds the lock still held and goes on with it ([ProjectionLock.acquire]).
         */
        private fun otherVersionRefusal(): String? {
            val lock = ProjectionLock.shared
            return when (lock.acquire(lockOwner)) {
                ProjectionLock.Outcome.ACQUIRED -> {
                    log(ProjectionLock.TAKEN_LINE)
                    null
                }
                ProjectionLock.Outcome.KEPT -> {
                    log(ProjectionLock.KEPT_LINE)
                    null
                }
                ProjectionLock.Outcome.OTHER_HOLDS -> {
                    log("${RideDiagnostics.WARN}projection: refused, the other REau app on this phone is projecting (the lock is held)")
                    getString(R.string.problem_other_version)
                }
                ProjectionLock.Outcome.UNAVAILABLE -> {
                    val why = lock.lastError?.let { com.reau.app.util.FailureText.of(it) }
                    log("${RideDiagnostics.WARN}projection: the one-projection lock could not be opened ($why): going on without it")
                    null
                }
            }
        }

        /** Why this start cannot go on, said to the rider; null when it can: the other REau app projecting first, then the sides. */
        private fun refusal(): String? = otherVersionRefusal() ?: when {
            sidesFailure != null -> sidesFailure.also {
                sidesFailure = null
                log("${RideDiagnostics.ERROR}projection: refused, the sides could not be built")
            }
            sides?.videoReady == false -> {
                log("${RideDiagnostics.ERROR}projection: refused, ${ProjectionSides.COMPOSITOR_NOT_STARTED}")
                getString(R.string.problem_compositor)
            }
            else -> null
        }

        /** What a start needs but Android Auto's first dial does not: the earlier runs' reports, the locks, the device look. */
        private fun housekeeping() {
            val begun = SystemClock.elapsedRealtime()
            if (testOnlyHousekeepingMs > 0) Thread.sleep(testOnlyHousekeepingMs)
            CrashHandler.reportPrevious(this@ProjectionService)
            ExitHistory.reportPrevious(this@ProjectionService)
            // the zips of earlier shares hold logs, and go at the next share or here, once a day old or past the three newest (the app they went to may still be reading one)
            DiagnosticsExport.forgetZips(java.io.File(cacheDir, DiagnosticsExport.SHARED_DIR))
            val reported = SystemClock.elapsedRealtime()
            // Switched off before this came (Desligar right after Ligar): nothing to hold.
            if (controller.state.phase == Phase.STOPPED) return
            locks.acquire()
            val took = "earlier runs read in ${reported - begun} ms, locks in ${SystemClock.elapsedRealtime() - reported} ms"
            log("projection: foreground with wake and Wi-Fi locks ($took)")
            screenKeeper.sync()
            lookAtTheDevice()
        }

        override fun release() {
            // The rider's Desligar, the stop for the dash's absence, a refused start: nothing is left to resume. Not when a start came after this stop (it has, or will make, its own mark).
            if (ForegroundHandover.dropsForeground(command, lastStart)) forgetResume()
            publish { started.value = null }
            // The browser switch goes off with the projection and stays off until the rider turns it on again.
            // Not when a start came after this stop: that run is the rider's now (it turned the switch off itself when it began).
            runCatching {
                if (com.reau.app.web.WebSwitch.resetsAtStop(command, lastStart) &&
                    com.reau.app.web.WebSwitch.switchOffStored(com.reau.app.settings.SettingsStore.open(this@ProjectionService))
                ) {
                    log("projection: the browser switch went off with the projection")
                }
            }
            stopLookingAtTheDevice()
            endBatteryPill()
            sides?.endLockPill()
            ProjectionNotification.clearPhoneHot(this@ProjectionService)
            // The low-battery notice is about this ride: it goes with it (26/11/2026; a resume after a death by the system is the same ride and keeps it).
            ProjectionNotification.clearBatteryLow(this@ProjectionService)
            // The Wi-Fi notice goes with the projection, and the voice lets its engine and the audio focus go (a next projection starts clean).
            ProjectionNotification.clearWifiOff(this@ProjectionService)
            ProjectionNotification.clearAaRepair(this@ProjectionService)
            // The notices about the dash that stay for the rider to read go with the projection.
            com.reau.app.dash.SilentDash.shared.reset()
            // The wait for a quiet dash to restart itself belongs to this projection.
            com.reau.app.dash.QuietGrace.shared.clear()
            if (taken.end()) ProjectionNotification.clearDashTaken(this@ProjectionService)
            voice.release()
            RideDiagnostics.log(
                "projection",
                ProjectionSummary.current.line(
                    SystemClock.elapsedRealtime(), marks.count, noImageMs = com.reau.app.dash.ImageGap.clock.totalMs(com.reau.app.util.MonotonicClock.nowMs()),
                ),
            )
            deviceLook = null
            locks.release()
            screenKeeper.stop()
            // The one-projection lock is not let go here: the sides (Wi-Fi, ports) are let go only when the service is destroyed ([releaseAll] lets the lock go after them).
            // A start that came while this stop was carried out has taken the foreground; it stays.
            if (ForegroundHandover.dropsForeground(command, lastStart)) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                inForeground = false
                acceptedTypes = 0
            } else {
                log("projection: a start came after this stop: the foreground stays")
            }
            RideDiagnostics.stop("projection")
            // With the id of the latest command, not only the stop's own: a mark or a refit that came after it would leave the service started and idle (25/11/2026).
            // latestCommand is read BEFORE lastStart (26/11/2026): the main thread may handle a Ligar (lastStart rises) and then a refit (latestCommand rises) between the
            // two reads. Read in this order the worst pair is a new lastStart with an old latestCommand, whose stopSelf does nothing (the Ligar's service stays up); read the
            // other way round, the old lastStart with the refit's id would end the service of the new Ligar.
            val latest = latestCommand
            stopSelf(ForegroundHandover.stopId(command, lastStart, latest))
        }

        override fun startAndroidAuto() = sides?.startAndroidAuto() ?: Unit
        override fun stopAndroidAuto() = sides?.stopAndroidAuto() ?: Unit
        override fun startDash() = sides?.startDash() ?: Unit
        override fun stopDash() = sides?.stopDash() ?: Unit
        override fun startVideo() = sides?.startVideo() ?: Unit
        override fun stopVideo() = sides?.stopVideo() ?: Unit
        override fun startPod() = sides?.startPod() ?: Unit
        override fun stopPod() = sides?.stopPod() ?: Unit

        override fun dashVisible(): Boolean = sides?.dashVisible ?: false
        override fun dashTapPending(): Boolean = sides?.dashTapPending ?: false
        override fun dashMayAsk(): Boolean = sides?.dashMayAsk() ?: false

        override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
            if (worker.isShutdown) return {}
            val pending = worker.schedule(action, delayMs, TimeUnit.MILLISECONDS)
            return { pending.cancel(false) }
        }
    }

    /**
     * The phone's state every [DEVICE_LOOK_MS]; [DeviceStateLog] writes the first look,
     * one every 30 s and every relevant change.
     */
    private fun lookAtTheDevice() {
        val reader = DeviceStateReader(this) { sides?.bikeNetwork }
        // After a sign of memory pressure the line comes at every look for a minute (PressureSignals.periodAt), then back to the 30 s.
        val signals = com.reau.app.data.MemoryPressure.signals
        val device = DeviceStateLog(DEVICE_PERIOD_MS, signals::periodAt) { RideDiagnostics.log("device", it) }
        // The standby bucket and the background restriction: one line at the first look of the projection, another only when one of them changes (26/11/2026).
        val standby = AppStandbyLog { RideDiagnostics.log("device", it) }
        // The summary of this process's state the system hands back with its death (ProcessStateSummary, 26/11/2026): given only when it changes, not at every look.
        val summary = com.reau.app.data.ProcessStateSummaryKeeper { reader.keepSummary(it) }
        stateSummary = summary
        // Armed for this projection: one warning when the battery passes 44 C, another only after it fell under 41 C (BatteryHeatWatch).
        val heat = BatteryHeatWatch()
        // Armed for this trip: one warning when the battery is at 15 % or under with no charger, a second only after it went back up to 20 % (BatteryLowWatch, 26/11/2026, limit
        // of 06/12/2026); a projection resumed after a death by the system is the same trip, and the mark says whether the warning was already given.
        val told = runCatching { resumeBook.batteryTold() }.getOrDefault(false)
        val low = BatteryLowWatch(alreadyTold = told)
        batteryLow = low
        if (told) RideDiagnostics.log("battery", "the low-battery notice was given before the system closed REau: not given again in this ride")
        // Said once for this projection: the reader does not ask for the thermal headroom in this build (the lines have no headroom=).
        RideDiagnostics.log("device", com.reau.app.data.ThermalHeadroomNote.LINE)
        // Said once for this projection: the alert channel muted or blocked in Android (the main screen says it too).
        AlertChannelState.line(AlertChannelState.read(this))?.let { RideDiagnostics.warn("projection", it) }
        // [why] null: the look of every 5 s (the line only when its period is due or something relevant changed); else a memory sign's reason, and the line at once.
        val look = { why: String? ->
            runCatching {
                // The sign of life the resume's mark is renewed with, once a minute at most (ProjectionResumeBook).
                resumeBook.beat(System.currentTimeMillis(), dashUp = ProjectionResume.dashUp(controller.state.dash))
                // A resume that stood 5 min with the dash connected leaves the count of the limit (only the quick deaths spend it): said once.
                if (resumeBook.takeStood()) logResume(ProjectionResume.stoodLine())
                val state = reader.read()
                standby.offer(reader.appStandby())
                summary.offer(
                    System.currentTimeMillis(),
                    com.reau.app.data.ProcessStateSummary.Look(
                        true, ProjectionResume.dashUp(controller.state.dash), state.screenOn, resumedAttempt, state.batteryPct, state.charging,
                    ),
                )
                // The same clock as the memory signs' (REauApp writes PressureSignals with MonotonicClock): with SystemClock.elapsedRealtime here the minute of
                // faster lines never came, the two readings being hours apart (found in the review of 26/11/2026).
                val nowMs = com.reau.app.util.MonotonicClock.nowMs()
                if (why == null) device.offer(nowMs, state) else device.force(nowMs, state, why)
                ProjectionSummary.current.device(state.thermal, state.batteryPct)
                warnIfHot(heat, state)
                warnIfBatteryLow(low, state)
                lookAtPhoneLock()
            }
                .onFailure { log("${RideDiagnostics.WARN}projection: reading the device state failed: $it") }
        }
        deviceLook?.cancel(false)
        // REau's lock going in or out and the phone's unlock take the lock's notice off at once, without waiting for the look.
        ScreenWatch.lockChanged = { runCatching { worker.execute { tryLookAtPhoneLock() } } }
        deviceLook = worker.scheduleWithFixedDelay({ look(null) }, 0, DEVICE_LOOK_MS, TimeUnit.MILLISECONDS)
        // A memory sign comes on the main thread: the look is handed to the worker, which is where the reader (and its state) lives.
        val onSign: (String) -> Unit = { why -> runCatching { worker.execute { look(why) } } }
        pressureLook = onSign
        signals.attach(onSign)
    }

    /** Gives the sides the check of who sees the dash's notice of the phone's own lock: at each look, and at the dash's, the settings' and the locks' changes. */
    private fun lookAtPhoneLock() {
        sides?.lockPill(::phoneLockIneligible)
    }

    /** [LockPillRule] as things are now; read from any thread. */
    private fun phoneLockIneligible(): String? = LockPillRule.ineligible(
        current.value,
        lockMode = { SettingsStore.open(this).load().lockMode },
        // Seen unlocked: a screen REau let go is over, and a later lock is the rider's again.
        keyguardLocked = { getSystemService(KeyguardManager::class.java)?.isKeyguardLocked.also { if (it == false) ScreenKeepFront.letGo = false } },
        reauLockOn = ScreenWatch.reauLockOn,
        letGo = { ScreenKeepFront.letGo },
    )

    /** [lookAtPhoneLock] for the callers that must not fail with it. */
    private fun tryLookAtPhoneLock() {
        runCatching { lookAtPhoneLock() }.onFailure { log("${RideDiagnostics.WARN}projection: looking at the phone's lock failed: $it") }
    }

    /** The projection no longer looks at the phone: the memory signs go back to writing their own line only. */
    private fun stopLookingAtTheDevice() {
        ScreenWatch.lockChanged = null
        deviceLook?.cancel(false)
        // The process may live on with the app open: its summary says the projection is over.
        stateSummary?.ended()
        stateSummary = null
        pressureLook?.let { com.reau.app.data.MemoryPressure.signals.detach(it) }
        pressureLook = null
    }

    /** The rider's notice that the phone is hot ([BatteryHeatWatch]), and its line in the ride log; the notice goes when the phone has cooled. */
    private fun warnIfHot(heat: BatteryHeatWatch, state: com.reau.app.data.DeviceState) {
        val temp = state.batteryTempC
        val text = temp?.let { String.format(java.util.Locale.US, "%.1f", it) }
        when (heat.offer(temp)) {
            BatteryHeatWatch.Verdict.WARN -> {
                RideDiagnostics.warn(
                    "heat",
                    "battery at $text C (charging=${state.charging}, thermal=${state.thermal}): " +
                        "at or over ${BatteryHeatWatch.HOT_C} C, rider told the phone is hot",
                )
                ProjectionNotification.showPhoneHot(this, Math.round(temp ?: BatteryHeatWatch.HOT_C))
                RiderVoice.speak(VoiceCue.PHONE_HOT)
            }
            BatteryHeatWatch.Verdict.COOLED -> {
                RideDiagnostics.log("heat", "battery back under ${BatteryHeatWatch.COOL_C} C ($text C): a new warning is possible")
                ProjectionNotification.clearPhoneHot(this)
            }
            BatteryHeatWatch.Verdict.NONE -> Unit
        }
    }

    /**
     * The rider's notice that the battery is nearly out, with no charger or falling with one in ([BatteryLowWatch]), once per fall and once more for a cable that does not keep up (armed again after a rise to 20 %), and its line in the ride log: the level, and
     * whether the notice was posted or the rider has the app's notifications off (26/11/2026; the ride of 25/11 went from 12 % to 4 % in 2 minutes). The dash's pill is
     * another thing and has its own life: it alternates (a minute on, a minute out) at each look while the battery is low with no charger and the dash is up, and it
     * stops, said in the log, when the charger came in, the battery rose to 20 % (the notice's own margin) or the dash went; with the notice told already (a resumed ride) it still starts.
     */
    private fun warnIfBatteryLow(low: BatteryLowWatch, state: com.reau.app.data.DeviceState) {
        val pct = state.batteryPct ?: return
        // The pill waits for the dash: drawn with no dash connected it would run its minute unseen (26/11/2026); the phone's notice goes at once.
        val dashUp = ProjectionResume.dashUp(controller.state.dash)
        val due = low.offer(pct, state.charging)
        sides?.batteryFallingOnCable(low.fallingOnCable)
        if (low.takeRearmed()) {
            runCatching { resumeBook.clearBatteryTold() }
            RideDiagnostics.log("battery", "battery back at $pct% (at or over ${BatteryLowWatch.REARM_PCT}%): a new low-battery notice is possible")
        }
        val step = low.pillStep(dashUp)
        // With the cable in the words are others: "plug in the charger" would be wrong.
        val plugged = state.charging == true
        val onDash = step.asks && sides?.showBatteryLow(pct, plugged) == true
        if (due) {
            val shown = ProjectionNotification.showBatteryLow(this, pct, plugged)
            runCatching { resumeBook.recordBatteryTold() }
            // The same notice in the rider's headset when the spoken alerts are on (the switch is read by the voice itself); the notice is shown whatever happens there.
            RiderVoice.speak(if (plugged) VoiceCue.BATTERY_LOW_PLUGGED else VoiceCue.BATTERY_LOW)
            val pill = if (onDash) "asked" else if (low.lowNow && !dashUp) "waiting for the dash" else "none"
            RideDiagnostics.warn(
                "battery",
                "battery at $pct% ${if (plugged) "and falling with the charger in" else "with no charger"} " +
                    "(at or under ${BatteryLowWatch.LOW_PCT}%): rider told the phone may shut down " +
                    "(phone notice: ${if (shown) "shown" else "not shown, the app's notifications are off"}; dash pill: $pill)",
            )
        } else if (step == BatteryLowWatch.PillStep.START && onDash) {
            val shownS = TimeUnit.MILLISECONDS.toSeconds(com.reau.app.dash.BatteryPill.SHOW_MS)
            val outS = TimeUnit.MILLISECONDS.toSeconds(com.reau.app.dash.BatteryPill.OUT_MS)
            RideDiagnostics.log("battery", "battery pill alternation starts at $pct% ($shownS s shown, $outS s out)")
        }
        if (step.stops) {
            runCatching { sides?.stopBatteryLow() }
            RideDiagnostics.log("battery", "battery pill alternation stops at $pct%: ${step.reason}")
        }
    }

    /** The projection is over: the dash's pill, if it was alternating, is taken off and the log says so (26/11/2026). */
    private fun endBatteryPill() {
        val line = batteryLow?.endLine()
        batteryLow = null
        if (line == null) return
        runCatching { sides?.stopBatteryLow() }
        RideDiagnostics.log("battery", line)
    }

    /** Runs [action] on the worker once, [delayMs] from now; returns what calls it off (nothing, once the worker is gone). */
    private fun scheduleOnWorker(delayMs: Long, action: () -> Unit): () -> Unit = timerOn(worker, delayMs, action, ::log)

    /**
     * The notices a change of state asks for ([StateAlerts]): the phone's Wi-Fi being off is shown in the alert channel with a button to Android's Wi-Fi
     * panel, and said by the voice when the rider asked for it; the dash being back is said too (only after its going was, [VoiceRules]).
     */
    private fun tellTheRider(before: Projection, after: Projection) {
        // The pod's link gone past the session's own tries: said once by the voice (nothing in the dash mode, where no state is a lost pod).
        podLost.changed(after)
        for (alert in StateAlerts.between(before, after)) {
            when (alert) {
                StateAlerts.Alert.WIFI_OFF_SHOW -> {
                    log("projection: the phone's Wi-Fi is off: the rider is told, with the way to Android's Wi-Fi panel")
                    ProjectionNotification.showWifiOff(this)
                    RiderVoice.speak(VoiceCue.WIFI_OFF)
                }
                StateAlerts.Alert.WIFI_OFF_CLEAR -> ProjectionNotification.clearWifiOff(this)
                StateAlerts.Alert.DASH_BACK -> {
                    // A screen that went off while the dash was away was not lit: it is now, before the voice (a failure of the voice must not keep it dark).
                    screenKeeper.panelBack()
                    RiderVoice.speak(VoiceCue.DASH_BACK)
                }
                StateAlerts.Alert.AA_REPAIR_SHOW -> {
                    log(
                        "projection: Android Auto stays mute after the USB changed: the rider is asked to stop and start its head unit server " +
                            "(alert channel; the tap opens its settings)",
                    )
                    ProjectionNotification.showAaRepair(this)
                }
                StateAlerts.Alert.AA_REPAIR_CLEAR -> ProjectionNotification.clearAaRepair(this)
            }
        }
        // The Pod is linked again (never true outside the pod mode): a screen held back while it was away is lit, as when the dash is back.
        if (after.podLinked && !before.podLinked) screenKeeper.panelBack()
        // The dash's state changed and it is not ready: a failed try of a dash that never was ready starts its absence's count again, and a screen held back for it is lit (ScreenKeeper.panelChanged).
        if (after.phase == Phase.RUNNING && before.dash != after.dash && after.dash != DashLink.READY) screenKeeper.panelChanged()
        // The notice of the phone's own lock goes with the dash at once, without waiting for the look.
        if (before.dash != after.dash) tryLookAtPhoneLock()
        // Another app holding the dash's port: told once for the episode, in the alert channel, and taken away when REau connects ([TakenNotice]).
        val running = after.phase == Phase.RUNNING
        when (taken.link(taken = running && after.dash == DashLink.TAKEN, ready = running && after.dash == DashLink.READY)) {
            com.reau.app.dash.TakenNotice.Edge.SHOW -> {
                log("projection: another app holds the dash's port: the rider is told once, in the alert channel")
                ProjectionNotification.showDashTaken(this)
            }
            com.reau.app.dash.TakenNotice.Edge.CLEAR -> ProjectionNotification.clearDashTaken(this)
            com.reau.app.dash.TakenNotice.Edge.NONE -> Unit
        }
    }

    /** A drop of Android Auto's side, for the summary. */
    private fun countDrop(event: ProjectionEvent) {
        if (isAaDrop(event)) ProjectionSummary.current.aaDropped()
    }

    /** The dash side went from [before] to [after], for the summary: a drop, a failed try, or nothing to count. */
    private fun countDash(before: DashLink, after: DashLink) {
        if (after == DashLink.READY) ProjectionSummary.current.dashBack()
        when (DashDrops.of(before, after)) {
            DashDrops.Kind.DROP -> ProjectionSummary.current.dashDropped(
                SystemClock.elapsedRealtime(), com.reau.app.dash.DashHeard.agoMs(com.reau.app.util.MonotonicClock.nowMs()),
            )
            DashDrops.Kind.FAILED_TRY -> ProjectionSummary.current.dashTryFailed()
            DashDrops.Kind.NONE -> Unit
        }
    }

    private fun log(line: String) = RideDiagnostics.log("projection", line)

    /**
     * Lets the one-projection lock go as this instance's owner, and writes the line that it was let go only when this call did let it go (a late or a second release has nothing to say).
     * The one place that releases it: the release step, the way out of a release that died half-way and the one of a release thread that could not be started.
     */
    private fun releaseProjectionLock() {
        if (ProjectionLock.shared.release(lockOwner)) log(ProjectionLock.RELEASED_LINE)
    }
}

/** Has [worker] do [action] in [delayMs], and gives what calls it off. With the worker gone there is no timer, and [log] says so if it went just then. */
private fun timerOn(worker: ScheduledExecutorService, delayMs: Long, action: () -> Unit, log: (String) -> Unit): () -> Unit {
    if (worker.isShutdown) return {}
    // A shutdown that comes between the check and the call must not cut the notices that follow in tellTheRider.
    val pending = try {
        worker.schedule(action, delayMs, TimeUnit.MILLISECONDS)
    } catch (e: RejectedExecutionException) {
        log("projection: the worker is gone, a timer was not set (${e.javaClass.simpleName})")
        return {}
    }
    return { pending.cancel(false) }
}
