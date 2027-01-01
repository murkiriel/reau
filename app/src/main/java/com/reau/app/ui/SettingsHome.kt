package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.SwitchRow

/**
 * What the main screen shows: "Onde estacionei", on by default (the owner's choice of 31/12/2026). Off, the card goes and so does the place kept, at once. The place comes of the trips' recording, so with that off
 * the line says what is missing.
 */
@Composable
internal fun HomeGroup(s: REauSettings, change: (REauSettings) -> Unit) {
    val title = stringResource(R.string.trips_parked)
    SettingsGroup(R.drawable.ic_ms_two_wheeler, stringResource(R.string.group_home), listOf({
        SwitchRow(
            title, s.parkedPlace, { change(s.copy(parkedPlace = it)) }, "parked_place", now = true,
            sub = stringResource(if (s.recordsTrips) R.string.parked_switch_sub else R.string.parked_switch_needs),
            info = Info(title, stringResource(R.string.parked_switch_info)),
        )
    }), tag = "group_home")
}
