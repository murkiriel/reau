package com.reau.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.reau.app.R
import com.reau.app.trips.TripNote
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.theme.REauSpace

/**
 * The row at the top of a trip's page, with its name in large letters and its note under it, or with what it is for when it has no name: REau makes none up. It opens the two to be written; [onNote] is given what was
 * typed, as it is kept.
 */
@Composable
internal fun TripNamingRow(note: TripNote, onNote: (TripNote) -> Unit) {
    var writing by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { writing = true }.padding(horizontal = 16.dp, vertical = 14.dp).testTag("trip_naming"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            if (note.name.isEmpty()) {
                Text(stringResource(R.string.trip_naming), style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            } else {
                val top = Modifier.semantics { heading() }.testTag("trip_page_name")
                Text(note.name, top, style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
            }
            val said = note.text.ifEmpty { if (note.name.isEmpty()) stringResource(R.string.trip_naming_sub) else "" }
            if (said.isNotEmpty()) {
                val lines = if (note.text.isEmpty()) Int.MAX_VALUE else NOTE_LINES
                Text(said, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = lines, overflow = TextOverflow.Ellipsis)
            }
        }
        MsIcon(R.drawable.ic_ms_chevron_right, 24.dp, colors.onSurfaceVariant)
    }
    if (writing) {
        NamingDialog(note, onCancel = { writing = false }) {
            writing = false
            onNote(it)
        }
    }
}

private const val NOTE_LINES = 2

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
