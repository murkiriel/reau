package com.reau.app.ui

import androidx.annotation.StringRes
import com.reau.app.R
import com.reau.app.backup.BackupCounts
import com.reau.app.backup.BackupProblem
import com.reau.app.backup.BackupResult
import com.reau.app.backup.BackupState
import com.reau.app.backup.BackupSummary

// What the page "Backup" says and does for each state of a backup, with nothing drawn.

/** What the rider asks for on the page. */
internal enum class BackupAsk { SAVE, BRING }

/**
 * What the page shows: how the backup is ([state]), what this phone has ([here], null while it is being counted), whether the projection is [on], what was being done when REau ended ([cut]), and whether the settings that
 * came need a permission that is lacking ([asks]).
 */
internal data class BackupUi(
    val state: BackupState = BackupState.Idle, val here: BackupCounts? = null, val on: Boolean = false, val cut: BackupAsk? = null, val asks: Boolean = false,
) {
    /** No trip has gone yet: which motorcycles there are is being worked out, for some seconds, and "0 of 48" would look stopped. */
    val prepares: Boolean get() = when (state) {
        is BackupState.Writing -> state.trips == 0
        is BackupState.Applying -> state.trips == 0 && !state.waits
        else -> false
    }
}

@Suppress("LongParameterList") // one for each thing that the page does
internal class BackupActions(
    val onBack: () -> Unit = {}, val onSave: () -> Unit = {}, val onBring: () -> Unit = {}, val onYes: () -> Unit = {}, val onCancel: () -> Unit = {},
    val onClose: () -> Unit = {}, val onAllow: () -> Unit = {},
)

/** What going back does. */
internal enum class BackupBack { LEAVE, CANCEL, CLOSE, STAY }

internal fun backupBack(state: BackupState): BackupBack = when (state) {
    // A backup being made goes on with the page left.
    BackupState.Idle, is BackupState.Writing -> BackupBack.LEAVE
    BackupState.Reading -> BackupBack.CANCEL
    // There is no stopping it; what waits for the projection to be off waits with the page left too.
    is BackupState.Applying -> if (state.waits) BackupBack.LEAVE else BackupBack.STAY
    is BackupState.Ready, BackupState.Saved, is BackupState.Applied, is BackupState.Failed -> BackupBack.CLOSE
}

/**
 * Whether the backup has the whole screen, whichever was open: while a file is being put in place nothing else of REau is to be touched, and what came of it is said also to who comes back after REau ended in the middle
 * ([BackupProblem.NOT_APPLIED] is of then too).
 */
internal fun backupTakesScreen(state: BackupState): Boolean = when (state) {
    is BackupState.Applying -> !state.waits
    is BackupState.Applied -> true
    is BackupState.Failed -> state.problem == BackupProblem.NOT_APPLIED
    else -> false
}

@StringRes
internal fun backupHead(state: BackupState): Int = when (state) {
    BackupState.Idle -> R.string.backup_head
    is BackupState.Writing -> R.string.backup_writing
    BackupState.Saved -> R.string.backup_saved
    BackupState.Reading -> R.string.backup_reading
    is BackupState.Ready -> R.string.backup_found
    is BackupState.Applying -> R.string.backup_applying
    is BackupState.Applied -> if (state.result.tripsLeft == null) R.string.backup_applied else R.string.backup_applied_part
    is BackupState.Failed -> R.string.backup_failed
}

/** Why it did not go, and what to do. */
@StringRes
internal fun backupProblemText(problem: BackupProblem): Int = when (problem) {
    BackupProblem.PROJECTING -> R.string.backup_projecting
    BackupProblem.NO_ROOM -> R.string.backup_no_room
    BackupProblem.NOT_SAVED -> R.string.backup_not_saved
    BackupProblem.NOT_OPENED -> R.string.backup_not_opened
    BackupProblem.NOT_A_BACKUP -> R.string.backup_not_backup
    BackupProblem.NEWER -> R.string.backup_newer
    BackupProblem.BROKEN -> R.string.backup_broken
    BackupProblem.TOO_MUCH -> R.string.backup_too_much
    BackupProblem.NOT_APPLIED -> R.string.backup_not_applied
    BackupProblem.NOT_ENDED -> R.string.backup_cut_save
}

/** What to do about the trips that did not come, with the settings in place. */
@StringRes
internal fun backupPartText(why: BackupProblem): Int = when (why) {
    BackupProblem.NO_ROOM -> R.string.backup_part_room
    BackupProblem.TOO_MUCH -> R.string.backup_part_limit
    BackupProblem.NEWER -> R.string.backup_part_newer
    else -> R.string.backup_part_again
}

/** What was cut short, when REau ended with it and there is nothing of it now. */
@StringRes
internal fun backupCutText(cut: BackupAsk): Int = if (cut == BackupAsk.SAVE) R.string.backup_cut_save else R.string.backup_cut_read

/** The three numbers of the card: what this phone has, or what the file has. */
internal fun backupNumbers(ui: BackupUi): BackupCounts? = when (val state = ui.state) {
    BackupState.Idle -> ui.here
    is BackupState.Ready -> BackupCounts(state.summary)
    else -> null
}

/** How many trips are gone through, of how many; null with nothing to count by, or with none gone yet. */
internal fun backupProgress(ui: BackupUi): Pair<Int, Int>? = when (val state = ui.state) {
    is BackupState.Writing -> ui.here?.trips?.let { state.trips to it }
    is BackupState.Applying -> state.trips to state.of
    else -> null
}?.takeIf { it.second > 0 && !ui.prepares }?.let { (done, of) -> done.coerceIn(0, of) to of }

/** How many trips came, and how many were here, each null with none; all of it null where nothing is to be said: after REau ended in the middle it is not known. */
internal fun backupCame(result: BackupResult): Pair<Int?, Int?>? =
    (result.added.takeIf { it > 0 } to result.had.takeIf { it > 0 }).takeIf { it != null to null }

/** Which REau made the file, and when ([said]) if it says. */
internal fun backupMade(summary: BackupSummary, said: (Long) -> String): String {
    val app = listOf(if (summary.dev) "REau Dev" else "REau", summary.app).filter { it.isNotBlank() }.joinToString(" ")
    return listOfNotNull(app, summary.madeAtMs.takeIf { it > 0 }?.let(said)).joinToString(" · ")
}
