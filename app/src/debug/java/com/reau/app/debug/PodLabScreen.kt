package com.reau.app.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.ui.AppTheme
import com.reau.app.ui.components.ActionsRow
import com.reau.app.ui.components.FieldRow
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.theme.REauMonoCompact

/**
 * The pod's lab screen (debug build only): the link in a few buttons (scan, connect, disconnect), the PIN, the frames that can be sent, the characteristic's
 * properties and, newest first, what the pod said with the path it came by and what the link did. Simple on purpose: it is where the pod's Bluetooth is tried
 * on a bench or on a real pod, not a screen of the app.
 */
@Composable
fun PodLabScreen(model: PodLabModel, environment: PodLabEnvironment, onBack: () -> Unit) {
    val state by model.state.collectAsState()
    var pin by rememberSaveable { mutableStateOf("") }
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.pod_lab_title), onBack, titleTag = "pod_lab_title")
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!environment.switchOn) {
                    Text(stringResource(R.string.pod_lab_off), Modifier.testTag("pod_lab_off"), color = MaterialTheme.colorScheme.onSurface)
                    return@Column
                }
                SettingsGroup(null, null, linkRows(model, environment, state), tag = "pod_lab_link")
                SettingsGroup(
                    null, stringResource(R.string.pod_lab_send_title),
                    sendRows(model, pin, { pin = it }), tag = "pod_lab_send",
                )
                SettingsGroup(
                    null, stringResource(R.string.pod_lab_characteristic),
                    listOf({ Lines(listOf(state.properties ?: "-", state.descriptors ?: "-"), "pod_lab_characteristic") }),
                    tag = "pod_lab_characteristic_group",
                )
                SettingsGroup(null, stringResource(R.string.pod_lab_heard_title), listOf({ Lines(state.heard, "pod_lab_heard") }), tag = "pod_lab_heard_group")
                SettingsGroup(null, stringResource(R.string.pod_lab_notes_title), listOf({ Lines(state.notes, "pod_lab_notes") }), tag = "pod_lab_notes_group")
            }
        }
    }
}

@Composable
private fun linkRows(model: PodLabModel, environment: PodLabEnvironment, state: PodLabState): List<@Composable () -> Unit> {
    val rows = mutableListOf<@Composable () -> Unit>()
    rows += {
        val others = stringResource(R.string.pod_lab_others, state.others)
        val lines = listOf("${stringResource(R.string.pod_lab_state)}: ${state.stage}", state.known, others)
        Lines(if (state.kept) lines + stringResource(R.string.pod_lab_kept) else lines, "pod_lab_state")
    }
    if (environment.missingPermissions.isNotEmpty()) {
        rows += {
            ActionsRow(
                stringResource(R.string.pod_lab_permission),
                listOf(RowAction(stringResource(R.string.pod_lab_allow), "pod_lab_allow", onClick = environment.askPermissions)),
                tag = "pod_lab_permission",
            )
        }
    }
    if (environment.needsLocationSwitch) rows += { Lines(listOf(stringResource(R.string.pod_lab_location)), "pod_lab_location") }
    rows += {
        ActionsRow(
            null,
            listOf(
                RowAction(stringResource(R.string.pod_lab_scan), "pod_lab_scan") { model.scan() },
                RowAction(stringResource(R.string.pod_lab_stop), "pod_lab_stop") { model.stopScan() },
                RowAction(stringResource(R.string.pod_lab_connect), "pod_lab_connect") { model.connect() },
                RowAction(stringResource(R.string.pod_lab_disconnect), "pod_lab_disconnect") { model.disconnect() },
                RowAction(stringResource(R.string.pod_lab_forget), "pod_lab_forget", danger = true) { model.forget() },
            ),
            tag = "pod_lab_buttons",
        )
    }
    return rows
}

@Composable
private fun sendRows(model: PodLabModel, pin: String, onPin: (String) -> Unit): List<@Composable () -> Unit> = listOf(
    {
        FieldRow(stringResource(R.string.pod_lab_pin_title), pin, onPin, "pod_lab_pin")
    },
    {
        ActionsRow(
            null,
            listOf(
                RowAction(stringResource(R.string.pod_lab_send_pin), "pod_lab_send_pin") { model.sendPin(pin) },
                RowAction(stringResource(R.string.pod_lab_send_show_pin), "pod_lab_send_show_pin") { model.showPin() },
                RowAction(stringResource(R.string.pod_lab_send_resume), "pod_lab_send_resume") { model.resume() },
                RowAction(stringResource(R.string.pod_lab_send_ping), "pod_lab_send_ping") { model.ping() },
                RowAction(stringResource(R.string.pod_lab_send_time), "pod_lab_send_time") { model.setClock() },
                RowAction(stringResource(R.string.pod_lab_send_test), "pod_lab_send_test") { model.sendTestFrame() },
            ),
            tag = "pod_lab_send_buttons",
        )
    },
)

/** Mono lines of text, one under the other; [none] says there is nothing yet. */
@Composable
private fun Lines(lines: List<String>, tag: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag(tag), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (lines.isEmpty()) {
            Text(stringResource(R.string.pod_lab_none_yet), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        for (line in lines) Text(line, style = REauMonoCompact, color = MaterialTheme.colorScheme.onSurface)
    }
}
