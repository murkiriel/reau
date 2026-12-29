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
import com.reau.app.ui.components.ButtonRow
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.theme.REauSpace

/**
 * The trip cut in two at the moment where its replay ([ride], [player]) stands, and made one with the one right before it or right after it; [onEdit] comes only from a question's own button. When any of it has to wait for
 * the trip that the recorder may still write to, be it this one or the one beside it, that is said.
 */
@Composable
internal fun TripEditGroup(ui: TripUi, ride: TripRide, player: TripPlayer, onEdit: (TripEdit) -> Unit) {
    val canCut = remember(ride) { TripEditor.canCut(ride.points) }
    val rows = buildList<@Composable () -> Unit> {
        val id = ui.trip.id
        if (canCut && !ui.held) add { CutRow(ui, ride, player) { onEdit(TripEdit.Cut(id, it)) } }
        ui.beside.before?.let { add { JoinRow(R.string.trip_join_before, "trip_join_before", it, ui) { onEdit(TripEdit.Join(it.id, id)) } } }
        ui.beside.after?.let { add { JoinRow(R.string.trip_join_after, "trip_join_after", it, ui) { onEdit(TripEdit.Join(id, it.id)) } } }
        if (canCut && ui.held || ui.beside.waits) add { Said(R.string.trip_edit_later, "trip_edit_later") }
    }
    if (rows.isNotEmpty()) SettingsGroup(null, null, rows, tag = "trip_edit")
}

/** Where the replay stands it is cut, if that leaves a trip on each side; if not, the row says what to do first. */
@Composable
private fun CutRow(ui: TripUi, ride: TripRide, player: TripPlayer, onCut: (Int) -> Unit) {
    var asking by rememberSaveable { mutableStateOf<Int?>(null) }
    val title = stringResource(R.string.trip_cut)
    fun ask() {
        player.pause()
        asking = player.saidMs.takeIf { TripEditor.canCut(ride.points, it) }
    }
    if (TripEditor.canCut(ride.points, player.saidMs)) {
        NavRow(title, ::ask, "trip_cut", stringResource(R.string.trip_cut_at, placeOf(ui, ride, player.saidMs)))
    } else {
        ButtonRow(title, stringResource(R.string.trip_cut_where), "trip_cut_where", null)
    }
    val at = asking ?: return
    val text = "${placeOf(ui, ride, at)}\n\n${stringResource(R.string.trip_cut_text)}"
    Asking(R.string.trip_cut_ask, text, R.string.trip_cut_do, { asking = null }) { onCut(at) }
}

/** The hour and the distance of the trip [atMs] after its start: "16:32:10 · 12,3 km". */
@Composable
private fun placeOf(ui: TripUi, ride: TripRide, atMs: Int): String =
    "${tripSecond(ui.trip.id + atMs, ride.offsetAt(atMs) ?: ui.trip.startOffsetMin)} · ${ui.numbers.distance(ride.replay.at(atMs).meters.toLong())}"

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

/** The question before a cut or a join. Whatever the answer, it goes. */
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
