package com.reau.app.backup

import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripPost
import com.reau.app.trips.TripTarget
import java.io.InputStream
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where a backup is, for the screen. */
internal sealed interface BackupState {
    data object Idle : BackupState

    /** One is being made; so many [trips] have gone. */
    data class Writing(val trips: Int = 0) : BackupState
    data object Saved : BackupState

    /** A file is being looked at. */
    data object Reading : BackupState

    /** It was, and waits for the rider's yes ([Backups.apply]) or no ([Backups.close]). [refused]: he said yes, and it could not be done then, for this; he can say it again. */
    data class Ready(val summary: BackupSummary, val refused: BackupProblem? = null) : BackupState

    /**
     * It is being put in place: [trips] of its [of] trips are seen to; [of] is 0 when that is not known. There is no stopping it. [waits]: the settings are in place, the projection came on, and the trips that are still to
     * come wait for it to be off.
     */
    data class Applying(val trips: Int = 0, val of: Int = 0, val waits: Boolean = false) : BackupState
    data class Applied(val result: BackupResult) : BackupState
    data class Failed(val problem: BackupProblem) : BackupState
}

/** What [BackupRunner] asks of the app around it. */
internal interface BackupWorld {
    /** Where a backup is made before it goes to where the rider picked. */
    val post: TripPost

    /** It is there while one is being made. */
    val saving: BackupMark

    fun desk(): BackupDesk

    fun settings(): REauSettings

    /** What follows a change of the settings, as when the rider makes it on a screen; what asks him for something is the screen's. [before] is null at REau's start, which reads them all itself. */
    suspend fun follow(before: REauSettings?, now: REauSettings)

    /** Trips or motorcycles came. */
    suspend fun tellTrips()

    /** Until the book of the motorcycles has been read, and what an earlier version kept is given to them: only then may others come. */
    suspend fun awaitBook()

    /** Until no projection is on. */
    suspend fun awaitIdle()

    fun log(text: String)
}

/**
 * The lock between a file that changes the settings and a screen that has them read and saves them with a change of the rider's: one saved after the file's were put would put back the ones of before. [changes] goes up with
 * each file put.
 */
internal class BackupPuts {
    private val changed = MutableStateFlow(0)
    val changes: StateFlow<Int> = changed.asStateFlow()

    /** Puts the settings of the file in place; why it is not done now, when it may be later with the same file. */
    @Synchronized
    fun put(desk: BackupDesk): BackupProblem? {
        val failure = runCatching { desk.choose() }.exceptionOrNull()
        if (failure == null) changed.update { it + 1 }
        if (failure != null && (failure as? BackupFailure)?.problem != BackupProblem.PROJECTING) throw failure
        return BackupProblem.PROJECTING.takeIf { failure != null }
    }

    /** Has a screen that read the settings when [changes] was [seen] [save] them, and gives what it gives; with others put since then, nothing is saved, and it gives what [load] reads. */
    @Synchronized
    fun <T> unlessPut(seen: Int, load: () -> T, save: () -> T): T = if (changed.value == seen) save() else load()
}

/** Whose turn it is: one step of a backup at a time, on [scope], and how it is, for the screen. */
internal class BackupTurn(private val scope: CoroutineScope) {
    private val told = MutableStateFlow<BackupState>(BackupState.Idle)
    private val working = MutableStateFlow(false)
    private var running = false

    /** Nobody waits any more for what is being made or looked at. What does it asks at each step, and no job is cancelled: one cancelled before it began would say nothing of its end. */
    @Volatile private var gaveUp = false

    val state: StateFlow<BackupState> = told.asStateFlow()
    val busy: StateFlow<Boolean> = working.asStateFlow()

    /** Throws when nobody waits. */
    val goOn: () -> Unit = { if (gaveUp) throw CancellationException() }

    fun tell(now: BackupState) {
        working.value = now is BackupState.Applying && !now.waits
        told.value = now
    }

    @Synchronized
    fun cancel() {
        if (told.value is BackupState.Writing || told.value is BackupState.Reading) gaveUp = true
    }

    /** Does [step], which gives how it ended; false when another is being done. */
    @Synchronized
    fun begin(log: (String) -> Unit, first: BackupState, step: suspend () -> BackupState): Boolean {
        if (running) return false
        running = true
        gaveUp = false
        tell(first)
        scope.launch {
            val end = runCatching { step() }.getOrElse { failure ->
                val problem = (failure as? BackupFailure)?.problem ?: BackupProblem.BROKEN
                if (failure is CancellationException) BackupState.Idle else BackupState.Failed(problem)
            }
            log(if (end is BackupState.Failed) "it did not go: ${end.problem}" else "ended: ${end.javaClass.simpleName}")
            over(end)
        }
        return true
    }

    /** One looked at to its end when the rider had given it up already is not shown to him. */
    @Synchronized
    private fun over(end: BackupState) {
        running = false
        tell(if (gaveUp && end is BackupState.Ready) BackupState.Idle else end)
    }
}

