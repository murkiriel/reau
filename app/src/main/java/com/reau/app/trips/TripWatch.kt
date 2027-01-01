package com.reau.app.trips

import android.content.Context
import android.os.Process
import android.os.SystemClock
import com.reau.app.data.AppFolders
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.service.ProjectionService
import com.reau.app.settings.PanelChoice
import com.reau.app.settings.ParkedShareBook
import com.reau.app.settings.PanelType
import com.reau.app.settings.REauSettings
import com.reau.app.util.MonotonicClock
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One recording, from Ligar to Desligar. */
internal interface TripRun {
    /** When the bike was last seen covering ground, in milliseconds since the phone started; null when it was not. */
    val movedMs: Long?

    /** The projection, the settings or the phone may have changed. */
    fun look()

    /** Erases the trip [id], or all of them (null), and comes back when it is done: whether all that was to go is gone, or null when this recording was over already and erased nothing. */
    fun erase(id: Long?): Boolean?

    /** The same for the trips [ids] and then what is [after] them, in one turn and told as one change. */
    fun erase(ids: List<Long>, after: (TripStore) -> Boolean): Boolean?

    /** Marks where the bike is now ([TripRecorder.mark]). */
    fun mark(): TripMarking

    /** Closes the trip and lets go of the GPS; when it returns the files are free for the next recording. */
    fun end()
}

/**
 * Has one recording open while REau projects with the trips wanted, and none otherwise: with the switch off nobody looks at the projection, and there is no thread, no GPS and no file. Each Ligar
 * ([startedAt]) is another recording, also when the Desligar before it went unseen.
 */
internal class TripRuns(
    private val projection: Flow<Projection>,
    private val startedAt: Flow<Long?>,
    private val scope: CoroutineScope,
    private val open: () -> TripRun,
) {
    /** The recording under way. */
    @Volatile var run: TripRun? = null
        private set
    private var wanted = false
    private var watching: Job? = null

    /** The settings are now [settings]. On the main thread. */
    fun follow(settings: REauSettings) {
        val want = settings.recordsTrips
        if (want == wanted) {
            run?.look()
            return
        }
        wanted = want
        val before = watching
        watching = scope.launch {
            before?.cancelAndJoin()
            if (want) watch()
        }
    }

    private suspend fun watch() {
        var since: Long? = null
        try {
            combine(projection, startedAt) { state, at -> at.takeIf { state.phase == Phase.RUNNING } }.collect { at ->
                if (at == since) {
                    run?.look()
                } else {
                    since = at
                    run?.end()
                    // Whatever keeps it from opening is a trip lost, never the projection.
                    run = if (at == null) null else runCatching(open).getOrNull()
                }
            }
        } finally {
            run?.end()
            run = null
        }
    }
}

/** Whether there is a trip kept on this phone, by the names of the files alone: no file is read, and none of the trips is made ready. */
internal fun tripsKeptOn(context: Context): Boolean =
    File(context.noBackupFilesDir, TripWatch.FOLDER).list().orEmpty().any { it.endsWith(TripStore.EXTENSION_OF_TRIP) }

/** Once in the life of the install ([shareOutParked]); what goes wrong leaves it for the next start. */
internal fun shareOutPlace(app: Context, now: REauSettings) = runCatching {
    val book = ParkedShareBook.open(app)
    TripWatch.store(app).shareOutParked(PanelChoice.inUse(now) == PanelType.POD, book.done, book::mark)
}

/**
 * The trip history beside the projection. It reads what REau publishes for its own screens ([ProjectionService.projection]) and asks nothing of the service, the dash's link or the video; what it does is on a
 * thread of its own, of low priority, that lives as long as a recording. The trips are in a folder of the app's own that Android takes to no backup and to no other phone.
 */
internal object TripWatch {
    private const val TAG = "trips"
    const val FOLDER = "trips"
    private val told = MutableStateFlow(TripStatus())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile var runs: TripRuns? = null
        private set
    @Volatile private var kept: TripStore? = null

    /** What the page and its shortcut say. */
    val status: StateFlow<TripStatus> = told.asStateFlow()

    @Volatile private var settings = REauSettings()

