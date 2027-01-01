package com.reau.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripDays
import com.reau.app.trips.TripEdit
import com.reau.app.trips.TripEditor
import com.reau.app.trips.TripEntry
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.theme.REauSpace

/**
 * The trip made one with the one right before it or right after it, and one that was made of others separated again; [onEdit] comes only from a question's own button. When any of it has to wait for the trip that the
 * recorder may still write to, be it this one or the one beside it, that is said.
 */
@Composable
internal fun TripEditGroup(ui: TripUi, onEdit: (TripEdit) -> Unit) {
    val rows = buildList<@Composable () -> Unit> {
        val id = ui.trip.id
        val parts = ui.parts
        if (parts.size > 1 && !ui.held) {
            if (parts.size == 2) {
                add { SplitRow(R.string.trip_split_all, "trip_split_all", parts, ui) { onEdit(TripEdit.Separate(id, fromStart = true)) } }
            } else {
                val rest = TripEdit.Separate(id, fromStart = true, stays = parts[1].id)
                if (ui.splits.first) add { SplitRow(R.string.trip_split_first, "trip_split_first", parts.take(1), ui) { onEdit(rest) } }
                val allButLast = TripEdit.Separate(id, fromStart = false)
                if (ui.splits.last) add { SplitRow(R.string.trip_split_last, "trip_split_last", parts.takeLast(1), ui) { onEdit(allButLast) } }
            }
        }
        ui.beside.before?.let { add { JoinRow(R.string.trip_join_before, "trip_join_before", it, ui) { onEdit(TripEdit.Join(it.id, id)) } } }
        ui.beside.after?.let { add { JoinRow(R.string.trip_join_after, "trip_join_after", it, ui) { onEdit(TripEdit.Join(id, it.id)) } } }
        if (parts.size > 1 && ui.held || ui.beside.waits) add { Said(R.string.trip_edit_later, "trip_edit_later") }
    }
    if (rows.isNotEmpty()) SettingsGroup(null, null, rows, tag = "trip_edit")
}

/** Separates the trip: under its name, the day, the hours and the distance of each of the [shown] ones, those that come out of it. */
@Composable
private fun SplitRow(@StringRes title: Int, tag: String, shown: List<TripEntry>, ui: TripUi, onSplit: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val said = shown.map { part ->
        val day = tripDay(TripDays.dayOf(part.id, part.startOffsetMin), ui.today)
        "$day · ${tripHours(part, current = false)} · ${ui.numbers.distance(part.totals.meters.toLong())}"
    }
    NavRow(stringResource(title), { asking = true }, tag, said.joinToString("\n"))
    if (asking) Asking(R.string.trip_split_ask, stringResource(R.string.trip_split_text), R.string.trip_split_do, { asking = false }, onSplit)
}

/**
 * The [other] trip is told by its name, by its day when it is not the same, and by its hours. Joined, where one ended and the other started is no longer an end of a trip, which is what sharing hides
 * ([com.reau.app.trips.TripHiding]): the question says that it may be seen, should it be a home.
 */
@Composable
private fun JoinRow(@StringRes title: Int, tag: String, other: TripEntry, ui: TripUi, onJoin: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val (its, ours) = listOf(other, ui.trip).map { TripDays.dayOf(it.id, it.startOffsetMin) }
    val day = if (its == ours) "" else tripDay(its, ui.today)
    val said = listOf(other.note.name, day, tripHours(other, current = false), ui.numbers.distance(other.totals.meters.toLong()))
    NavRow(stringResource(title), { asking = true }, tag, said.filter { it.isNotEmpty() }.joinToString(" · "))
    if (!asking) return
    val betweenMs = if (other.id < ui.trip.id) ui.trip.id - other.endMs else other.id - ui.trip.endMs
    val text = "${stringResource(R.string.trip_join_text, tripTime(betweenMs))}\n\n${stringResource(R.string.trip_join_home)}"
    Asking(R.string.trip_join_ask, text, R.string.trip_join_do, { asking = false }, onJoin)
}

/** The question before a join or a separation. Whatever the answer, it goes. */
@Composable
private fun Asking(@StringRes question: Int, text: String, @StringRes yes: Int, onClose: () -> Unit, onYes: () -> Unit) {
    TripAsking(question, text, onClose) {
        Button({ onClose(); onYes() }, Modifier.heightIn(min = REauSpace.touch).testTag("trip_edit_confirm"), shape = MaterialTheme.shapes.small) {
            Text(stringResource(yes))
        }
    }
}

/** What is asked before something is done with the trips' files: the buttons of its [answers] have "Cancelar" beside them. */
@Composable
internal fun TripAsking(@StringRes title: Int, text: String, onClose: () -> Unit, answers: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.countsAsTouch(),
        title = { Text(stringResource(title), style = MaterialTheme.typography.titleLarge) },
        text = { Text(text, Modifier.verticalScroll(rememberScrollState()).testTag("trip_ask_text")) },
        confirmButton = answers,
        dismissButton = {
            TextButton(onClose, Modifier.heightIn(min = REauSpace.touch).testTag("trip_ask_cancel")) {
                Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(24.dp),
    )
}
