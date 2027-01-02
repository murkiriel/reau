package com.reau.app.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.backup.BackupProblem
import com.reau.app.backup.BackupState
import com.reau.app.backup.Backups
import com.reau.app.ui.components.goldWord

/** Whether the screen is kept on, and the rider asked to stay: with REau out of sight Android may end it in the middle. What waits for the projection to be off has nothing to be stayed for. */
internal fun backupAwake(state: BackupState): Boolean =
    state is BackupState.Writing || state == BackupState.Reading || state is BackupState.Applying && !state.waits

/** What did not go and is to be said over another screen, as a backup is made also with its page left; null with the page open ([onPage]), which says it, and with the projection [on], when it waits. */
internal fun backupMissed(state: BackupState, onPage: Boolean, on: Boolean): BackupProblem? =
    (state as? BackupState.Failed)?.problem?.takeIf { !onPage && !on && !backupTakesScreen(state) }

/** Whether [what], kept from before, was ended with REau: it is not about to begin ([waits]), nothing is being done now, and nothing else says it, as the mark of a backup being made does ([marked]). */
internal fun backupIsCut(what: BackupAsk?, waits: Boolean, state: BackupState, marked: Boolean): Boolean =
    what != null && !waits && state == BackupState.Idle && !(what == BackupAsk.SAVE && marked)

/** Says what did not go. What is under it stays as it was, with what the rider was doing there. */
@Composable
internal fun BackupMissed(onPage: Boolean, on: Boolean) {
    val context = LocalContext.current
    val now = Backups.state.collectAsStateWithLifecycle()
    val problem by remember(onPage, on) { derivedStateOf { backupMissed(now.value, onPage, on) } }
    problem?.let { BackupMissedDialog(it) { Backups.close(context) } }
}

@Composable
internal fun BackupMissedDialog(problem: BackupProblem, onClose: () -> Unit) = DialogTheme {
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.countsAsTouch().testTag("backup_missed"),
        title = { Text("${stringResource(R.string.backup_title)}: ${stringResource(R.string.backup_failed)}", style = MaterialTheme.typography.titleLarge) },
        text = { Text(stringResource(backupProblemText(problem)), Modifier.testTag("backup_missed_text")) },
        confirmButton = { TextButton(onClose, Modifier.testTag("backup_missed_ok")) { Text(stringResource(android.R.string.ok), color = goldWord()) } },
    )
}
