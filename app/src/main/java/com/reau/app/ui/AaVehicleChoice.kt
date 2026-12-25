package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.aa.AaVehicle
import com.reau.app.settings.Advanced
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.SegmentedRow

/**
 * "Como o REau se apresenta ao Android Auto": "Moto" (the default) or "Carro", as two segments (tags `android_auto_vehicle`, `android_auto_vehicle_MOTORCYCLE`, `android_auto_vehicle_CAR`), with the consequence of the one marked
 * under them. For both panels. Android Auto is told when a session begins, so it counts from the next time the rider turns on: no "now" chip. See [REauSettings.aaVehicle].
 */
@Composable
internal fun AaVehicleChoice(s: REauSettings, change: (REauSettings) -> Unit) {
    val car = s.aaVehicle == AaVehicle.CAR
    val names = mapOf(AaVehicle.MOTORCYCLE to R.string.aa_vehicle_moto, AaVehicle.CAR to R.string.aa_vehicle_car)
    SegmentedRow(
        stringResource(R.string.aa_vehicle_title),
        AaVehicle.entries.map { stringResource(names.getValue(it)) to "${Advanced.VEHICLE}_${it.name}" },
        AaVehicle.entries.indexOf(s.aaVehicle),
        { change(s.copy(aaVehicle = AaVehicle.entries[it])) },
        sub = stringResource(if (car) R.string.aa_vehicle_car_sub else R.string.aa_vehicle_moto_sub),
        info = Info(stringResource(R.string.aa_vehicle_title), stringResource(R.string.aa_vehicle_info)),
        tag = Advanced.VEHICLE,
    )
}
