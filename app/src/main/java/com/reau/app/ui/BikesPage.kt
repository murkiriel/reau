@file:Suppress("MatchingDeclarationName")

package com.reau.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.bikes.BikeShown
import com.reau.app.bikes.BikesShown
import com.reau.app.settings.PanelType
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.theme.LocalREauDark
import com.reau.app.ui.theme.REauSpace

/** What a tap on "Minhas motos" asks for. */
internal class BikesActions(
    val onBack: () -> Unit = {},
    val onChoose: (Int) -> Unit = {},
    val onRename: (BikeShown) -> Unit = {},
    /** The trips of no motorcycle. */
    val onLoose: () -> Unit = {},
    val add: BikeAdd? = null,
    val connect: BikeConnect? = null,
)

/** "Minhas motos": each one with its pencil, the current one marked, and, only when there are such ([loose] of them), the trips of none at the end. */
@Composable
internal fun BikesPage(bikes: BikesShown, loose: Int, actions: BikesActions) {
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.moto_list), actions.onBack, titleTag = "moto_list_title")
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                SettingsGroup(null, null, bikes.all.map { bike -> { BikeRow(bike, bike.number == bikes.current, actions) } }, tag = "moto_rows")
                // With the button that adds one there is nothing to explain; without it, and with both panels paired, another of the same panel needs the one there is to be forgotten.
                if (actions.add == null) {
                    val both = bikes.paired.size == PanelType.entries.size
                    Text(
                        stringResource(if (both) R.string.moto_new_hint_both else R.string.moto_new_hint),
                        Modifier.padding(horizontal = 4.dp).testTag("moto_new_hint"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                actions.add?.let { BikeAddRow(it) }
                actions.connect?.let { BikeConnectRow(it) }
                if (loose > 0) {
                    SettingsGroup(null, null, listOf({
                        NavRow(
                            stringResource(R.string.moto_loose), actions.onLoose, "moto_loose",
                            sub = pluralStringResource(R.plurals.moto_loose_sub, loose, loose), icon = R.drawable.ic_ms_help,
                        )
                    }))
                }
            }
        }
    }
}

@Composable
private fun BikeRow(bike: BikeShown, current: Boolean, actions: BikesActions) {
    val colors = MaterialTheme.colorScheme
    val title = bikeTitle(bike)
    Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        // The row that chooses and the pencil are apart, so that a screen reader has each by its name.
        Row(
            Modifier.weight(1f).heightIn(min = REauSpace.touch).selectable(current, role = Role.RadioButton) { actions.onChoose(bike.number) }
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp).testTag("moto_row_${bike.number}"),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            // The drawing of its panel, the same as on the main screen's card; the panel's name is in the words beside it.
            Image(painterResource(PanelArt.drawable(bike.type, LocalREauDark.current)), contentDescription = null, Modifier.size(48.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                Text(bikeSub(bike), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (current) MsIcon(R.drawable.ic_ms_check, 24.dp, colors.primary, description = stringResource(R.string.moto_current))
        }
        IconButton({ actions.onRename(bike) }, Modifier.size(48.dp).testTag("moto_rename_${bike.number}")) {
            MsIcon(R.drawable.ic_ms_edit, 22.dp, colors.onSurfaceVariant, description = stringResource(R.string.moto_rename, title))
        }
    }
}
