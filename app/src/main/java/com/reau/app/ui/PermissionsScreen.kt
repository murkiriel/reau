package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.settings.AppPermissions
import com.reau.app.settings.AppPermissions.Kind
import com.reau.app.ui.components.BesideOrBelow
import com.reau.app.ui.components.BesideOrBelowRule
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.GoldButton
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.PermissionRow
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.hairline
import com.reau.app.ui.theme.REauMono

/**
 * The permissions page: every permission REau asks for, grouped by who grants it with how many are granted, each with
 * its state now; a tap opens why REau uses it (never cut) and, when it is missing, "Liberar". "Pedir as que faltam (N)"
 * on top while one is missing. A permission whose function is off (the switches in [functions], location not allowed) is
 * listed as optional: not counted as missing and not asked in bulk. The rows are read again each time the page opens and when REau comes back to the front.
 */
@Composable
fun PermissionsScreen(
    rows: List<AppPermissions.Row>,
    actions: PermissionsActions,
    sdk: Int = android.os.Build.VERSION.SDK_INT,
    locationAllowed: Boolean = false,
    functions: AppPermissions.Functions = AppPermissions.Functions(),
    pod: Boolean = false,
) {
    val missing = AppPermissions.askAll(rows, sdk, locationAllowed, functions)
    val missingRows = AppPermissions.askCount(rows, sdk, locationAllowed, functions)
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.permissions_title), actions.onBack, titleTag = "permissions_title") { HelpAction(HelpScreenId.PERMISSIONS, pod) }
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(stringResource(R.string.permissions_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                if (missing.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GoldButton(
                            CardAction(stringResource(R.string.permissions_ask_all_n, missingRows), "ask_all") { actions.onAskAll(missing) },
                            Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        )
                        Text(
                            stringResource(R.string.permissions_ask_all_note), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                for (kind in Kind.entries) {
                    val ofKind = rows.filter { it.explained.kind == kind }
                    if (ofKind.isNotEmpty()) Group(kind, ofKind, sdk, locationAllowed, functions, actions)
                }
            }
        }
    }
}

/** One group: its label with "granted/total", then a card with its rows and, for two of them, a way out: Android's page, or the guide to keep REau from being closed. */
@Composable
private fun Group(
    kind: Kind,
    rows: List<AppPermissions.Row>,
    sdk: Int,
    locationAllowed: Boolean,
    functions: AppPermissions.Functions,
    actions: PermissionsActions,
) {
    val shape = MaterialTheme.shapes.large
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The section's name and its count side by side while the name's widest word fits beside the count; else the count goes under the name.
        BesideOrBelow(
            BesideOrBelowRule.Split.END_NATURAL, 8.dp,
            Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) { heading() }.testTag("permissions_section_$kind"),
            stackGap = 2.dp,
            start = {
                Text(
                    stringResource(sectionOf(kind)).uppercase(), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            end = {
                Text(
                    stringResource(R.string.permissions_count, rows.count { it.granted }, rows.size),
                    style = REauMono, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        Column(Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, hairline(0.18f), shape)) {
            rows.forEachIndexed { i, row ->
                if (i > 0) HorizontalDivider(thickness = 1.dp, color = hairline(0.14f, 0.6f))
                // A row only set aside says "Optional" alone: its switch is not off.
                val switchedOff = AppPermissions.optional(row.copy(setAside = false), functions, locationAllowed)
                val optional = AppPermissions.optional(row, functions, locationAllowed)
                Permission(row, AppPermissions.ask(row, sdk, locationAllowed), optional, switchedOff, actions.onAsk)
            }
            when (kind) {
                Kind.ASKED -> Way(R.string.permissions_open_app_settings, "permissions_open_app_settings", actions.onOpenAppSettings)
                Kind.SPECIAL -> Way(R.string.permissions_keep_alive, "permissions_keep_alive", actions.onOpenKeepAlive)
                else -> Unit
            }
        }
    }
}

/** A row of a permission, with what it is for. */
@Composable
private fun Permission(row: AppPermissions.Row, ask: AppPermissions.Ask?, optional: Boolean, switchedOff: Boolean, onAsk: (AppPermissions.Ask) -> Unit) {
    val e = row.explained
    val state = when {
        e.kind == Kind.SPECIAL && row.granted -> R.string.permission_special_on
        e.kind == Kind.SPECIAL -> R.string.permission_special_off
        row.granted -> R.string.permission_granted
        // Not granted, and its function is off: nothing is missing, it only waits for the switch.
        switchedOff -> R.string.permission_optional
        // Optional with the switch on: set aside by the rider ([AppPermissions.Row.setAside]).
        optional -> R.string.permission_optional_set_aside
        else -> R.string.permission_denied
    }
    val why = stringResource(e.why)
    PermissionRow(
        stringResource(e.title), e.permission.takeIf { e.kind != Kind.SPECIAL }, row.granted, stringResource(state), why,
        ask?.let { { onAsk(it) } }, "permission_${e.permission}", askTag = "ask_${e.permission}", optional = optional,
    )
}

/** The way to the Android page where a group's permissions are switched. */
@Composable
private fun Way(label: Int, tag: String, onClick: () -> Unit) {
    HorizontalDivider(thickness = 1.dp, color = hairline(0.14f, 0.6f))
    NavRow(stringResource(label), onClick, tag)
}

private fun sectionOf(kind: Kind): Int = when (kind) {
    Kind.SPECIAL -> R.string.permissions_section_special
    Kind.ASKED -> R.string.permissions_section_asked
    Kind.INSTALL -> R.string.permissions_section_install
    Kind.LIBRARY -> R.string.permissions_section_library
}
