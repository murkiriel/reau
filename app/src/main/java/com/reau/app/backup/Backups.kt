package com.reau.app.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.reau.app.bikes.BikeWatch
import com.reau.app.bikes.projectionOff
import com.reau.app.dash.DashWifiSuggestions
import com.reau.app.data.DetailedLog
import com.reau.app.data.LockModeNotice
import com.reau.app.data.OwnLogcat
import com.reau.app.data.RideDiagnostics
import com.reau.app.learnSunPlace
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionService
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import com.reau.app.trips.TripPost
import com.reau.app.trips.TripTarget
import com.reau.app.trips.TripWatch
import com.reau.app.ui.KeepAliveGuide
import com.reau.app.update.UpdateNoticeAndroid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The backup of the whole app, for a screen: each of these returns at once, the work goes on away from the main thread also when the screen is left, and [state] says how it is. One thing at a time: what is asked while
 * another is being done is not done, and gives false ([BackupRunner]). The log has only that one began or ended, and a [BackupProblem].
 */
internal object Backups {
    private val turn = BackupTurn(CoroutineScope(SupervisorJob() + Dispatchers.IO))
    private val puts = BackupPuts()
    private val runner = BackupRunner(turn, puts)

    /** What [atStart] found, until [goOn]. */
    private var found = BackupStart.NOTHING

    /** REau ended in the middle of making one, before this start: [state] says so ([BackupProblem.NOT_ENDED]), until the rider has seen it. */
    var saveCut = false
        private set

    val state: StateFlow<BackupState> = turn.state

    /**
     * What a file brings is being put in place. REQUIRED of the screen: while it is true, it offers no Ligar, from any of its buttons, and no change of the settings, or the projection may begin with a part of them. A Ligar
     * that comes by another way is not stopped here; the trips that are still to come wait for it to end.
     */
    val busy: StateFlow<Boolean> = turn.busy

    /** Goes up when the settings were changed by a file: a screen that has them read them again, or its next save would put back the ones of before. */
    val changes: StateFlow<Int> = puts.changes

    /** Makes a backup at [place], the file that the rider picked. */
    fun export(context: Context, place: Uri): Boolean = worldOf(context).let { runner.export(it, targetOf(it.app, place)) }

    /** Looks at the file [place], changing nothing: [BackupState.Ready] says what it has. */
    fun read(context: Context, place: Uri): Boolean = worldOf(context).let { world -> runner.read(world) { world.app.contentResolver.openInputStream(place) } }

    /** Puts in place what [read] looked at. */
    fun apply(context: Context): Boolean = runner.apply(worldOf(context))

    /** Gives up the making or the looking; what is being put in place goes on to its end. */
    fun cancel() = turn.cancel()

    /** The rider has seen how it ended, or does not want what was looked at: that goes from the phone. */
    fun close(context: Context) = runner.close(worldOf(context))

    /** A screen saves the settings that it read when [changes] was [seen] ([BackupPuts.unlessPut]). */
    fun <T> unlessPut(seen: Int, load: () -> T, save: () -> T): T = puts.unlessPut(seen, load, save)

    /** At the app's start, before its settings are read: what was being put in place when REau ended has its settings in place, or goes back ([BackupDesk.resume]). Only that: the rest is for [goOn]. */
    fun atStart(app: Context) {
        saveCut = BackupMark.of(app).isThere
        if (BackupAndroid.folderOf(app).exists()) found = BackupAndroid.deskOf(app).resume()
    }

    /** Later in the start, with the motorcycles being read: the trips of it go on, and what is left of any other goes from the phone. */
    fun goOn(app: Context) {
        val world = worldOf(app)
        if (BackupAndroid.folderOf(app).exists() || world.post.isThere || world.saving.isThere) runner.start(world, found)
    }

    private fun worldOf(context: Context) = PhoneWorld(context.applicationContext ?: context)
}

/** The app around a backup. */
private class PhoneWorld(val app: Context) : BackupWorld {
    override val post get() = TripPost.ofBackup(app)
    override val saving get() = BackupMark.of(app)

    override fun desk(): BackupDesk = BackupAndroid.deskOf(app)

    override fun settings(): REauSettings = SettingsStore.open(app).load()

    override suspend fun follow(before: REauSettings?, now: REauSettings) {
        // At the start the settings are read after they were put: all that is told again is which motorcycle the app is about, since REau may have ended before it was.
        if (before == null) return BikeWatch.panelChosen(app, now.copy(tripperPod = !now.tripperPod), now)
        DetailedLog.enabled = now.detailedLog
        if (now.rideLog != before.rideLog) followLog(now.rideLog)
        runCatching { DashWifiSuggestions.syncSoon(app) }
        runCatching { UpdateNoticeAndroid.sync(app, now.updateNotice) }
        runCatching { LockModeNotice.switched(app, before.lockMode, now.lockMode, KeepAliveGuide.lockListed()) }
        if (now.useLocation != before.useLocation) runCatching { learnSunPlace(app, thenWeather = true) }
        withContext(Dispatchers.Main) { runCatching { followTrips(app, before, now) } }
        BikeWatch.panelChosen(app, before, now)
    }

    override suspend fun tellTrips() {
        // The list is read again, and so is the book.
        TripWatch.change(app) { true }
        BikeWatch.refresh(app)
    }

    override suspend fun awaitBook() {
        // A Keystore that never answers does not hold the trips for ever.
        withTimeoutOrNull(BOOK_MS) { BikeWatch.shown.first { it != null } }
    }

    override suspend fun awaitIdle() {
        while (!projectionOff(app)) {
            ProjectionService.projection.first { it.phase == Phase.STOPPED && !it.stopping }
            // A Ligar that has not said yet that it is one is in no flow.
            delay(LOOK_MS)
        }
    }

    override fun log(text: String) = RideDiagnostics.log("backup", text)

    private companion object {
        const val BOOK_MS = 30_000L
        const val LOOK_MS = 1_000L
    }
}

/**
 * The trips follow the settings that a file put. Not when they were off and stay off: the first news that [TripWatch.follow] has of settings with them off takes the places kept away, and a backup takes none (with places
 * here, [BackupSettings.write] never turns them off).
 */
internal fun followTrips(app: Context, before: REauSettings, now: REauSettings) {
    if (before.recordsTrips || now.recordsTrips) TripWatch.follow(app, now)
}

/** The file that was there is written anew, with nothing of it left. */
private const val ANEW = "wt"

private fun targetOf(app: Context, place: Uri): TripTarget = app.contentResolver.let { files ->
    TripTarget({ files.openOutputStream(place, ANEW) }, { files.openInputStream(place) }) { DocumentsContract.deleteDocument(files, place) }
}

private fun followLog(on: Boolean) {
    if (on) {
        RideDiagnostics.switchOn("a backup switched the log on")
        OwnLogcat.resume()
    } else {
        OwnLogcat.pause()
        RideDiagnostics.switchOff("a backup switched it off")
    }
}
