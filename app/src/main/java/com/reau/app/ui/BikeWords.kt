package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.bikes.BikeShown
import com.reau.app.settings.PanelType

/** The end of a Pod's serial, as a motorcycle is told apart on the screens: never the whole of it. */
internal fun serialMask(serial: String): String = if (serial.isEmpty()) "" else "••••" + serial.takeLast(2)

/** What a motorcycle is called: its nickname, or else the end of its Wi-Fi name or of its serial, masked; with neither, its panel's name, with its number when another is called the same. */
@Composable
internal fun bikeTitle(bike: BikeShown): String = bike.nickname.ifEmpty { bikeEnd(bike) ?: bikePanel(bike) }

@Composable
private fun bikePanel(bike: BikeShown): String {
    val panel = stringResource(PanelArt.name(bike.type))
    return if (bike.numbered) "$panel ${stringResource(R.string.moto_numbered, bike.number)}" else panel
}

@Composable
private fun bikeEnd(bike: BikeShown): String? = when {
    bike.name.isEmpty() -> null
    bike.type == PanelType.DASH -> SsidMask.of(bike.name)
    else -> stringResource(R.string.moto_serial, serialMask(bike.name))
}

/** The line under the name: the panel, unless the name is already that, and what else tells it apart. */
@Composable
internal fun bikeSub(bike: BikeShown): String {
    val panel = if (bike.unnamed) null else stringResource(PanelArt.name(bike.type))
    val rest = listOfNotNull(
        if (bike.nickname.isEmpty()) stringResource(R.string.moto_no_nickname) else bikeEnd(bike),
        if (bike.here) null else stringResource(R.string.moto_not_here),
    )
    return (listOfNotNull(panel) + rest).joinToString(" · ")
}
