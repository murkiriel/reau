package com.reau.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reau.app.R
import com.reau.app.backup.BackupResult
import com.reau.app.backup.BackupState
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.GoldBigButton
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.SupportButton
import com.reau.app.ui.components.hairline
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The page "Backup", drawn from [ui] alone: all of REau goes to a file, and comes back from one in two steps, the second one only after the rider has seen what the file has. */
@Composable
internal fun BackupScreen(ui: BackupUi, actions: BackupActions) {
    AppTheme {
        Column(if (backupAwake(ui.state)) Modifier.fillMaxSize().keepScreenOn() else Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.backup_title), actions.onBack.takeIf { backupBack(ui.state) != BackupBack.STAY }, titleTag = "backup_title")
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                // As high as the screen at least, so that the last line is at its foot.
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).navigationBarsPadding().padding(16.dp)
                        .testTag("backup_page"),
                    Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
                        BackupCard(ui)
                        Under(ui, actions)
                    }
                    if (ui.state == BackupState.Idle) Foot()
                }
            }
        }
    }
}

@Composable
private fun Foot() = Text(
    stringResource(R.string.backup_no_secrets), Modifier.fillMaxWidth().padding(top = 24.dp).testTag("backup_no_secrets"), textAlign = TextAlign.Center,
    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** The drawing, how it is, and the numbers or how far it has gone. */
@Composable
private fun BackupCard(ui: BackupUi) {
    val shape = MaterialTheme.shapes.large
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, shape).border(1.dp, hairline(0.3f), shape).padding(16.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
    ) {
        BackupDrawing(Modifier.padding(top = 4.dp))
        // Said by a screen reader each time that it changes, and how many trips have gone is not.
        Text(
            stringResource(backupHead(ui.state)), Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }.testTag("backup_head"),
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp), textAlign = TextAlign.Center,
        )
        when (ui.state) {
            BackupState.Idle, is BackupState.Ready -> BackupNumbers(backupNumbers(ui))
            is BackupState.Writing, BackupState.Reading, is BackupState.Applying -> BackupProgress(ui)
            else -> Unit
        }
    }
}

/** What is under the card: what can be done now, and what is to be known before it. */
@Composable
private fun Under(ui: BackupUi, actions: BackupActions) {
    if (backupAwake(ui.state)) BackupNote(stringResource(R.string.backup_stay), "backup_stay")
    when (val state = ui.state) {
        BackupState.Idle -> {
            if (ui.cut != null && !ui.on) BackupNote(stringResource(backupCutText(ui.cut)), "backup_cut")
            if (ui.on) OffFirst()
            BackupTiles(backupTiles(actions.onSave, actions.onBring), enabled = !ui.on)
            BackupNote(stringResource(R.string.backup_keep_safe), "backup_keep_safe")
        }
        is BackupState.Writing, BackupState.Reading -> Quiet(stringResource(R.string.action_cancel), "backup_cancel", actions.onCancel)
        BackupState.Saved -> {
            BackupNote(stringResource(R.string.backup_keep_safe), "backup_keep_safe")
            Done(actions)
        }
        is BackupState.Ready -> Found(state, ui.on, actions)
        is BackupState.Applying -> BackupNote(stringResource(if (state.waits) R.string.backup_waits else R.string.backup_applying_sub), "backup_wait")
        is BackupState.Applied -> Came(state.result, ui.asks, actions)
        is BackupState.Failed -> {
            BackupNote(stringResource(backupProblemText(state.problem)), "backup_problem")
            Done(actions)
        }
    }
}

@Composable
private fun OffFirst() = BackupNote(stringResource(R.string.backup_off_first), "backup_off_first", Modifier.semantics { liveRegion = LiveRegionMode.Polite })

/** What the file has and what it changes, before anything is changed. */
@Composable
private fun Found(ready: BackupState.Ready, on: Boolean, actions: BackupActions) {
    val summary = ready.summary
    val locale = displayLocale()
    BackupSaid(backupMade(summary) { dayMonthYear(it, locale) }, "backup_made")
    BackupNote(stringResource(R.string.backup_changes), "backup_changes")
    if (summary.turnsTripsOn) BackupNote(stringResource(R.string.backup_trips_on), "backup_trips_on")
    val left = summary.pictures.left
    if (left > 0) BackupNote(pluralStringResource(R.plurals.backup_photos_left, left, left), "backup_photos_left")
    if (on) OffFirst() else if (ready.refused != null) BackupNote(stringResource(backupProblemText(ready.refused)), "backup_refused")
    GoldBigButton(
        R.drawable.ic_ms_download, stringResource(R.string.backup_bring), actions.onYes, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("backup_yes"),
        enabled = !on, iconSize = 26.dp, textSize = 18.sp, lineHeight = 22.sp,
    )
    Quiet(stringResource(R.string.action_cancel), "backup_no", actions.onClose)
}

/** What came of it; and, when the settings that came need it, the way to allow what they need. */
@Composable
private fun Came(result: BackupResult, asks: Boolean, actions: BackupActions) {
    backupCame(result)?.let { (added, had) ->
        val said = listOfNotNull(
            added?.let { pluralStringResource(R.plurals.backup_added, it, it) },
            had?.let { pluralStringResource(R.plurals.backup_had, it, it) },
        )
        BackupSaid(said.joinToString(" "), "backup_came")
    }
    result.tripsLeft?.let { BackupNote(stringResource(R.string.backup_part) + " " + stringResource(backupPartText(it)), "backup_part") }
    if (asks) {
        BackupNote(stringResource(R.string.backup_permissions), "backup_permissions")
        Quiet(stringResource(R.string.backup_allow), "backup_allow", actions.onAllow)
    }
    Done(actions)
}

@Composable
private fun Quiet(label: String, tag: String, onClick: () -> Unit) = SupportButton(CardAction(label, tag, onClick), Modifier.fillMaxWidth())

@Composable
private fun Done(actions: BackupActions) = Quiet(stringResource(android.R.string.ok), "backup_ok", actions.onClose)

/** The day with its year, and the time, in the order that [locale] writes them. */
private fun dayMonthYear(ms: Long, locale: Locale): String =
    SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "ddMMyyyyHHmm"), locale).format(Date(ms))
