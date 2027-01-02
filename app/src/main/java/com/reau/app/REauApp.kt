package com.reau.app

import android.app.Application
import com.reau.app.dash.DashWifiSuggestions
import com.reau.app.data.CrashHandler
import com.reau.app.data.DetailedLog
import com.reau.app.data.OwnLogcat
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.SystemEvents
import com.reau.app.settings.SettingsStore

/** The app's process: the ride log's folder and the crash handler are set before anything else runs. */
class REauApp : Application() {
    override fun onCreate() = com.reau.app.util.StartupTiming.timed("Application.onCreate") {
        super.onCreate()
        create()
    }

    // Android's signs that memory is short, written to the ride log with the level's name, and a look at the phone at once (plan 35: the system closed REau for low
    // memory on 25/11/2026 and nothing in the log said whether it had warned first). Called on the main thread: only a line and a hand-off to the projection's worker.
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching { com.reau.app.data.MemoryPressure.signals.trimmed(level, com.reau.app.util.MonotonicClock.nowMs()) }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { com.reau.app.data.MemoryPressure.signals.lowMemory(com.reau.app.util.MonotonicClock.nowMs()) }
    }

    /** The one-time check of the navigation fit ([com.reau.app.settings.LeftHandNavFit]); the side is read only while the check is open. True when it changed the fit. */
    private fun leftHandNavFitOnce(mode: com.reau.app.settings.DrivingSideMode): Boolean {
        val telephony = { getSystemService(android.telephony.TelephonyManager::class.java) }
        return runCatching {
            com.reau.app.settings.LeftHandNavFit.atStart(
                SettingsStore.open(this), mode, { telephony()?.networkCountryIso }, { telephony()?.simCountryIso },
            ) { RideDiagnostics.log("settings", it) }
        }.getOrDefault(false)
    }

    private fun create() {
        runCatching { com.reau.app.ui.FullMotion.everywhere() }
        // Before anything of this process writes a file: what the install holds says whether it is a clean one, where the first Ligar asks which panel the motorcycle has (Dev build only).
        runCatching { com.reau.app.settings.PanelQuestionStore.lookAtStart(this) }
        // Likewise: whether it is a clean install decides whether the trips are recorded with no question.
        runCatching { com.reau.app.settings.InstallStore.lookAtStart(this) }
        // Privacy: the logs and recordings in internal storage; an older version's are moved there,
        // off the main thread (recordings may be large). Before init, so the folder the log opens is the new one.
        kotlin.concurrent.thread(name = "folders") {
            val moved = com.reau.app.data.AppFolders.migrate(this)
            if (moved > 0) RideDiagnostics.log("diag", "moved $moved files from the old external folder to the app's own")
            // The recordings under their own ceiling when the app opens (the recorders do it again at each file).
            val room = com.reau.app.data.RecordingsSpace.makeRoom(com.reau.app.data.AppFolders.recordings(this, "video"))
            room?.lines()?.forEach { RideDiagnostics.log("diag", it) }
        }
        RideDiagnostics.init(this)
        // What the packet after each picture was left as (switched off for good, or under watch).
        com.reau.app.dash.PictureCloser.shared.attach(getSharedPreferences(com.reau.app.dash.PictureCloser.FILE, MODE_PRIVATE))
        // No projection at a process's start: a mode of the panel that waited for one to stop is changed before the settings are read.
        runCatching { com.reau.app.bikes.PanelWait.apply(this) }
        // A backup that was being put in place when REau ended goes on, or is undone, before the settings that it changes are read. The main process only.
        if (Application.getProcessName() == packageName) runCatching { com.reau.app.backup.Backups.atStart(this) }
        var settings = SettingsStore.open(this).load()
        // The log as the rider left it (on by default; off, nothing is written).
        RideDiagnostics.enabled = settings.rideLog
        // The browser server is off by default; a new process has no server, so a switch left on is turned off.
        com.reau.app.web.WebSwitch.atStart(SettingsStore.open(this)) { RideDiagnostics.log("app", it) }
        // The navigation fit once ([LeftHandNavFit]): a factory fit (old or new) becomes the new factory one, with the crop's place at 0 px in left-hand traffic (a rider's own fit is never touched; nothing is decided while the side is unknown).
        if (leftHandNavFitOnce(settings.drivingSideMode)) settings = SettingsStore.open(this).load()
        // Privacy: what is older than the rider's choice of days goes when the log file opens.
        RideDiagnostics.keepDays = settings.logKeepDays
        // One log for as long as the process lives; the projection marks itself inside it.
        RideDiagnostics.startProcess("app")
        // The dash's trials as the rider left them (only the standard ones in a release); a change after this is told by the store's save.
        com.reau.app.dash.DashTrials.apply(settings.dashTrials.on, settings.noTimeTrial)
        // What the rider had set when the app started (the projection says it again with each start).
        RideDiagnostics.log("settings", com.reau.app.settings.SettingsInUse.line(settings.sanitized()))
        // The app's own logcat to diag/logcat-*.txt while it lives.
        OwnLogcat.start(this)
        // The phone's events (screen, doze, saver, charger, networks, background) to the log.
        SystemEvents.start(this)
        // Which of its activities is RESUMED, for the pod's ask back to the front after the wake of Android Auto (it only observes, in every mode).
        com.reau.app.service.FrontNow.start(this)
        // A voice recognition that a process of REau's left on in the helmet when it died: ended now, not only at the next projection with Gemini.
        runCatching { com.reau.app.phone.AndroidVoiceLink.endLeftover(this) }
        CrashHandler.install(this)
        // The debug build tells the Closeable and the receiver that a screen leaves to the garbage collector (`Cleared Reference was only
        // reachable from finalizer`, 10:59:56 and 12:00:30 on 20/10/2026), to find which one.
        if (BuildConfig.DEBUG) {
            android.os.StrictMode.setVmPolicy(
                android.os.StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().detectLeakedRegistrationObjects().penaltyLog().build(),
            )
        }
        // The detailed log as the rider left it (on by default in a debug build, off in a release).
        DetailedLog.enabled = settings.detailedLog
        // What the dash told REau the last times, for the screen "Dados da moto" (decrypts, so off the main thread).
        kotlin.concurrent.thread(name = "dash-readings") {
            com.reau.app.dash.DashReadings.attach(com.reau.app.dash.DashReadingsStore.open(this))
        }
        // The dash's name and password decrypted here, so the main screen finds them ready (its first reads were on the main thread), and with them the rest of what the main screen
        // reads of the disk before its first composition (HomeLoad: the home cards' store and the first steps' state), so the first composition already has its content.
        kotlin.concurrent.thread(name = "dash-pairing") { runCatching { com.reau.app.ui.HomePreload.preload(this) } }
        // The Tripper Pod mode only: the pod's store (the Keystore's preferences) opened here, off the main thread, so that "whether a pod is kept" (PodReadings.saved) is known by the time the main screen
        // draws its shortcut "Dados da moto" (it came after, and the shortcut showed dimmed for a moment). The dash mode (and a release) never opens it: the settings are asked only when it can matter.
        if (com.reau.app.service.SidesChoice.podMode(card = false) { settings }) {
            kotlin.concurrent.thread(name = "pod-store") { runCatching { com.reau.app.pod.PodStore.open(this) } }
        }
        // How the process before this one ended (`exit` line): at every opening of the app, not only when a projection starts. Off the main thread
        // (it asks Android for the exit history and may keep a trace); the main process only (the debug build's test processes are not the app's).
        // The projection's start asks again and tells only what came after: the book of what was told is on disk (ExitHistory).
        if (Application.getProcessName() == packageName) {
            kotlin.concurrent.thread(name = "exit-history") { runCatching { com.reau.app.data.ExitHistory.reportPrevious(this) } }
        }
        // The bike Wi-Fi suggestion, in step with the switch and the dash's name (Android keeps it otherwise).
        // (off the main thread: binder calls to the Wi-Fi service)
        // Left alone in the Tripper Pod mode (a debug build's switch), which has no dash to join; with the switch off, and in a release (which never reads the settings for it), it is
        // the sync of always. The rider's own changes (the switch, forgetting the dash) still sync.
        if (!com.reau.app.service.SidesChoice.podMode(card = false) { settings }) DashWifiSuggestions.syncSoon(this)
        // The motorcycles: what an earlier version kept is given to them, and the connection is followed to know which one is connected. The main process only; on its own thread.
        if (Application.getProcessName() == packageName) com.reau.app.bikes.BikeWatch.start(this, settings)
        // And what a backup still has to bring, which waits for the motorcycles to be read.
        if (Application.getProcessName() == packageName) runCatching { com.reau.app.backup.Backups.goOn(this) }
        // The trip history, for whoever turned it on (off by default): it waits for the projection, and with the switch off nothing of it exists.
        if (settings.recordsTrips) com.reau.app.trips.TripWatch.follow(this, settings)
        // The daily check for a newer version, in step with its switch (scheduled once, cancelled when off); the job is not kept across a reboot, so every start puts it back.
        kotlin.concurrent.thread(name = "update-job") {
            runCatching { com.reau.app.update.UpdateNoticeAndroid.sync(this, settings.updateNotice) }
        }
    }
}