    /** The settings are now [now]: at the app's start and at each change of them. On the main thread. */
    fun follow(context: Context, now: REauSettings) {
        // At the first news of the settings too: REau may have ended between the switch turned off and the place erased.
        val was = settings.keepsParked || runs == null
        settings = now
        val app = context.applicationContext
        // Before anything writes a place: the one kept by an earlier version goes to the panel that is chosen now.
        if (runs == null) shareOutPlace(app, now)
        // Once, at the first news of the settings: the choice of an earlier version goes, whether the trips are on or not.
        if (runs == null) scope.launch(Dispatchers.IO) { runCatching { TripChoices(File(app.noBackupFilesDir, FOLDER)).dropRetired() } }
        val all = runs ?: TripRuns(ProjectionService.projection, ProjectionService.startedAt, scope) { open(app) }
        runs = all
        all.follow(now)
        // With the trips off, or "Onde estacionei" off, REau no longer knows where the bike is, also when nothing was being recorded.
        if (was && !now.keepsParked) scope.launch { change(app) { it.forgetParked() } }
    }

    /**
     * When the bike was last seen covering ground, on [MonotonicClock], for a ride whose Pod is on its clock or gone ([com.reau.app.service.PodAway.stopSignMs]); null when it was not, and always with the trips not recorded. By its age,
     * since the two clocks are not the same.
     */
    fun movedMs(): Long? = runs?.run?.movedMs?.let { MonotonicClock.nowMs() - (SystemClock.elapsedRealtime() - it) }

    /** The permission, the phone's Location or its room may have changed outside of REau, and the page is on show. A phone that does not answer leaves it saying what it said. */
    suspend fun look(context: Context) = withContext(Dispatchers.IO) {
        runCatching { runs?.run?.look() ?: seeOff(context) }
        Unit
    }

    private fun seeOff(context: Context) {
        val room = TripRoom.isEnough(AndroidTripPhone.freeBytesOf(context), recording = true)
        val facts = AndroidTripPhone.factsOf(context, settings).copy(room = room)
        told.update { it.seenOff(facts) }
    }

    /**
     * The rider erases the trip [id], or all of them (null), the one being recorded too, and that is done even when the page is left at once. While REau records, the files are the recorder's, and it is the one to do
     * it. What was being handed to another app ([TripPost]) goes with it. True when all that was to go is gone.
     */
    suspend fun erase(context: Context, id: Long?): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        val gone = runs?.run?.erase(id) ?: eraseOff(store(context), id)
        TripPost.of(context).tidy(all = true) && gone
    }

    /**
     * Does [step] to the trips' files, as the rider asked, and has the list read again; what is being recorded is not for it. Whole, even when the page that asked is left at once. False when it did not go: what went
     * wrong is said nowhere, since the name of a file may be in it.
     */
    suspend fun change(context: Context, step: (TripStore) -> Boolean): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        val done = runCatching { step(store(context)) }.getOrDefault(false)
        told.update { it.copy(changes = it.changes + 1) }
        done
    }

    private fun eraseOff(store: TripStore, id: Long?): Boolean {
        val gone = store.eraseAsked(id)
        told.update { it.copy(changes = it.changes + 1) }
        return gone
    }

    /** The trips kept on this phone. One for the whole app, also when two threads ask at once: it remembers what it has read, and whoever changes the trips holds it. The first time it is asked for, what was left of those handed to other apps ([TripPost]) is taken away. */
    @Synchronized
    fun store(context: Context): TripStore = kept ?: TripStore(File(context.noBackupFilesDir, FOLDER), offsetMin = AndroidTripPhone::offsetOf).also {
        // A phone that gives no book leaves the places as they are, one for each panel.
        it.book = runCatching { com.reau.app.bikes.BikeBook.open(context) }.getOrNull()
        kept = it
        TripPost.tidyLater(context, afterMs = 0)
    }

    /** What the ride log has of [trip]; null when its file cannot be read. At the lowest pace, since REau may be projecting, and no further once nobody waits for it. Whatever goes wrong with the log is a log not found. */
    suspend fun logOf(context: Context, trip: TripEntry): TripLog? = withContext(Dispatchers.IO) {
        val reading = store(context).read(trip.id) ?: return@withContext null
        val before = Process.getThreadPriority(Process.myTid())
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        try {
            runCatching { TripLogs(AppFolders.diag(context)).of(trip, reading) { isActive } }.getOrDefault(TripLog())
        } finally {
            Process.setThreadPriority(before)
        }
    }

    /** Opens one recording: the readings of the GPS go from the phone to the recorder on the thread that does all the rest of it. */
    private fun open(context: Context): TripRun {
        val turns = HandlerTurns()
        lateinit var recorder: TripRecorder
        val phone = AndroidTripPhone(context, turns.looper, { settings }) { recorder.take(it) }
        recorder = TripRecorder(store(context), phone, told) { RideDiagnostics.log(TAG, it) }
        return TripThread(turns, recorder)
    }
}
