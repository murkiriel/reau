@file:Suppress("MatchingDeclarationName")

package com.reau.app.ui

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.bikes.BikeShown
import com.reau.app.bikes.BikeWatch
import com.reau.app.bikes.BikesShown
import com.reau.app.settings.PanelChoice
import com.reau.app.settings.PanelQuestionStore
import com.reau.app.settings.PanelType
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.theme.LocalREauDark

/** The motorcycle that the settings say in the place of the choice of the panel, and the way to "Minhas motos" ([onOpen]): the panel comes with the motorcycle, which is changed there alone. */
class PanelBike internal constructor(internal val bike: BikeShown, internal val onOpen: () -> Unit)

/** [PanelBike] of [bikes]; null with none known, or none current (none of the panel in use): the settings then have the choice of the panel. */
internal fun panelBikeOf(bikes: BikesShown?, onOpen: () -> Unit): PanelBike? = bikes?.shown?.let { PanelBike(it, onOpen) }

/** [panelBikeOf] the motorcycles as they are now. */
@Composable
internal fun panelBike(onOpen: () -> Unit): PanelBike? {
    val bikes by BikeWatch.shown.collectAsStateWithLifecycle()
    return panelBikeOf(bikes, onOpen)
}

/** The choice of the panel [type], made on a screen: the settings' tiles and the line of "Minhas motos". It answers the question of the first Ligar for good. */
internal fun choosePanel(context: Context, s: REauSettings, type: PanelType, change: (REauSettings) -> Unit) {
    if (type != PanelChoice.typeOf(s)) change(PanelChoice.withType(s, type))
    PanelQuestionStore.open(context).answered()
}

/** The drawing of the panel, what the motorcycle is called, its panel (unless the name is already that) and where a tap goes. */
@Composable
internal fun BikePanelLine(moto: PanelBike) {
    val colors = MaterialTheme.colorScheme
    val bike = moto.bike
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = moto.onOpen).padding(horizontal = 16.dp, vertical = 14.dp).testTag("panel_bike"),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(PanelArt.drawable(bike.type, LocalREauDark.current)), contentDescription = null, Modifier.size(48.dp))
        Column(Modifier.weight(1f)) {
            Text(bikeTitle(bike), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            if (!bike.unnamed) Text(stringResource(PanelArt.name(bike.type)), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(stringResource(R.string.moto_tap_to_change), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        MsIcon(R.drawable.ic_ms_chevron_right, 24.dp, colors.onSurfaceVariant)
    }
}
