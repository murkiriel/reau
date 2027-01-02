package com.reau.app.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.reau.app.bikes.BikeWatch
import com.reau.app.dash.DashWifiSuggestions
import com.reau.app.data.DetailedLog
import com.reau.app.data.OwnLogcat
import com.reau.app.data.RideDiagnostics
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import com.reau.app.trips.TripPost
import com.reau.app.trips.TripTarget
import com.reau.app.trips.TripWatch
import com.reau.app.update.UpdateNoticeAndroid
import java.io.File
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a backup is, for the screen. */
internal sealed interface BackupState {
    data object Idle : BackupState

    /** One is being made; so many [trips] have gone. */
    data class Writing(val trips: Int = 0) : BackupState
    data object Saved : BackupState

    /** A file is being looked at. */
    data object Reading : BackupState

    /** It was, and waits for the rider's yes ([Backups.apply]) or no ([Backups.close]). */
    data class Ready(val summary: BackupSummary) : BackupState

    /** It is being put in place: [trips] of its [of] trips are seen to; [of] is 0 when that is not known. There is no stopping it. */
    data class Applying(val trips: Int = 0, val of: Int = 0) : BackupState
    data class Applied(val result: BackupResult) : BackupState
    data class Failed(val problem: BackupProblem) : BackupState
}

/**
 * The backup of the whole app, for a screen: each of these returns at once, the work goes on away from the main thread also when the screen is left, and [state] says how it is. One thing at a time: what is asked while
 * another is being done is not done, and gives false. The log has only that one began or ended, and a [BackupProblem].
 */
internal object Backups {
    private const val TAG = "backup"
    private const val FOLDER = "backup"
    private const val NAME = "backup.zip"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val told = MutableStateFlow<BackupState>(BackupState.Idle)
    private val changed = MutableStateFlow(0)
    private var job: Job? = null

    val state: StateFlow<BackupState> = told.asStateFlow()

    /** Goes up when the settings were changed by a file: a screen that has them read them again, or its next save would put back the ones of before. */
    val changes: StateFlow<Int> = changed.asStateFlow()

    /** Makes a backup at [place], the file that the rider picked. It is made here first: one that does not go to its end leaves nothing there. */
    fun export(context: Context, place: Uri): Boolean {
        val app = context.applicationContext
        return begin(BackupState.Writing()) { work ->
            var why: Throwable? = null
            val file = TripPost(File(app.cacheDir, FOLDER)).put { out ->
                runCatching { BackupAndroid.deskOf(app).write(out, { work.ensureActive() }) { told.value = BackupState.Writing(it) } }
                    .onFailure { why = it }.map { NAME }.getOrNull()
            }
            why?.let { throw if (it is CancellationException || it is BackupFailure) it else BackupFailure(BackupProblem.NOT_SAVED) }
            work.ensureActive()
            if (!TripPost.place(file, targetOf(app, place))) fail(BackupProblem.NOT_SAVED)
            BackupState.Saved
        }
    }

    /** Looks at the file [place], changing nothing: [BackupState.Ready] says what it has. */
    fun read(context: Context, place: Uri): Boolean {
        val app = context.applicationContext
        return begin(BackupState.Reading) { work ->
            BackupState.Ready(BackupAndroid.deskOf(app).take({ app.contentResolver.openInputStream(place) }) { work.ensureActive() })
        }
    }

    /** Puts in place what [read] looked at. */
    fun apply(context: Context): Boolean {
        val app = context.applicationContext
        val summary = (told.value as? BackupState.Ready)?.summary ?: return false
        return begin(BackupState.Applying(of = summary.trips)) {
            val desk = BackupAndroid.deskOf(app)
            val before = SettingsStore.open(app).load()
            desk.choose()
            follow(app, before, SettingsStore.open(app).load())
            finished(app, desk, summary.trips)
        }
    }

    /** Gives up the making or the looking; what is being put in place goes on to its end. */
    @Synchronized
    fun cancel() {
        if (told.value is BackupState.Writing || told.value is BackupState.Reading) job?.cancel()
    }

    /** The rider has seen how it ended, or does not want what was looked at: that goes from the phone. */
    fun close(context: Context) {
        val app = context.applicationContext
        val waits = told.value is BackupState.Ready
        begin(BackupState.Idle) {
            if (waits) BackupAndroid.deskOf(app).clear()
            BackupState.Idle
        }
    }

    /** At the app's start, before its settings are read: a backup that was being put in place when REau ended goes on ([BackupDesk.resume]), and one that was only looked at goes from the phone. */
    fun atStart(app: Context) {
        val cache = File(app.cacheDir, FOLDER)
        if (cache.exists()) scope.launch { runCatching { TripPost(cache).tidy() } }
        if (!BackupAndroid.folderOf(app).exists()) return
        val desk = BackupAndroid.deskOf(app)
        if (desk.resume()) begin(BackupState.Applying()) {
            // The start itself reads the settings. Which motorcycle the app is about is told again: REau may have ended before it was.
            val now = SettingsStore.open(app).load()
            BikeWatch.panelChosen(app, now.copy(tripperPod = !now.tripperPod), now)
            finished(app, desk, 0)
        }
    }

    @Synchronized
    private fun begin(first: BackupState, step: suspend (CoroutineScope) -> BackupState): Boolean {
        if (job?.isCompleted == false) return false
        told.value = first
        job = scope.launch {
            val end = runCatching { step(this) }.getOrElse { failure ->
                if (failure is CancellationException) BackupState.Idle else BackupState.Failed((failure as? BackupFailure)?.problem ?: BackupProblem.BROKEN)
            }
            RideDiagnostics.log(TAG, if (end is BackupState.Failed) "it did not go: ${end.problem}" else "ended: ${end.javaClass.simpleName}")
            told.value = end
        }
        return true
    }

    private suspend fun finished(app: Context, desk: BackupDesk, of: Int): BackupState {
        val places = SettingsStore.open(app).load().keepsParked
        val result = runCatching { desk.finish(places) { told.value = BackupState.Applying(it, of) } }.getOrElse {
            // The settings are in place, and the trips can be had from the same file again.
            desk.clear()
            BackupResult(0, 0, BackupProblem.BROKEN, remake = false)
        }
        // The list is read again, and so is the book.
        TripWatch.change(app) { true }
        BikeWatch.refresh(app)
        return BackupState.Applied(result)
    }

    /** What follows a change of the settings, as when the rider makes it on a screen; what asks him for something is the screen's. */
    private suspend fun follow(app: Context, before: REauSettings, now: REauSettings) {
        changed.update { it + 1 }
        DetailedLog.enabled = now.detailedLog
        if (now.rideLog != before.rideLog) followLog(now.rideLog)
        runCatching { RideDiagnostics.applyKeepDays(now.logKeepDays) }
        runCatching { DashWifiSuggestions.syncSoon(app) }
        runCatching { UpdateNoticeAndroid.sync(app, now.updateNotice) }
        withContext(Dispatchers.Main) { runCatching { TripWatch.follow(app, now) } }
        BikeWatch.panelChosen(app, before, now)
    }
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