/**
 * The steps of a backup, as the screen asks for them: one asked for while another is being done is not done, and gives false. It has no Android in it: that is the [BackupWorld]'s.
 */
internal class BackupRunner(private val turn: BackupTurn, private val puts: BackupPuts) {
    fun export(world: BackupWorld, there: TripTarget): Boolean = turn.begin(world::log, BackupState.Writing()) {
        world.saving.put()
        try {
            save(world, there)
        } finally {
            // Whatever came of it, and however it ended: it has the trips.
            world.post.tidy(all = true)
            world.saving.take()
        }
        BackupState.Saved
    }

    /** It is made in REau's own folder first: one that does not go to its end leaves nothing where the rider picked. */
    private fun save(world: BackupWorld, there: TripTarget) {
        val desk = world.desk()
        var why: Throwable? = null
        val file = world.post.put { out ->
            runCatching { desk.write(out, turn.goOn) { turn.tell(BackupState.Writing(it)) } }.onFailure { why = it }.map { NAME }.getOrNull()
        }
        var last: RoomyStream? = null
        val roomy = TripTarget({ there.write()?.let { out -> desk.roomy(out, turn.goOn).also { last = it } } }, there.read, there.delete)
        // With no file it takes away the empty one that Android's page made there.
        if (TripPost.place(file, roomy)) return
        turn.goOn()
        val full = last?.full == true || file == null && !desk.hasRoom
        throw why as? BackupFailure ?: BackupFailure(if (full) BackupProblem.NO_ROOM else BackupProblem.NOT_SAVED)
    }

    fun read(world: BackupWorld, open: () -> InputStream?): Boolean = turn.begin(world::log, BackupState.Reading) {
        val desk = world.desk()
        val summary = desk.take(open, turn.goOn)
        runCatching(turn.goOn).onFailure {
            desk.drop()
            throw it
        }
        BackupState.Ready(summary)
    }

    fun apply(world: BackupWorld): Boolean {
        val summary = (turn.state.value as? BackupState.Ready)?.summary ?: return false
        return turn.begin(world::log, BackupState.Applying(of = summary.trips)) {
            val before = world.settings()
            val refused = puts.put(world.desk())
            if (refused != null) return@begin BackupState.Ready(summary, refused)
            runCatching { world.follow(before, world.settings()) }
            finish(world, summary.trips)
        }
    }

    /** The settings are in place: whatever fails after that is of the trips, which can be had from the same file again, and is never said as a file that did nothing. */
    private suspend fun finish(world: BackupWorld, of: Int): BackupState = runCatching { bring(world, of) }.getOrElse {
        runCatching { world.desk().clear() }
        BackupState.Applied(LEFT)
    }

    /** Adds the trips, for as many times as the projection comes on in the middle: each waits for it to be off, and goes on from there. */
    private suspend fun bring(world: BackupWorld, of: Int): BackupState {
        world.awaitBook()
        val desk = world.desk()
        var added = 0
        var seen = 0
        while (true) {
            turn.tell(BackupState.Applying(seen, of))
            val end = runCatching {
                desk.finish(world.settings().keepsParked) {
                    seen = maxOf(seen, it)
                    turn.tell(BackupState.Applying(seen, of))
                }
            }.getOrElse {
                // The settings are in place, and the trips can be had from the same file again.
                desk.clear()
                BackupEnd(LEFT)
            }
            // The trips are here also when those who show them could not be told.
            runCatching { world.tellTrips() }
            // What came the times before is found to be here.
            val now = end.result
            if (!end.waits) return BackupState.Applied(now.copy(added = added + now.added, had = maxOf(0, now.had - added)))
            added += now.added
            turn.tell(BackupState.Applying(seen, of, waits = true))
            world.awaitIdle()
        }
    }

    /** What was looked at goes from the phone, whatever the state says of it. */
    fun close(world: BackupWorld) {
        turn.begin(world::log, BackupState.Idle) {
            world.saving.take()
            world.desk().drop()
            BackupState.Idle
        }
    }

    /** At REau's start, with what [BackupDesk.resume] [found]: the trips go on, and what was left of a backup that is not being put in place goes from the phone. One that was being made is said to have been. */
    fun start(world: BackupWorld, found: BackupStart) {
        turn.begin(world::log, if (found == BackupStart.GOES_ON) BackupState.Applying() else BackupState.Idle) {
            world.post.tidy(all = true)
            if (found == BackupStart.GOES_ON) {
                runCatching { world.follow(null, world.settings()) }
                return@begin finish(world, 0)
            }
            world.desk().drop()
            when (found) {
                BackupStart.UNDONE -> BackupState.Failed(BackupProblem.NOT_APPLIED)
                BackupStart.PARTLY -> BackupState.Applied(LEFT)
                else -> if (world.saving.isThere) BackupState.Failed(BackupProblem.NOT_ENDED) else BackupState.Idle
            }
        }
    }

    private companion object {
        const val NAME = "backup.zip"

        /** The settings came, and it is not known which of the trips did. */
        val LEFT = BackupResult(0, 0, BackupProblem.BROKEN, remake = false)
    }
}
