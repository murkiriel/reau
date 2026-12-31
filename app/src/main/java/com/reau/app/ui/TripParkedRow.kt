package com.reau.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripParked
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.SettingRow
import com.reau.app.ui.components.SettingsGroup

/** "Onde estacionei": the last point with the dash or the Pod and when it was, and at a tap the place on a map. The (i) says what the map app gets to see. */
@Composable
internal fun TripParkedRow(parked: TripParked, today: Long, onOpen: (TripParked) -> Unit) {
    val title = stringResource(R.string.trips_parked)
    val said = if (parked.byHand) R.string.trips_parked_sub_hand else R.string.trips_parked_sub
    val sub = stringResource(said, tripDayAndHour(parked.atMs, parked.offsetMin, today))
    val info = Info(title, stringResource(R.string.trips_parked_info))
    SettingsGroup(null, null, listOf({
        SettingRow(
            title, sub, false, info, null, "trips_parked", Modifier.clickable(role = Role.Button) { onOpen(parked) }.testTag("trips_parked"), null,
            trailing = { MsIcon(R.drawable.ic_ms_chevron_right, 24.dp, MaterialTheme.colorScheme.onSurfaceVariant) },
        )
    }))
}
