package com.reau.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.ui.components.ActionsRow
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.color
import com.reau.app.ui.theme.REauSpace

/** The words of an erasing: the button, the question, and what goes away. */
internal enum class TripErasing(@param:StringRes val label: Int, @param:StringRes val question: Int, @param:StringRes val text: Int, val tag: String) {
    ONE(R.string.trip_erase, R.string.trip_erase_ask, R.string.trip_erase_text, "trip_erase"),
    ALL(R.string.trips_erase, R.string.trips_erase_ask, R.string.trips_erase_text, "trips_erase"),
}

/** The button of [erasing]. There is no way back from it, so it asks first: [onErase] comes only from the question's own button. */
@Composable
internal fun TripEraseRow(erasing: TripErasing, enabled: Boolean = true, onErase: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val button = RowAction(stringResource(erasing.label), erasing.tag, R.drawable.ic_ms_delete, danger = true, enabled = enabled) { asking = true }
    ActionsRow(null, listOf(button))
    if (asking) {
        EraseDialog(erasing, onCancel = { asking = false }) {
            asking = false
            onErase()
        }
    }
}

@Composable
internal fun EraseDialog(erasing: TripErasing, onCancel: () -> Unit, onErase: () -> Unit) =
    EraseDialog(stringResource(erasing.question), stringResource(erasing.text), onCancel, onErase)

/** The question before an erasing, said in [question] and [words]. */
@Composable
internal fun EraseDialog(question: String, words: String, onCancel: () -> Unit, onErase: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.countsAsTouch(),
        icon = { MsIcon(R.drawable.ic_ms_delete, 28.dp, StatusKind.CONNECTING.color()) },
        title = { Text(question, style = MaterialTheme.typography.titleLarge) },
        text = { Text(words, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            OutlinedButton(
                onErase, Modifier.heightIn(min = REauSpace.touch).testTag("erase_confirm"), shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, colors.error), colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
            ) { Text(stringResource(R.string.action_delete)) }
        },
        dismissButton = {
            TextButton(onCancel, Modifier.heightIn(min = REauSpace.touch).testTag("erase_cancel")) {
                Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant)
            }
        },
        containerColor = colors.surfaceContainer,
        shape = RoundedCornerShape(24.dp),
    )
}
