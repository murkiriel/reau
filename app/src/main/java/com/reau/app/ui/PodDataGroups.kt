package com.reau.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.reau.app.pod.PodBackRow
import com.reau.app.pod.PodFacts
import com.reau.app.ui.components.ActionsRow
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.ValueRow
import com.reau.app.ui.theme.REauSpace

/**
 * "Dados da moto" in the Tripper Pod mode, in place of the dash's groups: the version and the serial number the pod said (what it did not say is "Ainda não disse"), and "Esquecer o Pod" with
 * its confirmation (not under another motorcycle's data, [canForget]). Between them the row that lets Android bring REau back to the front by itself ([back], from [PodBackRow]: hidden where the phone cannot). The serial is not in a log, in the shared records or in the saved state of the screen ([facts] is read as it comes, nothing is kept here).
 */
@Composable
fun PodDataGroups(facts: PodFacts, onForget: () -> Unit, back: PodBackRow = PodBackRow.HIDDEN, onAllowBack: () -> Unit = {}, canForget: Boolean = true) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    if (confirm) ForgetPodDialog({ confirm = false }) { confirm = false; onForget() }
    val notSaid = stringResource(R.string.bike_not_said)
    val forgetRow: @Composable () -> Unit = {
        val forget = RowAction(stringResource(R.string.pod_data_forget_action), "forget_pod") { confirm = true }
        ActionsRow(stringResource(R.string.pod_data_forget_title), listOf(forget), sub = stringResource(R.string.pod_data_forget_sub), tag = "pod_forget_row")
    }
    SettingsGroup(
        R.drawable.ic_ms_two_wheeler, stringResource(R.string.pod_data_group),
        listOfNotNull(
            { ValueRow(stringResource(R.string.pod_data_version), facts.version ?: notSaid, "pod_version", mono = facts.version != null) },
            {
                ValueRow(
                    stringResource(R.string.pod_data_serial), facts.serial ?: notSaid, "pod_serial", mono = facts.serial != null,
                    info = Info(stringResource(R.string.pod_data_serial), stringResource(R.string.pod_data_serial_info)),
                )
            },
            if (back == PodBackRow.HIDDEN) null else ({ PodBackRowView(back, onAllowBack) }),
            forgetRow.takeIf { canForget },
        ),
        tag = "group_pod",
    )
}

/** Asks before forgetting the pod, whether or not the projection runs (it is switched off first): the next connection pairs again. */
@Composable
private fun ForgetPodDialog(onCancel: () -> Unit, onForget: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.countsAsTouch(),
        title = { Text(stringResource(R.string.forget_pod_title), style = MaterialTheme.typography.titleLarge) },
        text = { Text(stringResource(R.string.forget_pod_text)) },
        confirmButton = {
            OutlinedButton(
                onForget, Modifier.heightIn(min = REauSpace.touch).testTag("forget_pod_confirm"), shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, colors.error), colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
            ) { Text(stringResource(R.string.action_forget)) }
        },
        dismissButton = {
            TextButton(onCancel, Modifier.heightIn(min = REauSpace.touch).testTag("forget_pod_cancel")) {
                Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant)
            }
        },
        containerColor = colors.surfaceContainer,
        shape = RoundedCornerShape(24.dp),
    )
}

/** The row "Voltar sozinho ao REau": what it is for, what to do (the Pod must be advertising: the moto on, REau still off), and, once allowed, that it is. */
@Composable
private fun PodBackRowView(row: PodBackRow, onAllow: () -> Unit) {
    val title = stringResource(R.string.pod_back_title)
    if (row == PodBackRow.DONE) {
        ValueRow(title, stringResource(R.string.pod_back_done), "pod_back_row", sub = stringResource(R.string.pod_back_done_sub), mono = false)
        return
    }
    val sub = stringResource(
        when (row) {
            PodBackRow.STOP_FIRST -> R.string.pod_back_stop_first_sub
            PodBackRow.RETRY -> R.string.pod_back_retry_sub
            PodBackRow.NOT_FOUND -> R.string.pod_back_not_found_sub
            else -> R.string.pod_back_offer_sub
        },
    )
    val label = stringResource(if (row == PodBackRow.OFFER || row == PodBackRow.STOP_FIRST) R.string.pod_back_allow else R.string.pod_back_try_again)
    // With the projection on the button is there but cannot be touched: REau's own link takes the Pod off the air, and the system's search would find nothing.
    ActionsRow(title, listOf(RowAction(label, "pod_back_allow", enabled = row != PodBackRow.STOP_FIRST, onClick = onAllow)), sub = sub, tag = "pod_back_row")
}
