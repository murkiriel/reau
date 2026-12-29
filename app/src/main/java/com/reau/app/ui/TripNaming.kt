package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.reau.app.R
import com.reau.app.trips.TripNote
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.SwitchRow
import com.reau.app.ui.theme.REauSpace

/** The row with the [note] of a trip, which opens it and the name to be written; [onNote] is given what was typed, as it is kept. */
@Composable
internal fun TripNamingRow(note: TripNote, onNote: (TripNote) -> Unit) {
    var writing by rememberSaveable { mutableStateOf(false) }
    val said = note.text.ifEmpty { stringResource(R.string.trip_naming_sub) }
    NavRow(stringResource(R.string.trip_naming), { writing = true }, "trip_naming", sub = said)
    if (writing) {
        NamingDialog(note, onCancel = { writing = false }) {
            writing = false
            onNote(it)
        }
    }
}

/**
 * The switch that puts the trip on the main screen ([chosen]: it is there), one trip at a time. A trip with no name is asked for one first, in the dialog of its name and note: cancelled, or left empty, it is not
 * put there. [onNamed] is given what was typed then.
 */
@Composable
internal fun TripHomeRow(note: TripNote, chosen: Boolean, onChoose: (Boolean) -> Unit, onNamed: (TripNote) -> Unit) {
    var naming by rememberSaveable { mutableStateOf(false) }
    SwitchRow(
        stringResource(R.string.trip_home), chosen, { on -> if (on && note.name.isEmpty()) naming = true else onChoose(on) }, "trip_home",
        sub = stringResource(R.string.trip_home_sub),
    )
    if (naming) {
        NamingDialog(note, onCancel = { naming = false }) {
            naming = false
            onNamed(it)
        }
    }
}

/** A tap beside it does not close it, since what was typed would go with it. */
@Composable
private fun NamingDialog(note: TripNote, onCancel: () -> Unit, onSave: (TripNote) -> Unit) {
    var name by rememberSaveable { mutableStateOf(note.name) }
    var text by rememberSaveable { mutableStateOf(note.text) }
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.countsAsTouch(),
        title = { Text(stringResource(R.string.trip_naming), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    name, { name = TripNote.typed(name, it, note.nameMost) }, Modifier.fillMaxWidth().testTag("trip_name_field"), singleLine = true,
                    label = { Text(stringResource(R.string.trip_name)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    text, { text = TripNote.typed(text, it, note.textMost) }, Modifier.fillMaxWidth().testTag("trip_text_field"), minLines = 3, maxLines = 6,
                    label = { Text(stringResource(R.string.trip_text)) }, supportingText = { Text(stringResource(R.string.trip_naming_sub)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
        },
        confirmButton = {
            Button(
                { onSave(TripNote.of(name, text)) }, Modifier.heightIn(min = REauSpace.touch).testTag("trip_naming_save"), shape = MaterialTheme.shapes.small,
            ) { Text(stringResource(R.string.wallpaper_save)) }
        },
        dismissButton = {
            TextButton(onCancel, Modifier.heightIn(min = REauSpace.touch).testTag("trip_naming_cancel")) {
                Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(24.dp),
        properties = DialogProperties(dismissOnClickOutside = false),
    )
}
